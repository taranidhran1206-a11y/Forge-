package com.forge.app.alarm

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.forge.app.R
import com.forge.app.ui.kit.Kit
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseDetector
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import androidx.core.app.NotificationCompat
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.random.Random

/**
 * The screen an alarm opens: shows over the lock screen and only lets the alarm stop once its
 * mission is done: push-ups or squats counted by the camera, steps, scanning the code you saved,
 * typing a line, a memory game or sums. It can snooze if the alarm allows it.
 */
class AlarmActivity : AppCompatActivity() {

    private var alarm: AlarmStore.Alarm? = null
    private var preview = false
    private var finished = false
    private var snoozes = 0
    private var sensors: SensorManager? = null
    private var stepListener: SensorEventListener? = null
    private var barcodes: BarcodeScanner? = null
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    private lateinit var content: LinearLayout
    private var counter: RepCounter? = null
    private var detector: PoseDetector? = null
    private var analysisExecutor: ExecutorService? = null
    private var cameraProvider: ProcessCameraProvider? = null

    private var countView: TextView? = null
    private var statusView: TextView? = null
    private var target = 15

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = 0xFF0A0A0A.toInt()
        window.navigationBarColor = 0xFF0A0A0A.toInt()

        preview = intent.getBooleanExtra(AlarmStore.EXTRA_PREVIEW, false)
        snoozes = intent.getIntExtra(AlarmStore.EXTRA_SNOOZES, 0)
        val id = intent.getIntExtra(AlarmStore.EXTRA_ID, -1)
        alarm = AlarmStore.get(this, id)
        if (alarm == null && preview) {
            alarm = AlarmStore.Alarm(-1, 0, 0, challenge = intent.getStringExtra("challenge") ?: "pushups", reps = intent.getIntExtra("reps", 10),
                code = intent.getStringExtra("code") ?: "", codeLabel = intent.getStringExtra("codeLabel") ?: "")
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (preview || finished) finish()
            }
        })

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0A0A0A.toInt())
            val pad = Kit.dimen(this@AlarmActivity, R.dimen.page_pad)
            setPadding(pad, pad + Kit.dp(this@AlarmActivity, 16), pad, pad)
        }
        setContentView(content)

        val a = alarm
        val camera = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        when {
            a == null -> done("Alarm stopped")
            a.challenge == "math" -> showMath(a.reps.coerceIn(3, 10))
            a.challenge == "type" -> showType()
            a.challenge == "memory" -> showMemory(a.reps.coerceIn(2, 5))
            a.challenge == "steps" -> showSteps(a.reps.coerceIn(10, 500))
            a.challenge == "scan" && a.code.isBlank() -> showMath(5, note = "No code saved for this alarm yet, so it's sums. Save one in the alarm's settings.")
            a.challenge == "scan" && camera -> showScan(a)
            a.challenge == "scan" -> showMath(8, note = "Forge can't use the camera to scan, so it's sums today.")
            !camera -> showMath(5, note = "Forge can't use the camera, so it's sums today. Allow the camera in the alarm settings to count reps.")
            else -> showReps(RepCounter.Exercise.of(a.challenge), a.reps)
        }
    }

    private fun header() {
        content.removeAllViews()
        content.addView(Kit.label(this, if (preview) "Practice run" else "Wake-up challenge"))
        content.addView(TextView(this).apply {
            text = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())
            setTextColor(Kit.FG)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 48f)
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
        })
        alarm?.label?.takeIf { it.isNotBlank() }?.let { content.addView(Kit.sub(this, it)) }
        val a = alarm
        if (!preview && a != null && a.snoozeMin > 0 && snoozes < a.snoozeMax) {
            val left = a.snoozeMax - snoozes
            content.addView(Kit.secondary(this, "Snooze ${a.snoozeMin} min · $left left") { snooze(a) }.apply {
                id = R.id.btn_alarm_snooze
                (layoutParams as LinearLayout.LayoutParams).topMargin = Kit.dp(this@AlarmActivity, 10)
            })
        } else if (!preview && a != null && a.snoozeMin > 0) {
            content.addView(Kit.sub(this, "No snoozes left. Time to get up."))
        }
        content.addView(Kit.spacer(this, 12))
    }

    private fun snooze(a: AlarmStore.Alarm) {
        if (finished) return
        finished = true
        stopCamera()
        stopSensors()
        AlarmService.stop(this)
        val at = AlarmStore.snooze(this, a.id, a.snoozeMin, snoozes + 1)
        val time = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(at))
        try {
            AlarmService.ensureChannel(this)
            val open = PendingIntent.getActivity(this, 7423, Intent(this, com.forge.app.SplashActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val n = NotificationCompat.Builder(this, AlarmService.CHANNEL)
                .setSmallIcon(R.drawable.ic_alarm)
                .setContentTitle("Snoozed until $time")
                .setContentText("Then: ${a.challengeText}")
                .setOngoing(true)
                .setContentIntent(open)
                .build()
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(AlarmReceiver.NOTIF_SNOOZED, n)
        } catch (_: Exception) {}
        content.removeAllViews()
        content.gravity = Gravity.CENTER
        content.addView(Kit.title(this, "Snoozed until $time", bottom = 8).apply { gravity = Gravity.CENTER })
        content.addView(Kit.sub(this, "${a.snoozeMax - snoozes - 1} snooze${if (a.snoozeMax - snoozes - 1 == 1) "" else "s"} left.").apply { gravity = Gravity.CENTER })
        content.postDelayed({ if (!isFinishing) finish() }, 1500)
    }

    // ── reps ──

    private fun showReps(exercise: RepCounter.Exercise, reps: Int) {
        header()
        target = reps
        counter = RepCounter(exercise)

        val card = Kit.card(this, background = R.drawable.bg_card_next)
        countView = Kit.num(this, "0 / $reps").apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 40f) }
        card.addView(countView)
        card.addView(Kit.label(this, exercise.label, bottom = 6))
        statusView = Kit.body(this, exercise.tip, Kit.SOFT)
        card.addView(statusView)
        content.addView(card)

        val box = FrameLayout(this).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Kit.CARD); cornerRadius = Kit.dpf(this@AlarmActivity, 16f); setStroke(Kit.dp(this@AlarmActivity, 1), Kit.LINE)
            }
            clipToOutline = true
        }
        val previewView = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
        box.addView(previewView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        content.addView(box, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { bottomMargin = Kit.dp(this@AlarmActivity, 12) })

        content.addView(Kit.quiet(this, "Camera not working? Do 5 sums instead") { stopCamera(); showMath(5) })
        if (preview) content.addView(Kit.quiet(this, "Close practice") { finish() })

        startCamera(previewView)
    }

    private fun startCamera(previewView: PreviewView) {
        detector = PoseDetection.getClient(PoseDetectorOptions.Builder().setDetectorMode(PoseDetectorOptions.STREAM_MODE).build())
        analysisExecutor = Executors.newSingleThreadExecutor()
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                cameraProvider = provider
                val p = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(analysisExecutor!!) { proxy -> analyse(proxy) }
                val selector = if (provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                provider.unbindAll()
                provider.bindToLifecycle(this, selector, p, analysis)
            } catch (_: Exception) {
                showMath(5, note = "The camera didn't start, so it's sums instead.")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    @androidx.annotation.OptIn(ExperimentalGetImage::class)
    private fun mediaOf(proxy: ImageProxy) = proxy.image

    @androidx.annotation.OptIn(ExperimentalGetImage::class)
    private fun analyse(proxy: ImageProxy) {
        val media = proxy.image
        val d = detector
        if (media == null || d == null || finished) { proxy.close(); return }
        val input = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
        d.process(input)
            .addOnSuccessListener { pose -> onPose(pose) }
            .addOnCompleteListener { proxy.close() }
    }

    private fun onPose(pose: Pose) {
        val c = counter ?: return
        if (finished) return
        val pushups = c.exercise == RepCounter.Exercise.PUSHUPS
        val (a, b, cc) = if (pushups) Triple(PoseLandmark.LEFT_SHOULDER, PoseLandmark.LEFT_ELBOW, PoseLandmark.LEFT_WRIST)
        else Triple(PoseLandmark.LEFT_HIP, PoseLandmark.LEFT_KNEE, PoseLandmark.LEFT_ANKLE)
        val (ra, rb, rc) = if (pushups) Triple(PoseLandmark.RIGHT_SHOULDER, PoseLandmark.RIGHT_ELBOW, PoseLandmark.RIGHT_WRIST)
        else Triple(PoseLandmark.RIGHT_HIP, PoseLandmark.RIGHT_KNEE, PoseLandmark.RIGHT_ANKLE)

        fun side(x: Int, y: Int, z: Int): Pair<Double, Float>? {
            val p1 = pose.getPoseLandmark(x) ?: return null
            val p2 = pose.getPoseLandmark(y) ?: return null
            val p3 = pose.getPoseLandmark(z) ?: return null
            val seen = minOf(p1.inFrameLikelihood, p2.inFrameLikelihood, p3.inFrameLikelihood)
            val ang = RepCounter.angleAt(
                p1.position.x.toDouble(), p1.position.y.toDouble(),
                p2.position.x.toDouble(), p2.position.y.toDouble(),
                p3.position.x.toDouble(), p3.position.y.toDouble()
            )
            return ang to seen
        }
        val best = listOfNotNull(side(a, b, cc), side(ra, rb, rc)).maxByOrNull { it.second }
        if (best == null || best.second < 0.5f) {
            c.lost()
            status(if (pushups) "Can't see your arms. Move the phone back so your whole body fits." else "Can't see your legs. Move the phone back so you fit head to feet.")
            return
        }
        if (pushups && !lyingDown(pose)) {
            status("Get into push-up position, side-on to the phone.")
            return
        }
        val counted = c.feed(best.first)
        if (counted) buzz()
        countView?.text = "${c.reps} / $target"
        status(
            when {
                c.reps >= target -> "Done."
                c.phase == RepCounter.Phase.DOWN -> "Good. Now push back up."
                c.phase == RepCounter.Phase.UP -> if (pushups) "Go down until your elbows bend past 90°." else "Squat down until your thighs are about level."
                else -> if (pushups) "Arms straight to start." else "Stand tall to start."
            }
        )
        if (c.reps >= target) done("${target} ${c.exercise.label}. Good morning.")
    }

    /** Push-ups only count with the body roughly flat, so bending your arms while standing doesn't. */
    private fun lyingDown(pose: Pose): Boolean {
        val s = pose.getPoseLandmark(PoseLandmark.LEFT_SHOULDER) ?: pose.getPoseLandmark(PoseLandmark.RIGHT_SHOULDER) ?: return true
        val h = pose.getPoseLandmark(PoseLandmark.LEFT_HIP) ?: pose.getPoseLandmark(PoseLandmark.RIGHT_HIP) ?: return true
        if (h.inFrameLikelihood < 0.5f) return true
        val dx = abs(h.position.x - s.position.x).toDouble()
        val dy = abs(h.position.y - s.position.y).toDouble()
        return Math.toDegrees(atan2(dy, dx)) < 50.0
    }

    private fun status(text: String) {
        statusView?.let { if (it.text != text) it.text = text }
    }

    private fun stopCamera() {
        try { cameraProvider?.unbindAll() } catch (_: Exception) {}
        cameraProvider = null
        detector?.close()
        detector = null
        barcodes?.close()
        barcodes = null
        analysisExecutor?.shutdown()
        analysisExecutor = null
        counter = null
    }

    // ── sums ──

    private fun showMath(needed: Int, note: String? = null) {
        stopCamera()
        header()
        var solved = 0
        var answer = 0

        val card = Kit.card(this, background = R.drawable.bg_card_next)
        val count = Kit.num(this, "0 / $needed").apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 40f) }
        card.addView(count)
        card.addView(Kit.label(this, "sums", bottom = 6))
        note?.let { card.addView(Kit.sub(this, it).apply { setPadding(0, 0, 0, Kit.dp(this@AlarmActivity, 6)) }) }
        val question = Kit.title(this, "", bottom = 8)
        card.addView(question)
        val input = Kit.input(this, "Answer", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED).apply {
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
        card.addView(input)
        val feedback = Kit.sub(this, "")
        card.addView(feedback)
        content.addView(card)

        fun next() {
            val r = Random(System.nanoTime())
            if (r.nextBoolean()) {
                val x = r.nextInt(13, 50); val y = r.nextInt(13, 50)
                question.text = "$x + $y"; answer = x + y
            } else {
                val x = r.nextInt(4, 13); val y = r.nextInt(6, 16)
                question.text = "$x × $y"; answer = x * y
            }
            input.setText("")
        }

        fun check() {
            val given = input.text.toString().trim().toIntOrNull() ?: return
            if (given == answer) {
                solved++
                count.text = "$solved / $needed"
                feedback.text = ""
                if (solved >= needed) { done("Sums done. Good morning."); return }
            } else {
                feedback.text = "Not quite. Here's another."
                feedback.setTextColor(Kit.RED_TEXT)
            }
            next()
        }

        input.setOnEditorActionListener { _, action, _ -> if (action == EditorInfo.IME_ACTION_DONE) { check(); true } else false }
        content.addView(Kit.primary(this, "Check") { check() })
        if (preview) content.addView(Kit.quiet(this, "Close practice") { finish() })
        next()
        input.requestFocus()
    }

    // ── type a line ──

    private val LINES = listOf(
        "I am up because I chose to be.",
        "Discipline is doing it when I don't feel like it.",
        "I don't negotiate with the snooze button.",
        "Small steps every morning build the life I want.",
        "Today counts, and I'm starting it now.",
        "The version of me I want gets up right now."
    )

    private fun normal(t: String) = t.lowercase(Locale.US).replace(Regex("[^a-z0-9 ]"), "").replace(Regex("\\s+"), " ").trim()

    private fun showType() {
        header()
        val goals = try { com.forge.app.focus.Distraction.goals(this) } catch (_: Exception) { emptyList() }
        val line = if (goals.isNotEmpty() && Random.nextBoolean()) "I'm getting up for this: ${goals.random()}." else LINES.random()
        val card = Kit.card(this, background = R.drawable.bg_card_next)
        card.addView(Kit.label(this, "Type this to switch it off", bottom = 8))
        card.addView(TextView(this).apply {
            text = line
            setTextColor(Kit.FG)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setTypeface(typeface, Typeface.BOLD)
            setTextIsSelectable(false)
            setPadding(0, 0, 0, Kit.dp(this@AlarmActivity, 10))
        })
        val input = Kit.input(this, "Type it here", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_MULTI_LINE, single = false).apply {
            id = R.id.et_alarm_type
            // No pasting the line in
            isLongClickable = false
        }
        card.addView(input)
        val progress = Kit.sub(this, "")
        card.addView(progress)
        content.addView(card)
        val target = normal(line)
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(e: android.text.Editable?) {
                val typed = normal(e?.toString() ?: "")
                if (typed == target) { done("Typed it. Good morning."); return }
                val right = typed.zip(target).takeWhile { it.first == it.second }.size
                progress.text = if (typed.length > right) "A typo after \"${target.take(right).takeLast(14)}\"" else "$right of ${target.length} letters"
                progress.setTextColor(if (typed.length > right) Kit.RED_TEXT else Kit.FG2)
            }
        })
        if (preview) content.addView(Kit.quiet(this, "Close practice") { finish() })
        input.requestFocus()
    }

    // ── memory ──

    private fun showMemory(rounds: Int) {
        header()
        val card = Kit.card(this, background = R.drawable.bg_card_next)
        val count = Kit.num(this, "0 / $rounds").apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 34f) }
        card.addView(count)
        card.addView(Kit.label(this, "memory rounds", bottom = 6))
        val status = Kit.body(this, "Watch the squares light up, then tap them in the same order.", Kit.SOFT)
        card.addView(status)
        content.addView(card)
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tiles = mutableListOf<View>()
        fun tileBg(on: Boolean) = GradientDrawable().apply {
            setColor(if (on) Kit.RED else 0xFF1E1E1E.toInt()); cornerRadius = Kit.dpf(this@AlarmActivity, 14f)
        }
        repeat(3) { r ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            repeat(3) { col ->
                val t = View(this).apply { background = tileBg(false); contentDescription = "Square ${r * 3 + col + 1}" }
                tiles.add(t)
                row.addView(t, LinearLayout.LayoutParams(0, Kit.dp(this, 84), 1f).apply { setMargins(Kit.dp(this@AlarmActivity, 5), Kit.dp(this@AlarmActivity, 5), Kit.dp(this@AlarmActivity, 5), Kit.dp(this@AlarmActivity, 5)) })
            }
            grid.addView(row)
        }
        content.addView(grid)
        if (preview) content.addView(Kit.quiet(this, "Close practice") { finish() })

        var round = 0
        var pattern = listOf<Int>()
        var at = 0
        var watching = true
        fun play() {
            watching = true
            at = 0
            pattern = List(4 + round) { Random.nextInt(9) }
            status.text = "Watch…"
            pattern.forEachIndexed { i, t ->
                handler.postDelayed({ tiles[t].background = tileBg(true) }, 700L + i * 750L)
                handler.postDelayed({ tiles[t].background = tileBg(false) }, 700L + i * 750L + 480L)
            }
            handler.postDelayed({ watching = false; status.text = "Now tap them in order." }, 700L + pattern.size * 750L)
        }
        tiles.forEachIndexed { i, t ->
            t.setOnClickListener {
                if (watching || finished) return@setOnClickListener
                t.background = tileBg(true)
                handler.postDelayed({ t.background = tileBg(false) }, 180)
                if (pattern[at] != i) {
                    status.text = "Not quite. Watch again."
                    handler.postDelayed({ play() }, 700)
                    watching = true
                    return@setOnClickListener
                }
                at++
                if (at == pattern.size) {
                    round++
                    count.text = "$round / $rounds"
                    if (round >= rounds) { done("Sharp. Good morning."); return@setOnClickListener }
                    status.text = "Got it. Next one's longer."
                    watching = true
                    handler.postDelayed({ play() }, 900)
                }
            }
        }
        play()
    }

    // ── steps ──

    private fun showSteps(target: Int) {
        header()
        val card = Kit.card(this, background = R.drawable.bg_card_next)
        val count = Kit.num(this, "0 / $target").apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 40f) }
        card.addView(count)
        card.addView(Kit.label(this, "steps", bottom = 6))
        val status = Kit.body(this, "Get up and walk with the phone in your hand.", Kit.SOFT)
        card.addView(status)
        content.addView(card)
        content.addView(Kit.quiet(this, "Can't walk right now? Do 5 sums instead") { stopSensors(); showMath(5) })
        if (preview) content.addView(Kit.quiet(this, "Close practice") { finish() })

        val sm = getSystemService(SENSOR_SERVICE) as SensorManager
        sensors = sm
        var steps = 0
        fun counted() {
            steps++
            count.text = "$steps / $target"
            if (steps % 5 == 0) buzz()
            status.text = if (steps < target / 2) "Keep going." else "Nearly there."
            if (steps >= target) done("$target steps. Good morning.")
        }
        val detector = sm.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
        val canDetect = detector != null && (Build.VERSION.SDK_INT < 29 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED)
        if (canDetect) {
            stepListener = object : SensorEventListener {
                override fun onSensorChanged(e: SensorEvent) { if (!finished) counted() }
                override fun onAccuracyChanged(s: Sensor?, a: Int) {}
            }
            sm.registerListener(stepListener, detector, SensorManager.SENSOR_DELAY_UI)
            return
        }
        val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (accel == null) { showMath(5, note = "This phone can't count steps, so it's sums."); return }
        // Counts the bounce of each step: a peak above gravity, then back down, at most ~3 a second
        var smooth = SensorManager.GRAVITY_EARTH
        var high = false
        var lastStep = 0L
        stepListener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                if (finished) return
                val (x, y, z) = Triple(e.values[0], e.values[1], e.values[2])
                val mag = kotlin.math.sqrt(x * x + y * y + z * z)
                smooth = smooth * 0.75f + mag * 0.25f
                val now = System.currentTimeMillis()
                if (!high && smooth > SensorManager.GRAVITY_EARTH + 1.6f) high = true
                else if (high && smooth < SensorManager.GRAVITY_EARTH + 0.4f) {
                    high = false
                    if (now - lastStep > 300) { lastStep = now; counted() }
                }
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        sm.registerListener(stepListener, accel, SensorManager.SENSOR_DELAY_GAME)
    }

    private fun stopSensors() {
        stepListener?.let { sensors?.unregisterListener(it) }
        stepListener = null
    }

    // ── scan a code ──

    private fun showScan(a: AlarmStore.Alarm) {
        header()
        val card = Kit.card(this, background = R.drawable.bg_card_next)
        card.addView(Kit.label(this, "Scan to switch it off", bottom = 6))
        card.addView(Kit.title(this, "The code on ${a.codeLabel.ifBlank { "the thing you saved" }}", bottom = 6))
        val status = Kit.body(this, "Get up, go to it and point the camera at its barcode or QR code.", Kit.SOFT)
        card.addView(status)
        content.addView(card)
        val box = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                setColor(Kit.CARD); cornerRadius = Kit.dpf(this@AlarmActivity, 16f); setStroke(Kit.dp(this@AlarmActivity, 1), Kit.LINE)
            }
            clipToOutline = true
        }
        val previewView = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
        box.addView(previewView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        content.addView(box, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { bottomMargin = Kit.dp(this@AlarmActivity, 12) })
        content.addView(Kit.quiet(this, "Can't scan it? Do 10 sums instead") { stopCamera(); showMath(10) })
        if (preview) content.addView(Kit.quiet(this, "Close practice") { finish() })

        val scanner = BarcodeScanning.getClient()
        barcodes = scanner
        analysisExecutor = Executors.newSingleThreadExecutor()
        var lastWrong = 0L
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                cameraProvider = provider
                val p = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                analysis.setAnalyzer(analysisExecutor!!) { proxy ->
                    val media = mediaOf(proxy)
                    val s = barcodes
                    if (media == null || s == null || finished) { proxy.close(); return@setAnalyzer }
                    s.process(InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees))
                        .addOnSuccessListener { codes ->
                            val values = codes.mapNotNull { it.rawValue }
                            when {
                                values.any { it == a.code } -> done("Scanned. Good morning.")
                                values.isNotEmpty() && System.currentTimeMillis() - lastWrong > 2500 -> {
                                    lastWrong = System.currentTimeMillis()
                                    status.text = "That's a different code. Find the one on ${a.codeLabel.ifBlank { "the thing you saved" }}."
                                    status.setTextColor(Kit.RED_TEXT)
                                }
                            }
                        }
                        .addOnCompleteListener { proxy.close() }
                }
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, p, analysis)
            } catch (_: Exception) {
                showMath(10, note = "The camera didn't start, so it's sums instead.")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    // ── finish ──

    private fun done(message: String) {
        if (finished) return
        finished = true
        stopCamera()
        stopSensors()
        handler.removeCallbacksAndMessages(null)
        AlarmService.stop(this)
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).cancel(AlarmReceiver.NOTIF_SNOOZED)
        val a = alarm
        if (!preview && a != null) {
            getSharedPreferences("forge_alarms", Context.MODE_PRIVATE).edit()
                .putString("done_" + SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()),
                    SimpleDateFormat("h:mm a", Locale.US).format(Date()) + "|" + a.challengeText + "|" + snoozes)
                .apply()
            if (a.awakeMin > 0) AlarmStore.scheduleAwakeCheck(this, a.id, a.awakeMin)
        }
        content.removeAllViews()
        content.gravity = Gravity.CENTER
        content.addView(Kit.title(this, message, bottom = 8).apply { gravity = Gravity.CENTER })
        content.addView(Kit.sub(this, when {
            preview -> "That's how it works when the alarm rings."
            a != null && a.awakeMin > 0 -> "Alarm off. In ${a.awakeMin} min Forge checks you're still up."
            else -> "Alarm off."
        }).apply { gravity = Gravity.CENTER })
        content.postDelayed({ if (!isFinishing) finish() }, 1800)
    }

    private fun buzz() {
        try {
            @Suppress("DEPRECATION")
            content.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        } catch (_: Exception) {}
    }

    override fun onDestroy() {
        stopSensors()
        handler.removeCallbacksAndMessages(null)
        stopCamera()
        super.onDestroy()
    }
}
