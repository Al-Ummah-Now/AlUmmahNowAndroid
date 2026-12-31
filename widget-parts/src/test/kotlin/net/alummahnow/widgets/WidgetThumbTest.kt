package net.alummahnow.widgets

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.fanous.FanousThemeId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A widget's picture of a video: a tall one is shown whole, head included, over a dark copy of itself. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class WidgetThumbTest {
    private val drawing = WidgetDrawing(WidgetPalette(FanousThemeId.FAWANEES.tokens), density = 1f, rtl = false)

    /** Red in the top tenth, where a speaker's head is, and white below. */
    private fun picture(width: Int, height: Int): Bitmap = createBitmap(width, height).also {
        val canvas = Canvas(it)
        canvas.drawColor(Color.WHITE)
        canvas.drawRect(0f, 0f, width.toFloat(), height / 10f, Paint().apply { color = Color.RED })
    }

    @Test
    fun `a tall picture keeps its top and has a dark side`() {
        val thumb = drawing.thumb(picture(540, 960), width = 160f, height = 90f, dark = false)
        assertEquals("the head", Color.RED, thumb.getPixel(80, 4))
        assertEquals("the picture", Color.WHITE, thumb.getPixel(80, 50))
        assertTrue("beside it", Color.red(thumb.getPixel(12, 50)) < 160)
    }

    @Test
    fun `a wide picture fills the frame`() {
        val thumb = drawing.thumb(picture(960, 540), width = 160f, height = 90f, dark = false)
        assertEquals(Color.WHITE, thumb.getPixel(12, 50))
        assertEquals(Color.RED, thumb.getPixel(80, 4))
    }
}
