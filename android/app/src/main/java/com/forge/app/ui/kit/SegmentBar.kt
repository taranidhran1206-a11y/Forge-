package com.forge.app.ui.kit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/** A game-style XP bar: ten blocks that fill left to right, the last one partly. */
class SegmentBar(context: Context) : View(context) {

    private var fraction = 0f
    private var color = Kit.RED
    var segments = 10
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    fun set(fraction: Float, color: Int) {
        this.fraction = fraction.coerceIn(0f, 1f)
        this.color = color
        contentDescription = "${(this.fraction * 100).toInt()} percent to the next rank"
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || segments <= 0) return
        val gap = Kit.dpf(context, 4f)
        val radius = Kit.dpf(context, 3f)
        val w = (width - gap * (segments - 1)) / segments
        val h = height.toFloat()
        for (i in 0 until segments) {
            val left = i * (w + gap)
            paint.color = Kit.TRACK
            rect.set(left, 0f, left + w, h)
            canvas.drawRoundRect(rect, radius, radius, paint)
            val fill = (fraction * segments - i).coerceIn(0f, 1f)
            if (fill > 0f) {
                paint.color = color
                rect.set(left, 0f, left + w * fill, h)
                canvas.drawRoundRect(rect, radius, radius, paint)
            }
        }
    }
}
