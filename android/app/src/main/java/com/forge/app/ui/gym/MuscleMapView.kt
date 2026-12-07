package com.forge.app.ui.gym

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.PathParser
import com.forge.app.gym.MuscleShapes
import com.forge.app.ui.kit.Kit

/**
 * Forge's muscle map (drawn in scripts/musclemap.py): a body front and back where any muscle can be
 * lit. Used for the muscle tiles in Explore, an exercise's muscles, a workout's heat map and recovery.
 */
class MuscleMapView(context: Context) : View(context) {

    enum class Side { FRONT, BACK, BOTH, AUTO }

    var side: Side = Side.BOTH
        set(v) { field = v; invalidate() }

    /** The part of the 200 x 420 figure to show; null for all of it. */
    var crop: RectF? = null
        set(v) { field = v; invalidate() }

    private var fills: Map<String, Int> = emptyMap()

    /** Light [main] muscles in red and [also] in dark red. */
    fun show(main: Set<String>, also: Set<String> = emptySet()) {
        fills = also.associateWith { ALSO } + main.associateWith { MAIN }
        invalidate()
    }

    /** Heat map: 0..1 per muscle, from dark red (a little) to bright red (the most). */
    fun heat(levels: Map<String, Float>) {
        fills = levels.filterValues { it > 0f }.mapValues { (_, t) -> ColorUtils.blendARGB(COOL, MAIN, t.coerceIn(0f, 1f)) }
        invalidate()
    }

    /** Any colour per muscle (recovery: red, amber, green). */
    fun colors(map: Map<String, Int>) {
        fills = map
        invalidate()
    }

    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BODY }
    private val detailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF303030.toInt() }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1f; color = 0xFF1B1B1B.toInt(); strokeJoin = Paint.Join.ROUND
    }
    private val fibrePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 0.7f; strokeCap = Paint.Cap.ROUND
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
        s.base.forEach { canvas.drawPath(it, basePaint) }
        (if (front) s.frontDetails else emptyList()).forEach {
            canvas.drawPath(it.path, detailPaint)
            canvas.drawPath(it.path, edgePaint)
        }
        val regions = if (front) s.front else s.back
        regions.forEach { (name, parts) ->
            val lit = fills[name]
            parts.forEach { part ->
                if (lit == null) {
                    fillPaint.shader = part.muscle
                } else {
                    fillPaint.shader = null
                    fillPaint.color = lit
                }
                canvas.drawPath(part.path, fillPaint)
                if (lit != null) {
                    shadePaint.shader = part.shade
                    canvas.drawPath(part.path, shadePaint)
                }
                canvas.drawPath(part.path, edgePaint)
            }
        }
        val fibres = if (front) s.frontFibres else s.backFibres
        fibres.forEach { (name, lines) ->
            val clip = s.union(front, name) ?: return@forEach
            val lit = fills[name]
            fibrePaint.color = if (lit != null) ColorUtils.setAlphaComponent(ColorUtils.blendARGB(lit, Color.WHITE, 0.45f), 110)
            else 0x734A4A4A
            canvas.save()
            canvas.clipPath(clip)
            lines.forEach { canvas.drawPath(it, fibrePaint) }
            canvas.restore()
        }
    }

    /** For AUTO: the side where the lit muscles show most. */
    private fun prefersFront(): Boolean {
        val s = shapes()
        fun area(map: Map<String, List<Part>>) = fills.keys.sumOf { k -> map[k].orEmpty().sumOf { (it.bounds.width() * it.bounds.height()).toDouble() } }
        return area(s.front) >= area(s.back)
    }

    class Part(val path: Path, val bounds: RectF, val muscle: Shader, val shade: Shader)

    class Shapes(
        val base: List<Path>,
        val frontDetails: List<Part>,
        val front: Map<String, List<Part>>,
        val back: Map<String, List<Part>>,
        val frontFibres: Map<String, List<Path>>,
        val backFibres: Map<String, List<Path>>
    ) {
        private val unions = HashMap<String, Path>()
        fun union(front: Boolean, name: String): Path? {
            val key = (if (front) "f:" else "b:") + name
            unions[key]?.let { return it }
            val parts = (if (front) this.front else back)[name] ?: return null
            val p = Path()
            parts.forEach { p.addPath(it.path) }
            unions[key] = p
            return p
        }
    }

    companion object {
        const val MAIN = 0xFFE53935.toInt()
        const val ALSO = 0xFF8E2A26.toInt()
        private const val COOL = 0xFF5E2421.toInt()
        private const val BODY = 0xFF262626.toInt()

        /** Upper body, legs and so on, for the muscle tiles. */
        val UPPER = RectF(14f, 40f, 186f, 246f)
        val ARMS = RectF(14f, 60f, 186f, 282f)
        val TRUNK = RectF(30f, 96f, 170f, 290f)
        val HIPS = RectF(34f, 188f, 166f, 346f)
        val THIGHS = RectF(38f, 214f, 162f, 350f)
        val LOWER_LEGS = RectF(46f, 300f, 154f, 418f)
        val NECK = RectF(46f, 0f, 154f, 140f)

        /** The crop that suits a muscle group's tile. */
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
            val muscle = LinearGradient(b.left, b.top, b.left + b.width() * 0.3f, b.bottom,
                0xFF454545.toInt(), 0xFF333333.toInt(), Shader.TileMode.CLAMP)
            val shade = LinearGradient(b.left, b.top, b.left + b.width() * 0.3f, b.bottom,
                0x24FFFFFF, 0x2E000000, Shader.TileMode.CLAMP)
            return Part(p, b, muscle, shade)
        }

        private fun build() = Shapes(
            base = MuscleShapes.BASE.map { path(it) },
            frontDetails = MuscleShapes.FRONT_DETAILS.map { part(it) },
            front = MuscleShapes.FRONT.mapValues { (_, v) -> v.map { part(it) } },
            back = MuscleShapes.BACK.mapValues { (_, v) -> v.map { part(it) } },
            frontFibres = MuscleShapes.FRONT_FIBRES.mapValues { (_, v) -> v.map { path(it) } },
            backFibres = MuscleShapes.BACK_FIBRES.mapValues { (_, v) -> v.map { path(it) } }
        )
    }
}
