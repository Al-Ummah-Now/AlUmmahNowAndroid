package net.alummahnow.feature.viewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import net.alummahnow.feature.viewer.profile.CropGeometry
import org.junit.Assert.assertEquals
import org.junit.Test

class CropGeometryTest {
    @Test
    fun `at zoom one a wide picture covers a square frame and crops its middle`() {
        val g = CropGeometry(2000, 1000, Size(400f, 400f))
        val rect = g.sourceRect(Offset.Zero, 1f)
        assertEquals(500f, rect.left, 0.01f)
        assertEquals(0f, rect.top, 0.01f)
        assertEquals(1000f, rect.width, 0.01f)
        assertEquals(1000f, rect.height, 0.01f)
    }

    @Test
    fun `panning stops at the picture's edge`() {
        val g = CropGeometry(2000, 1000, Size(400f, 400f))
        // At zoom 1 the picture is 800 by 400: 200 to spare on each side, none up or down.
        assertEquals(Offset(200f, 0f), g.clamp(Offset(900f, 50f), 1f))
        assertEquals(0f, g.sourceRect(g.clamp(Offset(900f, 0f), 1f), 1f).left, 0.01f)
    }

    @Test
    fun `zooming in crops a smaller part`() {
        val g = CropGeometry(1000, 1000, Size(400f, 100f))
        val rect = g.sourceRect(Offset.Zero, 2f)
        assertEquals(500f, rect.width, 0.01f)
        assertEquals(125f, rect.height, 0.01f)
        assertEquals(250f, rect.left, 0.01f)
    }
}
