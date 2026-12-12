package com.forge.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import androidx.lifecycle.lifecycleScope
import com.forge.app.focus.Distraction
import com.forge.app.focus.NudgeOverlay
import com.forge.app.sync.Account
import com.forge.app.sync.SyncEngine
import com.forge.app.sync.SyncWorker
import com.forge.app.ui.kit.Kit
import kotlinx.coroutines.launch

/**
 * First run: what Forge is, signing in with Google so every device shares your data, and the
 * permissions the nudges need. Everything here can be skipped and done later (sign-in from the
 * account button on Today, the rest from Focus).
 */
class OnboardingActivity : AppCompatActivity() {

    companion object {
        private const val PREFS = "forge_prefs"
        private const val KEY = "onboarded"

        fun needed(c: Context): Boolean = !c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)

        /** For "Show the welcome again" in Settings. */
        fun reset(c: Context) {
            c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, false).apply()
        }

        fun markDone(c: Context) {
            c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, true).apply()
        }
    }

    private enum class Step { WELCOME, SIGN_IN, SETUP }

    private val steps: List<Step> by lazy {
        if (Account.configured) listOf(Step.WELCOME, Step.SIGN_IN, Step.SETUP) else listOf(Step.WELCOME, Step.SETUP)
    }
    private var at = 0
    private var busy: String? = null
    private var syncLine: String? = null

    private lateinit var dots: LinearLayout
    private lateinit var body: LinearLayout
    private lateinit var actions: LinearLayout
    private lateinit var scroll: NestedScrollView

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xFF0A0A0A.toInt()
        window.navigationBarColor = 0xFF0A0A0A.toInt()
        at = savedInstanceState?.getInt("at") ?: 0
        setContentView(build())
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (at > 0 && busy == null) { at--; render() }
                else if (intent?.getBooleanExtra("replay", false) == true) finishOnboarding() else finishAffinity()
            }
        })
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("at", at)
    }

    /** Coming back from Android's settings (usage access, overlays, battery): show what changed. */
    override fun onResume() {
        super.onResume()
        if (::body.isInitialized && steps[at] == Step.SETUP) render()
    }

    private fun build(): View {
        val c = this
        val root = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0A0A0A.toInt())
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
        val pad = Kit.dimen(c, R.dimen.page_pad)

        // Progress dots and Skip
        val top = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(pad, Kit.dp(c, 12), Kit.dp(c, 8), Kit.dp(c, 4))
        }
        dots = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(dots, Kit.weight())
        top.addView(TextView(c).apply {
            id = R.id.btn_onboarding_skip
            text = "Skip"
            setTextColor(Kit.FG2)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.t_body))
            minHeight = Kit.dimen(c, R.dimen.tap_min)
            gravity = Gravity.CENTER
            setPadding(Kit.dp(c, 16), 0, Kit.dp(c, 16), 0)
            setOnClickListener { finishOnboarding() }
        })
        root.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // The step's content, centred and no wider than the app's pages
        scroll = NestedScrollView(c).apply { isFillViewport = true }
        val frame = FrameLayout(c)
        body = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, Kit.dp(c, 16), pad, Kit.dp(c, 16))
        }
        frame.addView(body, FrameLayout.LayoutParams(Kit.dimen(c, R.dimen.content_max_width).coerceAtMost(resources.displayMetrics.widthPixels),
            ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL or Gravity.CENTER_VERTICAL))
        scroll.addView(frame, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // Buttons at the bottom, where a thumb reaches them
        val bottomFrame = FrameLayout(c)
        actions = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, Kit.dp(c, 8), pad, Kit.dp(c, 16))
        }
        bottomFrame.addView(actions, FrameLayout.LayoutParams(Kit.dimen(c, R.dimen.content_max_width).coerceAtMost(resources.displayMetrics.widthPixels),
            ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
        root.addView(bottomFrame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return root
    }

    private fun render() {
        if (isFinishing) return
        val c = this
        dots.removeAllViews()
        steps.indices.forEach { i ->
            dots.addView(View(c).apply {
                background = GradientDrawable().apply {
                    cornerRadius = Kit.dpf(c, 4f)
                    setColor(if (i == at) Kit.RED else 0xFF333333.toInt())
                }
            }, LinearLayout.LayoutParams(Kit.dp(c, if (i == at) 22 else 8), Kit.dp(c, 8)).apply { marginEnd = Kit.dp(c, 6) })
        }
        dots.contentDescription = "Step ${at + 1} of ${steps.size}"
        body.removeAllViews()
        actions.removeAllViews()
        when (steps[at]) {
            Step.WELCOME -> welcome()
            Step.SIGN_IN -> signIn()
            Step.SETUP -> setup()
        }
        scroll.scrollTo(0, 0)
    }

    private fun next() {
        if (at < steps.size - 1) { at++; render() } else finishOnboarding()
    }

    private fun finishOnboarding() {
        markDone(this)
        // Replayed from Settings: Forge is already open underneath
        if (intent?.getBooleanExtra("replay", false) == true) { finish(); return }
        startActivity(Intent(this, MainActivity::class.java))
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        finish()
    }

    // ── Step 1: what Forge is ──

    private fun welcome() {
        val c = this
        body.addView(ImageView(c).apply {
            setImageResource(R.drawable.forge_axe)
            contentDescription = "Forge"
        }, LinearLayout.LayoutParams(Kit.dp(c, 72), Kit.dp(c, 72)).apply { bottomMargin = Kit.dp(c, 20) })
        body.addView(heading("Forge"))
        body.addView(Kit.body(c, "Plan the day, protect your focus, train and eat right, with Hercules keeping you honest.", Kit.FG2)
            .apply { setPadding(0, Kit.dp(c, 8), 0, Kit.dp(c, 24)) })
        listOf(
            Triple(R.drawable.ic_plan, "Today's plan", "Your labors for the day, XP for each one and a streak to keep."),
            Triple(R.drawable.ic_focus, "Focus and the time tracker", "Deep work blocks, and a nudge when an app eats your time."),
            Triple(R.drawable.ic_tile_gym, "Gym log and Fuel", "Workouts, muscle recovery, and meals from a photo."),
            Triple(R.drawable.ic_coach, "Hercules", "A coach who reads your day and tells you straight.")
        ).forEach { (icon, title, line) -> body.addView(feature(icon, title, line)) }
        actions.addView(Kit.primary(c, "Get started") { next() }.apply { id = R.id.btn_onboarding_next })
    }

    // ── Step 2: one account for every device ──

    private fun signIn() {
        val c = this
        body.addView(heading("Your Forge on every device"))
        body.addView(Kit.body(c, "Sign in with Google and your plan, focus, screen time, workouts and meals stay the same on your phone, your tablet and the Forge website.", Kit.FG2)
            .apply { setPadding(0, Kit.dp(c, 8), 0, Kit.dp(c, 20)) })
        val devices = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("Phone", "Tablet", "Website").forEachIndexed { i, d ->
            devices.addView(TextView(c).apply {
                text = d
                gravity = Gravity.CENTER
                setTextColor(Kit.FG)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.t_small))
                setTypeface(typeface, Typeface.BOLD)
                setBackgroundResource(R.drawable.bg_chip_neutral)
                setPadding(0, Kit.dp(c, 10), 0, Kit.dp(c, 10))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = Kit.dp(c, 8) })
        }
        body.addView(devices, Kit.lp(bottom = Kit.dp(c, 20)))

        val user = Account.user(c)
        if (user != null) {
            val card = Kit.card(c)
            card.addView(Kit.row(c, "Signed in as ${user.name.ifBlank { user.email }}"))
            if (user.name.isNotBlank() && user.email.isNotBlank()) card.addView(Kit.sub(c, user.email))
            syncLine?.let { card.addView(Kit.sub(c, it).apply { setPadding(0, Kit.dp(c, 6), 0, 0) }) }
            body.addView(card)
            actions.addView(Kit.primary(c, "Continue") { next() }.apply { id = R.id.btn_onboarding_next })
            return
        }
        body.addView(Kit.sub(c, "Photos stay on the device that took them. You can sign in later from the account button on Today.", Kit.FG3))
        busy?.let {
            actions.addView(Kit.sub(c, it).apply { gravity = Gravity.CENTER; setPadding(0, Kit.dp(c, 12), 0, Kit.dp(c, 12)) })
            return
        }
        actions.addView(Kit.primary(c, "Sign in with Google") { startSignIn() }.apply { id = R.id.btn_onboarding_sign_in })
        actions.addView(Kit.quiet(c, "Not now") { next() }.apply { gravity = Gravity.CENTER })
    }

    private fun startSignIn() {
        busy = "Signing in…"
        render()
        lifecycleScope.launch {
            val r = Account.signIn(this@OnboardingActivity)
            busy = null
            when (r) {
                is Account.SignIn.Ok -> {
                    syncLine = "Bringing in your data from your other devices…"
                    render()
                    firstSync()
                }
                is Account.SignIn.Cancelled -> render()
                is Account.SignIn.Failed -> {
                    render()
                    Toast.makeText(this@OnboardingActivity, "Couldn't sign in: ${r.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun firstSync() {
        val app = applicationContext
        lifecycleScope.launch {
            syncLine = try {
                val r = SyncEngine.sync(app)
                SyncWorker.kick(app, force = true)
                if (r.pulled > 0) "${r.pulled} things came in from your other devices." else "All synced. Your other devices will see this one too."
            } catch (e: Exception) {
                "The first sync didn't finish (${e.message ?: "no connection"}). It tries again on its own."
            }
            if (!isFinishing && steps[at] == Step.SIGN_IN) render()
        }
    }

    // ── Step 3: what the nudges need ──

    private fun setup() {
        val c = this
        body.addView(heading("Let Forge reach you"))
        body.addView(Kit.body(c, "Hercules nudges you when you drift. All optional, and you can change any of it later on Focus.", Kit.FG2)
            .apply { setPadding(0, Kit.dp(c, 8), 0, Kit.dp(c, 20)) })

        val notify = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        body.addView(permission("Notifications", "Focus calls, reminders, the push-up alarm and updates.", notify, "Allow") {
            if (Build.VERSION.SDK_INT >= 33) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        })

        val tracking = Distraction.isEnabled(c) && Distraction.hasUsageAccess(c)
        body.addView(permission("Time tracker", "Counts your time in apps like YouTube and TikTok and nudges you. Needs usage access.", tracking,
            if (Distraction.isEnabled(c)) "Allow access" else "Turn on") {
            Distraction.setEnabled(c, true)
            if (!Distraction.hasUsageAccess(c)) openSettings(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:$packageName")),
                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS), "Find Forge in the list and allow usage access")
            else render()
        })

        if (Distraction.isEnabled(c)) {
            body.addView(permission("Show over other apps", "Lets the nudge pill and the stop screen appear over the app you're in.", NudgeOverlay.canShow(c), "Allow") {
                openSettings(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")),
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION), "Find Forge and turn on Appear on top")
            })
            body.addView(permission("Battery unrestricted", "Stops Samsung and other phones from closing the tracker.", Distraction.isBatteryUnrestricted(c), "Fix") {
                askBattery()
            })
        }
        actions.addView(Kit.primary(c, "Start using Forge") { finishOnboarding() }.apply { id = R.id.btn_onboarding_next })
    }

    @SuppressLint("BatteryLife")
    private fun askBattery() {
        openSettings(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), null)
    }

    private fun openSettings(first: Intent, fallback: Intent, hint: String?) {
        hint?.let { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }
        try { startActivity(first) } catch (_: Exception) {
            try { startActivity(fallback) } catch (_: Exception) {}
        }
    }

    // ── pieces ──

    private fun heading(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(Kit.FG)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
        setTypeface(typeface, Typeface.BOLD)
        setLineSpacing(0f, 1.05f)
    }

    private fun feature(icon: Int, title: String, line: String): View {
        val c = this
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            setPadding(0, Kit.dp(c, 8), 0, Kit.dp(c, 8))
        }
        row.addView(ImageView(c).apply {
            setImageResource(icon)
            setColorFilter(Kit.RED)
            val p = Kit.dp(c, 9)
            setPadding(p, p, p, p)
            background = GradientDrawable().apply { cornerRadius = Kit.dpf(c, 12f); setColor(0xFF1A1111.toInt()) }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(Kit.dp(c, 40), Kit.dp(c, 40)).apply { marginEnd = Kit.dp(c, 14) })
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        col.addView(Kit.row(c, title))
        col.addView(Kit.sub(c, line))
        row.addView(col, Kit.weight())
        return row
    }

    private fun permission(title: String, line: String, done: Boolean, action: String, onClick: () -> Unit): View {
        val c = this
        val card = Kit.card(c, vertical = false).apply { gravity = Gravity.CENTER_VERTICAL }
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        col.addView(Kit.row(c, title))
        col.addView(Kit.sub(c, line))
        card.addView(col, Kit.weight())
        if (done) {
            card.addView(TextView(c).apply {
                text = "Done"
                setTextColor(0xFF4CC38A.toInt())
                setTypeface(typeface, Typeface.BOLD)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.t_small))
                setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, 0, 0)
                setPadding(Kit.dp(c, 12), 0, 0, 0)
            })
        } else {
            card.addView(Kit.chip(c, action, true) { onClick() }.apply {
                (layoutParams as? ViewGroup.MarginLayoutParams)?.marginStart = Kit.dp(c, 12)
            })
        }
        return card
    }
}
