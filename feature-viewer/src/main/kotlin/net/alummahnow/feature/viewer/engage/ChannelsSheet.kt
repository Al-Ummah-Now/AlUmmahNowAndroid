package net.alummahnow.feature.viewer.engage

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.alummahnow.core.bridge.model.CreditedChannel
import net.alummahnow.core.bridge.model.VideoCredit
import net.alummahnow.design.components.ChannelAvatar
import net.alummahnow.design.components.ConfirmDialog
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.VerifiedBadge
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.subscribersLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.feature.viewer.R

/** The channels of a video, each with its own Subscribe. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelsSheet(
    credit: VideoCredit,
    state: Map<String, CreditSubscription>,
    isOwn: (String) -> Boolean,
    onToggle: (CreditedChannel) -> Unit,
    onChannel: ((String) -> Unit)?,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        ChannelsSheetContent(credit, state, isOwn, onToggle, onChannel)
    }
}

/** On a video made for kids: pictures and names only. */
@Composable
fun ChannelsSheetContent(
    credit: VideoCredit,
    state: Map<String, CreditSubscription>,
    isOwn: (String) -> Boolean,
    onToggle: (CreditedChannel) -> Unit,
    onChannel: ((String) -> Unit)?,
    modifier: Modifier = Modifier
) {
    var leaving by remember { mutableStateOf<CreditedChannel?>(null) }
    Column(
        modifier
            .fillMaxWidth()
            .widthIn(max = SHEET_WIDTH)
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = FanousTokens.Spacing.lg)
            .padding(bottom = FanousTokens.Spacing.lg)
            .testTag("credit-sheet")
    ) {
        Text(
            stringResource(R.string.credit_sheet_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(bottom = FanousTokens.Spacing.sm).semantics { heading() }
        )
        credit.channels.forEachIndexed { index, channel ->
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            val row = channel.id?.let { state[it] } ?: CreditSubscription()
            Row(
                Modifier.fillMaxWidth().padding(vertical = ROW_GAP).testTag("credit-channel-" + channel.id.orEmpty()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
            ) {
                val plain = credit.madeForKids || channel.id == null
                ChannelAvatar(channel.avatarUrl, channel.name, size = PICTURE)
                ChannelName(channel, row.subscribers.takeUnless { plain }, onChannel.takeUnless { plain }, Modifier.weight(1f))
                when {
                    plain -> Unit
                    channel.id?.let(isOwn) == true -> Text(
                        stringResource(R.string.credit_your_channel),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    else -> CreditSubscribeButton(channel, row) {
                        if (row.subscribed == true) leaving = channel else onToggle(channel)
                    }
                }
            }
        }
    }
    leaving?.let { channel ->
        ConfirmDialog(
            title = aunString(R.string.viewer_unsubscribe_title, isolate(channel.name)),
            message = stringResource(R.string.viewer_unsubscribe_body),
            confirmLabel = stringResource(R.string.viewer_unsubscribe),
            onConfirm = {
                leaving = null
                onToggle(channel)
            },
            onDismiss = { leaving = null }
        )
    }
}

/** The name, with its page behind it when [onChannel] is there, over the subscriber count. */
@Composable
private fun ChannelName(channel: CreditedChannel, subscribers: Long?, onChannel: ((String) -> Unit)?, modifier: Modifier) {
    val id = channel.id
    val open = if (id != null && onChannel != null) {
        Modifier.clip(MaterialTheme.shapes.small).clickable(role = Role.Button) { onChannel(id) }
    } else {
        Modifier
    }
    Column(modifier.then(open).heightIn(min = PICTURE), verticalArrangement = Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                channel.name,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (channel.isVerified) VerifiedBadge(Modifier.padding(start = 4.dp))
        }
        if (subscribers != null && subscribers > 0) {
            Text(
                subscribersLabel(subscribers),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

/** "Subscribe" or "Subscribed" of one channel, read with the channel's name. */
@Composable
fun CreditSubscribeButton(channel: CreditedChannel, row: CreditSubscription, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val subscribed = row.subscribed == true
    val spoken = aunString(if (subscribed) R.string.credit_subscribed_to else R.string.credit_subscribe_to, isolate(channel.name))
    FanousButton(
        stringResource(if (subscribed) R.string.viewer_subscribed else R.string.viewer_subscribe),
        onClick = onClick,
        kind = if (subscribed) FanousButtonKind.Secondary else FanousButtonKind.Primary,
        modifier = modifier.semantics { contentDescription = spoken }.testTag("credit-subscribe-" + channel.id.orEmpty())
    )
}

private val PICTURE = 44.dp
private val ROW_GAP = 10.dp
private val SHEET_WIDTH = 640.dp
