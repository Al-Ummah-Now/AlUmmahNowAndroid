package net.alummahnow.feature.viewer.subscriptions

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import net.alummahnow.core.bridge.viewer.SubscribedChannel
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.focusRing
import net.alummahnow.design.format.countLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.feature.viewer.R

/** What an empty feed says beside the row: nothing yet while the row is read, or when there is no subscription at all. */
@StringRes
fun noVideosText(row: SubscriptionRowState): Int? = when {
    row.none || (row.loading && row.total == null) -> null
    row.total == null -> R.string.subs_no_videos_unknown
    else -> R.string.subs_no_videos
}

data class SubscriptionRowActions(
    val onChannel: (SubscribedChannel) -> Unit,
    val onAll: () -> Unit,
    val onRetry: () -> Unit,
    val onMore: () -> Unit
)

/**
 * The subscribed channels at the top of Subscriptions, in the server's order. The heading, with how many there are, and
 * the last item open All subscriptions. It loads, fails and is tried again on its own, and is not there for an
 * account without subscriptions. [returnTo]: the channel the person comes back from, which takes the focus (TV).
 */
@Composable
fun SubscriptionRow(
    state: SubscriptionRowState,
    actions: SubscriptionRowActions,
    modifier: Modifier = Modifier,
    isBlocked: (String?, String?) -> Boolean = { _, _ -> false },
    returnTo: String? = null
) {
    if (state.none) return
    Column(modifier.fillMaxWidth().testTag("subscription-row")) {
        RowHeading(state.total, actions.onAll)
        when {
            state.total != null -> Channels(state, state.channels.filterNot { isBlocked(it.id, it.name) }, actions, returnTo)
            state.failed -> Column(
                Modifier.padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
            ) {
                Text(stringResource(R.string.subs_row_failed), color = MaterialTheme.colorScheme.onSurfaceVariant)
                FanousButton(
                    stringResource(R.string.viewer_retry),
                    actions.onRetry,
                    Modifier.focusRing(CircleShape).testTag("subscription-row-retry")
                )
            }
            else -> Placeholders()
        }
    }
}

@Composable
private fun RowHeading(total: Int?, onAll: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = FanousTokens.Spacing.sm)
            .focusRing(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.subs_all), onClick = onAll)
            .heightIn(min = 48.dp)
            .padding(horizontal = FanousTokens.Spacing.sm)
            .semantics { heading() }
            .testTag("subscription-row-heading"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        Text(
            stringResource(R.string.subs_your_channels),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground
        )
        total?.let {
            Text(
                countLabel(R.plurals.subs_channel_count, it.toLong()),
                Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Channels(
    state: SubscriptionRowState,
    channels: List<SubscribedChannel>,
    actions: SubscriptionRowActions,
    returnTo: String?
) {
    val list = rememberLazyListState()
    val nearEnd by remember {
        derivedStateOf { list.layoutInfo.run { (visibleItemsInfo.lastOrNull()?.index ?: 0) >= totalItemsCount - AHEAD } }
    }
    LaunchedEffect(nearEnd, state.canLoadMore, state.channels.size) {
        if (nearEnd && state.canLoadMore) actions.onMore()
    }
    // Down from the heading comes to the first channel, not to the one under its middle; later to the last one used
    val entry = remember { FocusRequester() }
    val entryId = returnTo.takeIf { id -> channels.any { it.id == id } } ?: channels.firstOrNull()?.id
    // Once: the row also comes back when the page is scrolled, and must not take the focus then
    var returned by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(returnTo) {
        val at = channels.indexOfFirst { it.id == returnTo }
        if (at >= 0 && !returned) {
            returned = true
            list.scrollToItem(at)
            withFrameNanos {}
            entry.requestFocus()
        }
    }
    val ground = MaterialTheme.colorScheme.background
    Box {
        LazyRow(
            state = list,
            contentPadding = PaddingValues(horizontal = FanousTokens.Spacing.md, vertical = FanousTokens.Spacing.xs),
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs),
            modifier = Modifier.focusRestorer(entry).testTag("subscription-row-channels")
        ) {
            items(channels, key = { it.id }) { channel ->
                val spoken = channel.spokenName()
                Tile(
                    channel.shownName(),
                    spoken,
                    "subscription-channel",
                    if (channel.id == entryId) Modifier.focusRequester(entry) else Modifier,
                    onClick = { actions.onChannel(channel) }
                ) { SubscribedAvatar(channel, PICTURE, ground) }
            }
            if (state.next == NextPage.Failed) {
                item("retry") {
                    val label = stringResource(R.string.viewer_retry)
                    Tile(label, label, "subscription-row-more-retry", onClick = actions.onMore) { IconCircle(Icons.Outlined.Refresh) }
                }
            }
            item("all") {
                val label = stringResource(R.string.subs_all)
                Tile(label, label, "subscription-row-all", onClick = actions.onAll) { IconCircle(Icons.Outlined.GridView) }
            }
        }
        // There is more this way
        if (list.canScrollForward) {
            val clear = Color(ground.red, ground.green, ground.blue, 0f)
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            Box(
                Modifier.matchParentSize().wrapContentWidth(Alignment.End).width(32.dp)
                    .background(Brush.horizontalGradient(if (rtl) listOf(ground, clear) else listOf(clear, ground)))
            )
        }
    }
}

@Composable
private fun Tile(
    label: String,
    spoken: String,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    picture: @Composable () -> Unit
) {
    Column(
        modifier
            .width(TILE)
            .focusRing(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = spoken
                role = Role.Button
                testTag = tag
                onClick {
                    onClick()
                    true
                }
            }
            .padding(vertical = FanousTokens.Spacing.xs, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        picture()
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun IconCircle(icon: ImageVector) {
    Box(Modifier.size(PICTURE + 8.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(PICTURE).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
            contentAlignment = Alignment.Center
        ) { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer) }
    }
}

@Composable
private fun Placeholders() {
    val loading = stringResource(DesignR.string.aun_loading)
    val fill = MaterialTheme.colorScheme.surfaceVariant
    LazyRow(
        Modifier.clearAndSetSemantics {
            contentDescription = loading
            testTag = "subscription-row-loading"
        },
        contentPadding = PaddingValues(horizontal = FanousTokens.Spacing.md, vertical = FanousTokens.Spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs),
        userScrollEnabled = false
    ) {
        items(PLACEHOLDERS) {
            Column(
                Modifier.width(TILE).padding(FanousTokens.Spacing.xs),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
            ) {
                Box(Modifier.padding(4.dp).size(PICTURE).background(fill, CircleShape))
                Box(Modifier.width(56.dp).height(12.dp).background(fill, MaterialTheme.shapes.small))
            }
        }
    }
}

private val TILE = 88.dp
private val PICTURE = 64.dp
private const val AHEAD = 6
private const val PLACEHOLDERS = 12
