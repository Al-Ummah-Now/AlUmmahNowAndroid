package net.alummahnow.studio

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import kotlinx.coroutines.flow.emptyFlow
import net.alummahnow.core.bridge.studio.ChannelRole
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.StudioPlaylist
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Verifies `studioDuplicates` feature gating and role capabilities in Studio › Content. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class StudioDuplicatesGateTest {
    @get:Rule val compose = createComposeRule()

    @get:Rule val tmp = TemporaryFolder()

    private fun launchStudio(
        channel: StudioChannel,
        features: UserFeatures,
        playlists: List<StudioPlaylist> = listOf(StudioPlaylist("p1", "Tafsir series", true))
    ) {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port-xxhdpi")
        val session = FakeSession("u1")
        val repo = FakeStudioRepository(channel).apply {
            hideDashboard = true
            featuresResult = features
            videos = StudioLibrary.published
            playlistsResult = playlists
        }
        val container = FakeContainer(File(tmp.root, "studio"), session, mapOf("u1" to repo))
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                StudioApp(container = container, redirects = emptyFlow(), openInBrowser = { true })
            }
        }
    }

    @Test
    fun duplicatesAndPlaylistsSubTabsStayHiddenWhenFeatureIsOff() {
        val owner = StudioChannel("c1", "Al Ummah Now", role = ChannelRole.OWNER)
        launchStudio(owner, UserFeatures(setOf(UserFeatures.UPLOAD)))
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag("status-published")).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithTag("content-section-duplicates").assertCountEquals(0)
        compose.onAllNodesWithTag("content-section-playlists").assertCountEquals(0)
    }

    @Test
    fun moderatorSeesNoDuplicatesOrPlaylistsEvenWhenFeatureIsOn() {
        val mod = StudioChannel("c1", "Al Ummah Now", role = ChannelRole.MODERATOR, capabilities = setOf(StudioChannel.COMMENT_MODERATE))
        launchStudio(mod, UserFeatures(setOf(UserFeatures.STUDIO_DUPLICATES)))
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodes(hasTestTag("status-published")).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithTag("content-section-duplicates").assertCountEquals(0)
        compose.onAllNodesWithTag("content-section-playlists").assertCountEquals(0)
    }

    @Test
    fun ownerWithFeatureOnCanOpenDuplicatesAndStudioPlaylistFindDuplicates() {
        val owner = StudioChannel("c1", "Al Ummah Now", role = ChannelRole.OWNER)
        launchStudio(owner, UserFeatures(setOf(UserFeatures.STUDIO_DUPLICATES)))
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodes(hasTestTag("content-section-duplicates")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("content-section-duplicates").performClick()
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodes(hasTestTag("studio-duplicates-screen")).fetchSemanticsNodes().isNotEmpty()
        }

        compose.onNodeWithTag("content-section-playlists").performClick()
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodes(hasTestTag("studio-playlist-find-dup-p1")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("studio-playlist-find-dup-p1").performClick()
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodes(hasTestTag("playlist-duplicates-screen")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
