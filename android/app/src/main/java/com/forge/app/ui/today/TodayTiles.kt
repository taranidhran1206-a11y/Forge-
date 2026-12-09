package com.forge.app.ui.today

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import com.forge.app.R
import com.forge.app.ui.kit.Kit

/**
 * Today's shortcuts as two columns of tiles, laid out like Samsung's Modes and Routines:
 * a round icon at the top, the name and a live line at the bottom. A tile stays dark until
 * something is going on (a session running, a workout open, meals logged, an alarm set, a
 * verdict in), then it fills with its own colour.
 */
object TodayTiles {

    /** Each tile's colour: the icon circle when idle, the fill (top to bottom) when live. */
    enum class Kind(val title: String, val icon: Int, val accent: Int, val top: Int, val bottom: Int, val rootId: Int, val detailId: Int) {
        FOCUS("Focus", R.drawable.ic_focus, 0xFFE53935.toInt(), 0xFFB8433F.toInt(), 0xFF8C2C29.toInt(), R.id.card_focus_mini, R.id.tv_mini_state),
        GYM("Gym log", R.drawable.ic_tile_gym, 0xFF3FA58F.toInt(), 0xFF5E9E90.toInt(), 0xFF457F72.toInt(), R.id.card_gym_link, R.id.tv_gym_link),
        FUEL("Fuel", R.drawable.ic_tile_fuel, 0xFFD9893F.toInt(), 0xFFC98B4E.toInt(), 0xFFA96D34.toInt(), R.id.card_fuel_link, R.id.tv_fuel_link),
        VERDICT("Hercules' verdict", R.drawable.ic_tile_verdict, 0xFF4E95B3.toInt(), 0xFF5F98AE.toInt(), 0xFF467A90.toInt(), R.id.card_verdict_link, R.id.tv_verdict_link),
        ALARM("Wake-up challenge", R.drawable.ic_tile_alarm, 0xFFC153D4.toInt(), 0xFF9A5BAE.toInt(), 0xFF76438A.toInt(), R.id.card_alarm_link, R.id.tv_alarm_link),
        PLAN("Plan", R.drawable.ic_plan, 0xFF7D8A99.toInt(), 0xFF6F7B89.toInt(), 0xFF56606C.toInt(), R.id.card_plan_link, R.id.tv_plan_link),
    }

    private const val IDLE = 0xFF171717.toInt()

    class Tile(val kind: Kind, val root: LinearLayout, private val circle: FrameLayout, val value: TextView, private val title: TextView, val detail: TextView, private val bar: FrameLayout, private val fill: View) {
        private var live: Boolean? = null

        /** Sets the live line, the number at the top right, whether the tile is lit, and an optional progress bar. */
        fun show(detailText: String, valueText: String = "", active: Boolean = false, fraction: Float? = null) {
            detail.text = detailText
            value.text = valueText
            value.visibility = if (valueText.isEmpty()) View.GONE else View.VISIBLE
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
            val radius = Kit.dpf(c, 24f)
            val face = if (active) {
                GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(kind.top, kind.bottom)).apply { cornerRadius = radius }
            } else {
                GradientDrawable().apply { setColor(IDLE); cornerRadius = radius }
            }
            val mask = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = radius }
            root.background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), face, mask)
            circle.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (active) 0x2E000000 else kind.accent)
            }
            title.setTextColor(Kit.FG)
            detail.setTextColor(if (active) 0xD9FFFFFF.toInt() else Kit.FG2)
            value.setTextColor(if (active) Color.WHITE else Kit.FG)
            bar.background = GradientDrawable().apply { setColor(if (active) 0x40FFFFFF else Kit.TRACK); cornerRadius = Kit.dpf(c, 3f) }
            fill.background = GradientDrawable().apply { setColor(if (active) Color.WHITE else kind.accent); cornerRadius = Kit.dpf(c, 3f) }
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
            setPadding(pad, pad, pad, Kit.dp(c, 14))
            minimumHeight = Kit.dp(c, 148)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
        val circle = FrameLayout(c)
        val icon = ImageView(c).apply {
            setImageResource(kind.icon)
            imageTintList = ColorStateList.valueOf(Color.WHITE)
            contentDescription = null
        }
        circle.addView(icon, FrameLayout.LayoutParams(Kit.dp(c, 22), Kit.dp(c, 22), Gravity.CENTER))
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
            addView(circle, LinearLayout.LayoutParams(Kit.dp(c, 44), Kit.dp(c, 44)))
            addView(Space(c), LinearLayout.LayoutParams(0, 1, 1f))
            addView(value, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val title = TextView(c).apply {
            text = kind.title
            setTextSize(TypedValue.COMPLEX_UNIT_PX, c.resources.getDimension(R.dimen.t_row))
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val detail = TextView(c).apply {
            id = kind.detailId
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setLineSpacing(0f, 1.1f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val bar = FrameLayout(c).apply { visibility = View.GONE }
        val fill = View(c)
        bar.addView(fill, FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(top)
        root.addView(Space(c), LinearLayout.LayoutParams(1, 0, 1f).apply { height = 0 })
        root.addView(title, Kit.lp(top = Kit.dp(c, 18)))
        root.addView(detail, Kit.lp(top = Kit.dp(c, 3)))
        root.addView(bar, Kit.lp(h = Kit.dp(c, 5), top = Kit.dp(c, 10)))
        return Tile(kind, root, circle, value, title, detail, bar, fill).also { it.show("") }
    }
}
