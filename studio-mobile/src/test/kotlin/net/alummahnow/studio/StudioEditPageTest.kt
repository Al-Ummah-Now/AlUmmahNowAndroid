package net.alummahnow.studio

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.nio.file.Files
import kotlinx.coroutines.flow.MutableSharedFlow
import net.alummahnow.core.bridge.studio.ChannelRole
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.StudioPlaylist
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.design.theme.AunTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

private const val SCREEN = "en-ldltr-w411dp-h2400dp-port-mdpi"
private const val WAIT_MS = 10_000L

/** The edit page's publish time and playlists in the whole app: who has them, and the Terms on the way. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = SCREEN)
class StudioEditPageTest {
    @get:Rule val compose: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule<ComponentActivity>()

    private val base = Files.createTempDirectory("aun-studio-edit").toFile()
    private val links = MutableSharedFlow<String>(extraBufferCapacity = 4)
    private val repo = FakeStudioRepository(StudioChannel("ca", "Channel A")).apply {
        videos = listOf(StudioVideo("vid", "Upload", isPublic = false, channelId = "ca"))
        playlistsResult = listOf(StudioPlaylist("p1", "Series", true))
    }

    @Before fun start() = RuntimeEnvironment.setQualifiers(SCREEN)

    @After fun stop() {
        base.deleteRecursively()
    }

    private fun count(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size
    private fun waitFor(tag: String) = compose.waitUntil(WAIT_MS) { count(tag) > 0 }

    private fun tap(tag: String) {
        waitFor(tag)
        compose.onNodeWithTag(tag).performScrollTo().performClick()
    }

    private fun openEditPage() {
        val container = FakeContainer(base, FakeSession("a"), mapOf("a" to repo))
        compose.setContent { AunTheme { StudioApp(container, MutableSharedFlow(), openInBrowser = { true }, links = links) } }
        waitFor("tab-content")
        compose.runOnIdle { links.tryEmit("https://${BuildConfig.WEB_HOST}/en/studio/ca/content/videos/vid/edit") }
        waitFor("edit-title")
    }

    @Test
    fun itPublishesOnceTheTermsAreAcceptedAndTicksPlaylists() {
        openEditPage()
        repo.termsAccepted = false
        tap("edit-schedule-publish")
        tap("edit-schedule-terms")
        waitFor("creator-terms-checkbox")
        compose.onNodeWithTag("creator-terms-checkbox").performClick()
        compose.onNodeWithTag("creator-terms-agree").performClick()
        waitFor("edit-schedule-public")
        assertEquals(1, repo.accepts)
        tap("edit-playlist-p1")
        waitFor("edit-playlists-note")
        assertEquals(listOf("publish vid", "publish vid", "add p1 vid"), repo.edits)
    }

    @Test
    fun aRoleThatMayOnlyEditHasNeither() {
        repo.channel = repo.channel.copy(role = ChannelRole.EDITOR, capabilities = setOf(StudioChannel.VIDEO_EDIT))
        openEditPage()
        compose.waitForIdle()
        assertEquals(0, count("edit-schedule"))
        assertEquals(0, count("edit-playlists"))
    }
}
