package net.alummahnow.feature.studio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.core.bridge.studio.CommentsSummary
import net.alummahnow.core.bridge.studio.CreatorAccess
import net.alummahnow.core.bridge.studio.HeldComment
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.feature.studio.dashboard.DashboardScreen
import net.alummahnow.feature.studio.dashboard.DashboardSection
import net.alummahnow.feature.studio.dashboard.DashboardUiState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What a creator is asked to approve can be read to its last word. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class HeldCommentTextTest {
    @get:Rule val compose = createComposeRule()
    private val long = "A long comment about the lesson and what we learned from it. ".repeat(12).trim()

    @Before fun phone() = RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port")

    private fun comment(text: String, public: String? = null) =
        HeldComment("c", text, "Yusuf", "user", "video", "target", false, "1", public)

    private fun state(comment: HeldComment, changed: Boolean = false) = DashboardUiState.Content(
        CreatorAccess(false, false, null),
        counts = null,
        comments = DashboardSection.Ready(CommentsSummary(held = 1, inbox = 1, items = listOf(comment))),
        changedComments = if (changed) setOf(comment.id) else emptySet()
    )

    private fun show(state: DashboardUiState.Content) = compose.setContent { AunTheme { DashboardScreen(state, {}) } }

    private fun isCut(tag: String): Boolean {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single().hasVisualOverflow
    }

    @Test
    fun `a long text offers the rest and opens in place`() {
        show(state(comment(long)))
        assertTrue(isCut("held-text-c"))
        val more = compose.onNodeWithTag("held-text-c-more")
        more.performScrollTo().assertHasClickAction().assertTextEquals("Show more").performClick()
        assertFalse(isCut("held-text-c"))
        more.performScrollTo().assertTextEquals("Show less").performClick()
        assertTrue(isCut("held-text-c"))
    }

    @Test
    fun `a short text is whole and offers nothing`() {
        show(state(comment("Is there a part two?")))
        assertFalse(isCut("held-text-c"))
        compose.onNodeWithTag("held-text-c-more").assertDoesNotExist()
    }

    @Test
    fun `a changed text is whole from the start, and the public one opens`() {
        show(state(comment("$long New words.", public = long)))
        assertFalse(isCut("held-text-c"))
        compose.onNodeWithTag("held-text-c-more").assertDoesNotExist()
        assertTrue(isCut("held-public-text-c"))
        compose.onNodeWithTag("held-public-text-c-more").performScrollTo().performClick()
        assertFalse(isCut("held-public-text-c"))
    }

    @Test
    fun `a text changed while deciding becomes whole`() {
        var state by mutableStateOf(state(comment(long)))
        compose.setContent { AunTheme { DashboardScreen(state, {}) } }
        assertTrue(isCut("held-text-c"))
        state = state(comment("$long New words."), changed = true)
        compose.waitForIdle()
        assertFalse(isCut("held-text-c"))
        compose.onNodeWithTag("held-text-c-more").assertDoesNotExist()
    }
}
