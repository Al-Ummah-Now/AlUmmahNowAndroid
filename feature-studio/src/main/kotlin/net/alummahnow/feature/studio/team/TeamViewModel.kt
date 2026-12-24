package net.alummahnow.feature.studio.team

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.studio.ChannelRole
import net.alummahnow.core.bridge.studio.ChannelTeam
import net.alummahnow.core.bridge.studio.ChannelTeamRepository
import net.alummahnow.core.bridge.studio.StudioError
import net.alummahnow.core.bridge.studio.TeamActivity
import net.alummahnow.core.bridge.studio.TeamInvite
import net.alummahnow.core.bridge.studio.TeamInvitee
import net.alummahnow.core.bridge.studio.TeamMember
import net.alummahnow.core.bridge.studio.TeamPerson
import net.alummahnow.core.bridge.studio.TeamRefusal
import net.alummahnow.feature.studio.R
import net.alummahnow.feature.studio.attempt

/** The control a message belongs to. */
sealed interface TeamPlace {
    data object People : TeamPlace
    data class Member(val userId: String) : TeamPlace
    data class Invitation(val id: String) : TeamPlace
    data object Leave : TeamPlace
    data object Form : TeamPlace
}

data class TeamMessage(@param:StringRes val text: Int, val isError: Boolean, val place: TeamPlace)

data class TeamActivityState(
    /** Null until the first page is read. */
    val entries: List<TeamActivity>? = null,
    val cursor: String? = null,
    val loading: Boolean = false,
    val failed: Boolean = false
)

data class TeamUiState(
    val team: ChannelTeam? = null,
    /** Why there is no team to show; null while it loads. */
    @param:StringRes val loadError: Int? = null,
    /** The control waiting for the server; one change runs at a time. */
    val busy: TeamPlace? = null,
    val message: TeamMessage? = null,
    val invitee: String = "",
    val role: ChannelRole = ChannelRole.EDITOR,
    val people: List<TeamPerson> = emptyList(),
    val activity: TeamActivityState = TeamActivityState()
) {
    val canInvite: Boolean get() = busy == null && TeamInvitee.of(invitee).value.isNotEmpty()

    /** What stands in [place]. A message whose row is gone shows above the list instead of nowhere. */
    fun messageAt(place: TeamPlace): TeamMessage? {
        val shown = when (val at = message?.place) {
            is TeamPlace.Member -> at.takeIf { team?.members?.any { m -> m.userId == at.userId } == true } ?: TeamPlace.People
            is TeamPlace.Invitation -> at.takeIf { team?.invites?.any { i -> i.id == at.id } == true } ?: TeamPlace.People
            else -> at
        }
        return message.takeIf { shown == place }
    }
}

/**
 * One channel's team page: its people, open invitations and activity. Every change is checked by the server, whose
 * answer is shown beside the control that asked for it.
 */
