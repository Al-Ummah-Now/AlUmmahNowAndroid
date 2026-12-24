package net.alummahnow.core.bridge.studio.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.SafeInput
import net.alummahnow.core.bridge.studio.ChannelInvitation
import net.alummahnow.core.bridge.studio.ChannelRole
import net.alummahnow.core.bridge.studio.ChannelTeam
import net.alummahnow.core.bridge.studio.ChannelTeamRepository
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.TeamActivity
import net.alummahnow.core.bridge.studio.TeamActivityPage
import net.alummahnow.core.bridge.studio.TeamInvite
import net.alummahnow.core.bridge.studio.TeamInvitee
import net.alummahnow.core.bridge.studio.TeamMember
import net.alummahnow.core.bridge.studio.TeamPerson

/** [ChannelTeamRepository] over api-videos, acting as the account [api] is bound to. */
class CoreChannelTeamRepository(private val api: CoreStudioRepository) : ChannelTeamRepository {
    private suspend fun call(
        method: String,
        path: String,
        ids: Map<String, String> = emptyMap(),
        query: Map<String, String> = emptyMap(),
        body: JsonObject? = null
    ): JsonObject {
        val params = ids.mapValues { (name, id) -> SafeInput.requirePathSegment(id, name) }
        val answer = api.call(method, path, params, query, body, mapError = ::mapTeamError)
        return answer.takeIf { it.isNotBlank() }?.let { J.parse(it).unwrap().obj() } ?: JsonObject(emptyMap())
    }

    override suspend fun team(channelId: String) = teamOf(call("GET", MEMBERS, mapOf("id" to channelId)))

    override suspend fun people(query: String): List<TeamPerson> {
        val body = api.call(
            "GET",
            "/api/search/suggestions",
            query = mapOf("q" to query.take(QUERY_MAX), "limit" to "6", "types" to "channel")
        )
        // A bare array, or one under `data`.
        return J.parse(body).unwrap().arr().orEmpty().mapNotNull { row ->
            val o = row.obj() ?: return@mapNotNull null
            val handle = o.text("handle") ?: return@mapNotNull null
            TeamPerson(o.text("id") ?: handle, o.text("text") ?: handle, handle, o.text("thumbnailUrl"))
        }
    }

    override suspend fun invite(channelId: String, invitee: TeamInvitee, role: ChannelRole): ChannelTeam {
        val body = buildJsonObject {
            put(if (invitee is TeamInvitee.Email) "email" else "handle", invitee.value)
            put("role", role.apiValue)
        }
        return teamOf(call("POST", "/api/channels/{id}/invites", mapOf("id" to channelId), body = body))
    }

    override suspend fun cancelInvite(channelId: String, inviteId: String) =
        teamOf(call("DELETE", "/api/channels/{id}/invites/{inviteId}", mapOf("id" to channelId, "inviteId" to inviteId)))

    override suspend fun changeRole(channelId: String, userId: String, role: ChannelRole) =
        teamOf(call("PUT", MEMBER, mapOf("id" to channelId, "userId" to userId), body = buildJsonObject { put("role", role.apiValue) }))

    override suspend fun removeMember(channelId: String, userId: String) {
        call("DELETE", MEMBER, mapOf("id" to channelId, "userId" to userId))
    }

    override suspend fun activity(channelId: String, cursor: String?): TeamActivityPage {
        val query = cursor?.let { mapOf("cursor" to it) }.orEmpty()
        val page = call("GET", "/api/channels/{id}/audit", mapOf("id" to channelId), query)
        return TeamActivityPage(page.a("entries").mapNotNull { it.obj()?.let(::entryOf) }, page.text("nextCursor"))
    }

    override suspend fun invitations(): List<ChannelInvitation> =
        call("GET", "/api/channel-invites").a("invites").mapNotNull { it.obj()?.let(::invitationOf) }

    override suspend fun accept(inviteId: String) =
        ChannelRole.from(call("POST", "/api/channel-invites/{id}/accept", mapOf("id" to inviteId)).s("role"))

    override suspend fun decline(inviteId: String) {
        call("POST", "/api/channel-invites/{id}/decline", mapOf("id" to inviteId))
    }

    private fun teamOf(o: JsonObject): ChannelTeam {
        if ("members" !in o) throw CoreError.Decode(IllegalStateException("The team has no members"))
        return ChannelTeam(
            members = o.a("members").mapNotNull { row ->
                val m = row.obj() ?: return@mapNotNull null
                val id = m.text("userId") ?: return@mapNotNull null
                TeamMember(id, ChannelRole.from(m.s("role")), m.text("displayName"), m.text("avatarUrl"), m.b("isYou") == true)
            },
            invites = o.a("invites").mapNotNull { row ->
                val i = row.obj() ?: return@mapNotNull null
                val id = i.text("id") ?: return@mapNotNull null
                TeamInvite(id, ChannelRole.from(i.s("role")), i.s("expiresAt").orEmpty(), i.text("inviteeName"), i.text("inviteeEmail"))
            },
            maxMembers = o.l("maxMembers").toInt().takeIf { it > 0 } ?: TEAM_MAX
        )
    }

    private fun entryOf(o: JsonObject): TeamActivity? {
        val via = o.o("via")
        return TeamActivity(
            id = o.text("id") ?: return null,
            action = o.s("action").orEmpty(),
            createdAt = o.s("createdAt").orEmpty(),
            actorId = o.text("actorId"),
            actorName = o.text("actorName"),
            targetUserId = o.text("targetUserId"),
            targetName = o.text("targetName"),
            oldRole = o.text("oldRole")?.let(ChannelRole::from),
            newRole = o.text("newRole")?.let(ChannelRole::from),
            via = via?.let {
                TeamActivity.Via(it.text("clientName") ?: it.text("clientId"), it.text("agentName"), it.b("agentReported") == true)
            }
        )
    }

    private fun invitationOf(o: JsonObject): ChannelInvitation? {
        val channel = o.o("channel") ?: return null
        val role = ChannelRole.from(o.s("role"))
        return ChannelInvitation(
            id = o.text("id") ?: return null,
            role = role,
            channel = StudioChannel(
                id = channel.text("id") ?: return null,
                name = channel.s("name").orEmpty(),
                nameLocalized = channel.strMap("nameLocalized"),
                handle = channel.text("handle"),
                avatarUrl = channel.text("avatarUrl"),
                role = role
            ),
            expiresAt = o.s("expiresAt").orEmpty(),
            invitedByName = o.o("invitedBy")?.text("displayName")
        )
    }

    private fun JsonObject.text(key: String): String? = s(key)?.takeIf { it.isNotBlank() }

    private companion object {
        const val MEMBERS = "/api/channels/{id}/members"
        const val MEMBER = "/api/channels/{id}/members/{userId}"
        const val QUERY_MAX = 100
        const val TEAM_MAX = 50
    }
}
