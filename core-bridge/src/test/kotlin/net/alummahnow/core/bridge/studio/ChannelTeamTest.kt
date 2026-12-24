package net.alummahnow.core.bridge.studio

import kotlinx.coroutines.test.runTest
import net.alummahnow.core.AunException
import net.alummahnow.core.PathCall
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.core.CoreChannelTeamRepository
import net.alummahnow.core.bridge.studio.core.CoreStudioRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The team and invitation routes of api-videos (channelMembers.ts, channelInvites.ts, channelAudit.ts). */
class ChannelTeamTest {
    private val calls = mutableListOf<PathCall>()

    private fun repo(answer: (PathCall) -> String) = CoreChannelTeamRepository(
        CoreStudioRepository(client = { error("unused") }, executePath = {
            calls += it
            answer(it)
        })
    )

    private val sent get() = calls.single().let { "${it.method} ${it.pathTemplate}" }
    private val params get() = calls.single().pathParams.toString()

    private val team = """{"success":true,"data":{"members":[
        {"userId":"u1","role":"owner","displayName":"Amina","avatarUrl":"https://cdn.example.org/a.jpg","isYou":false},
        {"userId":"u2","role":"editor","displayName":null,"addedAt":"2026-12-01T00:00:00Z","isYou":true}],
        "invites":[{"id":"i1","role":"moderator","inviteeEmail":"x@example.org","invitedBy":"u1",
        "createdAt":"2026-12-20T00:00:00Z","expiresAt":"2027-01-03T00:00:00Z"}],"maxMembers":5}}"""

    @Test
    fun `the team has its people, open invitations and size`() = runTest {
        val found = repo { team }.team("c1")
        assertEquals("GET /api/channels/{id}/members", sent)
        assertTrue(params.contains("c1"))
        assertEquals(
            ChannelTeam(
                listOf(
                    TeamMember("u1", ChannelRole.OWNER, "Amina", "https://cdn.example.org/a.jpg"),
                    TeamMember("u2", ChannelRole.EDITOR, isYou = true)
                ),
                listOf(TeamInvite("i1", ChannelRole.MODERATOR, "2027-01-03T00:00:00Z", inviteeEmail = "x@example.org")),
                maxMembers = 5
            ),
            found
        )
    }

    @Test
    fun `an answer without members is not an empty team`() = runTest {
        val failure = runCatching { repo { """{"success":true,"data":{}}""" }.team("c1") }.exceptionOrNull()
        assertTrue(failure is CoreError.Decode)
    }

    @Test
    fun `an invitation goes by handle or by email, never both`() = runTest {
        repo { team }.invite("c1", TeamInvitee.of("@amina"), ChannelRole.EDITOR)
        assertEquals("POST /api/channels/{id}/invites", sent)
        assertEquals("""{"handle":"amina","role":"editor"}""", calls.single().bodyJson)
        calls.clear()
        repo { team }.invite("c1", TeamInvitee.of("a@example.org"), ChannelRole.ADMIN)
        assertEquals("""{"email":"a@example.org","role":"admin"}""", calls.single().bodyJson)
    }

    @Test
    fun `changes go to the member or the invitation they are about`() = runTest {
        repo { team }.changeRole("c1", "u2", ChannelRole.MODERATOR)
        assertEquals("PUT /api/channels/{id}/members/{userId}", sent)
        assertEquals("""{"role":"moderator"}""", calls.single().bodyJson)
        assertTrue(params.contains("u2"))
        calls.clear()
        repo { """{"success":true}""" }.removeMember("c1", "u2")
        assertEquals("DELETE /api/channels/{id}/members/{userId}", sent)
        calls.clear()
        repo { team }.cancelInvite("c1", "i1")
        assertEquals("DELETE /api/channels/{id}/invites/{inviteId}", sent)
        assertTrue(params.contains("i1"))
    }

    @Test
    fun `the activity continues from its cursor and says how an agent acted`() = runTest {
        val page = repo {
            """{"success":true,"data":{"entries":[{"id":"e1","action":"role_changed","actorId":"u1","actorName":"Amina",
                "targetUserId":"u2","targetName":"Yusuf","oldRole":"editor","newRole":"admin","createdAt":"2026-12-20T00:00:00Z",
                "via":{"clientId":"cli","clientName":"Helper","agentName":"Bot","agentReported":true}}],"nextCursor":"n2"}}"""
        }.activity("c1", "n1")
        assertEquals("GET /api/channels/{id}/audit", sent)
        assertTrue(calls.single().query.toString().contains("n1"))
        assertEquals("n2", page.nextCursor)
        val entry = page.entries.single()
        assertEquals(ChannelRole.EDITOR to ChannelRole.ADMIN, entry.oldRole to entry.newRole)
        assertEquals(TeamActivity.Via("Helper", "Bot", true), entry.via)
    }

