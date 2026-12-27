package net.alummahnow.feature.live

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.alummahnow.core.bridge.live.LiveStatus
import net.alummahnow.core.bridge.live.LiveStream
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.Thumbnail
import net.alummahnow.design.theme.FanousTokens

/** The channel is live: one low row at the top of its page, so what is under it stays in view. */
@Composable
fun ChannelLiveCard(stream: LiveStream, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().semantics { role = Role.Button }.testTag("channel-live-now"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Row(
            Modifier.padding(FanousTokens.Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
        ) {
            Thumbnail(stream.thumbnailUrl, null, Modifier.width(144.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)) {
                LiveTags(stream.kind, stream.eventType, stream.status == LiveStatus.LIVE, nowLabel = R.string.live_on_air)
                Text(
                    stream.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                whenLabel(stream)?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/** What is live could not be read; the rest of the page is as it is. */
@Composable
fun ChannelLiveError(onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        Text(
            stringResource(R.string.live_channel_error),
            Modifier.weight(1f, fill = false),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FanousButton(
            stringResource(DesignR.string.aun_retry),
            onClick = onRetry,
            kind = FanousButtonKind.Ghost,
            modifier = Modifier.testTag("channel-live-retry")
        )
    }
}

/** A channel's Live tab: on air, coming (the soonest first), then past streams with a recording. */
fun LazyGridScope.channelLiveItems(state: ChannelLiveState, onOpen: (String) -> Unit, onMore: () -> Unit) {
    listOf(
        R.string.live_on_air to state.onAir,
        R.string.live_coming to state.upcoming,
        R.string.live_past to state.past
    ).forEach { (title, streams) ->
        if (streams.isNotEmpty()) {
            item(key = "live-$title", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    stringResource(title),
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
            items(streams, key = { it.id }) { stream -> LiveCard(stream, onClick = { onOpen(stream.id) }, showsChannel = false) }
        }
    }
    if (state.hasMorePast) {
        item(key = "live-more", span = { GridItemSpan(maxLineSpan) }) {
            if (state.isLoadingMore) {
                CircularProgressIndicator(Modifier.padding(FanousTokens.Spacing.lg))
            } else {
                FanousButton(stringResource(R.string.live_more), onClick = onMore, kind = FanousButtonKind.Secondary)
            }
        }
    }
}
