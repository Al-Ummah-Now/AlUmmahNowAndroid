package net.alummahnow.design

import androidx.compose.foundation.layout.Row
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.design.components.VIDEO_CARD_TAG
import net.alummahnow.design.components.VideoCard
import net.alummahnow.design.components.VideoCardData
import net.alummahnow.design.theme.AunTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Cards side by side are the same height, with the channel and the date on the same lines, whatever each one has to say. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1400dp-h1200dp-xhdpi")
class VideoCardHeightTest {
    @get:Rule val compose = createComposeRule()

    private val date = "2026-12-15T10:00:00Z"
    private val cards = listOf(
        VideoCardData("1", "Tafsir", null, null, "Channel one", 0, date),
        VideoCardData("2", "The migration to Madinah and the first years there, part two", null, null, "Channel two", 0, date),
        VideoCardData("3", "فقه الصلاة", null, null, "القناة الأولى", 0, date),
        VideoCardData("4", "تلاوة خاشعة من بداية سورة فاطر بصوت القارئ أحمد السيد في صلاة التراويح", null, null, "القناة الثانية", 0, date),
        VideoCardData("5", "No channel, no date", null, null, null, 0, null)
    )

    private fun check(qualifiers: String, fontScale: Float) {
        RuntimeEnvironment.setQualifiers("+$qualifiers")
        RuntimeEnvironment.setFontScale(fontScale)
        compose.setContent {
            AunTheme { Row { cards.forEach { VideoCard(it, onClick = {}, width = 220.dp) } } }
        }
        val heights = compose.onAllNodesWithTag(VIDEO_CARD_TAG).fetchSemanticsNodes().map { it.size.height }
        assertEquals("card heights $heights", 1, heights.toSet().size)
        val channels = cards.mapNotNull { it.channelName }.map { name ->
            compose.onNodeWithText(name, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
        }
        assertEquals("channel lines $channels", 1, channels.toSet().size)
    }

    @Test fun english() = check("en-ldltr", 1f)

    @Test fun arabic() = check("ar-ldrtl", 1f)

    @Test fun `english, large text`() = check("en-ldltr", 1.5f)

    @Test fun `arabic, largest text`() = check("ar-ldrtl", 2f)
}
