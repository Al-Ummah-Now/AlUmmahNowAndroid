package net.alummahnow.feature.studio.widgets

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.core.graphics.createBitmap
import androidx.core.view.children
import androidx.test.core.app.ApplicationProvider
import kotlin.math.roundToInt
import net.alummahnow.fanous.FanousThemeId
import net.alummahnow.feature.studio.Lang
import org.robolectric.RuntimeEnvironment

/** A place on a home screen, in dp: a 4-column phone's cells, a taller phone's, and a tablet's. */
internal enum class Place(val width: Float, val height: Float) {
    SMALL(168f, 176f),
    MEDIUM(352f, 176f),
    LARGE(352f, 376f),
    TALL_SMALL(172f, 223f),
    TALL_MEDIUM(360f, 223f),
    NARROW(140f, 118f),
    FLAT(300f, 110f),
    WIDE(480f, 400f)
}

/** Draws widgets as the launcher does: the RemoteViews are applied to real views, measured, laid out and drawn. */
internal object WidgetShots {
    /** A context in [lang], [dark] or light, with [fontScale]; as wide as a phone. */
    fun context(lang: Lang, dark: Boolean, fontScale: Float = 1f): Context {
        RuntimeEnvironment.setQualifiers("${lang.qualifier}-w411dp-h891dp-port-${if (dark) "night" else "notnight"}-xhdpi")
        RuntimeEnvironment.setFontScale(fontScale)
        return ApplicationProvider.getApplicationContext<Application>()
    }

    val pictures = WidgetPictures { url -> url?.let(::picture) }

    /** A flat scene in two colours, a different one for each address: no picture of a person or a place. */
    private fun picture(url: String): Bitmap {
        val logo = url.startsWith("logo:")
        val hue = (url.hashCode().mod(12)) * 30f
        val picture = createBitmap(if (logo) 96 else 320, if (logo) 96 else 180)
        val w = picture.width.toFloat()
        val h = picture.height.toFloat()
        Canvas(picture).apply {
            drawPaint(
                Paint().apply {
                    val from = Color.HSVToColor(floatArrayOf(hue, 0.45f, 0.75f))
                    val to = Color.HSVToColor(floatArrayOf(hue + 25, 0.5f, 0.35f))
                    shader = LinearGradient(0f, 0f, 0f, h, from, to, Shader.TileMode.CLAMP)
                }
            )
            val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(90, 255, 255, 255) }
            drawCircle(w * 0.7f, h * 0.35f, h * 0.16f, ink)
            drawRect(0f, h * 0.72f, w, h, ink)
        }
        return picture
    }

    fun views(context: Context, face: WidgetFace, width: Float, height: Float): RemoteViews =
        WidgetViews(context, WidgetPalette(FanousThemeId.FAWANEES.tokens), pictures).of(face, width, height)

    /** The widget itself, applied and laid out at its size in dp. A launcher may give it less than it said: [given]. */
    fun view(context: Context, face: WidgetFace, width: Float, height: Float, given: Float = height): View {
        val density = context.resources.displayMetrics.density
        val parent = FrameLayout(context)
        val view = views(context, face, width, height).apply(context, parent)
        parent.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        val w = View.MeasureSpec.makeMeasureSpec((width * density).roundToInt(), View.MeasureSpec.EXACTLY)
        val h = View.MeasureSpec.makeMeasureSpec((given * density).roundToInt(), View.MeasureSpec.EXACTLY)
        parent.measure(w, h)
        parent.layout(0, 0, parent.measuredWidth, parent.measuredHeight)
        return parent
    }

    /** Several widgets on one picture, each at its own place, over a plain wall. */
    fun sheet(context: Context, dark: Boolean, wide: Float, widgets: List<Pair<WidgetFace, Place>>): Bitmap {
        val density = context.resources.displayMetrics.density
        val spots = mutableListOf<Triple<View, Float, Float>>()
        var x = GAP
        var y = GAP
        var row = 0f
        widgets.forEach { (face, place) ->
            if (x > GAP && x + place.width + GAP > wide) {
                x = GAP
                y += row + GAP
                row = 0f
            }
            spots += Triple(view(context, face, place.width, place.height), x, y)
            x += place.width + GAP
            row = maxOf(row, place.height)
        }
        val picture = createBitmap((wide * density).roundToInt(), ((y + row + GAP) * density).roundToInt())
        Canvas(picture).apply {
            drawColor(if (dark) Color.rgb(38, 44, 54) else Color.rgb(196, 204, 212))
            spots.forEach { (view, left, top) ->
                save()
                translate(left * density, top * density)
                paint(view, this)
                restore()
            }
        }
        return picture
    }

    /** One widget, its corners clear. */
    fun picture(view: View): Bitmap = createBitmap(view.width, view.height).also { paint(view, Canvas(it)) }

    /** Draws [view] with its rounded clips, which a software canvas leaves out. */
    fun paint(view: View, canvas: Canvas) {
        if (view.visibility != View.VISIBLE) return
        if (view !is ViewGroup || !clips(view)) return view.draw(canvas)
        canvas.save()
        view.background?.setBounds(0, 0, view.width, view.height)
        if (view.clipToOutline) {
            val outline = Outline()
            view.outlineProvider.getOutline(view, outline)
            val area = Rect()
            outline.getRect(area)
            canvas.clipPath(Path().apply { addRoundRect(RectF(area), outline.radius, outline.radius, Path.Direction.CW) })
        }
        view.background?.draw(canvas)
        view.children.forEach { child ->
            canvas.save()
            canvas.translate(child.left.toFloat(), child.top.toFloat())
            paint(child, canvas)
            canvas.restore()
        }
        canvas.restore()
    }

    private fun clips(view: View): Boolean = view.clipToOutline || (view is ViewGroup && view.children.any(::clips))

    private const val GAP = 16f
}
