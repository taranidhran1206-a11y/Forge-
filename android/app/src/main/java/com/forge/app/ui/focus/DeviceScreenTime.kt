package com.forge.app.ui.focus

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.forge.app.R
import com.forge.app.focus.Distraction
import com.forge.app.sync.CrossDevice
import com.forge.app.ui.kit.Kit

/**
 * The Focus card's screen time once more than one device sends it: a tile per device (its own
 * total, nudges and top apps) and app bars split into each device's share. Colours match the
 * website: phones red, tablets blue, a PC amber.
 */
object DeviceScreenTime {

    /** A device's day with its apps matched by name, so YouTube on every device is one row. */
    class Day(val day: CrossDevice.DeviceDay, val here: Boolean, val colour: Int, val byName: Map<String, Int>)

    fun days(c: Context): List<Day> {
        val me = CrossDevice.thisDevice(c)
        val others = CrossDevice.others(c)
        // Devices you've synced with before keep their tile on days they haven't sent anything yet
        val quiet = CrossDevice.known(c).filter { k -> others.none { it.device == k.device } }
            .map { k -> CrossDevice.DeviceDay(k.device, k.name, me.date, emptyMap(), emptyMap(), 0, 0, k.kind) }
        val all = listOf(me to true) + (others + quiet).map { it to false }
        val colours = CrossDevice.colours(c)
        return all.map { (d, here) ->
            val byName = HashMap<String, Int>()
            d.apps.forEach { (pkg, s) ->
                val n = if (here) Distraction.label(c, pkg) else d.labels[pkg] ?: pkg.substringAfterLast('.')
                byName[n] = (byName[n] ?: 0) + s
            }
            Day(d, here, colours[d.device] ?: Kit.FG3, byName)
        }.sortedWith(compareBy<Day> { CrossDevice.rank(it.day.kind) }.thenBy { it.day.device })
    }

    /** The empty spot next to this device's tile while it's the only one: what to do to fill it. */
    class AddTile(val title: String, val line: String, val warn: Boolean, val onClick: () -> Unit)

    fun tiles(c: Context, days: List<Day>, add: AddTile? = null): LinearLayout {
        val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        days.forEachIndexed { i, d ->
            val tile = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                val pad = Kit.dp(c, 10)
                setPadding(pad, Kit.dp(c, 9), pad, Kit.dp(c, 8))
                background = tileBackground(c, d.colour)
                contentDescription = "${d.day.name}: ${Distraction.minutesText(d.day.totalSeconds)}"
            }
            tile.addView(TextView(c).apply {
                text = if (d.here) "${d.day.name} · here" else d.day.name
                setTextColor(Kit.FG)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, c.resources.getDimension(R.dimen.t_small))
                setTypeface(typeface, Typeface.BOLD)
                setCompoundDrawablesRelativeWithIntrinsicBounds(dot(c, d.colour), null, null, null)
                compoundDrawablePadding = Kit.dp(c, 6)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            tile.addView(TextView(c).apply {
                text = Distraction.minutesText(d.day.totalSeconds)
                setTextColor(Kit.FG)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                setPadding(0, Kit.dp(c, 4), 0, 0)
            })
            tile.addView(TextView(c).apply {
                text = "${d.day.nudges} nudges · ${d.day.walked} walked away"
                setTextColor(Kit.FG2)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, 0, 0, Kit.dp(c, 4))
            })
            d.byName.entries.sortedByDescending { it.value }.take(3).forEach { (n, s) ->
                val line = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                line.addView(TextView(c).apply {
                    text = n; setTextColor(0xFFC4C4C4.toInt()); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                }, Kit.weight())
                line.addView(TextView(c).apply {
                    text = Distraction.minutesText(s); setTextColor(Kit.FG2); typeface = Typeface.MONOSPACE
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f); setPadding(Kit.dp(c, 6), 0, 0, 0)
                })
                tile.addView(line)
            }
            if (d.byName.isEmpty()) tile.addView(Kit.sub(c, "Nothing tracked yet").apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f) })
            row.addView(tile, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                if (i > 0) marginStart = Kit.dp(c, 8)
            })
        }
        if (add != null) row.addView(addTile(c, add), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
            marginStart = Kit.dp(c, 8)
        })
        return row
    }

    private fun addTile(c: Context, add: AddTile) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        val pad = Kit.dp(c, 10)
        setPadding(pad, Kit.dp(c, 10), pad, Kit.dp(c, 10))
        background = GradientDrawable().apply {
            cornerRadius = Kit.dpf(c, 12f)
            setColor(0xFF0F0F0F.toInt())
            setStroke(Kit.dp(c, 1), if (add.warn) Kit.AMBER else 0xFF3A3A3A.toInt(), Kit.dpf(c, 5f), Kit.dpf(c, 4f))
        }
        isClickable = true
        isFocusable = true
        contentDescription = "${add.title}. ${add.line}"
        setOnClickListener { add.onClick() }
        addView(TextView(c).apply {
            text = "+  ${add.title}"
            setTextColor(if (add.warn) Kit.AMBER else Kit.FG)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, c.resources.getDimension(R.dimen.t_small))
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        addView(TextView(c).apply {
            text = add.line
            setTextColor(Kit.FG2)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, Kit.dp(c, 6), 0, 0)
        })
    }

    private fun tileBackground(c: Context, colour: Int): LayerDrawable {
        val r = Kit.dpf(c, 12f)
        val stripe = GradientDrawable().apply { setColor(colour); cornerRadius = r }
        val body = GradientDrawable().apply { setColor(0xFF141414.toInt()); setStroke(Kit.dp(c, 1), 0xFF262626.toInt()); cornerRadius = r }
        return LayerDrawable(arrayOf(stripe, body)).apply { setLayerInset(1, 0, Kit.dp(c, 3), 0, 0) }
    }

    private fun dot(c: Context, colour: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(colour)
        val s = Kit.dp(c, 8)
        setSize(s, s)
    }

    /** A bar split into each device's share. */
    class StackBar(c: Context) : View(c) {
        private var parts: List<Pair<Int, Int>> = emptyList()
        private var of = 1
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private val gap = Kit.dpf(c, 2f)

        fun set(parts: List<Pair<Int, Int>>, of: Int) {
            this.parts = parts.filter { it.second > 0 }
            this.of = of.coerceAtLeast(1)
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val h = height.toFloat()
            val r = h / 2f
            paint.color = Kit.LINE
            rect.set(0f, 0f, width.toFloat(), h)
            canvas.drawRoundRect(rect, r, r, paint)
            var x = 0f
            val save = canvas.save()
            val clip = android.graphics.Path().apply { addRoundRect(rect, r, r, android.graphics.Path.Direction.CW) }
            canvas.clipPath(clip)
            parts.forEachIndexed { i, (colour, s) ->
                val w = (s.toFloat() / of) * width
                if (w <= 0f) return@forEachIndexed
                paint.color = colour
                canvas.drawRect(x, 0f, (x + w - if (i < parts.size - 1) gap else 0f).coerceAtLeast(x + 1f), h, paint)
                x += w
            }
            canvas.restoreToCount(save)
        }
    }
}