    @Test
    fun `invitations are listed, accepted and declined`() = runTest {
        val invitation = repo {
            """{"success":true,"data":{"invites":[{"id":"i9","role":"editor","channel":{"id":"c9","name":"Lessons",
                "nameLocalized":{"ar":"دروس"},"handle":"lessons"},"invitedBy":{"userId":"u1","displayName":"Amina"},
                "createdAt":"2026-12-20T00:00:00Z","expiresAt":"2027-01-03T00:00:00Z"}]}}"""
        }.invitations().single()
        assertEquals("GET /api/channel-invites", sent)
        assertEquals("دروس", invitation.channel.localizedName("ar"))
        assertEquals("Amina" to ChannelRole.EDITOR, invitation.invitedByName to invitation.role)
        calls.clear()
        assertEquals(ChannelRole.EDITOR, repo { """{"success":true,"data":{"channelId":"c9","role":"editor"}}""" }.accept("i9"))
        assertEquals("POST /api/channel-invites/{id}/accept", sent)
        calls.clear()
        repo { """{"success":true}""" }.decline("i9")
        assertEquals("POST /api/channel-invites/{id}/decline", sent)
    }

    @Test
    fun `people come from channels, as a list or under data`() = runTest {
        val row = """[{"id":"c5","text":"Yusuf","handle":"yusuf","thumbnailUrl":"https://cdn.example.org/y.jpg"},
            {"id":"c6","text":"No handle"}]"""
        val expected = listOf(TeamPerson("c5", "Yusuf", "yusuf", "https://cdn.example.org/y.jpg"))
        assertEquals(expected, repo { row }.people("yu"))
        assertEquals("GET /api/search/suggestions", sent)
        assertTrue(calls.single().query.toString().let { it.contains("channel") && it.contains("yu") })
        assertEquals(expected, repo { """{"success":true,"data":$row}""" }.people("yu"))
    }

    @Test
    fun `every refusal keeps its code, wherever the core puts it`() = runTest {
        suspend fun reason(e: Exception) =
            (runCatching { repo { throw e }.team("c1") }.exceptionOrNull() as? StudioError.TeamRefused)?.reason
        val byStatus = mapOf(
            400 to listOf(TeamRefusal.INVALID_ROLE, TeamRefusal.INVALID_EMAIL),
            403 to listOf(TeamRefusal.FORBIDDEN, TeamRefusal.CANNOT_REMOVE_OWNER),
            404 to listOf(
                TeamRefusal.CHANNEL_NOT_FOUND,
                TeamRefusal.MEMBER_NOT_FOUND,
                TeamRefusal.PERSON_NOT_FOUND,
                TeamRefusal.INVITE_NOT_FOUND
            ),
            409 to listOf(
                TeamRefusal.CANNOT_INVITE_OWNER,
                TeamRefusal.ALREADY_MEMBER,
                TeamRefusal.ALREADY_INVITED,
                TeamRefusal.PENDING_LIMIT,
                TeamRefusal.MEMBER_LIMIT,
                TeamRefusal.SHARED_LIMIT
            ),
            503 to listOf(TeamRefusal.UNAVAILABLE)
        )
        byStatus.forEach { (status, refusals) ->
            refusals.forEach { refusal ->
                fun error(code: String?, detail: String) = when (status) {
                    400 -> AunException.InvalidInput(code, detail)
                    403 -> AunException.Forbidden(code, detail)
                    404 -> AunException.NotFound(code, detail)
                    409 -> AunException.Conflict(code, detail)
                    else -> AunException.Http(status.toUShort(), code, detail)
                }
                assertEquals(refusal, reason(error(refusal.code, "words")))
                assertEquals(refusal, reason(error(null, refusal.code)))
            }
        }
        assertEquals(TeamRefusal.entries.toSet() - TeamRefusal.RATE_LIMITED, byStatus.values.flatten().toSet())
        assertNull(reason(AunException.Offline()))
        assertNull(reason(AunException.Http(500u, "something_new", "x")))
    }

    @Test
    fun `an at sign after the first character makes an address`() {
        assertEquals(TeamInvitee.Handle("amina"), TeamInvitee.of(" @amina "))
        assertEquals(TeamInvitee.Handle("amina"), TeamInvitee.of("amina"))
        assertEquals(TeamInvitee.Email("a@example.org"), TeamInvitee.of("a@example.org"))
        assertEquals("", TeamInvitee.of("@").value)
    }

    @Test
    fun `what a role may do with the team follows the server's rules`() {
        // The rights come with the channel; the owner has every one.
        fun channel(role: ChannelRole, vararg can: String) = StudioChannel("c1", "C", role = role, capabilities = can.toSet())
        val owner = channel(ChannelRole.OWNER)
        assertEquals(MEMBER_ROLES, owner.grantableRoles)
        assertTrue(owner.showsPermissions && !owner.canLeave && !owner.canManage(ChannelRole.OWNER))
        val admin = channel(ChannelRole.ADMIN, "members.view", "members.manage")
        assertEquals(listOf(ChannelRole.EDITOR, ChannelRole.MODERATOR), admin.grantableRoles)
        assertTrue(admin.showsPermissions && admin.canLeave && !admin.canManage(ChannelRole.ADMIN))
        listOf(ChannelRole.EDITOR, ChannelRole.MODERATOR).map { channel(it) }.forEach {
            assertTrue(it.grantableRoles.isEmpty() && it.canLeave)
            assertFalse(it.showsPermissions)
        }
    }
}
