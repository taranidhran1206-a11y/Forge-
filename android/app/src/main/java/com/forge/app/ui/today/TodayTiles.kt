package com.forge.app.ui.today

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.widget.TextViewCompat
import com.forge.app.R
import com.forge.app.ui.kit.Kit
import kotlin.math.roundToInt

/**
 * Today's shortcuts as two columns of terminal tiles: a dark panel with a hairline border and corner brackets in
 * the tile's colour, the icon in an outlined badge, a ./path tag, and a "> " line in monospace. When something is
 * going on (a session running, a workout open, meals logged, an alarm set, a verdict in) the border, brackets and
 * badge take the colour and the panel warms from the top.
 */
object TodayTiles {

    enum class Kind(val title: String, val path: String, val icon: Int, val accent: Int, val rootId: Int, val detailId: Int) {
        FOCUS("Focus", "./focus", R.drawable.ic_focus, 0xFFE53935.toInt(), R.id.card_focus_mini, R.id.tv_mini_state),
        GYM("Gym log", "./gym", R.drawable.ic_tile_gym, 0xFF3FA58F.toInt(), R.id.card_gym_link, R.id.tv_gym_link),
        FUEL("Fuel", "./fuel", R.drawable.ic_tile_fuel, 0xFFD9893F.toInt(), R.id.card_fuel_link, R.id.tv_fuel_link),
        VERDICT("Hercules' verdict", "./verdict", R.drawable.ic_tile_verdict, 0xFF4E95B3.toInt(), R.id.card_verdict_link, R.id.tv_verdict_link),
        ALARM("Wake-up challenge", "./wake", R.drawable.ic_tile_alarm, 0xFFC153D4.toInt(), R.id.card_alarm_link, R.id.tv_alarm_link),
        PLAN("Plan", "./plan", R.drawable.ic_plan, 0xFF7D8A99.toInt(), R.id.card_plan_link, R.id.tv_plan_link),
    }

