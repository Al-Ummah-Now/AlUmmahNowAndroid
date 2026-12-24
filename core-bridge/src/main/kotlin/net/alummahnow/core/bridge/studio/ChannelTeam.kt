package net.alummahnow.core.bridge.studio

/** One person on a channel's team (`GET /api/channels/{id}/members`): the owner first, then the members. */
data class TeamMember(
    val userId: String,
    val role: ChannelRole,
    val displayName: String? = null,
    val avatarUrl: String? = null,
    val isYou: Boolean = false
)

/** An invitation nobody has answered yet. An email invitation carries only the address the inviter typed. */
data class TeamInvite(
    val id: String,
    val role: ChannelRole,
    val expiresAt: String,
    val inviteeName: String? = null,
    val inviteeEmail: String? = null
)

/** The team, its open invitations and how many people it may hold (`studio.teamSeats`, at most 50). */
data class ChannelTeam(val members: List<TeamMember>, val invites: List<TeamInvite> = emptyList(), val maxMembers: Int = 50)

/** One row of the team's activity log. It never carries an email address. */
data class TeamActivity(
    val id: String,
    val action: String,
    val createdAt: String,
    val actorId: String? = null,
    val actorName: String? = null,
    val targetUserId: String? = null,
    val targetName: String? = null,
    val oldRole: ChannelRole? = null,
    val newRole: ChannelRole? = null,
    val via: Via? = null
) {
    /** How an agent made the change; absent for a person's own action. */
    data class Via(val client: String?, val agentName: String? = null, val agentReported: Boolean = false)

    companion object {
        /** What stands for a person whose account was erased. */
        const val DELETED_USER = "deleted-user"
    }
}

data class TeamActivityPage(val entries: List<TeamActivity>, val nextCursor: String? = null)

/** A channel that invited the signed-in person (`GET /api/channel-invites`). */
data class ChannelInvitation(
    val id: String,
    val role: ChannelRole,
    val channel: StudioChannel,
    val expiresAt: String,
    val invitedByName: String? = null
)

/** Someone to invite, found through their public channel. */
data class TeamPerson(val channelId: String, val name: String, val handle: String, val avatarUrl: String? = null)

/**
 * Who an invitation goes to, read the way the web reads the field: an address when it holds an @ that is not its first
 * character, otherwise a handle.
 */
sealed interface TeamInvitee {
    val value: String

    data class Email(override val value: String) : TeamInvitee
    data class Handle(override val value: String) : TeamInvitee

    companion object {
        fun of(typed: String): TeamInvitee {
            val text = typed.trim()
            return if (text.indexOf('@') > 0) Email(text) else Handle(text.trimStart('@'))
        }
    }
}

/**
 * The team API's refusals (channelMembers.ts, channelInvites.ts). The web has words of its own for the first eleven; the
 * rest read as "something went wrong" there too, but some say that what is on screen is out of date.
 */
enum class TeamRefusal(val code: String) {
    PERSON_NOT_FOUND("person_not_found"),
    ALREADY_MEMBER("already_member"),
    CANNOT_INVITE_OWNER("cannot_invite_owner"),
    MEMBER_LIMIT("member_limit"),
    FORBIDDEN("forbidden"),
    ALREADY_INVITED("already_invited"),
    PENDING_LIMIT("pending_limit"),
    RATE_LIMITED("rate_limited"),
    SHARED_LIMIT("shared_limit"),
    INVITE_NOT_FOUND("invite_not_found"),
    INVALID_EMAIL("invalid_email"),
    MEMBER_NOT_FOUND("member_not_found"),
    CHANNEL_NOT_FOUND("channel_not_found"),
    CANNOT_REMOVE_OWNER("cannot_remove_owner"),
    INVALID_ROLE("invalid_role"),
    UNAVAILABLE("unavailable");

    companion object {
        /** [detail]: aun-core keeps some codes only in the message. */
        fun from(code: String?, detail: String? = null): TeamRefusal? =
            entries.firstOrNull { it.code == code } ?: entries.firstOrNull { it.code == detail?.trim() }
    }
}

/** The roles that can be given, in the web's order. Ownership only moves by a super admin's transfer. */
val MEMBER_ROLES = listOf(ChannelRole.ADMIN, ChannelRole.EDITOR, ChannelRole.MODERATOR)

/**
 * Whether the signed-in person may give, change or remove [target] here (shared-types `canManageRole`): the owner
 * manages everyone, a channel admin manages editors and moderators only.
 */
fun StudioChannel.canManage(target: ChannelRole): Boolean = when (target) {
    ChannelRole.ADMIN -> can("members.manage_admins")
    ChannelRole.EDITOR, ChannelRole.MODERATOR -> can("members.manage")
    ChannelRole.OWNER, ChannelRole.UNKNOWN -> false
}

val StudioChannel.grantableRoles: List<ChannelRole> get() = MEMBER_ROLES.filter(::canManage)

/** Permissions is only for roles that may see the team, as on the web. */
val StudioChannel.showsPermissions: Boolean get() = can("members.view")

/** Everyone but the owner may give their own role up. */
val StudioChannel.canLeave: Boolean get() = role in MEMBER_ROLES

/**
 * A channel's team and the signed-in person's own invitations. The server checks every call again and answers a refusal
 * with [StudioError.TeamRefused].
 */
interface ChannelTeamRepository {
    suspend fun team(channelId: String): ChannelTeam

    /** Public channels matching a name or handle, to pick who to invite. */
    suspend fun people(query: String): List<TeamPerson>
    suspend fun invite(channelId: String, invitee: TeamInvitee, role: ChannelRole): ChannelTeam
    suspend fun cancelInvite(channelId: String, inviteId: String): ChannelTeam
    suspend fun changeRole(channelId: String, userId: String, role: ChannelRole): ChannelTeam

    /** Removes a member; with the person's own id, leaves the channel. */
    suspend fun removeMember(channelId: String, userId: String)
    suspend fun activity(channelId: String, cursor: String? = null): TeamActivityPage
    suspend fun invitations(): List<ChannelInvitation>

    /** The role the person now has. */
    suspend fun accept(inviteId: String): ChannelRole
    suspend fun decline(inviteId: String)
}
