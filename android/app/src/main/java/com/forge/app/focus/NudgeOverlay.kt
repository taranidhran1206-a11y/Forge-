package com.forge.app.focus

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import com.forge.app.R

/**
 * Time nudges drawn over the distracting app itself, in the spirit of AppBlock:
 *
 *  - the pill: slides down from the top for a few seconds ("Instagram is taking over · 45m");
 *  - the stop screen: covers the app with today's time in it and your screen time, a word from
 *    Hercules and what's next on your plan. Leave is one tap; carrying on takes a full hold.
 *
 * Needs "Display over other apps". Without it, DistractionService falls back to a notification.
 * Everything here runs on the main thread; the public calls can come from any thread.
 */
object NudgeOverlay {

    private const val TAG = "ForgeDistraction"
    /** Long enough to read the headline and the time even mid-scroll. */
    private const val PILL_MS = 6500L
    /** The preview shows the pill for a moment, then the stop screen. */
    private const val PREVIEW_STOP_MS = 4200L

    data class Info(
        val pkg: String,
        val label: String,
        /** The big line: changes every nudge ("Still where you wanna be?", "Scroll or build?" …). */
        val headline: String,
        /** Time in this app today. */
        val appSeconds: Int,
        /** Time on the phone today, all apps; 0 if unknown. */
        val screenSeconds: Int,
        /** Hercules' line, sharper with each nudge in a row. */
        val line: String,
        val nextUp: String?,
        /** Which nudge of the day this is. */
        val nudgeNumber: Int,
        val preview: Boolean = false
    )

    private val main = Handler(Looper.getMainLooper())
    private var pill: View? = null
    private var pillPkg: String? = null
    private var stop: View? = null
    private var stopPkg: String? = null
    private var previewing = false

    /** For tests and the Focus screen: is the stop screen up right now? */
    @Volatile
    var stopShowing = false
        private set

    fun canShow(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)

    // --- Public, any thread ---

    /** [onFail] runs (on the main thread) if Android won't let Forge draw it, so the nudge isn't lost. */
    fun showPill(context: Context, info: Info, onFail: (() -> Unit)? = null) {
        val app = context.applicationContext
        main.post { if (!showPillNow(app, info)) onFail?.invoke() }
    }

    fun showStop(context: Context, info: Info, onFail: (() -> Unit)? = null) {
        val app = context.applicationContext
        main.post { if (!showStopNow(app, info)) onFail?.invoke() }
    }

    /** The app in front changed: take down anything that belongs to another app. */
    fun frontChanged(front: String?) {
        main.post {
            if (previewing) return@post
            if (stop != null && stopPkg != front) removeStop()
            if (pill != null && pillPkg != front) removePill(animate = true)
        }
    }

    /** The Focus screen's "Preview": the pill, then the stop screen, over Forge itself. */
    fun preview(context: Context, pillInfo: Info, stopInfo: Info) {
        val app = context.applicationContext
        main.post {
            previewing = true
            showPillNow(app, pillInfo.copy(preview = true))
            main.postDelayed({ showStopNow(app, stopInfo.copy(preview = true)) }, PREVIEW_STOP_MS)
        }
    }

    // --- Pill ---

    /** True if the pill is up (or the stop screen already is, which says more). */
    private fun showPillNow(context: Context, info: Info): Boolean {
        if (stop != null) return true
        if (!canShow(context)) return false
        removePill(animate = false)
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val view = inflater(context).inflate(R.layout.overlay_nudge_pill, FrameLayout(context), false)
        view.findViewById<ImageView>(R.id.iv_pill_app).apply {
            setImageDrawable(icon(context, info.pkg))
            clipToOutline = true
        }
        view.findViewById<TextView>(R.id.tv_pill_title).text = info.headline
        view.findViewById<TextView>(R.id.tv_pill_sub).text =
            info.nextUp?.let { "Next up: $it" } ?: "Today, on ${info.label}"
        view.findViewById<TextView>(R.id.tv_pill_time).text = Distraction.minutesText(info.appSeconds)
        view.contentDescription = "${info.headline} ${Distraction.minutesText(info.appSeconds)} on ${info.label} today"
        view.setOnClickListener { removePill(animate = true) }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = statusBarHeight(context) + dp(context, 8)
            title = "ForgeNudgePill"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        try {
            wm.addView(view, lp)
        } catch (e: Exception) {
            Log.w(TAG, "pill refused", e)
            return false
        }
        pill = view
        pillPkg = info.pkg
        Log.i(TAG, "nudge pill shown for ${info.pkg}${if (info.preview) " (preview)" else ""}: ${info.headline}")
        if (!info.preview) Distraction.recordNudge(context, "pill over ${info.label}")
        // Two short taps, so it's felt even with your eyes on a reel
        buzz(context, longArrayOf(0, 70, 110, 70))

        view.translationY = -dp(context, 96).toFloat()
        view.alpha = 0f
        view.animate().translationY(0f).alpha(1f).setDuration(420)
            .setInterpolator(OvershootInterpolator(1.1f)).start()
        main.postDelayed({ if (pill === view) removePill(animate = true) }, PILL_MS)
        return true
    }

    private fun removePill(animate: Boolean) {
        val view = pill ?: return
        pill = null
        pillPkg = null
        val wm = view.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val gone = { try { wm.removeView(view) } catch (_: Exception) {} }
        if (animate && view.isAttachedToWindow) {
            view.animate().translationY(-view.height.toFloat() - dp(view.context, 40)).alpha(0f)
                .setDuration(260).withEndAction { gone() }.start()
        } else gone()
        if (stop == null) previewing = false
    }

    // --- Stop screen ---