class TeamViewModel(
    private val repository: ChannelTeamRepository,
    private val channelId: String,
    private val userId: String,
    /** Roles may have changed, the person's own too: the channels are read again. */
    private val onChanged: () -> Unit = {},
    private val onLeft: () -> Unit = {}
) : ViewModel() {
    private val mutableState = MutableStateFlow(TeamUiState())
    val state: StateFlow<TeamUiState> = mutableState.asStateFlow()
    private var suggesting: Job? = null

    init {
        load()
    }

    fun load() {
        mutableState.update { it.copy(loadError = null) }
        viewModelScope.launch {
            attempt(AREA, "team") { repository.team(channelId) }.fold(
                onSuccess = { team -> mutableState.update { it.copy(team = team) } },
                onFailure = { e ->
                    val forbidden = e.isForbidden()
                    mutableState.update { s ->
                        // People already shown stay, unless they are no longer this person's to see.
                        val kept = s.team.takeUnless { forbidden }
                        val why = if (forbidden) R.string.studio_team_no_access else R.string.studio_team_errors_load_failed
                        s.copy(team = kept, loadError = why.takeIf { kept == null })
                    }
                    if (forbidden) onChanged()
                }
            )
        }
    }

    fun type(text: String) {
        // Neither handles nor addresses have spaces; a pasted one often does.
        val clean = text.filterNot(Char::isWhitespace)
        if (clean == mutableState.value.invitee) return
        mutableState.update { it.copy(invitee = clean) }
        suggest(clean)
    }

    /** People are found through their channels, from two characters. An address is typed in full and never looked up. */
    private fun suggest(typed: String) {
        suggesting?.cancel()
        val query = (TeamInvitee.of(typed) as? TeamInvitee.Handle)?.value.orEmpty()
        if (typed.length < SUGGEST_FROM || query.isEmpty()) {
            mutableState.update { it.copy(people = emptyList()) }
            return
        }
        suggesting = viewModelScope.launch {
            delay(SUGGEST_AFTER_MS)
            // Suggestions only help: without them the handle can still be typed.
            val found = attempt(AREA, "people") { repository.people(query) }.getOrDefault(emptyList())
            mutableState.update { it.copy(people = found.filter { person -> person.channelId != channelId }) }
        }
    }

    fun pick(person: TeamPerson) {
        suggesting?.cancel()
        mutableState.update { it.copy(invitee = "@${person.handle}", people = emptyList()) }
    }

    fun chooseRole(role: ChannelRole) = mutableState.update { it.copy(role = role) }

    fun invite() {
        val state = mutableState.value
        if (!state.canInvite) return
        suggesting?.cancel()
        change(TeamPlace.Form, R.string.studio_team_invited) {
            val team = repository.invite(channelId, TeamInvitee.of(state.invitee), state.role)
            mutableState.update { it.copy(team = team, invitee = "", people = emptyList()) }
        }
    }

    fun cancel(invite: TeamInvite) = change(TeamPlace.Invitation(invite.id), R.string.studio_team_invite_cancelled) {
        val team = repository.cancelInvite(channelId, invite.id)
        mutableState.update { it.copy(team = team) }
    }

    fun changeRole(member: TeamMember, role: ChannelRole) {
        if (role == member.role) return
        change(TeamPlace.Member(member.userId), R.string.studio_team_role_saved, then = onChanged) {
            val team = repository.changeRole(channelId, member.userId, role)
            mutableState.update { it.copy(team = team) }
        }
    }

    fun remove(member: TeamMember) = change(TeamPlace.Member(member.userId), R.string.studio_team_removed, then = onChanged) {
        repository.removeMember(channelId, member.userId)
        mutableState.update { s -> s.copy(team = s.team?.let { t -> t.copy(members = t.members.filter { it.userId != member.userId }) }) }
    }

    fun leave() {
        val me = mutableState.value.team?.members?.firstOrNull { it.isYou }?.userId ?: userId
        change(TeamPlace.Leave, success = null, then = onLeft) { repository.removeMember(channelId, me) }
    }

    private fun change(place: TeamPlace, @StringRes success: Int?, then: () -> Unit = {}, work: suspend () -> Unit) {
        if (mutableState.value.busy != null) return
        mutableState.update { it.copy(busy = place, message = null) }
        viewModelScope.launch {
            val failure = attempt(AREA, "team change") { work() }.exceptionOrNull()
            val text = failure?.teamMessage() ?: success
            mutableState.update { it.copy(busy = null, message = text?.let { t -> TeamMessage(t, failure != null, place) }) }
            if (failure == null) then() else catchUp(failure)
        }
    }

    /** Codes that say the page is out of date: it is read again under the message. */
    private suspend fun catchUp(failure: Throwable) {
        when ((failure as? StudioError.TeamRefused)?.reason) {
            TeamRefusal.MEMBER_NOT_FOUND, TeamRefusal.INVITE_NOT_FOUND, TeamRefusal.ALREADY_MEMBER, TeamRefusal.ALREADY_INVITED ->
                attempt(AREA, "team") { repository.team(channelId) }.onSuccess { team -> mutableState.update { it.copy(team = team) } }
            TeamRefusal.FORBIDDEN, TeamRefusal.CHANNEL_NOT_FOUND -> onChanged()
            else -> Unit
        }
    }

    /** The first page of the activity, or the next one with [more]. */
    fun loadActivity(more: Boolean = false) {
        val before = mutableState.value.activity
        if (before.loading) return
        mutableState.update { it.copy(activity = before.copy(loading = true, failed = false)) }
        viewModelScope.launch {
            val from = before.cursor.takeIf { more }
            val after = attempt(AREA, "activity") { repository.activity(channelId, from) }.fold(
                onSuccess = { page ->
                    val shown = if (from == null) emptyList() else before.entries.orEmpty()
                    TeamActivityState(shown + page.entries, page.nextCursor)
                },
                onFailure = { before.copy(loading = false, failed = true) }
            )
            mutableState.update { it.copy(activity = after) }
        }
    }

    private companion object {
        const val AREA = "team"
        const val SUGGEST_FROM = 2
        const val SUGGEST_AFTER_MS = 250L
    }
}

internal fun Throwable.isForbidden(): Boolean =
    this is StudioError.Forbidden || (this as? StudioError.TeamRefused)?.reason == TeamRefusal.FORBIDDEN
