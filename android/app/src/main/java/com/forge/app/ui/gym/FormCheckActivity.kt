package com.forge.app.ui.gym

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.forge.app.R
import com.forge.app.gym.FormCheck
import com.forge.app.ui.kit.Kit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Rep grader inside Forge. The page does all the tracking and grading in the WebView; Forge gives it a video
 * (picked or recorded), keeps the result in the exercise's note and saves the coached video to Movies/Forge.
 */
class FormCheckActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_EXERCISE = "exercise"
        const val EXTRA_WORKOUT = "workout"

        /** Opens Form check, for [exercise] when given (then it starts on that lift). */
        fun open(c: Context, exercise: String? = null, workoutId: Long? = null) {
            c.startActivity(Intent(c, FormCheckActivity::class.java).apply {
                exercise?.let { putExtra(EXTRA_EXERCISE, it) }
                workoutId?.let { putExtra(EXTRA_WORKOUT, it) }
            })
        }
    }

    private lateinit var web: WebView
    private lateinit var loading: ProgressBar
    private lateinit var errorBox: LinearLayout
    private var exercise: String? = null
    private var workoutId: Long? = null

    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var recording: File? = null

    private val pickVideo = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> deliver(uri) }
    private val recordVideo = registerForActivityResult(ActivityResultContracts.CaptureVideo()) { ok ->
        val f = recording
        deliver(if (ok && f != null && f.length() > 0) FileProvider.getUriForFile(this, "$packageName.files", f) else null)
    }
    private val askCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecording() else {
            Toast.makeText(this, "Forge needs the camera to record a set", Toast.LENGTH_SHORT).show()
            deliver(null)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        exercise = intent.getStringExtra(EXTRA_EXERCISE)
        workoutId = intent.getLongExtra(EXTRA_WORKOUT, -1L).takeIf { it > 0 }
        // Grading and recording run in real time: keep the screen on while this is open
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val c = this
        val root = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(c, R.color.bg))
        }
        root.addView(header(c))
        loading = ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Kit.dp(c, 3))
        }
        root.addView(loading)

        val body = FrameLayout(c)
        web = WebView(c).apply {
            setBackgroundColor(ContextCompat.getColor(c, R.color.bg))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.allowFileAccess = false
            settings.allowContentAccess = true
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            addJavascriptInterface(Host(), "ForgeHost")
            webViewClient = Client()
            webChromeClient = Chrome()
        }
        body.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        errorBox = errorView(c)
        body.addView(errorBox, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = goBack()
        })

        if (savedInstanceState != null) web.restoreState(savedInstanceState) else load()
    }

    private fun load() {
        errorBox.visibility = View.GONE
        web.visibility = View.VISIBLE
        web.loadUrl(FormCheck.url(exercise?.let { FormCheck.keyFor(it) }))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onDestroy() {
        fileCallback?.onReceiveValue(null)
        fileCallback = null
        Videos.streams.values.forEach { try { it.out.close() } catch (_: Exception) {} }
        Videos.streams.clear()
        web.removeJavascriptInterface("ForgeHost")
        web.destroy()
        super.onDestroy()
    }

    /** Back leaves the page's full-screen player first, then the page, then Form check. */
    private fun goBack() {
        web.evaluateJavascript(
            "(function(){var p=document.getElementById('player');if(p&&p.classList.contains('fs')){" +
                "p.classList.remove('fs');document.documentElement.style.overflow='';return 1}return 0})()"
        ) { r ->
            if (r == "1") return@evaluateJavascript
            if (web.canGoBack()) web.goBack() else finish()
        }
    }

    // ── layout ──

    private fun header(c: Context) = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(Kit.dp(c, 4), Kit.dp(c, 6), Kit.dp(c, 16), Kit.dp(c, 6))
        addView(TextView(c).apply {
            text = "‹"
            setTextColor(Kit.FG)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
            gravity = Gravity.CENTER
            contentDescription = "Back"
            id = R.id.btn_form_check_back
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(Kit.dp(c, 44), Kit.dp(c, 44)))
        addView(ImageView(c).apply {
            setImageResource(R.drawable.forge_axe)
            contentDescription = null
        }, LinearLayout.LayoutParams(Kit.dp(c, 22), Kit.dp(c, 22)).apply { marginEnd = Kit.dp(c, 10) })
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        col.addView(TextView(c).apply {
            text = "Form check"
            setTextColor(Kit.FG)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
        })
        col.addView(TextView(c).apply {
            text = exercise?.let { "$it · Rep grader" } ?: "Rep grader grades every rep from a video"
            setTextColor(Kit.FG2)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.MONOSPACE
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }

    private fun errorView(c: Context) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        visibility = View.GONE
        setBackgroundColor(ContextCompat.getColor(c, R.color.bg))
        setPadding(Kit.dp(c, 32), 0, Kit.dp(c, 32), 0)
        addView(Kit.row(c, "Rep grader didn't load").apply { gravity = Gravity.CENTER })
        addView(Kit.sub(c, "It needs the internet, and the first time it downloads its tracker (about 40 MB). Your videos still never leave the phone.").apply {
            gravity = Gravity.CENTER
            setPadding(0, Kit.dp(c, 8), 0, Kit.dp(c, 16))
        })
        addView(Kit.primary(c, "Try again") { load() }.apply { id = R.id.btn_form_check_retry })
    }

    // ── picking or recording the video the page asks for ──

    private fun askForVideo() {
        var answered = false
        val d = AlertDialog.Builder(this, R.style.ForgeDialogTheme)
            .setTitle("Video of your set")
            .setItems(arrayOf("Record a set", "Choose a video")) { _, which ->
                answered = true
                if (which == 0) recordSet() else pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            }
            .setOnDismissListener { if (!answered) deliver(null) }
            .create()
        d.show()
    }

    private fun recordSet() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startRecording()
        else askCamera.launch(Manifest.permission.CAMERA)
    }

    private fun startRecording() {
        val f = File(cacheDir, "form-check-${System.currentTimeMillis()}.mp4")
        recording = f
        try {
            recordVideo.launch(FileProvider.getUriForFile(this, "$packageName.files", f))
        } catch (_: Exception) {
            Toast.makeText(this, "No camera app found", Toast.LENGTH_SHORT).show()
            deliver(null)
        }
    }

    /** Hands the chosen video to the page; the page's file box stops working unless it always gets an answer. */
    private fun deliver(uri: Uri?) {
        fileCallback?.onReceiveValue(uri?.let { arrayOf(it) })
        fileCallback = null
        // Old recordings are only needed until the page has read them
        cacheDir.listFiles { f -> f.name.startsWith("form-check-") && f != recording && System.currentTimeMillis() - f.lastModified() > 3_600_000 }
            ?.forEach { it.delete() }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            loading.visibility = if (newProgress >= 100) View.GONE else View.VISIBLE
        }

        override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            fileCallback?.onReceiveValue(null)
            fileCallback = callback
            askForVideo()
            return true
        }
    }

    private inner class Client : WebViewClient() {
        /** Only Rep grader stays in here; any other link opens in the browser. */
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val u = request.url
            if (u.host == FormCheck.SITE_HOST && u.path.orEmpty().startsWith("/rep-grader")) return false
            try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: Exception) {}
            return true
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            web.visibility = View.INVISIBLE
            errorBox.visibility = View.VISIBLE
            loading.visibility = View.GONE
        }
    }

    // ── what the page can ask Forge for (window.ForgeHost) ──

    private class Stream(val uri: Uri?, val file: File?, val out: OutputStream, val name: String)

    private inner class Host {
        /** Save to Forge: the result goes into the exercise's note. Returns what the page shows. */
        @JavascriptInterface
        fun saveResult(json: String): String {
            val r = FormCheck.parse(json) ?: return "Forge couldn't read that result."
            val msg = runBlocking(Dispatchers.IO) {
                try { FormCheck.save(this@FormCheckActivity, r, exercise, workoutId) } catch (e: Exception) { "Couldn't save: ${e.message}" }
            }
            runOnUiThread { Toast.makeText(this@FormCheckActivity, msg, Toast.LENGTH_SHORT).show() }
            return msg
        }

        /** The coached video arrives in pieces: begin, append (base64), end. Returns an id, or "" if it can't start. */
        @JavascriptInterface
        fun beginVideo(name: String, mime: String): String = try {
            val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "-").ifBlank { "form-check.mp4" }
            val type = if (mime.startsWith("video/")) mime.substringBefore(';') else "video/mp4"
            val id = "v" + Videos.seq.incrementAndGet()
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, safe)
                    put(MediaStore.Video.Media.MIME_TYPE, type)
                    put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Forge")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: throw IllegalStateException()
                streams[id] = Stream(uri, null, contentResolver.openOutputStream(uri) ?: throw IllegalStateException(), safe)
            } else {
                val dir = File(getExternalFilesDir(Environment.DIRECTORY_MOVIES), "Forge").apply { mkdirs() }
                val f = File(dir, safe)
                streams[id] = Stream(null, f, f.outputStream(), safe)
            }
            id
        } catch (_: Exception) {
            ""
        }

        @JavascriptInterface
        fun appendVideo(id: String, base64: String): Boolean = try {
            val s = streams[id] ?: throw IllegalStateException()
            s.out.write(Base64.decode(base64, Base64.DEFAULT))
            true
        } catch (_: Exception) {
            abort(id)
            false
        }

        @JavascriptInterface
        fun endVideo(id: String): String {
            val s = streams.remove(id) ?: return "Forge lost the video. Try again."
            return try {
                s.out.close()
                if (s.uri != null && Build.VERSION.SDK_INT >= 29) {
                    contentResolver.update(s.uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                    "Saved ${s.name} to Movies/Forge."
                } else "Saved ${s.name} to ${s.file?.parent}."
            } catch (_: Exception) {
                "Couldn't save the video."
            }
        }

        private fun abort(id: String) {
            val s = streams.remove(id) ?: return
            try { s.out.close() } catch (_: Exception) {}
            s.uri?.let { try { contentResolver.delete(it, null, null) } catch (_: Exception) {} }
            s.file?.delete()
        }

        private val streams: ConcurrentHashMap<String, Stream> get() = Videos.streams
    }

    /** Coached videos on their way from the page to Movies/Forge. */
    private object Videos {
        val seq = AtomicInteger()
        val streams = ConcurrentHashMap<String, Stream>()
    }
}
