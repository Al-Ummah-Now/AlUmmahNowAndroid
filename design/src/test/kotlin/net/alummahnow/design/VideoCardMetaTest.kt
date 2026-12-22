package net.alummahnow.design

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Instant
import net.alummahnow.design.components.VIDEO_CARD_TAG
import net.alummahnow.design.components.VideoCard
import net.alummahnow.design.components.VideoCardData
import net.alummahnow.design.format.LocalNowMs
import net.alummahnow.design.format.videoCardMeta
import net.alummahnow.design.theme.AunTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What a viewer reads under a video: views then the date, the date alone with none, and never "No views". */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class VideoCardMetaTest {
    @get:Rule val compose = createComposeRule()

    private val now = Instant.parse("2026-12-18T12:00:00Z").toEpochMilli()
    private val threeDaysAgo = "2026-12-15T10:00:00Z"

    private fun lines(qualifiers: String): List<String> {
        RuntimeEnvironment.setQualifiers(qualifiers)
        val out = mutableListOf<String>()
        compose.setContent {
            CompositionLocalProvider(LocalNowMs provides { now }) {
                listOf(1_234L to threeDaysAgo, 1L to threeDaysAgo, 0L to threeDaysAgo, null to threeDaysAgo, 1_234L to null, 0L to null)
                    .forEach { (views, date) -> out += videoCardMeta(views, date).filterNot { it in MARKS } }
            }
        }
        compose.waitForIdle()
        return out
    }

    @Test fun english() = assertEquals(
        listOf("1.2K views · 3 days ago", "1 view · 3 days ago", "3 days ago", "3 days ago", "1.2K views", ""),
        lines("en-ldltr")
    )

    @Test fun arabic() = assertEquals(
        listOf("١٫٢ ألف مشاهدة، قبل ٣ أيام", "مشاهدة واحدة، قبل ٣ أيام", "قبل ٣ أيام", "قبل ٣ أيام", "١٫٢ ألف مشاهدة", ""),
        lines("ar-ldrtl")
    )

    /** What a screen reader hears is the card's own text, so it follows the same rule. */
    @Test fun `a card with nothing to say has no empty line`() {
        RuntimeEnvironment.setQualifiers("en-ldltr")
        compose.setContent { AunTheme { VideoCard(VideoCardData("1", "Title", null, null, "Channel", 0, null), onClick = {}) } }
        compose.onNodeWithTag(VIDEO_CARD_TAG).assertTextEquals("Title", "Channel")
        compose.onAllNodes(hasText("No views", substring = true)).assertCountEquals(0)
    }

    private companion object {
        /** Direction marks and isolates around each part. */
        val MARKS = setOf('\u2066', '\u2067', '\u2068', '\u2069', '\u200E', '\u200F')
    }
}
