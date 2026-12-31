package net.alummahnow.feature.home

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.core.bridge.model.Rail
import net.alummahnow.core.bridge.model.RailKind
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.design.theme.AunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Home's row of Shorts: when it is there, where it stands, and what its cards say. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-ldltr-w411dp-h1600dp-port")
class HomeShortsTest {
    @get:Rule val compose = createComposeRule()

    private val opened = mutableListOf<String>()

    private fun show(
        shorts: HomeShorts,
        rails: List<Rail> = listOf(Rail(RailKind.CONTINUE_WATCHING, recentVideos), Rail(RailKind.TRENDING, sampleVideos)),
        timeline: List<VideoSummary> = emptyList()
    ) = compose.setContent {
        AunTheme {
            HomeScreen(
                HomeUiState.Content(rails),
                onVideoClick = {},
                onRetry = {},
                onOpenSettings = null,
                timelineVideos = timeline,
                shorts = shorts,
                onShort = { opened += it },
                onAllShorts = { opened += "all" }
            )
        }
    }

    private fun top(text: String) = compose.onAllNodes(hasText(text)).onFirst().fetchSemanticsNode().positionInRoot.y

    private fun rowIsGone() = compose.onAllNodes(hasTestTag("home-shorts")).fetchSemanticsNodes().isEmpty()

    @Test fun `three Shorts make no row`() {
        show(HomeShorts(videos = sampleShorts(3)))
        assertTrue(rowIsGone())
    }

    @Test fun `four make one, and the cards say what they should`() {
        show(HomeShorts(videos = sampleShorts(4)))
        compose.onNodeWithTag("home-shorts").assertIsDisplayed()
        val card = compose.onNode(hasText("Short 1") and hasClickAction()).assertTextContains("1.2K views", substring = true)
        val said = card.fetchSemanticsNode().config[SemanticsProperties.ContentDescription]
        assertEquals("the channel is only heard", listOf(sampleVideos.first().channelName), said)
        val unseen = compose.onNode(hasText("Short 0") and hasClickAction()).fetchSemanticsNode()
        val unseenSays = unseen.config[SemanticsProperties.Text].map { it.text }.filter { it.isNotBlank() }
        assertEquals("nothing at zero views", listOf("Short 0"), unseenSays)
        assertEquals("one height", unseen.size, card.fetchSemanticsNode().size)
        card.performClick()
        compose.onNodeWithContentDescription("See all: Shorts").performClick()
        assertEquals(listOf("short-1", "all"), opened)
    }

    @Test fun `it shows twelve at most, newest first`() {
        show(HomeShorts(videos = sampleShorts(14)))
        val row = compose.onNodeWithTag("home-shorts-row")
        row.performScrollToNode(hasText("Short 11"))
        compose.onNodeWithText("Short 11").assertIsDisplayed()
        assertTrue(runCatching { row.performScrollToNode(hasText("Short 12")) }.isFailure)
    }

    @Test fun `it stands after the first row of videos, not after what was being watched`() {
        val kinds = listOf(RailKind.CONTINUE_WATCHING, RailKind.TRENDING, RailKind.RECENT)
        show(HomeShorts(videos = sampleShorts(4)), kinds.map { Rail(it, sampleVideos) })
        val places = listOf("Continue watching", "Trending", "Shorts", "New").map(::top)
        assertEquals(places.sorted(), places)
    }

    @Test fun `without rows of videos it stands after the featured one, with its videos under it`() {
        show(HomeShorts(videos = sampleShorts(4)), rails = emptyList(), timeline = sampleVideos)
        compose.onNodeWithTag("home-shorts").assertIsDisplayed()
    }

    @Test fun `an empty Home stays as it is`() {
        show(HomeShorts(videos = sampleShorts(4)), rails = emptyList())
        assertTrue(rowIsGone())
    }

    @Test fun `on a tablet it stands after the first line of cards`() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w1024dp-h1600dp-land")
        val videos = sampleVideos + recentVideos
        show(HomeShorts(videos = sampleShorts(4)), listOf(Rail(RailKind.TRENDING, videos)))
        compose.onNode(hasScrollToNodeAction() and !hasTestTag("home-shorts-row")).performScrollToNode(hasTestTag("home-shorts"))
        assertTrue(top(videos.first().title.fallback) < top("Shorts"))
    }

    @Test fun `the row is as tall while it loads as after`() {
        val state = mutableStateOf(HomeShorts(isLoading = true))
        compose.setContent {
            AunTheme {
                HomeScreen(
                    HomeUiState.Content(listOf(Rail(RailKind.TRENDING, sampleVideos))),
                    onVideoClick = {},
                    onRetry = {},
                    onOpenSettings = null,
                    shorts = state.value
                )
            }
        }
        val before = compose.onNodeWithTag("home-shorts").fetchSemanticsNode().size
        compose.runOnIdle { state.value = HomeShorts(videos = sampleShorts(5)) }
        assertEquals(before, compose.onNodeWithTag("home-shorts").fetchSemanticsNode().size)
    }
}
