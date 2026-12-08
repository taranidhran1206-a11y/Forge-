package com.forge.app.ui.gym

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.PathParser
import com.forge.app.R
import com.forge.app.gym.GymCatalogue
import com.forge.app.gym.Strength
import com.forge.app.ui.kit.Kit
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/** Set types: what the badge in the Set column says and means. */
object SetTypes {
    data class Type(val key: String, val short: String, val label: String, val about: String, val color: Int)

    val ALL = listOf(
        Type("normal", "1", "Working set", "A normal set. Counts toward your records.", Kit.FG),
        Type("warmup", "W", "Warm-up", "Light, to get ready. Left out of records.", Kit.AMBER),
        Type("top", "T", "Top set", "Your heaviest set today. The rest back off from it.", 0xFFB388FF.toInt()),
        Type("backoff", "B", "Back-off set", "Lighter sets after the top set, for more volume.", 0xFF4DB6AC.toInt()),
        Type("drop", "D", "Drop set", "Straight after the last set, lighter, no rest.", Kit.BLUE),
        Type("failure", "F", "To failure", "Until you can't do another clean rep.", Kit.RED_TEXT)
    )

    fun of(key: String): Type = ALL.firstOrNull { it.key == key } ?: ALL[0]
}

/** Line icons for the equipment tiles: light strokes with red plates and weights. */
class EquipmentIcon(context: Context, private val key: String) : View(context) {

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = 0xFFE0E0E0.toInt()
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shapes: List<Triple<String, Float, Path>> by lazy {
        (ICONS[key] ?: ICONS.getValue("other")).map { (role, d) ->
            val width = role.drop(if (role.startsWith("RS")) 2 else 1).toFloatOrNull() ?: 2.2f
            Triple(role.take(if (role.startsWith("RS")) 2 else 1), width, PathParser.createPathFromPathData(d))
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val s = minOf(width, height) / 48f
        canvas.save()
        canvas.translate((width - 48f * s) / 2f, (height - 48f * s) / 2f)
        canvas.scale(s, s)
        shapes.forEach { (role, w, p) ->
            when (role) {
                "S" -> { stroke.color = 0xFFE0E0E0.toInt(); stroke.strokeWidth = w; canvas.drawPath(p, stroke) }
                "D" -> { stroke.color = 0xFF6B1A17.toInt(); stroke.strokeWidth = w; canvas.drawPath(p, stroke) }
                "RS" -> { stroke.color = Kit.RED; stroke.strokeWidth = w; canvas.drawPath(p, stroke) }
                "R" -> { fill.color = Kit.RED; canvas.drawPath(p, fill) }
                "L" -> { fill.color = 0xFFE0E0E0.toInt(); canvas.drawPath(p, fill) }
            }
        }
        canvas.restore()
    }

    companion object {
        private fun circle(cx: Float, cy: Float, r: Float) =
            "M${cx - r} $cy a$r $r 0 1 0 ${r * 2} 0 a$r $r 0 1 0 ${-r * 2} 0 Z"

        private val ICONS: Map<String, List<Pair<String, String>>> = mapOf(
            "barbell" to listOf(
                "S2" to "M4 24 L44 24",
                "R" to "M9 13 h4 v22 h-4 Z", "R" to "M14 16 h3 v16 h-3 Z",
                "R" to "M35 13 h4 v22 h-4 Z", "R" to "M31 16 h3 v16 h-3 Z",
                "S2" to "M19 21 L19 27", "S2" to "M29 21 L29 27"
            ),
            "dumbbell" to listOf(
                "S3" to "M16 24 L32 24",
                "R" to "M9 15 h6 a2 2 0 0 1 2 2 v14 a2 2 0 0 1 -2 2 h-6 a2 2 0 0 1 -2 -2 v-14 a2 2 0 0 1 2 -2 Z",
                "R" to "M33 15 h6 a2 2 0 0 1 2 2 v14 a2 2 0 0 1 -2 2 h-6 a2 2 0 0 1 -2 -2 v-14 a2 2 0 0 1 2 -2 Z"
            ),
            "bodyweight" to listOf(
                "L" to circle(37f, 16.5f, 3.6f),
                "S3.5" to "M34 21 L10 30",
                "S2.5" to "M31 22 L31 33",
                "S2.5" to "M10 30 L8 33",
                "RS1.6" to "M5 36 L43 36"
            ),
            "kettlebell" to listOf(
                "S3" to "M17 21 C16 9 32 9 31 21",
                "R" to "M24 18 C33 18 38 24 38 31 C38 37 34 40 29 40 L19 40 C14 40 10 37 10 31 C10 24 15 18 24 18 Z"
            ),
            "ezbar" to listOf(
                "S2" to "M4 24 L14 24 C17 24 18 20 21 20 C24 20 24 28 27 28 C30 28 31 24 34 24 L44 24",
                "R" to "M8 14 h3 v20 h-3 Z", "R" to "M37 14 h3 v20 h-3 Z"
            ),
            "cable" to listOf(
                "S2.5" to "M12 6 L12 42 M12 6 L33 6 M7 42 L20 42",
                "S2" to circle(33f, 10f, 3f),
                "S1.4" to "M33 13 L33 31",
                "R" to "M27 31 h12 v3 h-12 Z",
                "R" to "M15 24 h7 v16 h-7 Z"
            ),
            "machine" to listOf(
                "S2.5" to "M8 42 L40 42 M17 42 L17 23 M17 23 L37 13",
                "R" to "M15 30 h15 v4 h-15 Z",
                "R" to "M12 16 h4 v16 h-4 Z",
                "L" to circle(37f, 13f, 2.6f)
            ),
            "smith" to listOf(
                "S2.5" to "M12 6 L12 42 M36 6 L36 42 M7 42 L41 42",
                "S2" to "M5 20 L43 20",
                "R" to "M7 14 h3 v12 h-3 Z", "R" to "M38 14 h3 v12 h-3 Z"
            ),
            "sled" to listOf(
                "S2.5" to "M6 38 L37 38 C40 38 42 36 42 33",
                "S2.5" to "M15 38 L15 17 M15 17 L23 11 M27 38 L27 27",
                "R" to "M22 27 h10 v4 h-10 Z", "R" to "M22 32 h10 v4 h-10 Z"
            ),
            "band" to listOf(
                "RS3.2" to "M9 19 C9 11 39 11 39 19 L39 29 C39 37 9 37 9 29 Z"
            ),
            "medball" to listOf(
                "R" to circle(24f, 25f, 14f),
                "D2" to "M10 25 L38 25",
                "D2" to "M24 11 C31 17 31 33 24 39",
                "D2" to "M24 11 C17 17 17 33 24 39"
            ),
            "ball" to listOf(
                "R" to circle(24f, 26f, 16f),
                "S2" to "M14 19 C16 14 21 11 27 12",
                "S1.6" to "M10 42 L38 42"
            ),
            "roller" to listOf(
                "R" to "M12 18 h22 a3 6 0 0 1 0 12 h-22 a3 6 0 0 1 0 -12 Z",
                "L" to "M34 18 a3 6 0 1 0 0 12 a3 6 0 1 0 0 -12 Z",
                "S1.4" to "M18 18 L18 30 M24 18 L24 30"
            ),
            "other" to listOf(
                "S2.2" to circle(15f, 17f, 6f),
                "R" to "M27 11 h12 v12 h-12 Z",
                "S2.2" to "M14 39 L21 27 L28 39 Z",
                "R" to circle(35f, 33f, 6f)
            )
        )
    }
}

/** A line chart of one number over time, with a finger to read any point. */
@SuppressLint("ViewConstructor")
class ChartView(context: Context, private val format: (Double) -> String) : View(context) {

