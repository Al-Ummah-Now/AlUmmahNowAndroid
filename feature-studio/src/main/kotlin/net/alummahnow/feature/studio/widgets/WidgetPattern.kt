package net.alummahnow.feature.studio.widgets

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.DisplayMetrics
import androidx.core.graphics.createBitmap
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The ornament in a widget's far top corner: eight-pointed stars held by interlaced bands (polygons in contact on octagons
 * and squares, contact angle 67.5 degrees), fading out towards the name and the number.
 *
 * It is a picture of alpha alone, a byte for each pixel: the view tints it with the theme's motif, so one picture serves dark
 * and light. A vector drawable has no way to stroke an outline, nor to know where this widget's words are.
 *
 * @param density pixels for each dp
 */
internal class WidgetPattern(private val density: Float, private val rtl: Boolean) {
    /**
     * For a card of [width] by [height] dp. [words] are where its texts are, measured from the far top corner: the pattern is
     * quieter behind them. [corner] rounds the picture's own corners, for a launcher that does not cut the card's.
     *
     * The picture goes down to where the pattern has faded, not to the card's end: a launcher may give more or less height
     * than it said, and the view crops what is too much.
     */
    fun of(width: Float, height: Float, small: Boolean, words: List<RectF>, corner: Float = 0f): Bitmap {
        val reach = if (small) width * SMALL_REACH else min(width * REACH, MOST_REACH)
        val side = ceil(reach * density).toInt()
        val picture = createBitmap(side, side, Bitmap.Config.ALPHA_8)
        // The view reads its size in dp from this.
        picture.density = (density * DisplayMetrics.DENSITY_DEFAULT).roundToInt()
        val period = if (small) SMALL_PERIOD else PERIOD
        val quiet = paint(QUIET, PorterDuff.Mode.DST_OUT).apply { maskFilter = BlurMaskFilter(SOFT, BlurMaskFilter.Blur.NORMAL) }
        Canvas(picture).apply {
            // Everything is drawn from the far corner, at 0, 0, towards the name: turned round where the far side is the right.
            if (!rtl) scale(-1f, 1f, picture.width / 2f, 0f)
            scale(this@WidgetPattern.density, this@WidgetPattern.density)
            // Two fine lines beside each other: one stroke of all the bands and its middle taken out, so they open where they cross.
            val bands = bands(reach, period)
            drawPath(bands, band(paint(LINES), period * BAND))
            drawPath(bands, band(paint(1f, PorterDuff.Mode.CLEAR), period * BAND - 2 * LINE))
            drawPath(stars(reach, period), paint(STARS))
            drawRect(0f, 0f, reach + 1, reach + 1, fade(reach))
            // It softens outside the words: what is right behind them is as quiet as the rest.
            words.forEach { drawRoundRect(it.left - SOFT, it.top - SOFT, it.right + SOFT, it.bottom + SOFT, SOFT, SOFT, quiet) }
            if (corner > 0) drawPath(outside(corner, height), paint(1f, PorterDuff.Mode.CLEAR))
        }
        return picture
    }

