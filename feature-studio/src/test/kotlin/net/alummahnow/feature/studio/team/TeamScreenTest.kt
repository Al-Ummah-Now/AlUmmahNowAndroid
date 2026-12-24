package net.alummahnow.feature.studio.team

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import net.alummahnow.core.bridge.studio.ChannelRole
import net.alummahnow.core.bridge.studio.ChannelTeam
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.TeamInvite
import net.alummahnow.core.bridge.studio.TeamMember
import net.alummahnow.core.bridge.studio.TeamPerson
import net.alummahnow.design.theme.AunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What each role finds on the page, and that what cannot be undone asks first. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class TeamScreenTest {
    @get:Rule val compose = createComposeRule()
    private val done = mutableListOf<String>()

    private fun show(role: ChannelRole) {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h2400dp")
        val members = listOf(
            TeamMember("owner", ChannelRole.OWNER, "Amina", isYou = role == ChannelRole.OWNER),
            TeamMember("admin", ChannelRole.ADMIN, "Yusuf", isYou = role == ChannelRole.ADMIN),
            TeamMember("other", ChannelRole.ADMIN, "Khadija"),
            TeamMember("editor", ChannelRole.EDITOR, "Maryam")
        )
        val invites = listOf(
            TeamInvite("ia", ChannelRole.ADMIN, "2099-01-01T00:00:00Z", "Bilal"),
            TeamInvite("ie", ChannelRole.EDITOR, "2099-01-01T00:00:00Z", inviteeEmail = "x@example.org")
        )
        val actions = TeamActions(
            onRole = { m, r -> done += "role ${m.userId} ${r.apiValue}" },
            onRemove = { done += "remove ${it.userId}" },
            onCancel = { done += "cancel ${it.id}" },
            onLeave = { done += "leave" },
            onActivity = { done += "activity $it" }
        )
        val channel = StudioChannel("c1", "C", role = role, capabilities = teamCapabilities(role))
        compose.setContent {
            AunTheme { TeamScreen(TeamUiState(ChannelTeam(members, invites)), channel, actions, {}) }
        }
    }

    private fun count(tag: String, expected: Int) = compose.onAllNodes(hasTestTag(tag)).assertCountEquals(expected)
    private fun tap(tag: String) = compose.onNodeWithTag(tag).performClick()

    @Test
    fun `the owner manages everyone but the owner, and cannot leave`() {
        show(ChannelRole.OWNER)
        listOf("admin", "other", "editor").forEach { count("team-role-$it", 1) }
        count("team-role-owner", 0)
        count("team-remove-owner", 0)
        count("team-cancel-ia", 1)
        count("team-leave", 0)
        tap("team-invite-role")
        count("team-invite-role-admin", 1)
    }

    @Test
    fun `an admin manages editors and moderators only, and can leave`() {
        show(ChannelRole.ADMIN)
        listOf("owner", "admin", "other").forEach { count("team-role-$it", 0) }
        count("team-role-editor", 1)
        count("team-cancel-ia", 0)
        count("team-cancel-ie", 1)
        tap("team-invite-role")
        count("team-invite-role-admin", 0)
        count("team-invite-role-moderator", 1)
    }

    @Test
    fun `removing and leaving ask first, canceling an invitation does not`() {
        show(ChannelRole.ADMIN)
        tap("team-remove-editor")
        assertTrue(done.isEmpty())
        tap("confirm-ok")
        tap("team-leave")
        tap("confirm-cancel")
        tap("team-leave")
        tap("confirm-ok")
        tap("team-cancel-ie")
        tap("team-role-editor")
        tap("team-role-editor-moderator")
        assertEquals(listOf("remove editor", "leave", "cancel ie", "role editor moderator"), done)
    }

    @Test
    fun `controls say whom they are about and are 48dp high`() {
        show(ChannelRole.OWNER)
        compose.onNodeWithContentDescription("Remove, Maryam").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("team-role-editor").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("team-cancel-ie").assertHeightIsAtLeast(48.dp)
        tap("team-tab-activity")
        compose.waitForIdle()
        assertEquals(listOf("activity false"), done)
    }

    /** A phone's keyboard leaves about this much of the page, with the field at its lower edge. */
    @Test
    fun `suggestions come into view above the keyboard`() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h480dp")
        val members = (1..4).map { TeamMember("m$it", ChannelRole.EDITOR, "Member $it") }
        val found = listOf("huda", "hudhayfa", "hud").map { TeamPerson(it, it, it) }
        val state = mutableStateOf(TeamUiState(ChannelTeam(members), invitee = "@hu"))
        val channel = StudioChannel("c1", "C", role = ChannelRole.OWNER, capabilities = teamCapabilities(ChannelRole.OWNER))
        compose.setContent { AunTheme { TeamScreen(state.value, channel, TeamActions(), {}) } }
        compose.onNodeWithTag("team-invitee").performScrollTo()
        compose.waitForIdle()
        state.value = state.value.copy(people = found)
        compose.waitForIdle()
        compose.onNodeWithTag("team-invitee").assertIsDisplayed()
        found.forEach { compose.onNodeWithTag("team-suggestion-${it.handle}").assertIsDisplayed() }
    }

    @Test
    fun `a failed load names what did not load, in English`() =
        failedLoads("en-ldltr", "We couldn’t load the activity. Please try again.", "We couldn’t load your invitations. Please try again.")

    @Test
    fun `a failed load names what did not load, in Arabic`() =
        failedLoads("ar-ldrtl", "تعذّر تحميل النشاط. حاول مرة أخرى.", "تعذّر تحميل دعواتك. حاول مرة أخرى.")

    private fun failedLoads(language: String, activity: String, invitations: String) {
        RuntimeEnvironment.setQualifiers("$language-w411dp-h2400dp")
        val page = mutableStateOf("team")
        val state = TeamUiState(ChannelTeam(emptyList(), emptyList()), activity = TeamActivityState(failed = true))
        val channel = StudioChannel("c1", "C", role = ChannelRole.OWNER, capabilities = teamCapabilities(ChannelRole.OWNER))
        compose.setContent {
            AunTheme {
                if (page.value == "team") {
                    TeamScreen(state, channel, TeamActions(), {})
                } else {
                    InvitationsScreen(InvitationsUiState(failed = true), emptySet(), InvitationsActions(), {})
                }
            }
        }
        tap("team-tab-activity")
        compose.onNodeWithText(activity).assertIsDisplayed()
        page.value = "invitations"
        compose.onNodeWithText(invitations).assertIsDisplayed()
    }
}
