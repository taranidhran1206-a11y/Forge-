package com.forge.app.focus

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.forge.app.R

/**
 * "Hold to continue": a red fill sweeps across while you hold it down. Let go early and it
 * drains back. Only a full hold counts, so carrying on is a choice, not a reflex tap.
 */
class HoldButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    var holdMillis = 2200L
    var onHeld: (() -> Unit)? = null
    var idleText: CharSequence = "Hold to continue"
        set(value) {
            field = value
            if (!holding && !done) label.text = value
        }

    private val fill = View(context).apply {
        setBackgroundColor(0x59E53935)
        pivotX = 0f
        scaleX = 0f
    }
    private val label = TextView(context).apply {
        setTextColor(0xFFF5F5F5.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        gravity = Gravity.CENTER
        text = idleText
    }
    private var animator: ValueAnimator? = null
    private var holding = false
    private var done = false

    init {
        background = ContextCompat.getDrawable(context, R.drawable.bg_nudge_hold)
        clipToOutline = true
        addView(fill, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(label, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        isClickable = true
        isFocusable = true
        contentDescription = "Hold to continue"
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (done || !isEnabled) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> release()
        }
        return true
    }

    /** TalkBack can't hold, so with touch exploration on a double tap counts. */
    override fun performClick(): Boolean {
        super.performClick()
        val a11y = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        if (a11y?.isTouchExplorationEnabled == true && !done) finish()
        return true
    }

    private fun start() {
        holding = true
        label.text = "Keep holding…"
        animator?.cancel()
        val from = fill.scaleX
        animator = ValueAnimator.ofFloat(from, 1f).apply {
            duration = ((1f - from) * holdMillis).toLong().coerceAtLeast(1L)
            interpolator = LinearInterpolator()
            addUpdateListener { fill.scaleX = it.animatedValue as Float }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) { cancelled = true }
                override fun onAnimationEnd(animation: Animator) { if (!cancelled && holding) finish() }
            })
            start()
        }
    }

    private fun release() {
        holding = false
        if (done) return
        label.text = idleText
        animator?.cancel()
        val from = fill.scaleX
        animator = ValueAnimator.ofFloat(from, 0f).apply {
            duration = (from * 350).toLong().coerceAtLeast(1L)
            addUpdateListener { fill.scaleX = it.animatedValue as Float }
            start()
        }
    }

    private fun finish() {
        done = true
        holding = false
        fill.scaleX = 1f
        label.text = "Okay. One more round."
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onHeld?.invoke()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }
}