    class Tile(
        val kind: Kind,
        val root: LinearLayout,
        private val badge: FrameLayout,
        private val icon: ImageView,
        private val tag: TextView,
        val value: TextView,
        private val title: TextView,
        val detail: TextView,
        private val bar: FrameLayout,
        private val fill: View,
    ) {
        private var live: Boolean? = null

        /** Sets the live line, the number at the top right, whether the tile is lit, and an optional progress bar. */
        fun show(detailText: String, valueText: String = "", active: Boolean = false, fraction: Float? = null) {
            detail.text = prompt(detailText, kind.accent)
            value.text = valueText
            value.visibility = if (valueText.isEmpty()) View.GONE else View.VISIBLE
            tag.visibility = if (valueText.isEmpty()) View.VISIBLE else View.GONE
            if (live != active) {
                live = active
                paint(active)
            }
            bar.visibility = if (fraction == null) View.GONE else View.VISIBLE
            if (fraction != null) {
                val f = fraction.coerceIn(0f, 1f)
                fill.layoutParams = (fill.layoutParams as FrameLayout.LayoutParams).apply { width = 0 }
                bar.post {
                    fill.layoutParams = (fill.layoutParams as FrameLayout.LayoutParams).apply { width = (bar.width * f).toInt().coerceAtLeast(if (f > 0f) bar.height else 0) }
                }
            }
            root.contentDescription = listOf(kind.title, valueText, detailText).filter { it.isNotBlank() }.joinToString(". ")
        }

        private fun paint(active: Boolean) {
            val c = root.context
            val radius = Kit.dpf(c, 16f)
            val mask = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = radius }
            root.background = RippleDrawable(ColorStateList.valueOf(ColorUtils.setAlphaComponent(kind.accent, 0x40)), TermPanel(c, kind.accent, active), mask)
            badge.background = GradientDrawable().apply {
                cornerRadius = Kit.dpf(c, 12f)
                setColor(if (active) kind.accent else ColorUtils.setAlphaComponent(kind.accent, 0x24))
                setStroke(Kit.dpf(c, 1.5f).roundToInt(), if (active) kind.accent else ColorUtils.setAlphaComponent(kind.accent, 0xD9))
            }
            icon.imageTintList = ColorStateList.valueOf(if (active) Color.WHITE else kind.accent)
            title.setTextColor(Kit.FG)
            detail.setTextColor(if (active) 0xD9FFFFFF.toInt() else Kit.FG2)
            value.setTextColor(if (active) Color.WHITE else Kit.FG)
            bar.background = GradientDrawable().apply { setColor(Kit.TRACK); cornerRadius = Kit.dpf(c, 2f) }
            fill.background = GradientDrawable().apply { setColor(kind.accent); cornerRadius = Kit.dpf(c, 2f) }
        }
    }

    /** "> line", with the prompt in the tile's colour. */
    private fun prompt(text: String, accent: Int): CharSequence {
        if (text.isEmpty()) return ""
        return SpannableString("> $text").apply { setSpan(ForegroundColorSpan(accent), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
    }

    /**
     * The tile's panel: dark, a hairline border, and brackets at the top-right and bottom-left corners in the tile's
     * colour. Live, the border is the colour and a wash of it fades down from the top.
     */
    private class TermPanel(c: Context, private val accent: Int, private val live: Boolean) : Drawable() {
        private val radius = Kit.dpf(c, 16f)
        private val inset = Kit.dpf(c, 6f)
        private val arm = Kit.dpf(c, 10f)
        private val bend = Kit.dpf(c, 6f)
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = if (live) Kit.dpf(c, 1.5f) else Kit.dpf(c, 1f)
            color = if (live) accent else 0xFF242424.toInt()
        }
        private val bracket = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = Kit.dpf(c, 1.5f)
            strokeCap = Paint.Cap.ROUND
            color = if (live) accent else ColorUtils.setAlphaComponent(accent, 0x8C)
        }
        private val rect = RectF()
        private val path = Path()

        override fun draw(canvas: Canvas) {
            val b = bounds
            val half = border.strokeWidth / 2
            rect.set(b.left + half, b.top + half, b.right - half, b.bottom - half)
            fill.shader = if (live) LinearGradient(0f, b.top.toFloat(), 0f, b.top + b.height() * 0.85f,
                ColorUtils.blendARGB(BASE, accent, 0.20f), BASE, Shader.TileMode.CLAMP) else null
            fill.color = BASE
            canvas.drawRoundRect(rect, radius, radius, fill)
            canvas.drawRoundRect(rect, radius, radius, border)
            // Top-right bracket
            val r = b.right - inset
            val t = b.top + inset
            path.reset()
            path.moveTo(r - arm, t)
            path.lineTo(r - bend, t)
            path.quadTo(r, t, r, t + bend)
            path.lineTo(r, t + arm)
            // Bottom-left bracket
            val l = b.left + inset
            val bo = b.bottom - inset
            path.moveTo(l, bo - arm)
            path.lineTo(l, bo - bend)
            path.quadTo(l, bo, l + bend, bo)
            path.lineTo(l + arm, bo)
            canvas.drawPath(path, bracket)
        }

        override fun setAlpha(alpha: Int) {
            fill.alpha = alpha
            border.alpha = alpha
            bracket.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            fill.colorFilter = colorFilter
            border.colorFilter = colorFilter
            bracket.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

        companion object {
            const val BASE = 0xFF111111.toInt()
        }
    }

    /** Builds the grid into [into] and returns the tiles by kind. */
    fun build(into: LinearLayout, onTap: (Kind) -> Unit): Map<Kind, Tile> {
        val c = into.context
        into.removeAllViews()
        val gap = Kit.dp(c, 10)
        val tiles = LinkedHashMap<Kind, Tile>()
        Kind.values().toList().chunked(2).forEachIndexed { index, pair ->
            val row = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                isBaselineAligned = false
            }
            pair.forEachIndexed { i, kind ->
                val tile = tile(c, kind) { onTap(kind) }
                tiles[kind] = tile
                row.addView(tile.root, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    if (i == 1) marginStart = gap
                })
            }
            into.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (index > 0) topMargin = gap
            })
        }
        into.addView(Space(c), LinearLayout.LayoutParams(1, Kit.dp(c, 12)))
        return tiles
    }

    private fun tile(c: Context, kind: Kind, onClick: () -> Unit): Tile {
        val pad = Kit.dp(c, 16)
        val root = LinearLayout(c).apply {
            id = kind.rootId
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, Kit.dp(c, 18))
            minimumHeight = Kit.dp(c, 148)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
        val badge = FrameLayout(c)
        val icon = ImageView(c).apply {
            setImageResource(kind.icon)
            contentDescription = null
        }
        badge.addView(icon, FrameLayout.LayoutParams(Kit.dp(c, 22), Kit.dp(c, 22), Gravity.CENTER))
        val tag = TextView(c).apply {
            text = kind.path
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(0xFF6B6B6B.toInt())
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val value = TextView(c).apply {
            if (kind == Kind.FOCUS) id = R.id.tv_mini_time
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            maxLines = 1
            visibility = View.GONE
        }
        val top = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(badge, LinearLayout.LayoutParams(Kit.dp(c, 44), Kit.dp(c, 44)))
            addView(Space(c), LinearLayout.LayoutParams(0, 1, 1f))
            // Clear of the corner bracket
            addView(tag, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = Kit.dp(c, 8); marginStart = Kit.dp(c, 6) })
            addView(value, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = Kit.dp(c, 6) })
        }
        val title = TextView(c).apply {
            text = kind.title
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            // Long names ("Wake-up challenge") shrink to fit rather than cut off
            val max = c.resources.getDimension(R.dimen.t_row).roundToInt()
            val min = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13f, c.resources.displayMetrics).roundToInt().coerceAtMost(max)
            TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this, min, max, 1, TypedValue.COMPLEX_UNIT_PX)
        }
        val detail = TextView(c).apply {
            id = kind.detailId
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setLineSpacing(0f, 1.15f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val bar = FrameLayout(c).apply { visibility = View.GONE }
        val fill = View(c)
        bar.addView(fill, FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(top)
        root.addView(Space(c), LinearLayout.LayoutParams(1, 0, 1f).apply { height = 0 })
        root.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Kit.dp(c, 18) })
        root.addView(detail, Kit.lp(top = Kit.dp(c, 4)))
        root.addView(bar, Kit.lp(h = Kit.dp(c, 4), top = Kit.dp(c, 10)))
        return Tile(kind, root, badge, icon, tag, value, title, detail, bar, fill).also { it.show("") }
    }
}
