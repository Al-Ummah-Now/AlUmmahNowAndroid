package net.alummahnow.feature.studio.team

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.studio.ChannelInvitation
import net.alummahnow.core.bridge.studio.ChannelTeamRepository
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.feature.studio.R
import net.alummahnow.feature.studio.attempt

data class InvitationMessage(
    @param:StringRes val text: Int,
    val isError: Boolean,
    val invitationId: String,
    /** The channel that was joined, with the role the person now has. */
    val joined: StudioChannel? = null
)

data class InvitationsUiState(
    /** Null until the first read. */
    val invitations: List<ChannelInvitation>? = null,
    val failed: Boolean = false,
    /** The invitation waiting for the server. */
    val busy: String? = null,
    val message: InvitationMessage? = null
) {
    val count: Int get() = invitations?.size ?: 0

    /** The message for an invitation's card, or above the list (`null`) when that card is gone. */
    fun messageFor(id: String?): InvitationMessage? {
        val listed = message?.invitationId?.takeIf { wanted -> invitations?.any { it.id == wanted } == true }
        return message.takeIf { listed == id }
    }
}

/** The channels that invited the signed-in person. A role starts only once the invitation is accepted. */
class InvitationsViewModel(
    private val repository: ChannelTeamRepository,
    /** A channel was joined: the channels are read again. */
    private val onJoined: () -> Unit = {}
) : ViewModel() {
    private val mutableState = MutableStateFlow(InvitationsUiState())
    val state: StateFlow<InvitationsUiState> = mutableState.asStateFlow()

    fun load() {
        viewModelScope.launch { read() }
    }

    private suspend fun read() {
        mutableState.update { it.copy(failed = false) }
        attempt(AREA, "invitations") { repository.invitations() }.fold(
            onSuccess = { found -> mutableState.update { it.copy(invitations = found) } },
            onFailure = { mutableState.update { it.copy(failed = true) } }
        )
    }

    /** The page opens without the last visit's message. */
    fun opened() {
        mutableState.update { it.copy(message = null) }
        load()
    }

    fun accept(invitation: ChannelInvitation) = answer(invitation, R.string.studio_team_accepted) {
        invitation.channel.copy(role = repository.accept(invitation.id))
    }

    fun decline(invitation: ChannelInvitation) = answer(invitation, R.string.studio_team_declined) {
        repository.decline(invitation.id)
        null
    }

    private fun answer(invitation: ChannelInvitation, @StringRes success: Int, work: suspend () -> StudioChannel?) {
        if (mutableState.value.busy != null) return
        mutableState.update { it.copy(busy = invitation.id, message = null) }
        viewModelScope.launch {
            attempt(AREA, "invitation answer") { work() }.fold(
                onSuccess = { joined ->
                    mutableState.update { s ->
                        s.copy(
                            invitations = s.invitations?.filter { it.id != invitation.id },
                            busy = null,
                            message = InvitationMessage(success, false, invitation.id, joined)
                        )
                    }
                    if (joined != null) onJoined()
                },
                onFailure = { e ->
                    mutableState.update { it.copy(busy = null, message = InvitationMessage(e.teamMessage(), true, invitation.id)) }
                    // A closed or expired invitation leaves the list.
                    read()
                }
            )
        }
    }

    private companion object {
        const val AREA = "invitations"
    }
}
