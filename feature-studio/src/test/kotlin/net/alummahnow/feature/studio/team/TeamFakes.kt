package net.alummahnow.feature.studio.team

import net.alummahnow.core.bridge.studio.ChannelInvitation
import net.alummahnow.core.bridge.studio.ChannelRole
import net.alummahnow.core.bridge.studio.ChannelTeam
import net.alummahnow.core.bridge.studio.ChannelTeamRepository
import net.alummahnow.core.bridge.studio.TeamActivityPage
import net.alummahnow.core.bridge.studio.TeamInvitee
import net.alummahnow.core.bridge.studio.TeamPerson

/** What the server sends with each role for the team (shared-types channel-roles.ts). */
internal fun teamCapabilities(role: ChannelRole): Set<String> = when (role) {
    ChannelRole.OWNER -> setOf("members.view", "members.manage", "members.manage_admins")
    ChannelRole.ADMIN -> setOf("members.view", "members.manage")
    else -> emptySet()
}

/** The team routes over lists; [refusal] is thrown by the next change, and [log] has what was asked. */
internal class FakeTeam(var team: ChannelTeam, var received: List<ChannelInvitation> = emptyList()) : ChannelTeamRepository {
    val log = mutableListOf<String>()
    var loadError: Exception? = null
    var refusal: Exception? = null
    var people: List<TeamPerson> = emptyList()
    var pages: Map<String?, TeamActivityPage> = emptyMap()

    private fun change(what: String) {
        log += what
        refusal?.let { throw it }
    }

    override suspend fun team(channelId: String): ChannelTeam {
        log += "team"
        loadError?.let { throw it }
        return team
    }

    override suspend fun people(query: String): List<TeamPerson> {
        log += "people $query"
        return people
    }

    override suspend fun invite(channelId: String, invitee: TeamInvitee, role: ChannelRole): ChannelTeam {
        change("invite $invitee ${role.apiValue}")
        return team
    }

    override suspend fun cancelInvite(channelId: String, inviteId: String): ChannelTeam {
        change("cancel $inviteId")
        team = team.copy(invites = team.invites.filter { it.id != inviteId })
        return team
    }

    override suspend fun changeRole(channelId: String, userId: String, role: ChannelRole): ChannelTeam {
        change("role $userId ${role.apiValue}")
        team = team.copy(members = team.members.map { if (it.userId == userId) it.copy(role = role) else it })
        return team
    }

    override suspend fun removeMember(channelId: String, userId: String) {
        change("remove $userId")
        team = team.copy(members = team.members.filter { it.userId != userId })
    }

    override suspend fun activity(channelId: String, cursor: String?): TeamActivityPage {
        log += "activity $cursor"
        loadError?.let { throw it }
        return pages[cursor] ?: TeamActivityPage(emptyList())
    }

    override suspend fun invitations(): List<ChannelInvitation> {
        log += "invitations"
        loadError?.let { throw it }
        return received
    }

    override suspend fun accept(inviteId: String): ChannelRole {
        change("accept $inviteId")
        return received.first { it.id == inviteId }.role.also { received = received.filter { i -> i.id != inviteId } }
    }

    override suspend fun decline(inviteId: String) {
        change("decline $inviteId")
        received = received.filter { it.id != inviteId }
    }
}