    private fun paint(alpha: Float, mode: PorterDuff.Mode? = null) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb((alpha * 255).roundToInt(), 255, 255, 255)
        xfermode = mode?.let(::PorterDuffXfermode)
    }

    private fun fade(reach: Float) = paint(1f, PorterDuff.Mode.DST_IN).apply {
        val colors = intArrayOf(Color.WHITE, Color.argb((FADED * 255).roundToInt(), 255, 255, 255), Color.TRANSPARENT)
        shader = RadialGradient(0f, 0f, reach, colors, floatArrayOf(0f, FADED_AT, 1f), Shader.TileMode.CLAMP)
    }

    /** Each star of the grid that can be seen, by its centre. */
    private inline fun each(reach: Float, period: Float, draw: (x: Float, y: Float) -> Unit) {
        var y = period * FIRST_Y - period
        while (y < reach + period) {
            var x = period * FIRST_X - period
            while (x < reach + period) {
                draw(x, y)
                x += period
            }
            y += period
        }
    }

    private fun stars(reach: Float, period: Float) = Path().apply {
        each(reach, period) { x, y ->
            moveTo(x + STAR[0] * period, y + STAR[1] * period)
            for (i in 2 until STAR.size step 2) lineTo(x + STAR[i] * period, y + STAR[i + 1] * period)
            close()
        }
    }

    private fun bands(reach: Float, period: Float) = Path().apply {
        each(reach, period) { x, y ->
            for (i in BANDS.indices step 4) {
                moveTo(x + BANDS[i] * period, y + BANDS[i + 1] * period)
                lineTo(x + BANDS[i + 2] * period, y + BANDS[i + 3] * period)
            }
        }
    }

    private fun band(paint: Paint, width: Float) = paint.apply {
        style = Paint.Style.STROKE
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    /** What the card's two far corners leave out. */
    private fun outside(corner: Float, height: Float) = Path().apply {
        moveTo(0f, 0f)
        lineTo(corner, 0f)
        arcTo(RectF(0f, 0f, 2 * corner, 2 * corner), 270f, -90f)
        close()
        moveTo(0f, height)
        lineTo(corner, height)
        arcTo(RectF(0f, height - 2 * corner, 2 * corner, height), 90f, 90f)
        close()
    }

    private companion object {
        /** From one star to the next, in dp. */
        const val PERIOD = 80f
        const val SMALL_PERIOD = 64f

        /** The first star's centre, in periods from the far side and from the top. */
        const val FIRST_X = 0.423f
        const val FIRST_Y = 0.385f

        /** A band's width in periods, and that of the line on each side of it in dp. */
        const val BAND = 0.0442f
        const val LINE = 0.7f

        /** How far it is seen, in parts of the card's width. */
        const val REACH = 0.674f
        const val SMALL_REACH = 0.9f
        const val MOST_REACH = 300f
        const val FADED = 0.7f
        const val FADED_AT = 0.45f

        const val LINES = 0.6f
        const val STARS = 0.1f

        /** What is taken away behind words, and how softly that begins, in dp. */
        const val QUIET = 0.76f
        const val SOFT = 6f

        /** One period of the grid around a star's centre, in periods: x and y of a band's one end, then of its other. */
        val BANDS = floatArrayOf(
            0.5f, 0f, 0.07322f, 0.17678f, 0.5f, 0f, 0.07322f, -0.17678f,
            0.35355f, 0.35355f, -0.07322f, 0.17678f, 0.35355f, 0.35355f, 0.17678f, -0.07322f,
            0f, 0.5f, -0.17678f, 0.07322f, 0f, 0.5f, 0.17678f, 0.07322f,
            -0.35355f, 0.35355f, -0.17678f, -0.07322f, -0.35355f, 0.35355f, 0.07322f, 0.17678f,
            -0.5f, 0f, -0.07322f, -0.17678f, -0.5f, 0f, -0.07322f, 0.17678f,
            -0.35355f, -0.35355f, 0.07322f, -0.17678f, -0.35355f, -0.35355f, -0.17678f, 0.07322f,
            0f, -0.5f, 0.17678f, -0.07322f, 0f, -0.5f, -0.17678f, -0.07322f,
            0.35355f, -0.35355f, 0.17678f, 0.07322f, 0.35355f, -0.35355f, -0.07322f, -0.17678f,
            0.64645f, 0.64645f, 0.5f, 0.58579f, 0.64645f, 0.64645f, 0.58579f, 0.5f,
            0.35355f, 0.64645f, 0.41421f, 0.5f, 0.35355f, 0.64645f, 0.5f, 0.58579f,
            0.35355f, 0.35355f, 0.5f, 0.41421f, 0.35355f, 0.35355f, 0.41421f, 0.5f,
            0.64645f, 0.35355f, 0.58579f, 0.5f, 0.64645f, 0.35355f, 0.5f, 0.41421f
        )

        /** The star's outline: x and y of each corner. */
        val STAR = floatArrayOf(
            0.5f, 0f, 0.25f, 0.10355f, 0.35355f, 0.35355f, 0.10355f, 0.25f,
            0f, 0.5f, -0.10355f, 0.25f, -0.35355f, 0.35355f, -0.25f, 0.10355f,
            -0.5f, 0f, -0.25f, -0.10355f, -0.35355f, -0.35355f, -0.10355f, -0.25f,
            0f, -0.5f, 0.10355f, -0.25f, 0.35355f, -0.35355f, 0.25f, -0.10355f
        )
    }
}
