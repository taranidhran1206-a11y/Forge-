package com.forge.app.ui.gym

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.PathParser
import com.forge.app.gym.MuscleShapes
import com.forge.app.ui.kit.Kit

/**
 * Forge's muscle map in Tarani's style: a black body with yellow muscles, the worked ones in orange
 * and the helpers in salmon. Used for an exercise's muscles, a workout's heat map and recovery.
 */
class MuscleMapView(context: Context) : View(context) {

    enum class Side { FRONT, BACK, BOTH, AUTO }

    var side: Side = Side.BOTH
        set(v) { field = v; invalidate() }

    /** The part of the 200 x 420 figure to show; null for all of it. */
    var crop: RectF? = null
        set(v) { field = v; invalidate() }

    private var fills: Map<String, Int> = emptyMap()

    /** Light [main] muscles in orange and [also] in salmon. */
    fun show(main: Set<String>, also: Set<String> = emptySet()) {
        fills = also.associateWith { ALSO } + main.associateWith { MAIN }
        invalidate()
    }

    /** Heat map: 0..1 per muscle, from pale peach (a little) to orange (the most). */
    fun heat(levels: Map<String, Float>) {
        fills = levels.filterValues { it > 0f }.mapValues { (_, t) -> ColorUtils.blendARGB(COOL, MAIN, t.coerceIn(0f, 1f)) }
        invalidate()
    }

    /** Any colour per muscle (recovery: orange, salmon, green). */
    fun colors(map: Map<String, Int>) {
        fills = map
        invalidate()
    }

    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BODY }
    private val baseEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 3f; color = BODY; strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.6f; color = BODY; strokeJoin = Paint.Join.ROUND
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val sides = when (side) {
            Side.BOTH -> listOf(true, false)
            Side.FRONT -> listOf(true)
            Side.BACK -> listOf(false)
            Side.AUTO -> listOf(prefersFront())
        }
        val box = crop ?: RectF(0f, 0f, MuscleShapes.WIDTH, MuscleShapes.HEIGHT)
        val gap = if (sides.size > 1) box.width() * 0.08f else 0f
        val totalW = box.width() * sides.size + gap * (sides.size - 1)
        val pad = Kit.dpf(context, 2f)
        val scale = minOf((width - pad * 2) / totalW, (height - pad * 2) / box.height())
        if (scale <= 0f) return
        val left = (width - totalW * scale) / 2f
        val top = (height - box.height() * scale) / 2f
        sides.forEachIndexed { i, front ->
            canvas.save()
            canvas.translate(left + i * (box.width() + gap) * scale, top)
            canvas.clipRect(0f, 0f, box.width() * scale, box.height() * scale)
            canvas.scale(scale, scale)
            canvas.translate(-box.left, -box.top)
            drawFigure(canvas, front)
            canvas.restore()
        }
    }

    private fun drawFigure(canvas: Canvas, front: Boolean) {
        val s = shapes()
        s.base.forEach {
            canvas.drawPath(it, basePaint)
            canvas.drawPath(it, baseEdge)
        }
        fillPaint.color = IDLE
        (if (front) s.frontDetails else emptyList()).forEach {
            canvas.drawPath(it.path, fillPaint)
            canvas.drawPath(it.path, edgePaint)
        }
        val regions = if (front) s.front else s.back
        regions.forEach { (name, parts) ->
            fillPaint.color = fills[name] ?: IDLE
            parts.forEach { part ->
                canvas.drawPath(part.path, fillPaint)
                canvas.drawPath(part.path, edgePaint)
            }
        }
    }

    /** For AUTO: the side where the lit muscles show most. */
    private fun prefersFront(): Boolean {
        val s = shapes()
        fun area(map: Map<String, List<Part>>) = fills.keys.sumOf { k -> map[k].orEmpty().sumOf { (it.bounds.width() * it.bounds.height()).toDouble() } }
        return area(s.front) >= area(s.back)
    }

    class Part(val path: Path, val bounds: RectF)

    class Shapes(
        val base: List<Path>,
        val frontDetails: List<Part>,
        val front: Map<String, List<Part>>,
        val back: Map<String, List<Part>>
    )

    companion object {
        const val MAIN = 0xFFFE640A.toInt()
        const val ALSO = 0xFFFF8564.toInt()
        const val IDLE = 0xFFFFC857.toInt()
        private const val COOL = 0xFFFFB592.toInt()
        private const val BODY = 0xFF000000.toInt()

        /** Upper body, legs and so on, for close-ups of one group. */
        val UPPER = RectF(14f, 40f, 186f, 246f)
        val ARMS = RectF(14f, 60f, 186f, 282f)
        val TRUNK = RectF(30f, 96f, 170f, 290f)
        val HIPS = RectF(16f, 186f, 184f, 352f)
        val THIGHS = RectF(16f, 200f, 184f, 362f)
        val LOWER_LEGS = RectF(46f, 300f, 154f, 418f)
        val NECK = RectF(46f, 0f, 154f, 140f)

        /** The crop that suits a muscle group. */
        fun cropFor(group: String): RectF? = when (group) {
            "Chest", "Shoulders", "Biceps", "Triceps", "Back", "Traps", "Abs" -> UPPER
            "Forearms" -> ARMS
            "Lower back" -> TRUNK
            "Glutes", "Hips" -> HIPS
            "Quads", "Hamstrings" -> THIGHS
            "Calves" -> LOWER_LEGS
            "Neck" -> NECK
            else -> null
        }

        @Volatile
        private var cached: Shapes? = null

        fun shapes(): Shapes = cached ?: synchronized(this) {
            cached ?: build().also { cached = it }
        }

        private fun path(d: String): Path = PathParser.createPathFromPathData(d)

        private fun part(d: String): Part {
            val p = path(d)
            val b = RectF().also { @Suppress("DEPRECATION") p.computeBounds(it, true) }
            return Part(p, b)
        }

        private fun build() = Shapes(
            base = MuscleShapes.BASE.map { path(it) },
            frontDetails = MuscleShapes.FRONT_DETAILS.map { part(it) },
            front = MuscleShapes.FRONT.mapValues { (_, v) -> v.map { part(it) } },
            back = MuscleShapes.BACK.mapValues { (_, v) -> v.map { part(it) } }
        )
    }
}
