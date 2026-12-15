package net.alummahnow.studio

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import kotlinx.coroutines.flow.emptyFlow
import net.alummahnow.core.bridge.playlistsuggest.DemoPlaylistSuggestRepository
import net.alummahnow.core.bridge.studio.ChannelRole
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.StudioPlaylist
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** `playlistSuggestions` in Studio › Content › Playlists: the banner, the Suggested screen, create, and Choose videos. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class StudioPlaylistSuggestTest {
    @get:Rule val compose = createComposeRule()

    @get:Rule val tmp = TemporaryFolder()

    private val suggest = DemoPlaylistSuggestRepository()

    private lateinit var repo: FakeStudioRepository

    private fun launch(channel: StudioChannel, features: Set<String>) {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port-xxhdpi")
        val session = FakeSession("u1")
        repo = FakeStudioRepository(channel).apply {
            hideDashboard = true
            featuresResult = UserFeatures(features)
            videos = StudioLibrary.published
            playlistsResult = listOf(StudioPlaylist(DemoPlaylistSuggestRepository.EXISTING_PLAYLIST_ID, "Weekend classes", true))
        }
        val container = FakeContainer(File(tmp.root, "studio"), session, mapOf("u1" to repo)).also { it.suggest = suggest }
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                StudioApp(container = container, redirects = emptyFlow(), openInBrowser = { true })
            }
        }
    }

    private fun waitFor(tag: String) = compose.waitUntil(TIMEOUT_MS) {
        compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun playlistsTabAndBannerAreHiddenWhenTheSwitchIsOff() {
        launch(StudioChannel("c1", "Al Ummah Now", role = ChannelRole.OWNER), setOf(UserFeatures.UPLOAD))
        waitFor("status-published")
        compose.onAllNodesWithTag("content-section-playlists").assertCountEquals(0)
    }

    @Test
    fun moderatorSeesNoPlaylistsEvenWithTheSwitchOn() {
        val mod = StudioChannel("c1", "Al Ummah Now", role = ChannelRole.MODERATOR, capabilities = setOf(StudioChannel.COMMENT_MODERATE))
        launch(mod, setOf(UserFeatures.PLAYLIST_SUGGESTIONS))
        waitFor("status-published")
        compose.onAllNodesWithTag("content-section-playlists").assertCountEquals(0)
    }

    @Test
    fun bannerOpensSuggestedAndCreateOpensTheNewPlaylistsPicker() {
        launch(StudioChannel("c1", "Al Ummah Now", role = ChannelRole.OWNER), setOf(UserFeatures.PLAYLIST_SUGGESTIONS))
        waitFor("content-section-playlists")
        compose.onNodeWithTag("content-section-playlists").performClick()
        waitFor("suggested-banner")
        // Without studioDuplicates a playlist offers Add videos and no Find duplicates.
        compose.onAllNodesWithTag("studio-playlist-find-dup-${DemoPlaylistSuggestRepository.EXISTING_PLAYLIST_ID}").assertCountEquals(0)
        compose.onNodeWithTag("suggested-banner").performClick()
        waitFor("suggestion-${DemoPlaylistSuggestRepository.FIQH_ID}")

        compose.onNodeWithTag("suggest-list").performScrollToNode(hasTestTag("suggest-review-${DemoPlaylistSuggestRepository.FIQH_ID}"))
        compose.onNodeWithTag("suggest-review-${DemoPlaylistSuggestRepository.FIQH_ID}").performClick()
        waitFor("suggest-create")
        compose.onNodeWithTag("suggest-list").performScrollToNode(hasTestTag("suggest-create"))
        compose.onNodeWithTag("suggest-create").performClick()
        waitFor("suggest-open-playlist")
        assertTrue(suggest.calls.any { it.startsWith("create:public:12") })

        compose.onNodeWithTag("suggest-list").performScrollToNode(hasTestTag("suggest-open-playlist"))
        repo.hideDashboard = false
        compose.onNodeWithTag("suggest-open-playlist").performClick()
        waitFor("video-picker-screen")
    }

    @Test
    fun addVideosPicksASuggestedVideoAndReturnsWithANotice() {
        launch(StudioChannel("c1", "Al Ummah Now", role = ChannelRole.OWNER), setOf(UserFeatures.PLAYLIST_SUGGESTIONS))
        waitFor("content-section-playlists")
        compose.onNodeWithTag("content-section-playlists").performClick()
        val add = "studio-playlist-add-videos-${DemoPlaylistSuggestRepository.EXISTING_PLAYLIST_ID}"
        waitFor(add)
        // The landing skips the dashboard; the picker then reads the channel's videos.
        repo.hideDashboard = false
        compose.onNodeWithTag(add).performClick()
        waitFor("picker-suggested-fiqh-5")
        compose.onNodeWithTag("picker-suggested-fiqh-5").performClick()
        compose.onNodeWithTag("picker-add").performClick()
        waitFor("playlists-added-notice")
        assertTrue("add:${DemoPlaylistSuggestRepository.EXISTING_PLAYLIST_ID}:fiqh-5" in suggest.calls)
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