    private var points: List<Pair<Long, Double>> = emptyList()
    private var touched = -1
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = Kit.dpf(context, 2.2f); color = Kit.RED
        strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
    }
    private val area = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Kit.RED }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0A0A0A.toInt() }
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Kit.LINE; strokeWidth = Kit.dpf(context, 1f) }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Kit.FG2; textSize = Kit.dpf(context, 11f); typeface = Typeface.MONOSPACE
    }
    private val bubble = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1E1E1E.toInt() }
    private val bubbleText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Kit.FG; textSize = Kit.dpf(context, 12f); typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val dates = SimpleDateFormat("MMM d", Locale.getDefault())

    fun set(values: List<Pair<Long, Double>>) {
        points = values
        touched = -1
        invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (points.isEmpty()) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val (l, _, r, _) = frame()
                val f = ((event.x - l) / (r - l)).coerceIn(0f, 1f)
                touched = if (points.size == 1) 0 else (f * (points.size - 1) + 0.5f).toInt()
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> parent?.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }

    private fun frame(): FloatArray {
        val left = Kit.dpf(context, 52f)
        val right = width - Kit.dpf(context, 10f)
        val top = Kit.dpf(context, 26f)
        val bottom = height - Kit.dpf(context, 22f)
        return floatArrayOf(left, top, right, bottom)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val (l, t, r, b) = frame()
        if (points.isEmpty()) {
            canvas.drawLine(l, b, r, b, grid)
            canvas.drawText("Log this exercise twice to see a trend", l, (t + b) / 2f, text)
            return
        }
        var lo = points.minOf { it.second }
        var hi = points.maxOf { it.second }
        if (hi - lo < 1e-6) { lo -= 1.0; hi += 1.0 }
        val padV = (hi - lo) * 0.12
        lo = maxOf(0.0, lo - padV); hi += padV
        fun x(i: Int) = if (points.size == 1) (l + r) / 2f else l + (r - l) * i / (points.size - 1)
        fun y(v: Double) = b - ((v - lo) / (hi - lo) * (b - t)).toFloat()
        for (k in 0..2) {
            val v = lo + (hi - lo) * k / 2.0
            val yy = y(v)
            canvas.drawLine(l, yy, r, yy, grid)
            canvas.drawText(format(v), 0f, yy + text.textSize / 3f, text)
        }
        val path = Path()
        points.forEachIndexed { i, p -> if (i == 0) path.moveTo(x(i), y(p.second)) else path.lineTo(x(i), y(p.second)) }
        if (points.size > 1) {
            val fillPath = Path(path).apply { lineTo(x(points.size - 1), b); lineTo(x(0), b); close() }
            area.shader = LinearGradient(0f, t, 0f, b, 0x55E53935, 0x00E53935, Shader.TileMode.CLAMP)
            canvas.drawPath(fillPath, area)
            canvas.drawPath(path, line)
        }
        points.forEachIndexed { i, p ->
            canvas.drawCircle(x(i), y(p.second), Kit.dpf(context, 3.6f), dot)
            canvas.drawCircle(x(i), y(p.second), Kit.dpf(context, 1.6f), ring)
        }
        canvas.drawText(dates.format(Date(points.first().first)), l, height - Kit.dpf(context, 4f), text)
        val last = dates.format(Date(points.last().first))
        canvas.drawText(last, r - text.measureText(last), height - Kit.dpf(context, 4f), text)

        val i = if (touched in points.indices) touched else points.size - 1
        val p = points[i]
        val label = "${format(p.second)} · ${dates.format(Date(p.first))}"
        val w = bubbleText.measureText(label) + Kit.dpf(context, 16f)
        val bx = (x(i) - w / 2f).coerceIn(l, r - w)
        val box = RectF(bx, 0f, bx + w, Kit.dpf(context, 20f))
        canvas.drawRoundRect(box, Kit.dpf(context, 6f), Kit.dpf(context, 6f), bubble)
        canvas.drawText(label, bx + Kit.dpf(context, 8f), Kit.dpf(context, 14.5f), bubbleText)
        if (touched >= 0) canvas.drawLine(x(i), box.bottom, x(i), b, grid)
    }
}

