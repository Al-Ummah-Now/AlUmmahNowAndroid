package net.alummahnow.widgets

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.DisplayMetrics
import androidx.compose.ui.geometry.Size
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import net.alummahnow.design.components.showsWhole

/**
 * What a widget cannot say with views: its ground, the charts, the bars, the pictures. All sizes are in dp and the
 * pictures are made for the screen's [density]. [rtl] mirrors them: in Arabic the days run from the right.
 */
class WidgetDrawing(private val palette: WidgetPalette, private val density: Float, private val rtl: Boolean) {
    private fun canvas(width: Float, height: Float, draw: Canvas.(Float, Float) -> Unit): Bitmap {
        val w = (width * density).roundToInt().coerceAtLeast(1)
        val h = (height * density).roundToInt().coerceAtLeast(1)
        return createBitmap(w, h).also { picture ->
            // A view as large as its picture reads the size from this.
            picture.density = (density * DisplayMetrics.DENSITY_DEFAULT).roundToInt()
            Canvas(picture).also { it.scale(density, density) }.draw(w / density, h / density)
        }
    }

    private fun mirrored(area: RectF, width: Float): RectF =
        if (rtl) RectF(width - area.right, area.top, width - area.left, area.bottom) else area

    private fun paint(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    /** From [colors]' first at [top] to its last at [bottom]. */
    private fun shade(top: Float, bottom: Float, colors: IntArray, stops: FloatArray? = null) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, top, 0f, bottom, colors, stops, Shader.TileMode.CLAMP)
    }

    private fun dashed(color: Int, width: Float, on: Float, off: Float) = stroke(color, width).apply {
        pathEffect = DashPathEffect(floatArrayOf(on, off), 0f)
    }

    private fun averageLine(dark: Boolean) = dashed(WidgetPalette.alpha(palette.of(dark).textPrimary.argb, 165), 1.3f, on = 5f, off = 5f)

    private fun stroke(color: Int, width: Float) = paint(color).apply {
        style = Paint.Style.STROKE
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    /** The card: night deepening to its foot, with the lantern's light from the corner its name is in. Small, and stretched. */
    fun ground(dark: Boolean): Bitmap = createBitmap(GROUND, GROUND).also { picture ->
        val c = palette.of(dark)
        val side = GROUND.toFloat()
        val lamp = if (rtl) side else 0f
        Canvas(picture).apply {
            val foot = if (dark) c.background.argb else WidgetPalette.mix(c.surface.argb, c.heroStart.argb, LIGHT_FOOT)
            drawPaint(shade(0f, side, intArrayOf(c.surface.argb, foot)))
            drawPaint(
                Paint().apply {
                    shader = RadialGradient(
                        lamp,
                        0f,
                        side * LAMP_REACH,
                        WidgetPalette.alpha(c.accent.argb, if (dark) 44 else 30),
                        WidgetPalette.alpha(c.accent.argb, 0),
                        Shader.TileMode.CLAMP
                    )
                }
            )
        }
    }

    /** The gold edge along the top that fades into the outline, as on the app's cards. */
    fun edge(dark: Boolean): Bitmap = createBitmap(1, GROUND).also { picture ->
        val c = palette.of(dark)
        fun on(color: Int, part: Float) = WidgetPalette.mix(c.surface.argb, color, part)
        val colors = if (dark) {
            intArrayOf(on(c.accent.argb, 0.75f), on(c.motif.argb, 0.3f), on(c.textMuted.argb, 0.2f))
        } else {
            intArrayOf(c.motif.argb, on(c.motif.argb, 0.5f), on(c.outline.argb, 0.35f))
        }
        Canvas(picture).drawPaint(shade(0f, GROUND.toFloat(), colors, floatArrayOf(0f, 0.35f, 1f)))
    }

    /** Light on the top of a bar, its own colour at the foot: what gives it body. */
    private fun lit(dark: Boolean): IntArray {
        val c = palette.of(dark)
        return if (dark) {
            intArrayOf(c.primaryHover.argb, WidgetPalette.mix(c.primary.argb, c.surface.argb, 0.3f))
        } else {
            intArrayOf(c.primary.argb, WidgetPalette.mix(c.primary.argb, c.primaryEdge.argb, 0.6f))
        }
    }

    /** A track that is all of the views, and the part of them this row has. */
    fun bar(share: Double, width: Float, dark: Boolean, alert: Boolean = false): Bitmap = canvas(width, BAR) { w, h ->
        val radius = h / 2
        drawRoundRect(RectF(0f, 0f, w, h), radius, radius, paint(WidgetPalette.alpha(palette.of(dark).outline.argb, if (dark) 72 else 60)))
        if (share <= 0) return@canvas
        val filled = mirrored(RectF(0f, 0f, max(h, w * min(1.0, share).toFloat()), h), w)
        drawRoundRect(filled, radius, radius, if (alert) paint(palette.ink(WidgetInk.BAD, dark)) else shade(0f, h, lit(dark)))
    }

    /** The days. [head] is the room kept above the highest one for its figure. */
    fun chart(chart: WidgetFace.Chart, width: Float, height: Float, head: Float, dark: Boolean): Bitmap = canvas(width, height) { w, h ->
        val area = RectF(0f, head, w, h - 1)
        if (chart.strip.isNotEmpty()) return@canvas strip(area, chart.strip, dark)
        val c = palette.of(dark)
        val most = max(1.0, max(chart.values.max(), chart.before?.max() ?: 0.0))
        if (chart.top != null) {
            // The busiest day's height; its figure stands on this line.
            drawLine(0f, area.top, w, area.top, dashed(WidgetPalette.alpha(c.outline.argb, 110), 1f, on = 2f, off = 4f))
        }
        drawLine(0f, area.bottom, w, area.bottom, stroke(WidgetPalette.alpha(c.outline.argb, if (dark) 90 else 100), 1f))
        if (chart.bars) bars(area, chart, most, dark) else curve(area, chart, most, dark)
        chart.before?.takeIf { it.size > 2 }?.let { drawPath(before(area, it, most, chart.bars), dots(dark)) }
        val average = chart.average
        if (average != null && average > 0) {
            val y = area.bottom - (area.height() - TOP_ROOM) * (average / most).toFloat()
            drawLine(0f, y, w, y, averageLine(dark))
        }
    }

    /** A mark a day: how it went, or a faint one where nothing was measured. */
    private fun Canvas.strip(area: RectF, days: List<Double?>, dark: Boolean) {
        val step = area.width() / days.size
        val gap = (step * 0.28f).coerceIn(0.8f, 3f)
        days.forEachIndexed { i, day ->
            val color = when {
                day == null -> WidgetPalette.alpha(palette.of(dark).outline.argb, if (dark) 90 else 80)
                day < WHOLE_DAY -> palette.ink(WidgetInk.BAD, dark)
                else -> palette.ink(WidgetInk.GOOD, dark)
            }
            val mark = mirrored(RectF(i * step + gap / 2, area.top, (i + 1) * step - gap / 2, area.bottom), area.width())
            drawRoundRect(mark, 1.5f, 1.5f, paint(color))
        }
    }

    private fun dots(dark: Boolean) =
        dashed(WidgetPalette.alpha(palette.of(dark).textPrimary.argb, if (dark) 205 else 180), 1.7f, on = 0.5f, off = 4.5f)

    /** The mark beside the words that name the average's or the previous period's line. */
    fun key(average: Boolean, dark: Boolean): Bitmap = canvas(KEY_WIDTH, KEY_HEIGHT) { w, h ->
        drawLine(1f, h / 2, w - 1, h / 2, if (average) averageLine(dark) else dots(dark))
    }

    private fun x(area: RectF, at: Float): Float = if (rtl) area.right - at else area.left + at

    private fun Canvas.bars(area: RectF, chart: WidgetFace.Chart, most: Double, dark: Boolean) {
        val c = palette.of(dark)
        val step = area.width() / chart.values.size
        val gap = (step * 0.28f).coerceIn(1f, 8f)
        val body = shade(area.top, area.bottom, lit(dark))
        chart.values.forEachIndexed { i, value ->
            val from = x(area, i * step + gap / 2)
            val to = x(area, (i + 1) * step - gap / 2)
            val tall = if (value > 0) max(2f, (area.height() - TOP_ROOM) * (value / most).toFloat()) else 0f
            if (tall <= 0f) return@forEachIndexed
            val radius = min((step - gap) / 2, 4f)
            val bar = RectF(min(from, to), area.bottom - tall, max(from, to), area.bottom)
            if (chart.unfinished && i == chart.values.lastIndex) {
                // Today is not over: an open bar with a little light in it.
                bar.inset(0.75f, 0.75f)
                drawPath(rounded(bar, radius), paint(WidgetPalette.alpha(c.primary.argb, if (dark) 56 else 72)))
                drawPath(rounded(bar, radius), stroke(if (dark) c.primaryHover.argb else c.primaryEdge.argb, 1.5f))
            } else {
                drawPath(rounded(bar, radius), body)
            }
        }
    }

    private fun rounded(bar: RectF, radius: Float) = Path().apply {
        val r = min(radius, bar.height())
        addRoundRect(bar, floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f), Path.Direction.CW)
    }

    private fun Canvas.curve(area: RectF, chart: WidgetFace.Chart, most: Double, dark: Boolean) {
        val c = palette.of(dark)
        val ink = if (dark) c.primaryHover.argb else c.primaryEdge.argb
        // Room at the end for the light around the last day.
        val wide = area.width() - LAMP
        val points = chart.values.mapIndexed { i, v ->
            x(area, wide * i / (chart.values.size - 1)) to area.bottom - 2 - (area.height() - TOP_ROOM) * (v / most).toFloat()
        }
        val full = if (chart.unfinished && points.size > 2) points.dropLast(1) else points
        val line = smooth(full)
        val under = Path(line).apply {
            lineTo(full.last().first, area.bottom)
            lineTo(full.first().first, area.bottom)
            close()
        }
        val tint = c.primary.argb
        drawPath(
            under,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f,
                    full.minOf { it.second },
                    0f,
                    area.bottom,
                    intArrayOf(WidgetPalette.alpha(tint, 130), WidgetPalette.alpha(tint, 38), WidgetPalette.alpha(tint, 0)),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
        )
        if (dark) drawPath(line, stroke(WidgetPalette.alpha(ink, 50), 6f))
        drawPath(line, stroke(ink, 2.2f))
        val (lastX, lastY) = points.last()
        if (full.size < points.size) {
            val way = stroke(ink, 2.2f).apply { pathEffect = DashPathEffect(floatArrayOf(0.5f, 5f), 0f) }
            drawLine(full.last().first, full.last().second, lastX, lastY, way)
        }
        drawCircle(lastX, lastY, LAMP, paint(WidgetPalette.alpha(ink, 60)))
        drawCircle(lastX, lastY, 3f, paint(ink))
    }

    private fun before(area: RectF, values: List<Double>, most: Double, bars: Boolean): Path {
        val step = if (bars) area.width() / values.size else (area.width() - LAMP) / (values.size - 1)
        val first = if (bars) step / 2 else 0f
        val tall = area.height() - TOP_ROOM
        return smooth(values.mapIndexed { i, v -> x(area, first + i * step) to area.bottom - 2 - tall * (v / most).toFloat() })
    }

    /** A line through [points] that never rises above or falls below its neighbours. */
    private fun smooth(points: List<Pair<Float, Float>>) = Path().apply {
        moveTo(points[0].first, points[0].second)
        for (i in 1 until points.size) {
            val (fromX, fromY) = points[i - 1]
            val (toX, toY) = points[i]
            val middle = (fromX + toX) / 2
            cubicTo(middle, fromY, middle, toY, toX, toY)
        }
    }

    /**
     * A video's picture, never stretched, or an empty frame to put a sign on. A picture of another shape (a tall one) is
     * shown whole over a dark, soft copy of itself, as on the videos' cards in the apps.
     */
    fun thumb(picture: Bitmap?, width: Float, height: Float, dark: Boolean): Bitmap = canvas(width, height) { w, h ->
        val c = palette.of(dark)
        val area = RectF(0.5f, 0.5f, w - 0.5f, h - 0.5f)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (picture == null) {
            fill.color = if (dark) c.surfaceRaised.argb else WidgetPalette.mix(c.surface.argb, c.outline.argb, 0.18f)
        } else {
            fill.shader = filled(picture, w, h)
        }
        if (picture != null && showsWhole(Size(picture.width.toFloat(), picture.height.toFloat()), Size(w, h))) {
            val small = picture.scale(BACKDROP_PX, (BACKDROP_PX * picture.height / picture.width).coerceAtLeast(1))
            fill.shader = filled(small, w, h)
            drawRoundRect(area, THUMB_RADIUS, THUMB_RADIUS, fill)
            drawRoundRect(area, THUMB_RADIUS, THUMB_RADIUS, paint(WidgetPalette.alpha(Color.BLACK, BACKDROP_SHADE)))
            val ratio = min(w / picture.width, h / picture.height)
            val wide = picture.width * ratio
            val tall = picture.height * ratio
            val whole = RectF((w - wide) / 2, (h - tall) / 2, (w + wide) / 2, (h + tall) / 2)
            drawBitmap(picture, null, whole, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        } else {
            drawRoundRect(area, THUMB_RADIUS, THUMB_RADIUS, fill)
        }
        drawRoundRect(area, THUMB_RADIUS, THUMB_RADIUS, stroke(WidgetPalette.alpha(if (dark) c.motif.argb else c.outline.argb, 80), 1f))
    }

    /** The channel's round logo; its [initial] on gold until it is there, as in the app. */
    fun logo(picture: Bitmap?, initial: String, side: Float, dark: Boolean): Bitmap = canvas(side, side) { w, h ->
        val c = palette.of(dark)
        val night = palette.of(true)
        val radius = w / 2 - 1
        val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        fill.shader = if (picture == null) {
            LinearGradient(0f, 0f, 0f, h, night.primaryHover.argb, night.primary.argb, Shader.TileMode.CLAMP)
        } else {
            filled(picture, w, h)
        }
        drawCircle(w / 2, h / 2, radius, fill)
        if (picture == null) {
            val ink = paint(night.onPrimary.argb).apply {
                textAlign = Paint.Align.CENTER
                textSize = side * 0.46f
                isFakeBoldText = true
            }
            drawText(initial, w / 2, h / 2 - (ink.ascent() + ink.descent()) / 2, ink)
        }
        drawCircle(w / 2, h / 2, radius, stroke(WidgetPalette.alpha(c.motif.argb, if (dark) 150 else 200), 1.2f))
    }

    private fun filled(picture: Bitmap, w: Float, h: Float): Shader =
        BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            val ratio = max(w / picture.width, h / picture.height)
            setLocalMatrix(
                Matrix().apply {
                    setScale(ratio, ratio)
                    postTranslate((w - picture.width * ratio) / 2, (h - picture.height * ratio) / 2)
                }
            )
        }

    /** Where the figures will be, while they are on their way. */
    fun skeleton(width: Float, height: Float, dark: Boolean): Bitmap = canvas(width, height) { w, h ->
        val ink = paint(WidgetPalette.alpha(palette.of(dark).outline.argb, if (dark) 60 else 48))
        val rows = listOf(0.42f to 0.26f, 0.62f to 0.11f, 1f to 0.36f)
        var top = 0f
        val gap = h * 0.09f
        rows.forEach { (wide, tall) ->
            val area = mirrored(RectF(0f, top, w * wide, top + h * tall), w)
            drawRoundRect(area, 8f, 8f, ink)
            top += h * tall + gap
        }
    }

    companion object {
        const val BAR = 7f
        const val KEY_WIDTH = 17f
        const val KEY_HEIGHT = 8f

        /** A day with less than this up is not a whole one. */
        const val WHOLE_DAY = 0.99
        private const val GROUND = 64
        private const val LAMP_REACH = 0.8f
        private const val LIGHT_FOOT = 0.45f
        private const val TOP_ROOM = 4f
        private const val LAMP = 6f
        private const val THUMB_RADIUS = 8f
        private const val BACKDROP_PX = 12
        private const val BACKDROP_SHADE = 128
    }
}
