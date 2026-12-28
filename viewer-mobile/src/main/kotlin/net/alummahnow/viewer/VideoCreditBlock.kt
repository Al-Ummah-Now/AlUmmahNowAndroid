package net.alummahnow.viewer

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import net.alummahnow.core.bridge.model.VideoCredit
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.design.components.ChannelCreditBlock
import net.alummahnow.design.components.CreditButton
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.feature.viewer.R as ViewerR
import net.alummahnow.feature.viewer.discovery.forCard
import net.alummahnow.feature.viewer.engage.ChannelsSheet
import net.alummahnow.feature.viewer.engage.CreditViewModel
import net.alummahnow.feature.viewer.engage.subscribedToAll

/** Who is watching and where a channel's name leads, for every video of several channels. */
internal class CreditHooks(
    val repository: ViewerRepository?,
    val userId: String?,
    val ownChannels: () -> Set<String>,
    val onSignIn: () -> Unit,
    val onChannel: ((String) -> Unit)?
) {
    fun isOwn(id: String): Boolean = userId != null && (id == repository?.actingChannelId || id in ownChannels())
}

/** The channel block of the video (or recording) [id] of two channels or more, and the list it opens. */
@Composable
internal fun VideoCreditBlock(
    id: String,
    credit: VideoCredit,
    hooks: CreditHooks,
    modifier: Modifier = Modifier,
    nameColor: Color = MaterialTheme.colorScheme.onBackground,
    restColor: Color = LocalFanous.current.colors.textMuted.color
) {
    val vm: CreditViewModel = viewModel(key = "credit-$id-${viewerIdentityKey(hooks.userId, hooks.repository?.actingChannelId)}") {
        CreditViewModel(hooks.repository, hooks.userId, credit, hooks::isOwn)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    var open by rememberSaveable(id) { mutableStateOf(false) }
    val notices = rememberNotices(vm.notices, hooks.onSignIn)
    val all = credit.subscribedToAll(state, hooks::isOwn)
    ChannelCreditBlock(
        channels = credit.forCard(),
        button = CreditButton(stringResource(if (all) ViewerR.string.viewer_subscribed else ViewerR.string.viewer_subscribe), all)
            .takeUnless { credit.madeForKids },
        onOpen = {
            open = true
            vm.readAll()
        },
        modifier = modifier,
        nameColor = nameColor,
        restColor = restColor
    )
    if (open) {
        ChannelsSheet(
            credit = credit,
            state = state,
            isOwn = hooks::isOwn,
            onToggle = vm::toggle,
            onChannel = hooks.onChannel?.let { go ->
                { channel ->
                    open = false
                    go(channel)
                }
            },
            onDismiss = { open = false }
        )
    }
    notices()
}
