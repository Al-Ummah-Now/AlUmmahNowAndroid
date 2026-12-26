package net.alummahnow.admin

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Instant
import net.alummahnow.admin.review.LostPicture
import net.alummahnow.admin.review.ReviewScreen
import net.alummahnow.admin.review.ReviewUiState
import net.alummahnow.admin.review.isRightToLeft
import net.alummahnow.core.bridge.admin.ReviewDetail
import net.alummahnow.core.bridge.admin.ReviewFinding
import net.alummahnow.core.bridge.admin.ReviewItem
import net.alummahnow.design.theme.AunTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The cards of what the check found. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-ldltr-w411dp-h891dp")
class FlagCardTest {
    @get:Rule val compose = createComposeRule()

    private val item = ReviewItem("r", "v")
    private val said = ReviewFinding(
        "said",
        "transcript",
        "hate",
        0.91,
        atMs = 24_000,
        endMs = 29_000,
        text = "All of these words",
        quote = "these words"
    )

    private fun show(item: ReviewItem, vararg findings: ReviewFinding, lost: Map<String, LostPicture> = emptyMap()) = compose.setContent {
        AunTheme {
            ReviewScreen(
                ReviewUiState(loading = false, detail = ReviewDetail(item, findings.toList()), lost = lost),
                now = Instant.EPOCH,
                online = true,
                onShow = {},
                onDecide = {},
                onDismissMessage = {},
                onRetry = {}
            )
        }
    }

    private fun reads(text: String) = compose.onNodeWithText(text, substring = true).performScrollTo().assertIsDisplayed()

    @Test fun `a flag says where it is and how sure the check was`() {
        show(item.copy(status = "shadow", picturesChecked = 62, picturesSkipped = 5), said.copy(isDecisive = true))
        reads("Very sure (91%)")
        reads("62 pictures of the video were checked. Skipped: 5.")
        reads("This is why it would have been held")
        reads("All of these words")
        compose.onNodeWithTag("flag-time").assertExists()
        // There is nothing to play.
        compose.onAllNodesWithTag("play-from-21").assertCountEquals(0)
    }

    @Test fun `spoken words of a sensitive review stay covered`() {
        show(item.copy(nsfw = true), said)
        compose.onNodeWithTag("flag-covered").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithTag("flag-words").assertCountEquals(0)
    }

    @Test fun `a picture that cannot be shown says why`() {
        val picture = ReviewFinding("a", "thumbnail", "spam", 0.4)
        show(item, picture, picture.copy(id = "b", mediaKey = "review/v/b.jpg"), lost = mapOf("review/v/b.jpg" to LostPicture.FAILED))
        reads("The picture is no longer kept.")
        reads("The picture could not be loaded.")
    }

    @Test fun `a long list opens to its end`() {
        show(item, *(1..20).map { said.copy(id = "$it", atMs = it * 1000L) }.toTypedArray())
        compose.onNode(hasTestTag("flag-13")).assertDoesNotExist()
        compose.onNodeWithTag("flags-more").performScrollTo().performClick()
        compose.onNodeWithTag("flag-20").performScrollTo().assertIsDisplayed()
    }

    @Test fun `an empty list says why`() {
        show(item.copy(status = "checking"))
        reads("The check has not finished yet.")
    }

    @Test fun `a passage reads in its own direction`() {
        assertTrue(isRightToLeft("«١٢» أرسل المبلغ"))
        assertFalse(isRightToLeft("12: send it to أحمد"))
    }
}
