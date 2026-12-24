package net.alummahnow.feature.studio.team

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import net.alummahnow.core.bridge.studio.ChannelInvitation
import net.alummahnow.core.bridge.studio.ChannelRole
import net.alummahnow.core.bridge.studio.ChannelTeam
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.StudioError
import net.alummahnow.core.bridge.studio.TeamActivity
import net.alummahnow.core.bridge.studio.TeamActivityPage
import net.alummahnow.core.bridge.studio.TeamInvite
import net.alummahnow.core.bridge.studio.TeamInvitee
import net.alummahnow.core.bridge.studio.TeamMember
import net.alummahnow.core.bridge.studio.TeamPerson
import net.alummahnow.core.bridge.studio.TeamRefusal
import net.alummahnow.feature.studio.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TeamViewModelTest {
    private val scheduler = TestCoroutineScheduler()
    private val owner = TeamMember("u1", ChannelRole.OWNER, "Amina", isYou = true)
    private val editor = TeamMember("u2", ChannelRole.EDITOR, "Yusuf")
    private val invite = TeamInvite("i1", ChannelRole.EDITOR, "2027-01-03T00:00:00Z", "Maryam")
    private val repo = FakeTeam(ChannelTeam(listOf(owner, editor), listOf(invite)))
    private var changed = 0
    private var left = 0

    @Before fun main() = Dispatchers.setMain(UnconfinedTestDispatcher(scheduler))

    @After fun reset() = Dispatchers.resetMain()

    private fun open() = TeamViewModel(repo, "c1", "u1", { changed++ }, { left++ })
    private val TeamViewModel.now get() = state.value

    private fun refuse(reason: TeamRefusal?) {
        repo.refusal = reason?.let(StudioError::TeamRefused)
    }

    @Test
    fun `each of the server's refusals is said beside the control, in the web's words`() {
        val own = mapOf(
            TeamRefusal.PERSON_NOT_FOUND to R.string.studio_team_errors_person_not_found,
            TeamRefusal.ALREADY_MEMBER to R.string.studio_team_errors_already_member,
            TeamRefusal.CANNOT_INVITE_OWNER to R.string.studio_team_errors_cannot_invite_owner,
            TeamRefusal.MEMBER_LIMIT to R.string.studio_team_errors_member_limit,
            TeamRefusal.FORBIDDEN to R.string.studio_team_errors_forbidden,
            TeamRefusal.ALREADY_INVITED to R.string.studio_team_errors_already_invited,
            TeamRefusal.PENDING_LIMIT to R.string.studio_team_errors_pending_limit,
            TeamRefusal.RATE_LIMITED to R.string.studio_team_errors_rate_limited,
            TeamRefusal.SHARED_LIMIT to R.string.studio_team_errors_shared_limit,
            TeamRefusal.INVITE_NOT_FOUND to R.string.studio_team_errors_invite_not_found,
            TeamRefusal.INVALID_EMAIL to R.string.studio_team_errors_invalid_email
        )
        val vm = open()
        TeamRefusal.entries.forEach { reason ->
            refuse(reason)
            val words = own[reason] ?: R.string.studio_team_errors_generic
            vm.type("@maryam")
            vm.invite()
            assertEquals(TeamMessage(words, true, TeamPlace.Form), vm.now.messageAt(TeamPlace.Form))
            assertEquals("@maryam", vm.now.invitee)
            vm.changeRole(editor, ChannelRole.MODERATOR)
            assertEquals(words, vm.now.messageAt(TeamPlace.Member("u2"))?.text)
            vm.remove(editor)
            assertEquals(words, vm.now.messageAt(TeamPlace.Member("u2"))?.text)
            vm.cancel(invite)
            assertEquals(words, vm.now.messageAt(TeamPlace.Invitation("i1"))?.text)
            vm.leave()
            assertEquals(words, vm.now.messageAt(TeamPlace.Leave)?.text)
        }
        assertEquals(0, left)
        repo.refusal = IOException("offline")
        vm.cancel(invite)
        assertEquals(R.string.studio_team_errors_generic, vm.now.message?.text)
    }

    @Test
    fun `an invitation is sent once, then the field is empty and the role stays`() {
        val vm = open()
        assertFalse(vm.now.canInvite)
        vm.type(" yusuf @example.org ")
        assertEquals("yusuf@example.org", vm.now.invitee)
        vm.chooseRole(ChannelRole.MODERATOR)
        vm.invite()
        assertEquals("invite ${TeamInvitee.Email("yusuf@example.org")} moderator", repo.log.last())
        assertEquals("" to ChannelRole.MODERATOR, vm.now.invitee to vm.now.role)
        assertEquals(TeamMessage(R.string.studio_team_invited, false, TeamPlace.Form), vm.now.message)
        vm.invite()
        assertEquals(1, repo.log.count { it.startsWith("invite") })
    }

    @Test
    fun `people are suggested from two characters, never for an address, and never the channel itself`() {
        repo.people = listOf(TeamPerson("c1", "This one", "this"), TeamPerson("c5", "Yusuf", "yusuf"))
        val vm = open()
        fun type(text: String) {
            vm.type(text)
            scheduler.advanceUntilIdle()
        }
        type("y")
        type("yusuf@example.org")
        assertTrue(repo.log.none { it.startsWith("people") })
        vm.type("@yu")
        type("@yus")
        assertEquals(listOf("people yus"), repo.log.filter { it.startsWith("people") })
        assertEquals(listOf("yusuf"), vm.now.people.map { it.handle })
        vm.pick(vm.now.people.single())
        assertEquals("@yusuf", vm.now.invitee)
        assertTrue(vm.now.people.isEmpty())
    }

    @Test
    fun `a role change, a removal and a canceled invitation show at once`() {
        val vm = open()
        vm.changeRole(editor, ChannelRole.EDITOR)
        assertEquals(listOf("team"), repo.log)
        vm.changeRole(editor, ChannelRole.ADMIN)
        assertEquals(ChannelRole.ADMIN, vm.now.team?.members?.last()?.role)
        assertEquals(R.string.studio_team_role_saved, vm.now.messageAt(TeamPlace.Member("u2"))?.text)
        vm.remove(editor)
        assertEquals(listOf("u1"), vm.now.team?.members?.map { it.userId })
        // The row is gone, so the message stands above the list.
        assertEquals(R.string.studio_team_removed, vm.now.messageAt(TeamPlace.People)?.text)
        vm.cancel(invite)
        assertTrue(vm.now.team!!.invites.isEmpty())
        assertEquals(R.string.studio_team_invite_cancelled, vm.now.messageAt(TeamPlace.People)?.text)
        assertEquals(2, changed)
    }

    @Test
    fun `leaving gives up the person's own role`() {
        repo.team = ChannelTeam(listOf(owner.copy(isYou = false), editor.copy(isYou = true)))
        open().leave()
        assertEquals("remove u2", repo.log.last())
        assertEquals(1, left)
    }

    @Test
    fun `a team that may not be seen says so, any other failure offers another try`() {
        repo.loadError = StudioError.TeamRefused(TeamRefusal.FORBIDDEN)
        assertEquals(R.string.studio_team_no_access, open().now.loadError)
        repo.loadError = IOException("offline")
        val vm = open()
        assertEquals(R.string.studio_team_errors_load_failed, vm.now.loadError)
        repo.loadError = null
        vm.load()
        assertNull(vm.now.loadError)
        assertEquals(2, vm.now.team?.members?.size)
    }

    @Test
    fun `the activity adds page after page, and a failure keeps what is shown`() {
        fun entry(id: String) = TeamActivity(id, "member_left", "2026-12-20T00:00:00Z")
        repo.pages = mapOf(null to TeamActivityPage(listOf(entry("e1")), "n1"), "n1" to TeamActivityPage(listOf(entry("e2"))))
        val vm = open()
        vm.loadActivity()
        repo.loadError = IOException("offline")
        vm.loadActivity(more = true)
        assertTrue(vm.now.activity.failed)
        assertEquals("n1", vm.now.activity.cursor)
        repo.loadError = null
        vm.loadActivity(more = true)
        assertEquals(listOf("e1", "e2"), vm.now.activity.entries?.map { it.id })
        assertNull(vm.now.activity.cursor)
    }

    private fun invitation(id: String) =
        ChannelInvitation(id, ChannelRole.EDITOR, StudioChannel("c-$id", "Channel $id"), "2027-01-03T00:00:00Z", "Amina")

    @Test
    fun `accepting joins with the role given, declining only answers`() {
        repo.received = listOf(invitation("a"), invitation("b"))
        var joined = 0
        val vm = InvitationsViewModel(repo) { joined++ }
        vm.opened()
        assertEquals(2, vm.state.value.count)
        vm.accept(invitation("a"))
        val message = vm.state.value.messageFor(null)
        assertEquals("c-a" to ChannelRole.EDITOR, message?.joined?.id to message?.joined?.role)
        assertEquals(1, joined)
        vm.decline(invitation("b"))
        assertEquals(R.string.studio_team_declined, vm.state.value.messageFor(null)?.text)
        assertEquals(0 to 1, vm.state.value.count to joined)
    }

    @Test
    fun `a refused answer stays on its card, or above the list once the card is gone`() {
        repo.received = listOf(invitation("a"))
        val vm = InvitationsViewModel(repo)
        vm.opened()
        refuse(TeamRefusal.SHARED_LIMIT)
        vm.accept(invitation("a"))
        assertEquals(R.string.studio_team_errors_shared_limit, vm.state.value.messageFor("a")?.text)
        assertNull(vm.state.value.messageFor(null))
        refuse(TeamRefusal.INVITE_NOT_FOUND)
        repo.received = emptyList()
        vm.accept(invitation("a"))
        assertEquals(R.string.studio_team_errors_invite_not_found, vm.state.value.messageFor(null)?.text)
    }
}
