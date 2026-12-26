package com.forge.app.gym

import android.app.ActivityManager
import android.content.Context
import app.talktofit.exerciseplayer.Exercise
import app.talktofit.exerciseplayer.ExerciseLibrary
import app.talktofit.exerciseplayer.ExerciseSex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

/**
 * The 3D exercises from TalktoFit 3D Exercises (MIT, see assets/licenses/talktofit-3d-exercises.txt): 680 movements
 * on a male and a female body, with the muscles they work and their common mistakes.
 *
 * The list ships with the app (assets/exercises3d.json, made by scripts/exercises3d.py). The motion files don't:
 * all of them are about 290 MB, so an exercise's clip, body and equipment are downloaded the first time it's
 * opened (a few MB, less once the body is on the phone) from Forge's exercises-3d branch and kept here.
 */
object Exercise3D {

    /** The data at one commit of the exercises-3d branch, so the files never change under the app. */
    const val DATA = "https://raw.githubusercontent.com/taranidhran1206-a11y/Forge-/e27a0e304742f72e45713c8d91be6fab2654a097/data/"

    /** A still of each exercise for the lists (male body, its muscles in red), drawn by scripts/render_thumbs.mjs. */
    const val THUMBS = "https://raw.githubusercontent.com/taranidhran1206-a11y/Forge-/1f9d921362666626fd9bc0520d7ce95271dc4a56/thumbs/"

    fun still(id: String) = "$THUMBS$id.jpg"

    class Entry(val exercise: Exercise, val muscles: List<Pair<String, Float>>)

