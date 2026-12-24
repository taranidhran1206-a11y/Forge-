package com.forge.app.util

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * One place for every Gemini call (coach replies, reflection insights, Fuel, critiques).
 * By default calls go through Forge's proxy on the website, which adds the key on the
 * server, so no key ships in the app. A key saved in Coach is used directly with Google.
 *
 * A model that stalls doesn't hold the request up: if no answer has come after a few seconds,
 * the next model is asked as well and the first good answer wins. A whole request never runs
 * past its time limit, so Fuel's "Looking at your meal…" can't spin for minutes.
 */
object Gemini {

    private const val PREFS = "forge_prefs"
    private const val PREF_KEY = "gemini_key"
    /** The Forge website, which also hosts the proxies the app calls (/api/gemini and /api/food). */
    const val SITE = "https://idyllic-buttercream-e7f30a.netlify.app"
    /** Forge's Gemini proxy: it adds the key on the server. */
    private const val PROXY = SITE + "/api/gemini"

    /** Whichever model answers is tried first next time. */
    private val MODELS = listOf("gemini-3.8-flash", "gemini-3.5-flash", "gemini-flash-lite-latest")

    /** How long to wait for one model before also asking the next, and the most a request may take. */
    internal class Budget(val hedgeMs: Long, val totalMs: Long)

    internal val CHAT = Budget(hedgeMs = 10_000, totalMs = 35_000)
    internal val QUICK = Budget(hedgeMs = 7_000, totalMs = 25_000)
    internal val PICTURE = Budget(hedgeMs = 12_000, totalMs = 40_000)

    @Volatile
    private var lastWorkingModel: String? = null

    class Failure(message: String) : Exception(message)

    data class Turn(val fromUser: Boolean, val text: String)

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    fun savedKey(context: Context): String =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(PREF_KEY, "")?.trim() ?: ""

