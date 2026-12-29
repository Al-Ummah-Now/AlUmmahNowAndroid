package net.alummahnow.studio

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.nio.file.Files
import kotlinx.coroutines.flow.MutableSharedFlow
import net.alummahnow.core.bridge.studio.ChannelRole
import net.alummahnow.core.bridge.studio.CollaborationState
import net.alummahnow.core.bridge.studio.Collaborators
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.fixtures.CollabFixture
import net.alummahnow.fixtures.CollabFixture.collaboration
import net.alummahnow.fixtures.CollabFixture.invited
import net.alummahnow.fixtures.FakeCollaborations
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Collaborations through the whole Studio shell: the ways in, and nothing of it while the feature is off. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = SCREEN)
class StudioCollaborationsTest {
    @get:Rule val compose: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule<ComponentActivity>()

    private val base = Files.createTempDirectory("aun-studio-collab").toFile()
    private val repo = FakeStudioRepository(StudioChannel("ca", "Channel A")).apply { videos = listOf(StudioVideo("v1", "Talk")) }

    /** The invitation is for the person's other channel. */
    private val server = FakeCollaborations(
        saved = Collaborators("r1", 10, listOf(invited(CollabFixture.nur, CollaborationState.WAITING))),
        collaborations = listOf(collaboration("i1"))
    )
    private val links = MutableSharedFlow<String>(extraBufferCapacity = 4)
    private val opened = mutableListOf<String>()
    private lateinit var container: FakeContainer

    @Before fun start() {
        RuntimeEnvironment.setQualifiers(SCREEN)
        container = FakeContainer(base, FakeSession("a"), mapOf("a" to repo)).also { it.collaborations = server }
    }

    @After fun stop() {
        base.deleteRecursively()
    }

    private fun show(isOn: Boolean = true, role: ChannelRole = ChannelRole.OWNER) {
        val can = setOf(StudioChannel.VIDEO_UPLOAD, StudioChannel.VIDEO_VIEW_PRIVATE, "video.edit") +
            if (role == ChannelRole.OWNER) setOf("channel.edit") else emptySet()
        repo.channel = repo.channel.copy(role = role, capabilities = can)
        repo.joined += StudioChannel("nur", "Nur Channel", role = role, capabilities = can)
        repo.featuresResult = UserFeatures(setOfNotNull(UserFeatures.UPLOAD, UserFeatures.COLLABORATIONS.takeIf { isOn }))
        compose.setContent {
            AunTheme { StudioApp(container, MutableSharedFlow(), openInBrowser = { opened.add(it) }, links = links) }
        }
        // Two channels: the person picks one first
        waitFor("channel-ca")
        tap("channel-ca")
        waitFor("tab-create")
    }

    private fun count(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size
    private fun waitFor(tag: String) = compose.waitUntil(WAIT_MS) { count(tag) > 0 }
    private fun waitGone(tag: String) = compose.waitUntil(WAIT_MS) { count(tag) == 0 }
    private fun tap(tag: String) = compose.onNodeWithTag(tag).performClick()
    private fun follow(path: String) = compose.runOnIdle { links.tryEmit("https://${BuildConfig.WEB_HOST}$path") }

    @Test
    fun withTheFeatureOffThereIsNothingOfIt() {
        show(isOn = false)
        tap("tab-content")
        compose.waitForIdle()
        compose.onAllNodes(hasTestTag("content-section-collaborations")).assertCountEquals(0)
        tap("account-button")
        waitFor("switch-channel")
        compose.onAllNodes(hasTestTag("channel-collaborations")).assertCountEquals(0)
        assertTrue(server.log.toString(), server.log.isEmpty())
    }

    @Test
    fun withTheFeatureOffTheEditPageIsAsBefore() {
        show(isOn = false)
        follow("/en/studio/ca/content/videos/v1/edit")
        waitFor("edit-title")
        compose.waitForIdle()
        assertEquals(0, count("collaborators-field"))
        assertTrue(server.log.toString(), server.log.isEmpty())
    }

    @Test
    fun invitationsAreInContentAndAreAnsweredThere() {
        show()
        tap("tab-content")
        waitFor("content-section-collaborations")
        tap("content-section-collaborations")
        waitFor("collaboration-i1")
        tap("collab-accept-i1")
        waitGone("collaboration-i1")
        assertTrue("accept i1" in server.log)
    }

    @Test
    fun aJoinedVideosNumbersOpenAndBackReturnsToTheJoinedVideos() {
        server.collaborations = listOf(collaboration("j1", CollaborationState.ACCEPTED, analytics = true))
        show()
        tap("tab-content")
        waitFor("content-section-collaborations")
        tap("content-section-collaborations")
        waitFor("collab-view-joined")
        tap("collab-view-joined")
        waitFor("collab-numbers-j1")
        tap("collab-numbers-j1")
        waitFor("shared-analytics-title")
        assertTrue(server.log.toString(), "analytics j1 28" in server.log)
        tap("range-7")
        compose.waitUntil(WAIT_MS) { "analytics j1 7" in server.log }
        tap("shared-analytics-back")
        waitFor("collab-numbers-j1")
        assertEquals(0, count("shared-analytics"))
    }

    @Test
    fun anInvitationsLinkOpensItOnTheChannelItIsFor() {
        show()
        follow("/studio/collaborations/i1")
        waitFor("collab-preview")
        assertTrue(server.log.toString(), "collaboration i1" in server.log && "preview i1" in server.log)
        assertTrue(opened.toString(), opened.isEmpty())
    }

    @Test
    fun aLinkToAnInvitationThatIsGoneSaysSo() {
        show()
        follow("/studio/collaborations/gone")
        compose.waitUntil(WAIT_MS) {
            compose.onAllNodes(hasText("This invitation is no longer open.")).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(0, count("collab-preview"))
    }

    @Test
    fun theFieldIsOnTheEditPageAndSavedWithIt() {
        show()
        follow("/en/studio/ca/content/videos/v1/edit")
        waitFor("collab-row-nur")
        compose.onNodeWithTag("edit-save").assertIsNotEnabled()
        tap("collab-analytics-nur")
        tap("edit-save")
        compose.waitUntil(WAIT_MS) { "save v1 nur+" in server.log }
    }

    @Test
    fun theSettingsOpenFromTheMenuAndFromTheirLink() {
        show()
        tap("account-button")
        waitFor("channel-collaborations")
        tap("channel-collaborations")
        waitFor("collab-settings-save")
        tap("collab-settings-back")
        waitFor("tab-create")
        follow("/studio/ca/settings/collaborations")
        waitFor("collab-settings-save")
    }

    @Test
    fun anEditorSeesInvitationsButNotTheSettings() {
        show(role = ChannelRole.EDITOR)
        tap("account-button")
        waitFor("switch-channel")
        compose.onAllNodes(hasTestTag("channel-collaborations")).assertCountEquals(0)
        follow("/studio/ca/content/collaborations")
        waitFor("collaboration-i1")
    }

    private companion object {
        const val WAIT_MS = 10_000L
    }
}

private const val SCREEN = "en-ldltr-w411dp-h2400dp-port-mdpi"