    @Volatile private var entries: Map<String, Entry>? = null
    @Volatile private var forge: Map<String, String> = emptyMap()
    @Volatile private var byName: Map<String, String> = emptyMap()
    private val lock = Mutex()

    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    }

    /** OpenGL ES 3, which the player draws with. Nearly every phone from the last ten years has it. */
    fun supported(c: Context): Boolean = try {
        val am = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        am.deviceConfigurationInfo.reqGlEsVersion >= 0x30000
    } catch (_: Exception) {
        false
    }

    private fun load(c: Context): Map<String, Entry> {
        entries?.let { return it }
        synchronized(this) {
            entries?.let { return it }
            val out = LinkedHashMap<String, Entry>()
            try {
                val root = JSONObject(c.assets.open("exercises3d.json").bufferedReader().use { it.readText() })
                val list = root.getJSONArray("exercises")
                for (i in 0 until list.length()) {
                    val o = list.getJSONObject(i)
                    val muscles = o.getJSONArray("muscles").let { a ->
                        (0 until a.length()).map { a.getJSONObject(it).let { m -> m.getString("name") to m.getDouble("share").toFloat() } }
                    }
                    val mistakes = o.getJSONArray("mistakes").let { a ->
                        (0 until a.length()).map { a.getJSONObject(it).let { m -> Exercise.Mistake(m.getString("id"), m.getString("region"), m.getString("label")) } }
                    }
                    val ex = Exercise(
                        id = o.getString("id"), name = o.getString("name"), frames = o.getInt("frames"), fps = o.getInt("fps"),
                        muscles = muscles.map { Exercise.Muscle(it.first, it.second) }, mistakes = mistakes
                    )
                    out[ex.id] = Entry(ex, muscles)
                }
                val f = root.getJSONObject("forge")
                forge = f.keys().asSequence().associate { it.lowercase() to f.getString(it) }
            } catch (_: Exception) {
            }
            byName = out.values.associate { it.exercise.name.lowercase() to it.exercise.id }
            entries = out
            return out
        }
    }

    /** The 3D exercise for one of Forge's exercises, or null when there's no clip for it. */
    fun find(c: Context, name: String): Entry? {
        val all = load(c)
        val key = name.lowercase()
        val id = forge[key] ?: byName[key] ?: return null
        return all[id]
    }

    fun has(c: Context, name: String) = find(c, name) != null

    /**
     * The 3D exercises Forge's own list doesn't have, as exercises of Forge's list, so every clip can be found,
     * opened and logged. Their muscles come from the clip; the hardest working one decides the group.
     */
    fun extraExercises(c: Context, known: Set<String>): List<GymCatalogue.Exercise> {
        val all = load(c)
        val used = forge.values.toSet()
        return all.values.filter { it.exercise.id !in used && it.exercise.name.lowercase() !in known }.map { e ->
            val ms = e.muscles.sortedByDescending { it.second }
            val primary = ms.filter { it.second >= 0.6f }.map { muscleName(it.first) }.ifEmpty { ms.take(1).map { muscleName(it.first) } }
            val secondary = ms.map { muscleName(it.first) }.filter { it !in primary }
            GymCatalogue.Exercise(
                name = e.exercise.name,
                group = groupOf(ms.firstOrNull()?.first ?: ""),
                primary = primary,
                secondary = secondary,
                equipment = equipmentOf(e.exercise.name),
                level = "",
                category = if (CARDIO.any { e.exercise.name.lowercase().contains(it) }) "cardio" else "strength",
                imageId = "",
                instructions = emptyList(),
                mechanic = ""
            )
        }
    }

    private val CARDIO = listOf("run", "cycling", "bike", "rowing", "jump rope", "jumping jack", "treadmill", "elliptical", "stair")

    /** The clip's muscle names in the words of Forge's list (and its muscle map). */
    internal fun muscleName(name: String): String = when (val n = name.lowercase()) {
        "core" -> "abs"
        "tibialis" -> "shins"
        else -> n
    }

    internal fun groupOf(muscle: String): String = when (muscle.lowercase()) {
        "chest" -> "Chest"
        "lats", "upper back" -> "Back"
        "front delts", "side delts", "rear delts" -> "Shoulders"
        "biceps" -> "Biceps"
        "triceps" -> "Triceps"
        "forearms" -> "Forearms"
        "traps", "neck" -> "Traps"
        "core", "obliques" -> "Abs"
        "lower back" -> "Lower back"
        "glutes" -> "Glutes"
        "quads" -> "Quads"
        "hamstrings" -> "Hamstrings"
        "calves", "tibialis" -> "Calves"
        "adductors", "abductors", "hip flexors" -> "Hips"
        else -> "Other"
    }

    internal fun equipmentOf(name: String): String {
        val n = name.lowercase()
        return when {
            "smith" in n -> "smith machine"
            "ez bar" in n || "ez-bar" in n -> "ez barbell"
            "trap bar" in n -> "barbell"
            "barbell" in n -> "barbell"
            "dumbbell" in n -> "dumbbell"
            "kettlebell" in n -> "kettlebell"
            "cable" in n -> "cable"
            "machine" in n || "lever" in n || "selectorized" in n -> "machine"
            "band" in n -> "band"
            else -> "body weight"
        }
    }

    // ── the files ──

    private fun folder(c: Context) = File(c.applicationContext.cacheDir, "exercises3d")

    /** Reads the downloaded files. The catalogue is the one that ships with the app. */
    fun library(c: Context): ExerciseLibrary = ExerciseLibrary(folder(c))

    /**
     * Makes sure an exercise's files are on the phone: its clip, then the body and the equipment the clip names,
     * and the skin. Files already here are kept. Throws [IOException] without a connection.
     */
    suspend fun prepare(c: Context, entry: Entry, sex: ExerciseSex) = withContext(Dispatchers.IO) {
        lock.withLock {
            val dir = folder(c)
            val sexKey = sex.name.lowercase()
            val clip = fetch(dir, "clips/${entry.exercise.id}-$sexKey.bin")
            val needs = needs(clip.readBytes())
            coroutineScope {
                (listOf("skins/$sexKey.jpg", "rigs/${needs.rig}.json", "rigs/${needs.rig}.bin") +
                    needs.equipment.flatMap { listOf("equipment/$it.json", "equipment/$it.bin") })
                    .distinct()
                    .map { async { fetch(dir, it) } }
                    .awaitAll()
            }
        }
    }

    /** Throws away a damaged download, so the next look fetches it again. */
    fun forget(c: Context, entry: Entry, sex: ExerciseSex) {
        File(folder(c), "clips/${entry.exercise.id}-${sex.name.lowercase()}.bin").delete()
    }

    private fun fetch(dir: File, path: String): File {
        val file = File(dir, path)
        if (file.exists() && file.length() > 0) return file
        file.parentFile?.mkdirs()
        val req = Request.Builder().url(DATA + path).build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("${r.code} for $path")
            val tmp = File(file.path + ".part")
            r.body?.byteStream()?.use { input -> tmp.outputStream().use { input.copyTo(it) } } ?: throw IOException("empty $path")
            if (!tmp.renameTo(file)) throw IOException("couldn't save $path")
        }
        return file
    }

    /** What a clip needs besides itself: its rig and the equipment it names (docs/FORMAT.md in the source). */
    internal class Needs(val rig: String, val equipment: List<String>)

    internal fun needs(bytes: ByteArray): Needs {
        if (bytes.size < 16 || String(bytes, 0, 4, Charsets.ISO_8859_1) != "TTF1") throw IOException("Not a TTF1 clip")
        val start = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(4)
        if (start < 16 || start >= bytes.size) throw IOException("Damaged clip")
        val h = JSONObject(String(bytes, 8, start - 8, Charsets.UTF_8))
        val names = ArrayList<String>()
        h.optString("stationary").takeIf { it.isNotEmpty() }?.let(names::add)
        h.optString("prop").takeIf { it.isNotEmpty() }?.let(names::add)
        h.optJSONArray("pieces")?.let { a -> for (i in 0 until a.length()) names += a.getJSONArray(i).getString(0) }
        h.optJSONArray("rigid")?.let { a -> for (i in 0 until a.length()) names += a.getString(i) }
        return Needs(h.getString("rig"), names.distinct())
    }
}