/** Shared pieces for the gym screens. */
object GymKit {

    /** Underlined text tabs, like Train · Exercises · Progress. */
    fun tabs(c: Context, labels: List<String>, selected: Int, ids: List<Int> = emptyList(), onSelect: (Int) -> Unit): LinearLayout {
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = Kit.lp(bottom = Kit.dp(c, 16))
            background = GradientDrawable().apply { setColor(Color.TRANSPARENT) }
        }
        labels.forEachIndexed { i, label ->
            val on = i == selected
            val cell = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, Kit.dp(c, 6), 0, 0)
                ids.getOrNull(i)?.let { id = it }
                contentDescription = label
                isSelected = on
                setOnClickListener { if (!on) onSelect(i) }
            }
            cell.addView(TextView(c).apply {
                text = label
                gravity = Gravity.CENTER
                setTextColor(if (on) Kit.FG else Kit.FG2)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.t_body))
                setTypeface(typeface, if (on) Typeface.BOLD else Typeface.NORMAL)
                setPadding(0, Kit.dp(c, 6), 0, Kit.dp(c, 8))
            })
            cell.addView(View(c).apply {
                background = GradientDrawable().apply { setColor(if (on) Kit.RED else Kit.LINE); cornerRadius = Kit.dpf(c, 2f) }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Kit.dp(c, if (on) 3 else 1)))
            row.addView(cell, Kit.weight())
        }
        return row
    }

    /** A square picture over a bold name and a small count, for the Explore grids. */
    fun tile(c: Context, picture: View, name: String, count: String?, onClick: () -> Unit): LinearLayout {
        val tile = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(Kit.dp(c, 4), Kit.dp(c, 4), Kit.dp(c, 4), Kit.dp(c, 12))
            contentDescription = name
            setOnClickListener { onClick() }
            setBackgroundResource(android.R.drawable.list_selector_background)
        }
        val frame = SquareFrame(c)
        frame.addView(picture, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        tile.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        tile.addView(Kit.body(c, name).apply {
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, Kit.dp(c, 6), 0, 0)
        })
        if (count != null) tile.addView(Kit.sub(c, count).apply { gravity = Gravity.CENTER })
        return tile
    }

    /** Lays [cells] out [columns] to a row. */
    fun grid(c: Context, cells: List<View>, columns: Int = 3): LinearLayout {
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; layoutParams = Kit.lp(bottom = Kit.dp(c, 12)) }
        cells.chunked(columns).forEach { chunk ->
            val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
            chunk.forEach { row.addView(it, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)) }
            repeat(columns - chunk.size) { row.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f)) }
            box.addView(row)
        }
        return box
    }

    /** As tall as it is wide. */
    class SquareFrame(c: Context) : FrameLayout(c) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            super.onMeasure(widthMeasureSpec, widthMeasureSpec)
        }
    }

    /** The coloured badge in the Set column. */
    fun badge(c: Context, text: String, color: Int) = TextView(c).apply {
        this.text = text
        gravity = Gravity.CENTER
        setTextColor(color)
        setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.t_small))
        background = GradientDrawable().apply {
            setColor(Color.argb(36, Color.red(color), Color.green(color), Color.blue(color)))
            cornerRadius = Kit.dpf(c, 8f)
        }
    }

    /** Pick a set type, each with a line on what it is. */
    fun pickType(c: Context, current: String, onPick: (String) -> Unit) {
        var dialog: AlertDialog? = null
        val list = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(Kit.dp(c, 20), Kit.dp(c, 6), Kit.dp(c, 20), Kit.dp(c, 6)) }
        SetTypes.ALL.forEach { t ->
            val row = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, Kit.dp(c, 10), 0, Kit.dp(c, 10))
                contentDescription = t.label
                setOnClickListener { dialog?.dismiss(); onPick(t.key) }
            }
            row.addView(badge(c, if (t.key == "normal") "1" else t.short, t.color), LinearLayout.LayoutParams(Kit.dp(c, 34), Kit.dp(c, 30)).apply { marginEnd = Kit.dp(c, 14) })
            val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
            col.addView(Kit.body(c, t.label + if (t.key == current) "  ·  now" else "").apply { setTypeface(typeface, Typeface.BOLD) })
            col.addView(Kit.sub(c, t.about))
            row.addView(col, Kit.weight())
            list.addView(row)
        }
        dialog = AlertDialog.Builder(c, R.style.ForgeDialogTheme)
            .setTitle("Set type")
            .setView(ScrollView(c).apply { addView(list) })
            .setNegativeButton("Cancel", null)
            .show()
    }

    private val RPE = listOf(
        10.0 to "Nothing left", 9.5 to "Maybe one more", 9.0 to "One more rep left", 8.5 to "One or two more",
        8.0 to "Two more left", 7.5 to "Two or three more", 7.0 to "Three more left", 6.0 to "Four or more left"
    )

    /** How hard was it: RPE 6–10, or clear it. */
    fun pickRpe(c: Context, current: Double, onPick: (Double) -> Unit) {
        val items = RPE.map { (v, about) -> "${Strength.plain(v)}   ·   $about" + if (v == current) "  ✓" else "" } + "Clear"
        AlertDialog.Builder(c, R.style.ForgeDialogTheme)
            .setTitle("How hard was it? (RPE)")
            .setItems(items.toTypedArray()) { _, which -> onPick(RPE.getOrNull(which)?.first ?: 0.0) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ── plate calculator ──

    private val PLATES = listOf(25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 1.25)
    private val PLATE_COLOURS = mapOf(
        25.0 to Kit.RED, 20.0 to 0xFF1E88E5.toInt(), 15.0 to 0xFFFDD835.toInt(), 10.0 to 0xFF43A047.toInt(),
        5.0 to 0xFFE0E0E0.toInt(), 2.5 to 0xFFB71C1C.toInt(), 1.25 to 0xFF9E9E9E.toInt()
    )

    /** Plates for one side of the bar, heaviest first, and what that actually loads. */
    fun platesFor(target: Double, bar: Double): Pair<List<Double>, Double> {
        var left = (target - bar) / 2.0
        val out = mutableListOf<Double>()
        if (left <= 0) return emptyList<Double>() to bar
        for (p in PLATES) {
            while (left >= p - 1e-6) { out.add(p); left -= p }
        }
        return out to bar + out.sum() * 2
    }

    /** One side of the bar, drawn with plates in competition colours. */
    private class PlateView(c: Context) : View(c) {
        var plates: List<Double> = emptyList()
            set(v) { field = v; invalidate() }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = Kit.dpf(c, 10f); typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textAlign = Paint.Align.CENTER
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val mid = height / 2f
            paint.color = 0xFF9E9E9E.toInt()
            canvas.drawRect(0f, mid - Kit.dpf(context, 3f), width.toFloat(), mid + Kit.dpf(context, 3f), paint)
            canvas.drawRect(Kit.dpf(context, 22f), mid - Kit.dpf(context, 9f), Kit.dpf(context, 30f), mid + Kit.dpf(context, 9f), paint)
            var x = Kit.dpf(context, 32f)
            plates.forEach { p ->
                val h = height * (0.42f + 0.58f * (p / 25.0).toFloat().coerceIn(0f, 1f))
                val w = Kit.dpf(context, if (p >= 10) 16f else 11f)
                paint.color = PLATE_COLOURS[p] ?: Kit.FG2
                canvas.drawRoundRect(RectF(x, mid - h / 2f, x + w, mid + h / 2f), Kit.dpf(context, 3f), Kit.dpf(context, 3f), paint)
                label.color = if (p == 5.0 || p == 15.0) Color.BLACK else Color.WHITE
                canvas.save()
                canvas.rotate(-90f, x + w / 2f, mid)
                canvas.drawText(Strength.plain(p), x + w / 2f, mid + label.textSize / 3f, label)
                canvas.restore()
                x += w + Kit.dpf(context, 2f)
            }
        }
    }

    /** What to load on the bar for a weight. [onUse] puts the loadable weight back in the set. */
    fun plateCalculator(c: Context, startKg: Double, onUse: ((Double) -> Unit)? = null) {
        val prefs = c.getSharedPreferences("forge_prefs", Context.MODE_PRIVATE)
        var bar = prefs.getFloat("gym_bar_kg", 20f).toDouble()
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(Kit.dp(c, 20), Kit.dp(c, 8), Kit.dp(c, 20), 0) }
        val field = Kit.input(c, "Weight on the bar (kg)", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL).apply {
            if (startKg > 0) setText(Strength.plain(startKg))
        }
        box.addView(field)
        box.addView(Kit.sub(c, "Bar"))
        val (barScroll, bars) = Kit.chipRow(c)
        box.addView(barScroll)
        val plateView = PlateView(c)
        box.addView(plateView, Kit.lp(h = Kit.dp(c, 92), top = Kit.dp(c, 4)))
        val perSide = Kit.body(c, "").apply { setTypeface(typeface, Typeface.BOLD); setPadding(0, Kit.dp(c, 8), 0, 0) }
        val note = Kit.sub(c, "")
        box.addView(perSide)
        box.addView(note)
        var loaded = 0.0

        fun update() {
            val target = field.text.toString().replace(',', '.').toDoubleOrNull() ?: 0.0
            val (plates, total) = platesFor(target, bar)
            loaded = total
            plateView.plates = plates
            perSide.text = if (plates.isEmpty()) "Just the bar" else "Each side: " + plates.joinToString(" + ") { Strength.plain(it) }
            note.text = when {
                target <= 0 -> "Type the weight you want."
                target < bar -> "That's lighter than the ${Strength.kg(bar)} bar."
                abs(total - target) > 0.01 -> "Closest you can load is ${Strength.kg(total)}."
                else -> "Loads ${Strength.kg(total)} with a ${Strength.kg(bar)} bar."
            }
        }

        fun renderBars() {
            bars.removeAllViews()
            listOf(20.0, 15.0, 10.0, 7.0, 0.0).forEach { b ->
                bars.addView(Kit.chip(c, if (b == 0.0) "No bar" else Strength.kg(b), abs(b - bar) < 0.01) {
                    bar = b
                    prefs.edit().putFloat("gym_bar_kg", b.toFloat()).apply()
                    renderBars(); update()
                })
            }
        }
        renderBars()
        update()
        field.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) = update()
        })
        val b = AlertDialog.Builder(c, R.style.ForgeDialogTheme)
            .setTitle("Plate calculator")
            .setView(ScrollView(c).apply { addView(box) })
            .setNegativeButton("Close", null)
        if (onUse != null) b.setPositiveButton("Use this weight") { _, _ -> if (loaded > 0) onUse(loaded) }
        b.show()
    }

    /** Short text editor for notes. */
    fun editNote(c: Context, title: String, current: String, hint: String, onSave: (String) -> Unit) {
        val field = Kit.input(c, hint, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE, single = false).apply {
            setText(current)
            setSelection(text.length)
            maxLines = 5
        }
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(Kit.dp(c, 20), Kit.dp(c, 8), Kit.dp(c, 20), 0); addView(field) }
        AlertDialog.Builder(c, R.style.ForgeDialogTheme)
            .setTitle(title)
            .setView(box)
            .setPositiveButton("Save") { _, _ -> onSave(field.text.toString().trim()) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun mmss(seconds: Int): String = "${seconds / 60}:${String.format(Locale.US, "%02d", seconds % 60)}"

    /** Tiny thumbnail of an exercise (start photo), or its muscles when there's no photo. */
    fun thumb(c: Context, ex: GymCatalogue.Exercise?, name: String, sizeDp: Int = 44): View {
        val frame = FrameLayout(c).apply {
            background = GradientDrawable().apply { setColor(0xFF1E1E1E.toInt()); cornerRadius = Kit.dpf(c, 10f) }
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(Kit.dp(c, sizeDp), Kit.dp(c, sizeDp)).apply { marginEnd = Kit.dp(c, 12) }
        }
        val map = MuscleMapView(c).apply {
            side = MuscleMapView.Side.AUTO
            val (main, also) = com.forge.app.gym.Muscles.regions(ex, ex?.group ?: "")
            show(main, also)
            crop = MuscleMapView.cropFor(ex?.group ?: "") ?: MuscleMapView.UPPER
        }
        frame.addView(map, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        if (ex != null && ex.hasPhotos) {
            val img = android.widget.ImageView(c).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP; contentDescription = null; tag = ex.imageId }
            frame.addView(img, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            com.forge.app.gym.ExercisePhotos.get(c, ex.imageId, 0) { bmp ->
                if (img.tag == ex.imageId && bmp != null) { img.setImageBitmap(bmp); frame.background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = Kit.dpf(c, 10f) } }
            }
        }
        frame.contentDescription = name
        return frame
    }
}
