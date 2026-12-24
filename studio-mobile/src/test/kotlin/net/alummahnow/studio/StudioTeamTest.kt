package net.alummahnow.studio

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.flow.MutableSharedFlow
import net.alummahnow.core.bridge.studio.ChannelInvitation
import net.alummahnow.core.bridge.studio.ChannelRole
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.design.theme.AunTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The way to a channel's team, out of a channel, and into one, through the whole Studio shell. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = TALL)
class StudioTeamTest {
    @get:Rule val compose: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule<ComponentActivity>()

    private val base = Files.createTempDirectory("aun-studio-team").toFile()
    private val repo = FakeStudioRepository(StudioChannel("ca", "Channel A"))
    private val teams = FakeTeams(repo)
    private val links = MutableSharedFlow<String>(extraBufferCapacity = 4)
    private val opened = mutableListOf<String>()
    private lateinit var container: FakeContainer

    @Before fun start() {
        RuntimeEnvironment.setQualifiers(TALL)
        container = FakeContainer(base, FakeSession("a"), mapOf("a" to repo)).also { it.teams = teams }
    }

    @After fun stop() {
        base.deleteRecursively()
    }

    private fun show(role: ChannelRole, until: String = "tab-create") {
        repo.channel = repo.channel.copy(role = role, capabilities = setOf(StudioChannel.VIDEO_UPLOAD, StudioChannel.VIDEO_VIEW_PRIVATE))
        compose.setContent {
            AunTheme { StudioApp(container, MutableSharedFlow(), openInBrowser = { opened.add(it) }, links = links) }
        }
        waitFor(until)
    }

    private fun count(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size
    private fun waitFor(tag: String) = compose.waitUntil(WAIT_MS) { count(tag) > 0 }
    private fun waitGone(tag: String) = compose.waitUntil(WAIT_MS) { count(tag) == 0 }
    private fun tap(tag: String) = compose.onNodeWithTag(tag).performClick()

    private fun openMenu() {
        tap("account-button")
        waitFor("switch-channel")
    }

    private fun follow(path: String) = compose.runOnIdle { links.tryEmit("https://${BuildConfig.WEB_HOST}$path") }

    private fun invitation() =
        ChannelInvitation("i1", ChannelRole.EDITOR, StudioChannel("cz", "Lessons"), "2099-01-01T00:00:00Z", "Amina")

    @Test
    fun theOwnerOpensPermissionsAndHasNoLeave() {
        show(ChannelRole.OWNER)
        openMenu()
        compose.onAllNodes(hasTestTag("channel-leave")).assertCountEquals(0)
        compose.onAllNodes(hasTestTag("channel-invitations")).assertCountEquals(0)
        tap("channel-permissions")
        waitFor("team-empty")
        compose.onNodeWithTag("team-invite-form").assertIsDisplayed()
        tap("team-back")
        waitFor("tab-create")
    }

    @Test
    fun anEditorHasNoPermissionsButCanLeaveAndAFailureStaysInTheDialog() {
        show(ChannelRole.EDITOR)
        openMenu()
        compose.onAllNodes(hasTestTag("channel-permissions")).assertCountEquals(0)
        tap("channel-leave")
        waitFor("leave-dialog")
        teams.leaveError = IOException("offline")
        tap("confirm-ok")
        waitFor("leave-error")
        assertTrue(teams.removed.isEmpty())
        teams.leaveError = null
        tap("confirm-ok")
        waitGone("leave-dialog")
        assertEquals(listOf("ca a"), teams.removed)
        waitFor("first-channel")
    }

    @Test
    fun someoneWithoutAChannelAcceptsAnInvitationAndOpensIt() {
        repo.withoutChannel = true
        teams.received = listOf(invitation())
        show(ChannelRole.OWNER, until = "first-channel-invitations")
        tap("first-channel-invitations")
        waitFor("invitation-accept-i1")
        tap("invitation-accept-i1")
        waitFor("invitations-open")
        tap("invitations-open")
        waitGone("invitations-page")
        openMenu()
        compose.onNodeWithTag("channel-leave").assertIsDisplayed()
    }

    @Test
    fun theMenuCountsInvitations() {
        teams.received = listOf(invitation())
        show(ChannelRole.OWNER)
        openMenu()
        waitFor("channel-invitations")
        tap("channel-invitations")
        waitFor("invitation-i1")
        tap("team-back")
        waitFor("tab-create")
    }

    @Test
    fun theTeamNotificationsOpenTheirPages() {
        teams.received = listOf(invitation())
        show(ChannelRole.OWNER)
        follow("/settings/channel/ca/team")
        waitFor("team-people")
        follow("/settings/channel-invites")
        waitFor("invitation-i1")
        follow("/en/studio/ca/settings/permissions")
        waitFor("team-people")
        assertTrue(opened.isEmpty())
    }

    @Test
    fun aLinkToATeamThePersonMayNotSeeSaysSo() {
        show(ChannelRole.EDITOR)
        follow("/settings/channel/ca/team")
        waitFor("team-load-error")
        compose.onAllNodes(hasTestTag("team-invite-form")).assertCountEquals(0)
    }

    @Test
    fun onlyTheTeamsOwnPathsAreTeamPages() {
        assertEquals(TeamDestination.Invitations, teamDestination("/ar/settings/channel-invites"))
        assertEquals("c1", (teamDestination("/en/settings/channel/c1/team") as TeamDestination.Permissions).link.channelId)
        listOf("/settings/channel/c1", "/settings/channel/c1/team/x", "/settings/channel/a%2Fb/team", "/settings/theme", "/").forEach {
            assertNull(it, teamDestination(it))
        }
    }

    private companion object {
        const val WAIT_MS = 10_000L
    }
}

private const val TALL = "en-ldltr-w411dp-h2400dp-port-mdpi"
