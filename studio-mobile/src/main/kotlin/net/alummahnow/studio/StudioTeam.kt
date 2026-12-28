package net.alummahnow.studio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import net.alummahnow.core.bridge.links.AppLink
import net.alummahnow.core.bridge.links.StudioSection
import net.alummahnow.core.bridge.studio.ChannelTeamRepository
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.feature.studio.channels.ChannelsViewModel
import net.alummahnow.feature.studio.team.InvitationsViewModel
import net.alummahnow.feature.studio.team.TeamRoute
import net.alummahnow.feature.studio.team.TeamViewModel

/** Which team page is open over Studio. Permissions and leaving belong to the selected channel, invitations to the account. */
internal class TeamPages(
    invitations: MutableState<Boolean>,
    permissions: MutableState<Boolean>,
    leaving: MutableState<Boolean>,
    collaborations: MutableState<Boolean>,
    visit: MutableIntState
) {
    var invitations by invitations
    var permissions by permissions
    var leaving by leaving

    /** The channel's collaboration settings. */
    var collaborations by collaborations
        private set

    /** Each visit is a new page model: no message or half-typed invitation from the last one. */
    var visit by visit
        private set

    fun openPermissions() {
        visit++
        permissions = true
    }

    fun openCollaborations() {
        visit++
        collaborations = true
    }

    /** Back to Studio's tabs. */
    fun close() {
        invitations = false
        permissions = false
        collaborations = false
    }
}

@Composable
internal fun rememberTeamPages(userId: String, channelId: String?): TeamPages {
    val invitations = rememberSaveable(userId) { mutableStateOf(false) }
    val permissions = rememberSaveable(userId, channelId) { mutableStateOf(false) }
    val leaving = remember(userId, channelId) { mutableStateOf(false) }
    val collaborations = rememberSaveable(userId, channelId) { mutableStateOf(false) }
    val visit = rememberSaveable(userId) { mutableIntStateOf(0) }
    return remember(invitations, permissions, leaving, collaborations, visit) {
        TeamPages(invitations, permissions, leaving, collaborations, visit)
    }
}

/** The person's invitations, read again whenever Studio is back in front: the menu says how many there are. */
@Composable
internal fun rememberInvitations(
    repository: ChannelTeamRepository,
    storeOwner: ViewModelStoreOwner,
    userId: String,
    onJoined: () -> Unit
): InvitationsViewModel {
    val model: InvitationsViewModel = viewModel(viewModelStoreOwner = storeOwner, key = "invitations-$userId") {
        InvitationsViewModel(repository, onJoined)
    }
    LifecycleResumeEffect(model) {
        model.load()
        onPauseOrDispose { }
    }
    return model
}

@Composable
internal fun StudioPermissionsPage(
    repository: ChannelTeamRepository,
    channel: StudioChannel,
    userId: String,
    pages: TeamPages,
    storeOwner: ViewModelStoreOwner,
    channels: ChannelsViewModel
) {
    val model: TeamViewModel = viewModel(viewModelStoreOwner = storeOwner, key = "team-$userId-${channel.id}-${pages.visit}") {
        TeamViewModel(repository, channel.id, userId, onChanged = channels::refresh, onLeft = { channels.left(channel.id) })
    }
    TeamRoute(model, channel, onBack = { pages.permissions = false })
}

/** Where the team notifications lead: web's `/settings/channel/{id}/team` and `/settings/channel-invites`. */
internal sealed interface TeamDestination {
    data object Invitations : TeamDestination
    data class Permissions(val link: AppLink.Studio) : TeamDestination
}

internal fun teamDestination(path: String): TeamDestination? {
    val segments = path.split('/').filter { it.isNotEmpty() }.let { if (it.firstOrNull() in setOf("en", "ar")) it.drop(1) else it }
    if (segments == listOf("settings", "channel-invites")) return TeamDestination.Invitations
    val channelId = segments.getOrNull(2)
    val isTeam = segments.size == 4 && segments.take(2) == listOf("settings", "channel") && segments.last() == "team"
    if (!isTeam || channelId == null || !SAFE_ID.matches(channelId)) return null
    return TeamDestination.Permissions(AppLink.Studio(channelId, StudioSection.PERMISSIONS))
}

private val SAFE_ID = Regex("[A-Za-z0-9_-]{1,128}")
