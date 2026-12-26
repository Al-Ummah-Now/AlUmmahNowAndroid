package net.alummahnow.admin

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Instant
import net.alummahnow.admin.media.LocalReviewPlayerFactory
import net.alummahnow.admin.review.AnswerActions
import net.alummahnow.admin.review.LostPicture
import net.alummahnow.admin.review.ReviewMessage
import net.alummahnow.admin.review.ReviewScreen
import net.alummahnow.admin.review.ReviewUiState
import net.alummahnow.admin.review.isRightToLeft
import net.alummahnow.core.bridge.admin.AnsweredBy
import net.alummahnow.core.bridge.admin.FlagAnswer
import net.alummahnow.core.bridge.admin.FlagVerdict
import net.alummahnow.core.bridge.admin.HoldCause
import net.alummahnow.core.bridge.admin.ReviewAnswers
import net.alummahnow.core.bridge.admin.ReviewDetail
import net.alummahnow.core.bridge.admin.ReviewFinding
import net.alummahnow.core.bridge.admin.ReviewItem
import net.alummahnow.core.bridge.admin.ReviewStream
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.fixtures.PausedPlayer
import org.junit.Assert.assertEquals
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

    private fun show(item: ReviewItem, vararg findings: ReviewFinding, lost: Map<String, LostPicture> = emptyMap()) =
        show(ReviewUiState(loading = false, detail = ReviewDetail(item, findings.toList()), lost = lost))

    private fun show(state: ReviewUiState, answering: AnswerActions = FakeAnswers()) = compose.setContent {
        AunTheme {
            ReviewScreen(
                state,
                now = Instant.EPOCH,
                online = true,
                onShow = {},
                onDecide = {},
                onDismissMessage = {},
                onRetry = {},
                answering = answering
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

    /** What a server that takes answers sends with the review. */
    private fun answered(item: ReviewItem, answers: ReviewAnswers, vararg findings: ReviewFinding) =
        ReviewUiState(loading = false, detail = ReviewDetail(item, findings.toList(), answers = answers))

    private fun tap(tag: String) = compose.onNodeWithTag(tag).performScrollTo().performClick()

    @Test fun `a server that takes no answers is asked for none`() {
        show(item, said)
        compose.onAllNodesWithTag("right-said").assertCountEquals(0)
        compose.onAllNodesWithTag("answers-missed").assertCountEquals(0)
    }

    @Test fun `right and wrong are sent, and the same button takes the answer back`() {
        val sent = FakeAnswers()
        val mine = FlagAnswer(FlagVerdict.WRONG, by = AnsweredBy(Instant.EPOCH, isMine = true))
        show(answered(item, ReviewAnswers(), said, said.copy(id = "mine", answer = mine)), sent)
        tap("right-said")
        tap("wrong-mine")
        assertEquals(listOf("said RIGHT ", "mine null "), sent.asked)
        reads("0 right, 1 wrong, 1 not answered")
        compose.onNodeWithTag("wrong-mine").assertIsSelected()
        // Only my own answer asks me why.
        tap("answer-why-add")
        compose.onNodeWithTag("answer-why").performTextInput("A joke")
        tap("answer-why-save")
        assertEquals("mine WRONG A joke", sent.asked.last())
    }

    @Test fun `somebody else's answer names them and gives their reason`() {
        val by = AnsweredBy(Instant.EPOCH, isMine = false, nameEn = "Amina Saleh")
        show(answered(item, ReviewAnswers(), said.copy(answer = FlagAnswer(FlagVerdict.RIGHT, "It is clear.", by))))
        reads("Answered by")
        reads("Amina Saleh")
        reads("It is clear.")
        compose.onAllNodesWithTag("answer-why-add").assertCountEquals(0)
    }

    @Test fun `what was missed needs a kind, and its time is the player's`() {
        val sent = FakeAnswers()
        val stream = ReviewStream(listOf("https://stream.fixture.invalid/v/master.m3u8"))
        val state = answered(item.copy(status = "approved", route = "approve"), ReviewAnswers())
        val shown = state.copy(detail = state.detail?.copy(stream = stream))
        compose.setContent {
            CompositionLocalProvider(LocalReviewPlayerFactory provides { _, _ -> PausedPlayer("v", 60_000, positionMs = 41_000) }) {
                AunTheme {
                    ReviewScreen(shown, Instant.EPOCH, true, {}, {}, {}, {}, sent)
                }
            }
        }
        reads("Passed by the automatic check")
        compose.onAllNodesWithTag("answers-all-wrong").assertCountEquals(0)
        tap("answers-clean")
        tap("answers-missed")
        compose.onNodeWithTag("missed-save").assertIsNotEnabled()
        reads("0:41")
        tap("missed-category")
        compose.onNodeWithTag("missed-category-hate").performClick()
        compose.onNodeWithTag("missed-note").performTextInput("At the end")
        tap("missed-save")
        assertEquals(listOf("clean true", "missed hate 41000 At the end null"), sent.asked)
        compose.onNodeWithTag("missed-form").assertDoesNotExist()
    }

    @Test fun `what was only recorded says that nothing was held`() {
        show(answered(item.copy(status = "shadow", route = "hold", holdCause = HoldCause.RISK), ReviewAnswers(), said))
        reads("Nothing was held")
        reads("it would have waited for a person")
        compose.onAllNodesWithTag("approve").assertCountEquals(0)
        compose.onNodeWithText("Held:", substring = true).assertDoesNotExist()
    }

    @Test fun `an escalated review of a senior reviewer offers no second try`() {
        show(ReviewUiState(loading = false, failed = true, message = ReviewMessage.SeniorOnly))
        compose.onNodeWithText("Only a senior reviewer can open this review.").assertIsDisplayed()
        compose.onNodeWithText("Retry").assertDoesNotExist()
    }

    @Test fun `a passage reads in its own direction`() {
        assertTrue(isRightToLeft("«١٢» أرسل المبلغ"))
        assertFalse(isRightToLeft("12: send it to أحمد"))
    }
}
