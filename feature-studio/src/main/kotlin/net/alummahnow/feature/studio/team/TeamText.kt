@file:Suppress("SpreadOperator") // the parts of a sentence are passed through to its string

package net.alummahnow.feature.studio.team

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import java.time.Duration
import java.time.Instant
import java.util.Locale
import net.alummahnow.core.bridge.studio.ChannelRole
import net.alummahnow.core.bridge.studio.StudioError
import net.alummahnow.core.bridge.studio.TeamActivity
import net.alummahnow.core.bridge.studio.TeamInvite
import net.alummahnow.core.bridge.studio.TeamMember
import net.alummahnow.core.bridge.studio.TeamRefusal
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.LocalNowMs
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.isolate
import net.alummahnow.feature.studio.R

/** The most channels one person may help run: the number in the web's `sharedLimit`. */
private const val SHARED_CHANNELS_MAX = 50

/** A role's name on a team. Channel roles are not site roles, so these say "Channel admin", "Channel moderator". */
@StringRes
internal fun teamRole(role: ChannelRole): Int = when (role) {
    ChannelRole.OWNER -> R.string.studio_team_roles_owner
    ChannelRole.ADMIN -> R.string.studio_team_roles_admin
    ChannelRole.EDITOR -> R.string.studio_team_roles_editor
    ChannelRole.MODERATOR, ChannelRole.UNKNOWN -> R.string.studio_team_roles_moderator
}

@StringRes
internal fun teamRoleHelp(role: ChannelRole): Int = when (role) {
    ChannelRole.ADMIN -> R.string.studio_team_role_help_admin
    ChannelRole.EDITOR -> R.string.studio_team_role_help_editor
    else -> R.string.studio_team_role_help_moderator
}

/** The web's words for what went wrong: eleven of the server's codes have their own. */
@StringRes
internal fun Throwable.teamMessage(): Int = when ((this as? StudioError.TeamRefused)?.reason) {
    TeamRefusal.PERSON_NOT_FOUND -> R.string.studio_team_errors_person_not_found
    TeamRefusal.ALREADY_MEMBER -> R.string.studio_team_errors_already_member
    TeamRefusal.CANNOT_INVITE_OWNER -> R.string.studio_team_errors_cannot_invite_owner
    TeamRefusal.MEMBER_LIMIT -> R.string.studio_team_errors_member_limit
    TeamRefusal.FORBIDDEN -> R.string.studio_team_errors_forbidden
    TeamRefusal.ALREADY_INVITED -> R.string.studio_team_errors_already_invited
    TeamRefusal.PENDING_LIMIT -> R.string.studio_team_errors_pending_limit
    TeamRefusal.RATE_LIMITED -> R.string.studio_team_errors_rate_limited
    TeamRefusal.SHARED_LIMIT -> R.string.studio_team_errors_shared_limit
    TeamRefusal.INVITE_NOT_FOUND -> R.string.studio_team_errors_invite_not_found
    TeamRefusal.INVALID_EMAIL -> R.string.studio_team_errors_invalid_email
    else -> R.string.studio_team_errors_generic
}

/** A message by its id, with the number the shared-channels limit shows. */
@Composable
internal fun teamText(@StringRes id: Int): String =
    if (id == R.string.studio_team_errors_shared_limit) aunString(id, SHARED_CHANNELS_MAX) else stringResource(id)

@Composable
internal fun memberName(member: TeamMember): String = when {
    member.isYou -> stringResource(R.string.studio_team_you)
    else -> member.displayName ?: stringResource(teamRole(member.role))
}

/** "You (Yusuf Rahman)" for the person's own row. */
@Composable
internal fun memberFullName(member: TeamMember): String {
    val name = memberName(member)
    val own = member.displayName
    return if (member.isYou && own != null) "$name (${isolate(own)})" else name
}

@Composable
internal fun inviteName(invite: TeamInvite): String =
    invite.inviteeName ?: invite.inviteeEmail ?: atStart(stringResource(R.string.studio_team_someone))

/** Our own word for an unnamed person ("someone") where it starts the line; a person's name keeps its spelling. */
private fun atStart(word: String): String = word.replaceFirstChar { it.uppercase(Locale.ROOT) }

/** Our own [word] in the sentence [text], whose placeholder number [index] it fills. */
@Composable
private fun ownWord(@StringRes word: Int, @StringRes text: Int, index: Int): String {
    val own = stringResource(word)
    return if (index == 0 && stringResource(text).startsWith("%")) atStart(own) else own
}

/** "Yusuf Rahman invited you as Channel admin". */
@Composable
internal fun invitedText(inviter: String?, role: ChannelRole): String {
    val text = R.string.studio_team_invited_by
    return aunString(text, inviter?.let(::isolate) ?: ownWord(R.string.studio_team_someone, text, 0), stringResource(teamRole(role)))
}

/** Whole days left; 0 on the last day and after it. */
internal fun daysLeft(expiresAt: String, nowMs: Long): Int {
    val end = AunFormat.parseInstant(expiresAt) ?: return 0
    return Duration.between(Instant.ofEpochMilli(nowMs), end).toDays().coerceAtLeast(0).toInt()
}

