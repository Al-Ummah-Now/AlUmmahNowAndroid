package net.alummahnow.design

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.design.components.CardCredit
import net.alummahnow.design.components.ChannelCreditBlock
import net.alummahnow.design.components.CreditButton
import net.alummahnow.design.components.CreditChannel
import net.alummahnow.design.components.CreditSecondLine
import net.alummahnow.design.components.VIDEO_CARD_TAG
import net.alummahnow.design.components.VideoCard
import net.alummahnow.design.components.VideoCardData
import net.alummahnow.design.format.AunFormat.isolate
import net.alummahnow.design.format.creditMore
import net.alummahnow.design.format.creditText
import net.alummahnow.design.theme.AunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** How two channels or more are named: the words in both languages, and what is left where they do not all fit. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1400dp-h1200dp-xhdpi")
class ChannelCreditTest {
    @get:Rule val compose = createComposeRule()

    private fun resources(qualifiers: String) = RuntimeEnvironment.setQualifiers("+$qualifiers").let {
        RuntimeEnvironment.getApplication().resources
    }

    @Test fun `the words in English`() = with(resources("en-ldltr")) {
        assertEquals("${isolate("A")} and ${isolate("B")}", creditText(listOf("A", "B")))
        assertEquals("${isolate("A")} ${creditMore(2)}", creditText(listOf("A", "B", "C")))
        assertEquals("and 1 more|and 2 more", "${creditMore(1)}|${creditMore(2)}".filterNot { it in MARKS })
        assertEquals("A", creditText(listOf("A")))
        assertEquals("", creditText(emptyList()))
    }

    @Test fun `the words in Arabic`() = with(resources("ar-ldrtl")) {
        assertEquals("${isolate("النور")} و${isolate("بيان")}", creditText(listOf("النور", "بيان")))
        assertEquals("a Latin name keeps its distance", "${isolate("النور")} و ${isolate("Rihla")}", creditText(listOf("النور", "Rihla")))
        assertEquals("وقناة أخرى", creditMore(1))
        assertTrue(creditMore(3), "٣" in creditMore(3) && "قنوات أخرى" in creditMore(3))
    }

    private val near = listOf(CreditChannel("Noor", null), CreditChannel("Bayan", null))
    private val far = listOf(
        CreditChannel("The weekly circle of tafsir and hadith for students of knowledge", null),
        CreditChannel("Bayan", null)
    )

    private fun card(channels: List<CreditChannel>, width: Dp) = compose.setContent {
        AunTheme {
            CardCredit(channels, MaterialTheme.typography.bodySmall, Color.White, Modifier.width(width))
        }
    }

    /** What is drawn: every text is measured, and those without a place are not shown. */
    private fun shown(text: String) = compose.onAllNodes(hasText(text) and hasTestTag("card-credit"), useUnmergedTree = true)

    @Test fun `a screen reader hears every name, however little fits`() {
        card(far, 120.dp)
        shown("${isolate(far[0].name)} and ${isolate("Bayan")}").assertCountEquals(1)
    }

    @Test fun `cards side by side stay level with one channel or many`() {
        RuntimeEnvironment.setQualifiers("+en-ldltr")
        val date = "2026-12-15T10:00:00Z"
        compose.setContent {
            AunTheme {
                Row {
                    listOf(emptyList(), near, far, near + far).forEachIndexed { index, credit ->
                        VideoCard(VideoCardData("$index", "Tafsir", null, null, "Noor", 0, date, credit), onClick = {}, width = 240.dp)
                    }
                }
            }
        }
        val heights = compose.onAllNodesWithTag(VIDEO_CARD_TAG).fetchSemanticsNodes().map { it.size.height }
        assertEquals("card heights $heights", 1, heights.toSet().size)
    }

    @Test fun `the second name is whole or not there`() {
        val names = listOf("Noor", "The weekly circle of tafsir and hadith")
        compose.setContent {
            AunTheme {
                Column {
                    Row(Modifier.width(400.dp)) { CreditSecondLine(names, MaterialTheme.typography.bodySmall, Color.White) }
                    Row(Modifier.width(120.dp)) { CreditSecondLine(names, MaterialTheme.typography.bodySmall, Color.White) }
                }
            }
        }
        val lines = compose.onAllNodesWithTag("credit-second-line", useUnmergedTree = true).fetchSemanticsNodes().map { it.size.width }
        val room = with(compose.density) { 120.dp.toPx() }
        assertTrue("whole name $lines", lines[0] > room)
        assertTrue("and 1 more $lines", lines[1] in 1..room.toInt())
    }

    @Test fun `the block and its button open the same list, and without a way in there is no button`() {
        var opened = 0
        compose.setContent {
            AunTheme {
                Column {
                    ChannelCreditBlock(near, CreditButton("Subscribe", false), { opened++ })
                    ChannelCreditBlock(far, CreditButton("Subscribe", false), null)
                }
            }
        }
        compose.onNodeWithTag("watch-credit-subscribe").performClick()
        compose.onNode(hasTestTag("watch-credit-names") and hasContentDescription("Noor", substring = true)).performClick()
        assertEquals(2, opened)
    }

    private companion object {
        /** Direction marks and isolates around each part. */
        val MARKS = setOf('\u2066', '\u2067', '\u2068', '\u2069', '\u200E', '\u200F')
    }
}
