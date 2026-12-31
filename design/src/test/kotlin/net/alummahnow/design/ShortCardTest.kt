package net.alummahnow.design

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.design.components.NeverCutHeads
import net.alummahnow.design.components.ShortCard
import net.alummahnow.design.components.ShortsColumns
import net.alummahnow.design.components.VIDEO_CARD_TAG
import net.alummahnow.design.components.VideoCardData
import net.alummahnow.design.components.showsWhole
import net.alummahnow.design.theme.AunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A Short's tall card, the grid it stands in, and the rule that a picture never loses a head to its frame. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-ldltr-w400dp-h900dp-xhdpi")
class ShortCardTest {
    @get:Rule val compose = createComposeRule()

    private val wide = Size(320f, 180f)
    private val tall = Size(180f, 320f)

    private fun columnsAt(width: Int): Int =
        with(ShortsColumns) { Density(1f).calculateCrossAxisCellSizes(width, spacing = 12) }.size

    @Test
    fun `two columns on a phone, three to five on wider screens`() {
        // The screen's width less the page's margins of 16
        assertEquals(listOf(2, 2, 3, 4, 5, 5), listOf(320, 411, 600, 800, 1024, 1600).map { columnsAt(it - 32) })
    }

    @Test
    fun `the columns fill the width to the pixel`() {
        for (width in listOf(329, 611, 999)) {
            val cells = with(ShortsColumns) { Density(1f).calculateCrossAxisCellSizes(width, spacing = 12) }
            assertEquals(width, cells.sum() + 12 * (cells.size - 1))
        }
    }

    @Test
    fun `a picture of another shape shows whole, one of about the frame's fills it`() {
        assertTrue("tall in wide", showsWhole(Size(1080f, 1920f), wide))
        assertTrue("square in wide", showsWhole(Size(800f, 800f), wide))
        assertTrue("wide in tall", showsWhole(Size(1920f, 1080f), tall))
        assertFalse("16:9 in wide", showsWhole(Size(1920f, 1080f), wide))
        assertFalse("9:16 in tall", showsWhole(Size(1080f, 1920f), tall))
        assertFalse("not read yet", showsWhole(Size.Unspecified, wide))
        val face = Size(1080f, 1920f)
        assertEquals(ContentScale.Fit.computeScaleFactor(face, wide), NeverCutHeads.computeScaleFactor(face, wide))
        assertEquals(ContentScale.Crop.computeScaleFactor(wide, wide), NeverCutHeads.computeScaleFactor(wide, wide))
    }

    private fun card(id: String, views: Long) = VideoCardData(id, "Short $id", null, 42, "The channel", views, null)

    @Test
    fun `the card has no channel, no length and no zero`() {
        compose.setContent { AunTheme { Row { ShortCard(card("one", 0), {}, width = 160.dp) } } }
        compose.onAllNodes(hasText("Short one")).assertCountEquals(1)
        for (absent in listOf("The channel", "0:42")) compose.onAllNodesWithText(absent, substring = true).assertCountEquals(0)
        compose.onAllNodes(hasText("0", substring = true)).assertCountEquals(0)
        compose.onAllNodes(hasText("view", substring = true)).assertCountEquals(0)
    }

    @Test
    fun `the views show when there are any`() {
        compose.setContent { AunTheme { ShortCard(card("two", 1_240), {}, width = 160.dp) } }
        compose.onAllNodes(hasText("1.2K", substring = true)).assertCountEquals(1)
    }

    @Test
    fun `the card's picture is 9 to 16`() {
        compose.setContent {
            AunTheme {
                LazyVerticalGrid(ShortsColumns, contentPadding = PaddingValues(16.dp)) {
                    items(listOf(card("one", 0), card("two", 5))) { ShortCard(it, {}) }
                }
            }
        }
        val cards = compose.onAllNodesWithTag(VIDEO_CARD_TAG).fetchSemanticsNodes()
        assertEquals("side by side", 1, cards.map { it.positionInRoot.y }.toSet().size)
        cards.forEach { assertTrue("${it.size}", it.size.height > it.size.width * 16 / 9) }
    }
}