/** "Editor • expires in 11 days". */
@Composable
internal fun pendingText(invite: TeamInvite): String {
    val days = daysLeft(invite.expiresAt, LocalNowMs.current())
    val role = stringResource(teamRole(invite.role))
    return if (days > 0) {
        aunPlural(R.plurals.studio_team_pending_meta, days, role, days)
    } else {
        aunString(R.string.studio_team_pending_meta_today, role)
    }
}

@Composable
internal fun expiresText(expiresAt: String): String {
    val days = daysLeft(expiresAt, LocalNowMs.current())
    return if (days > 0) aunPlural(R.plurals.studio_team_expires_in, days, days) else stringResource(R.string.studio_team_expires_today)
}

private enum class Part { ACTOR, TARGET, ROLE, OLD_ROLE }

private class Sentence(@param:StringRes val text: Int, vararg val parts: Part)

private val EDITED = Sentence(R.string.studio_team_activity_channel_edited, Part.ACTOR)
private val SENT_BY_EMAIL = Sentence(R.string.studio_team_activity_invite_sent_email, Part.ACTOR, Part.ROLE)

/** What each action's sentence names, in the order of its placeholders. */
private val SENTENCES = mapOf(
    "invite_sent" to Sentence(R.string.studio_team_activity_invite_sent, Part.ACTOR, Part.TARGET, Part.ROLE),
    "invite_cancelled" to Sentence(R.string.studio_team_activity_invite_cancelled, Part.ACTOR, Part.TARGET),
    "invite_accepted" to Sentence(R.string.studio_team_activity_invite_accepted, Part.ACTOR, Part.ROLE),
    "invite_declined" to Sentence(R.string.studio_team_activity_invite_declined, Part.ACTOR),
    "invite_expired" to Sentence(R.string.studio_team_activity_invite_expired, Part.ROLE),
    "member_added" to Sentence(R.string.studio_team_activity_member_added, Part.ACTOR, Part.TARGET, Part.ROLE),
    "role_changed" to Sentence(R.string.studio_team_activity_role_changed, Part.ACTOR, Part.TARGET, Part.OLD_ROLE, Part.ROLE),
    "member_removed" to Sentence(R.string.studio_team_activity_member_removed, Part.ACTOR, Part.TARGET),
    "member_left" to Sentence(R.string.studio_team_activity_member_left, Part.ACTOR),
    "member_removed_account_deleted" to Sentence(R.string.studio_team_activity_member_removed_account_deleted, Part.TARGET),
    "transfer_kept_old_owner" to Sentence(R.string.studio_team_activity_transfer_kept_old_owner, Part.TARGET),
    "video_deleted" to Sentence(R.string.studio_team_activity_video_deleted, Part.ACTOR),
    "channel_edited" to EDITED,
    "stream_key_rotated" to Sentence(R.string.studio_team_activity_stream_key_rotated, Part.TARGET),
    "comment_removed" to Sentence(R.string.studio_team_activity_comment_removed, Part.ACTOR),
    "post_deleted" to Sentence(R.string.studio_team_activity_post_deleted, Part.ACTOR),
    "short_extracted" to Sentence(R.string.studio_team_activity_short_extracted, Part.ACTOR),
    "short_extract_cancelled" to Sentence(R.string.studio_team_activity_short_extract_cancelled, Part.ACTOR)
)

internal val TEAM_ACTIONS: Set<String> get() = SENTENCES.keys

/** One activity row in the reader's language. An action this version does not know reads "edited the channel". */
@Composable
internal fun activityText(entry: TeamActivity): String {
    // An invitation by email has no account yet; the log never shows the address.
    val byEmail = entry.action == "invite_sent" && entry.targetUserId == null
    val sentence = if (byEmail) SENT_BY_EMAIL else SENTENCES[entry.action] ?: EDITED
    val values = sentence.parts.mapIndexed { index, part ->
        when (part) {
            Part.ACTOR -> person(entry.actorId, entry.actorName, sentence.text, index)
            Part.TARGET -> person(entry.targetUserId, entry.targetName, sentence.text, index)
            Part.ROLE -> entry.newRole?.let { stringResource(teamRole(it)) }.orEmpty()
            Part.OLD_ROLE -> entry.oldRole?.let { stringResource(teamRole(it)) }.orEmpty()
        }
    }
    return aunString(sentence.text, *values.toTypedArray())
}

@Composable
private fun person(id: String?, name: String?, @StringRes text: Int, index: Int): String = when {
    id == TeamActivity.DELETED_USER -> ownWord(R.string.studio_team_deleted_account, text, index)
    name != null -> isolate(name)
    else -> ownWord(R.string.studio_team_someone, text, index)
}

/** How an agent made the change; null for a person's own action. */
@Composable
internal fun viaText(via: TeamActivity.Via?): String? {
    val agent = via?.agentName?.takeIf { via.agentReported }
    return when {
        agent != null -> aunString(R.string.studio_team_via_studio, isolate(agent))
        else -> via?.client?.let { aunString(R.string.studio_team_via, isolate(it)) }
    }
}
