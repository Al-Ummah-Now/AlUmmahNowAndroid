package net.alummahnow.feature.live

import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
import org.junit.Test

class LiveColumnsTest {
    private fun columns(widthDp: Int, longestRow: Int): List<Int> =
        with(LiveColumns(longestRow)) { Density(1f).calculateCrossAxisCellSizes(widthDp, 0) }

    @Test fun `a phone keeps one column`() = assertEquals(listOf(411), columns(411, longestRow = 3))

    @Test fun `a short list on a wide tablet gets two large columns, not four small ones`() =
        assertEquals(listOf(640, 640), columns(1280, longestRow = 2))

    @Test fun `a single stream on a tablet still takes half the width`() =
        assertEquals(2, columns(1280, longestRow = 1).size)

    @Test fun `a long list uses every column that fits`() = assertEquals(4, columns(1280, longestRow = 9).size)

    @Test fun `a short list on a 7 inch tablet gets one column of large cards`() =
        assertEquals(listOf(600), columns(600, longestRow = 2))

    @Test fun `a longer list on a 7 inch tablet uses two columns`() = assertEquals(2, columns(600, longestRow = 6).size)

    @Test fun `a portrait 10 inch tablet keeps cards at most 640 dp wide`() = assertEquals(2, columns(900, longestRow = 1).size)

    @Test fun `column widths add up to the width`() = assertEquals(1001, columns(1001, longestRow = 3).sum())
}