    fun saveKey(context: Context, key: String) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(PREF_KEY, key.trim()).apply()
    }

    /** Your own key from Coach, or "" to go through Forge's proxy. */
    private fun activeKey(context: Context): String = savedKey(context)

    /** Returns the model's reply, or throws [Failure] with a reason a person can read. */
    suspend fun generate(
        context: Context,
        system: String,
        turns: List<Turn>,
        maxTokens: Int = 2000
    ): String = withContext(Dispatchers.IO) {
        val key = activeKey(context)

        val contents = JSONArray()
        turns.filter { it.text.isNotBlank() }.forEach { turn ->
            contents.put(JSONObject().apply {
                put("role", if (turn.fromUser) "user" else "model")
                put("parts", JSONArray().put(JSONObject().put("text", turn.text)))
            })
        }
        val body = JSONObject().apply {
            put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            put("contents", contents)
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.9)
                put("maxOutputTokens", maxTokens)
                put("topP", 0.95)
            })
        }.toString()

        post(key, body, null, CHAT)
    }

    /** Text and pictures for [ask]. */
    sealed class Part {
        data class Text(val text: String) : Part()
        class Image(val bytes: ByteArray, val mime: String = "image/jpeg") : Part()
    }

    /**
     * One request with text and optional images. With [json] the model must answer with
     * a JSON value (no prose), which is what the food and critique features parse.
     * With [fast] the model thinks as little as it can, for quick lookups such as Fuel's.
     */
    suspend fun ask(
        context: Context,
        system: String,
        parts: List<Part>,
        json: Boolean = false,
        maxTokens: Int = 2000,
        temperature: Double = 0.4,
        fast: Boolean = false
    ): String = withContext(Dispatchers.IO) {
        val key = activeKey(context)
        val arr = JSONArray()
        parts.forEach { p ->
            when (p) {
                is Part.Text -> arr.put(JSONObject().put("text", p.text))
                is Part.Image -> arr.put(JSONObject().put("inline_data", JSONObject()
                    .put("mime_type", p.mime)
                    .put("data", Base64.encodeToString(p.bytes, Base64.NO_WRAP))))
            }
        }
        fun body(thinkLess: Boolean) = JSONObject().apply {
            put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", arr)))
            put("generationConfig", JSONObject().apply {
                put("temperature", temperature)
                put("maxOutputTokens", maxTokens)
                if (json) put("responseMimeType", "application/json")
                if (thinkLess) put("thinkingConfig", JSONObject().put("thinkingLevel", "low"))
            })
        }.toString()
        val hasImage = parts.any { it is Part.Image }
        post(key, body(fast), if (fast) body(false) else null, if (hasImage) PICTURE else QUICK)
    }

    /** Pulls the first JSON object or array out of a reply, even if it came wrapped in ``` fences. */
    fun jsonOf(reply: String): String {
        val t = reply.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val start = t.indexOfFirst { it == '{' || it == '[' }
        val end = t.indexOfLast { it == '}' || it == ']' }
        return if (start >= 0 && end > start) t.substring(start, end + 1) else t
    }

    // ── sending ──

    /** What one model said. */
    internal sealed class Attempt(val model: String) {
        class Answer(model: String, val text: String) : Attempt(model)
        /** Worth asking another model (busy, slow, empty or cut-off reply). */
        class Miss(model: String, val reason: String) : Attempt(model)
        /** Every model would fail the same way (a bad key, a blocked request). */
        class Stop(model: String, val reason: String) : Attempt(model)
    }

    /**
     * Asks the models in order. While a model hasn't answered after [Budget.hedgeMs], the next one is
     * asked too; the first answer wins and the others are cancelled. [plain] is the same request
     * without thinkingConfig, for a model that turns that setting down.
     */
    private suspend fun post(key: String, body: String, plain: String?, budget: Budget): String {
        val order = listOfNotNull(lastWorkingModel) + MODELS.filter { it != lastWorkingModel }
        val winner = race(order, budget) { model -> attempt(key, model, body, plain) }
        lastWorkingModel = winner.model
        return winner.text
    }

    /** The racing on its own, so it can be tested without a network. */
    internal suspend fun race(
        order: List<String>,
        budget: Budget,
        now: () -> Long = System::currentTimeMillis,
        ask: suspend (String) -> Attempt
    ): Attempt.Answer = coroutineScope {
        val results = Channel<Attempt>(Channel.UNLIMITED)
        val jobs = mutableListOf<Job>()
        val misses = mutableListOf<String>()
        val deadline = now() + budget.totalMs
        var next = 0
        var running = 0

        fun startNext(): Boolean {
            if (next >= order.size) return false
            val model = order[next++]
            running++
            jobs += launch {
                val r = try { ask(model) } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    Attempt.Miss(model, "no connection")
                }
                results.send(r)
            }
            return true
        }

        try {
            startNext()
            while (true) {
                val left = deadline - now()
                if (left <= 0) throw Failure(misses.firstOrNull() ?: "${order.first()} timed out")
                val wait = if (next < order.size) minOf(budget.hedgeMs, left) else left
                val r = withTimeoutOrNull(wait) { results.receive() }
                if (r == null) {
                    // Nobody answered in time: ask the next model as well, or give up at the deadline
                    if (!startNext() && deadline - now() <= 0) {
                        throw Failure(misses.firstOrNull() ?: "${order.first()} timed out")
                    }
                    continue
                }
                running--
                when (r) {
                    is Attempt.Answer -> return@coroutineScope r
                    is Attempt.Stop -> throw Failure(r.reason)
                    is Attempt.Miss -> {
                        misses += "${r.model} ${r.reason}"
                        if (running == 0 && !startNext()) throw Failure(misses.first())
                    }
                }
            }
            throw Failure("no response")
        } finally {
            jobs.forEach { it.cancel() }
        }
    }

    private suspend fun attempt(key: String, model: String, body: String, plain: String?): Attempt {
        val first = call(key, model, body)
        // A model that doesn't take thinkingConfig says so with a 400: ask it again without
        if (plain != null && first is Attempt.Stop && first.reason.contains("thinking", ignoreCase = true)) {
            return call(key, model, plain)
        }
        return first
    }

    private suspend fun call(key: String, model: String, body: String): Attempt {
        val builder = if (key.isNotEmpty()) {
            Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                .header("x-goog-api-key", key)
        } else {
            Request.Builder().url("$PROXY?model=$model")
        }
        val request = builder.post(body.toRequestBody("application/json".toMediaType())).build()
        val response = try {
            client.newCall(request).await()
        } catch (e: IOException) {
            return Attempt.Miss(model, if (e is java.io.InterruptedIOException) "timed out" else "no connection")
        }
        return response.use { r ->
            val text = try { r.body?.string() ?: "" } catch (e: IOException) {
                return Attempt.Miss(model, "no connection")
            }
            judge(model, r.code, text)
        }
    }

    /** Sorts a reply into an answer, a reason to try another model, or a reason to stop. */
    internal fun judge(model: String, code: Int, text: String): Attempt {
        if (code in 200..299) {
            val (reply, finish) = parseReply(text)
            return when {
                finish == "MAX_TOKENS" -> Attempt.Miss(model, "the reply was cut off")
                reply.isNotBlank() -> Attempt.Answer(model, reply)
                else -> Attempt.Miss(model, "the model returned an empty reply")
            }
        }
        val message = try { JSONObject(text).getJSONObject("error").getString("message") } catch (_: Exception) { "" }
        val reason = "error $code" + if (message.isNotBlank()) ": ${message.take(140)}" else ""
        // A bad key or a blocked request fails the same way on every model; busy or missing models don't
        return if (code == 400 || code == 401 || code == 403) Attempt.Stop(model, reason) else Attempt.Miss(model, reason)
    }

    /** The reply's text and why it finished. */
    internal fun parseReply(json: String): Pair<String, String> {
        return try {
            val candidates = JSONObject(json).optJSONArray("candidates") ?: return "" to ""
            if (candidates.length() == 0) return "" to ""
            val first = candidates.getJSONObject(0)
            val finish = first.optString("finishReason", "")
            val parts = first.optJSONObject("content")?.optJSONArray("parts") ?: return "" to finish
            val out = StringBuilder()
            for (i in 0 until parts.length()) {
                val part = parts.getJSONObject(i)
                if (part.optBoolean("thought", false)) continue
                out.append(part.optString("text", ""))
            }
            out.toString().trim() to finish
        } catch (_: Exception) {
            "" to ""
        }
    }

    /** OkHttp's call as a suspending one that's cancelled with its coroutine. */
    private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont: CancellableContinuation<Response> ->
        cont.invokeOnCancellation { try { cancel() } catch (_: Exception) {} }
        enqueue(object : Callback {
            override fun onResponse(call: Call, response: Response) {
                if (cont.isActive) cont.resume(response) else response.close()
            }
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWith(Result.failure(e))
            }
        })
    }
}