    /** True if the stop screen is up. */
    private fun showStopNow(context: Context, info: Info): Boolean {
        if (!canShow(context)) return false
        if (stop != null && stopPkg == info.pkg) return true
        removePill(animate = false)
        removeStop()
        previewing = info.preview
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val root = inflater(context).inflate(R.layout.overlay_nudge_stop, FrameLayout(context), false) as NudgeRoot

        val blur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && wm.isCrossWindowBlurEnabled
        root.setBackgroundColor(if (blur) 0xD90A0A0A.toInt() else 0xF50A0A0A.toInt())

        root.findViewById<TextView>(R.id.tv_stop_kicker).text = if (info.preview) "Time nudge · preview" else "Time nudge"
        root.findViewById<ImageView>(R.id.iv_stop_app).apply {
            setImageDrawable(icon(context, info.pkg))
            clipToOutline = true
        }
        root.findViewById<ImageView>(R.id.iv_stop_coach).clipToOutline = true
        root.findViewById<TextView>(R.id.tv_stop_title).text = info.headline
        root.findViewById<TextView>(R.id.tv_stop_time).text = Distraction.minutesText(info.appSeconds)
        root.findViewById<TextView>(R.id.tv_stop_sub).text =
            if (info.screenSeconds > 0) "on ${info.label} today, out of ${Distraction.minutesText(info.screenSeconds)} on your phone"
            else "on ${info.label} today"
        root.findViewById<TextView>(R.id.tv_stop_line).text = info.line
        val next = root.findViewById<TextView>(R.id.tv_stop_next)
        if (info.nextUp != null) next.text = "Next up: ${info.nextUp}" else next.visibility = View.GONE
        root.findViewById<TextView>(R.id.tv_stop_foot).text = "${ordinal(info.nudgeNumber)} nudge today"

        val leave = root.findViewById<TextView>(R.id.btn_stop_leave)
        leave.text = "Leave ${info.label}"
        val goLeave = {
            if (stop === root) {
                Log.i(TAG, "nudge stop: left ${info.pkg}${if (info.preview) " (preview)" else ""}")
                if (info.preview) {
                    Toast.makeText(context, "In a real nudge, this takes you home", Toast.LENGTH_SHORT).show()
                } else {
                    Distraction.addWalkedAway(context)
                    goHome(context)
                }
                removeStop()
            }
        }
        leave.setOnClickListener { goLeave() }
        root.onBack = goLeave

        root.findViewById<HoldButton>(R.id.btn_stop_hold).apply {
            idleText = "Hold to keep scrolling"
            onHeld = {
                Log.i(TAG, "nudge stop: held to continue in ${info.pkg}")
                main.postDelayed({ if (stop === root) removeStop() }, 450)
            }
        }

        // Keep the column readable on tablets and in landscape
        val column = root.findViewById<View>(R.id.nudge_column)
        val maxWidth = dp(context, 460)
        val screenWidth = context.resources.displayMetrics.widthPixels
        if (screenWidth > maxWidth) {
            (column.layoutParams as FrameLayout.LayoutParams).apply {
                width = maxWidth
                gravity = Gravity.CENTER_HORIZONTAL
            }
        }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            title = "ForgeNudgeStop"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            if (blur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                flags = flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                blurBehindRadius = dp(context, 30)
            }
        }
        try {
            wm.addView(root, lp)
        } catch (e: Exception) {
            Log.w(TAG, "stop screen refused", e)
            previewing = false
            return false
        }
        stop = root
        stopPkg = info.pkg
        stopShowing = true
        Log.i(TAG, "nudge stop shown for ${info.pkg}${if (info.preview) " (preview)" else ""}: ${info.headline} / ${info.line}")
        if (!info.preview) Distraction.recordNudge(context, "stop screen over ${info.label}")
        buzz(context, longArrayOf(0, 160))

        // One entrance: the screen fades in and the column rises a little
        root.alpha = 0f
        root.animate().alpha(1f).setDuration(220).start()
        column.translationY = dp(context, 28).toFloat()
        column.animate().translationY(0f).setDuration(420).setStartDelay(60)
            .setInterpolator(DecelerateInterpolator(1.6f)).start()
        return true
    }

    private fun removeStop() {
        val view = stop ?: return
        stop = null
        stopPkg = null
        stopShowing = false
        previewing = false
        val wm = view.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        view.animate().alpha(0f).setDuration(180).withEndAction {
            try { wm.removeView(view) } catch (_: Exception) {}
        }.start()
    }

    // --- Helpers ---

    private fun inflater(context: Context): LayoutInflater =
        LayoutInflater.from(ContextThemeWrapper(context, R.style.Theme_Forge))

    @Suppress("DEPRECATION")
    private fun overlayType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE

    private fun icon(context: Context, pkg: String): Drawable? = try {
        context.packageManager.getApplicationIcon(pkg)
    } catch (_: Exception) {
        try { context.packageManager.getApplicationIcon(context.packageName) } catch (_: Exception) { null }
    }

    private fun goHome(context: Context) {
        try {
            context.startActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            Log.w(TAG, "couldn't go home", e)
        }
    }

    private fun statusBarHeight(context: Context): Int {
        val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id) else dp(context, 24)
    }

    private fun dp(context: Context, v: Int): Int = (v * context.resources.displayMetrics.density).toInt()

    private fun ordinal(n: Int): String {
        val suffix = if (n % 100 in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }
        return "$n$suffix"
    }

    @Suppress("DEPRECATION")
    private fun buzz(context: Context, pattern: LongArray) {
        try {
            val v = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else v.vibrate(pattern, -1)
        } catch (_: Exception) {
        }
    }
}
