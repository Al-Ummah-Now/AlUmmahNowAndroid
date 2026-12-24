package net.alummahnow.feature.studio.widgets

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.util.SizeF
import android.widget.ImageView
import android.widget.RemoteViews
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import kotlin.math.roundToInt
import net.alummahnow.fanous.FanousThemeId
import net.alummahnow.feature.studio.Lang
import net.alummahnow.widgets.R as WidgetR
import net.alummahnow.widgets.WidgetInk
import net.alummahnow.widgets.WidgetPalette
import net.alummahnow.widgets.WidgetPattern
import net.alummahnow.widgets.WidgetShots
import net.alummahnow.widgets.WidgetSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The ornament behind the figures: bands that open where they cross, turned round in Arabic, and never in a word's way. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetPatternTest {
    private fun pattern(rtl: Boolean = true) = WidgetPattern(DENSITY, rtl)

    /** As fine as the finest picture a widget draws. */
    private fun phone(
        lang: Lang,
        dark: Boolean
    ) = WidgetShots.context(lang.qualifier, dark).also { RuntimeEnvironment.setQualifiers("+xxhdpi") }

    /** How much of the ornament there is at a place in dp, from 0 to 1. In Arabic the far corner is at 0, 0. */
    private fun Bitmap.at(x: Float, y: Float) = (get((x * DENSITY).roundToInt(), (y * DENSITY).roundToInt()) ushr 24) / 255f

    @Test
    fun `bands are two lines that open into each other where they cross`() {
        val picture = pattern().of(358f, 221f, small = false, words = emptyList())
        // A star's point, where the bands of two stars meet, in the middle of the grid's first cell.
        val x = 80f * 0.923f
        val y = 80f * 0.385f
        assertTrue("open at the crossing", picture.at(x, y) < 0.15f)
        val along = (0..40).map { picture.at(x, y + it * 0.25f) }
        assertTrue("a line beside it", along.max() > 0.3f)
        assertTrue(
            "and none is darker than one line",
            (0 until picture.width).all { px ->
                (0 until picture.height).all {
                    picture[px, it] ushr
                        24 <=
                        MOST
                }
            }
        )
    }

    @Test
    fun `it is turned round where the far side is the right`() {
        val words = listOf(RectF(16f, 16f, 120f, 40f))
        val left = pattern(rtl = true).of(358f, 174f, small = false, words)
        val right = pattern(rtl = false).of(358f, 174f, small = false, words)
        val off = (0 until left.width step 3).flatMap { x ->
            (0 until left.height step 3).filter { y ->
                val a = left[x, y] ushr 24
                val b = right[left.width - 1 - x, y] ushr 24
                a - b !in -40..40
            }
        }
        assertEquals("the same picture in a mirror", 0, off.size)
    }

    @Test
    fun `it reaches the far edge unchanged where a launcher gives less height than it said`() = Lang.entries.forEach { lang ->
        val context = phone(lang, dark = true)
        val faces = WidgetFaces(context.resources, WidgetFixture.NOW, WidgetFixture.ZONE)
        val face = faces.face(WidgetKind.VIEWS, WidgetSize.MEDIUM, WidgetChoice(), WidgetFixture.two())
        val whole = WidgetShots.view(context, face, 360f, 234f).findViewById<ImageView>(WidgetR.id.widget_lattice)
        val less = WidgetShots.view(context, face, 360f, 234f, given = 223f).findViewById<ImageView>(WidgetR.id.widget_lattice)
        val (a, b) = listOf(whole, less).map { view -> createBitmap(view.width, view.height).also { view.draw(Canvas(it)) } }
        assertEquals("$lang: as wide", a.width, b.width)
        assertTrue("$lang: only shorter", b.height < a.height)
        assertTrue("$lang: the same picture", Bitmap.createBitmap(a, 0, 0, b.width, b.height).sameAs(b))
    }

    @Test
    fun `it fades out before it ends whatever height the card has`() {
        val flat = pattern().of(300f, 110f, small = false, words = emptyList())
        val last = (0 until flat.width).maxOf { flat[it, flat.height - 1] ushr 24 }
        assertTrue("no straight end below: $last", last < 6)
    }

    @Test
    fun `both far corners are left out where a launcher does not cut them`() {
        val picture = pattern().of(358f, 108f, small = false, words = emptyList(), corner = 21f)
        val corners = (0..5).flatMap { x -> listOf(picture.at(x.toFloat(), 0f), picture.at(x.toFloat(), 107f - x / 5f)) }
        assertEquals(0f, corners.max(), 0.01f)
    }

    @Test
    fun `words stay readable on it in every theme`() {
        val words = RectF(16f, 16f, 200f, 90f)
        val picture = pattern().of(358f, 174f, small = false, listOf(words))
        val most = (20..195).flatMap { x -> (20..86).map { y -> picture.at(x.toFloat(), y.toFloat()) } }.max()
        val poor = FanousThemeId.entries.flatMap { theme -> listOf(true, false).map { theme to it } }.flatMap { (theme, dark) ->
            val palette = WidgetPalette(theme.tokens)
            val ground = ColorUtils.blendARGB(palette.ink(WidgetInk.SHAPE, dark), palette.ink(WidgetInk.LATTICE, dark), most)
            listOf(WidgetInk.TEXT, WidgetInk.SECONDARY, WidgetInk.MUTED, WidgetInk.GOOD, WidgetInk.BAD).mapNotNull { ink ->
                val contrast = ColorUtils.calculateContrast(palette.ink(ink, dark), ground)
                "$theme ${if (dark) "dark" else "light"} $ink %.2f".format(contrast).takeIf { contrast < 4.5 }
            }
        }
        assertEquals("on the line itself, at its strongest ($most)", emptyList<String>(), poor)
    }

    /** The system refuses a widget whose pictures take more than one and a half screens of four bytes a pixel. */
    @Test
    fun `a widget in every size a foldable asks for is far below what the system takes`() {
        val context = phone(Lang.EN, dark = true)
        val faces = WidgetFaces(context.resources, WidgetFixture.NOW, WidgetFixture.ZONE)
        val sizes = listOf(SizeF(172f, 223f), SizeF(360f, 223f), SizeF(360f, 460f), SizeF(640f, 420f))
        val heaviest = WidgetKind.entries.maxOf { kind ->
            val all = RemoteViews(
                sizes.associateWith {
                    val face = faces.face(kind, kind.sizeFor(it.width, it.height), WidgetChoice(), WidgetFixture.two())
                    WidgetShots.views(context, face, it.width, it.height)
                }
            )
            RemoteViews::class.java.getMethod("estimateMemoryUsage").invoke(all) as Int
        }
        val most = 6 * 1080 * 2400
        assertTrue("${heaviest / 1024} KB of ${most / 1024} KB", heaviest < most / 2)
    }

    @Test
    fun closeUp() = Lang.entries.forEach { lang ->
        listOf(true, false).forEach { dark ->
            val context = phone(lang, dark)
            val faces = WidgetFaces(context.resources, WidgetFixture.NOW, WidgetFixture.ZONE)
            val face = faces.face(WidgetKind.VIEWS, WidgetSize.MEDIUM, WidgetChoice(), WidgetFixture.two())
            WidgetShots.picture(WidgetShots.view(context, face, 360f, 223f))
                .captureRoboImage("src/test/screenshots/widgets/close_up_${lang.name.lowercase()}_${if (dark) "dark" else "light"}.png")
        }
    }

    private companion object {
        const val DENSITY = 3f

        /** The lines' 60 % over the stars' 10 %, of 255. */
        const val MOST = 166
    }
}
