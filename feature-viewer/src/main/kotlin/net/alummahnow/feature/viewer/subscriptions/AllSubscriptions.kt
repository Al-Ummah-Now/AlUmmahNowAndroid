package net.alummahnow.feature.viewer.subscriptions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import net.alummahnow.core.bridge.viewer.SubscribedChannel
import net.alummahnow.core.bridge.viewer.SubscriptionFilter
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.components.ConfirmDialog
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.focusRing
import net.alummahnow.design.components.isTelevision
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.isolate
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.feature.viewer.R

/**
 * All subscriptions, under the app's own header: the channels as cards or as rows, the same ones either way. Changing
 * the view reads nothing again and keeps the place. On a TV the focus goes back to the channel the person returns from,
 * and to Undo after an unsubscribe.
 */
@Composable
fun AllSubscriptions(
    vm: SubscriptionsViewModel,
    onChannel: (SubscribedChannel) -> Unit,
    onFindChannels: () -> Unit,
    modifier: Modifier = Modifier,
    isBlocked: (String?, String?) -> Boolean = { _, _ -> false }
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val choice = rememberChannelView()
    val tv = isTelevision()
    val grid = rememberLazyGridState()
    val shown = state.channels?.filterNot { isBlocked(it.id, it.name) }
    var asking by remember { mutableStateOf<SubscribedChannel?>(null) }
    var focusOn by remember { mutableStateOf(vm.opened.takeIf { tv }) }
    val target = remember { FocusRequester() }
    val at = shown.orEmpty().indexOfFirst { it.id == focusOn }
    LaunchedEffect(focusOn, at >= 0) {
        vm.opened = null
        if (at < 0) return@LaunchedEffect
        // Only when it is not on the screen: a card that is stays where it is. The tools are the first item
        if (grid.layoutInfo.visibleItemsInfo.none { it.key == focusOn }) grid.scrollToItem(at + 1)
        withFrameNanos {}
        runCatching { target.requestFocus() }
        focusOn = null
    }
    val nearEnd by remember {
        derivedStateOf { grid.layoutInfo.run { (visibleItemsInfo.lastOrNull()?.index ?: 0) >= totalItemsCount - AHEAD } }
    }
    LaunchedEffect(nearEnd, state.canLoadMore, state.channels?.size) {
        if (nearEnd && state.canLoadMore) vm.loadMore()
    }
    // The page's ground and the colour of what is on it: no host has to bring them
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(contentAlignment = Alignment.TopCenter) {
            BoxWithConstraints(Modifier.widthIn(max = MAX_WIDTH).fillMaxSize()) {
                val wide = maxWidth >= WIDE
                val cards = choice.view == ChannelView.Grid
                val columns = if (cards) (maxWidth / CARD).toInt().coerceAtLeast(2) else 1
                LazyVerticalGrid(
                    GridCells.Fixed(columns),
                    Modifier.fillMaxSize().testTag(if (cards) "subscriptions-grid" else "subscriptions-list"),
                    grid,
                    // The Undo bar covers no channel at the end of the list
                    contentPadding = PaddingValues(
                        FanousTokens.Spacing.lg,
                        // On a TV the title above has its own distance, and the screen is low
                        if (tv) 0.dp else FanousTokens.Spacing.md,
                        FanousTokens.Spacing.lg,
                        if (state.undo == null) 24.dp else 96.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md),
                    verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
                ) {
                    whole("tools") {
                        SubscriptionTools(state, vm, choice, wide)
                    }
                    val channels = shown
                    when {
                        state.failed -> whole("failed") {
                            Message(
                                stringResource(R.string.subs_failed),
                                "subscriptions-failed",
                                stringResource(R.string.viewer_retry),
                                vm::load
                            )
                        }
                        channels == null -> placeholders(cards)
                        state.none -> whole("none") {
                            NoSubscriptions(onFindChannels)
                        }
                        channels.isEmpty() && !state.hasMore -> whole("no-match") { NoMatch(state, vm) }
                        else -> items(channels, key = { it.id }, contentType = { "channel" }) { channel ->
                            val open = {
                                vm.opened = channel.id
                                onChannel(channel)
                            }
                            val focus = if (channel.id == focusOn) Modifier.focusRequester(target) else Modifier
                            val busy = state.removing != null
                            if (cards) {
                                ChannelCard(channel, busy, open, { asking = channel }, focus)
                            } else {
                                ChannelLine(channel, wide, busy, open, { asking = channel }, focus)
                            }
                        }
                    }
                    if (channels != null && !state.failed && state.hasMore) whole("more") { More(state, vm) }
                }
            }
            state.undo?.let { offer ->
                UndoBar(offer, tv, vm, Modifier.align(Alignment.BottomCenter)) {
                    // Back in the list, or the one now standing in its place
                    if (tv) focusOn = it ?: shown.orEmpty().run { getOrNull(offer.at.coerceAtMost(lastIndex)) }?.id
                }
            }
        }
    }
    asking?.let { channel ->
        ConfirmDialog(
            title = aunString(R.string.viewer_unsubscribe_title, isolate(channel.shownName())),
            message = stringResource(R.string.viewer_unsubscribe_body),
            confirmLabel = stringResource(R.string.viewer_unsubscribe),
            onConfirm = {
                asking = null
                vm.unsubscribe(channel)
            },
            onDismiss = { asking = null }
        )
    }
}

private fun LazyGridScope.whole(key: String, content: @Composable () -> Unit) =
    item(key, span = { GridItemSpan(maxLineSpan) }) { content() }

private fun LazyGridScope.placeholders(cards: Boolean) = items(PLACEHOLDERS, contentType = { "placeholder" }) {
    if (cards) CardPlaceholder(first = it == 0) else LinePlaceholder(first = it == 0)
}

/** For an account without subscriptions: what they are for, and where channels are. */
@Composable
fun NoSubscriptions(onFindChannels: () -> Unit) = Message(
    stringResource(R.string.subs_none),
    "subscriptions-none",
    stringResource(R.string.subs_find_channels),
    onFindChannels,
    hint = stringResource(R.string.subs_none_hint)
)

@Composable
private fun Message(text: String, tag: String, action: String? = null, onAction: () -> Unit = {}, hint: String? = null) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = FanousTokens.Spacing.xxl).testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
    ) {
        Text(
            text,
            Modifier.semantics { if (hint != null) heading() },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        hint?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center) }
        action?.let { FanousButton(it, onAction, Modifier.focusRing(CircleShape).testTag("$tag-action")) }
    }
}

/** Nothing for this search or filter: the way out is the search first, then the filter. */
@Composable
private fun NoMatch(state: SubscriptionsState, vm: SubscriptionsViewModel) {
    val tag = "subscriptions-no-match"
    val showAll = stringResource(R.string.subs_show_all)
    when {
        state.query.search.isNotEmpty() ->
            Message(stringResource(R.string.subs_none_found), tag, stringResource(R.string.subs_clear_search), vm::clearSearch)
        state.query.filter == SubscriptionFilter.LIVE ->
            Message(stringResource(R.string.subs_none_live), tag, showAll, { vm.filter(SubscriptionFilter.ALL) })
        state.query.filter == SubscriptionFilter.NEW ->
            Message(stringResource(R.string.subs_none_new), tag, showAll, { vm.filter(SubscriptionFilter.ALL) })
        else -> Message(stringResource(R.string.subs_all_blocked), tag)
    }
}

@Composable
private fun More(state: SubscriptionsState, vm: SubscriptionsViewModel) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = FanousTokens.Spacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        if (state.next == NextPage.Failed) {
            Text(stringResource(R.string.subs_more_failed), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FanousButton(
            stringResource(
                when (state.next) {
                    NextPage.Failed -> R.string.viewer_retry
                    NextPage.Loading -> DesignR.string.aun_loading
                    NextPage.Idle -> R.string.subs_more
                }
            ),
            vm::loadMore,
            Modifier.focusRing(CircleShape).testTag("subscriptions-more"),
            enabled = state.next != NextPage.Loading
        )
    }
}

/**
 * "Unsubscribed from …" with Undo. It leaves by itself after a while, longer for someone who asked Android for more time.
 * On a TV it stays and has the focus, and [onLeave] hands that on: to the channel that is back, or null.
 */
@Composable
private fun UndoBar(offer: UndoOffer, tv: Boolean, vm: SubscriptionsViewModel, modifier: Modifier, onLeave: (String?) -> Unit) {
    val undo = remember { FocusRequester() }
    val accessibility = LocalAccessibilityManager.current
    LaunchedEffect(offer.channel.id, offer.busy, offer.failed) {
        if (offer.busy) return@LaunchedEffect
        if (tv) {
            withFrameNanos {}
            undo.requestFocus()
        } else {
            delay(accessibility?.calculateRecommendedTimeoutMillis(UNDO_MS, containsText = true, containsControls = true) ?: UNDO_MS)
            vm.dismissUndo()
        }
    }
    Surface(
        modifier
            .padding(FanousTokens.Spacing.lg)
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag("subscriptions-undo"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        shadowElevation = 6.dp
    ) {
        Row(
            Modifier.padding(start = FanousTokens.Spacing.lg, end = FanousTokens.Spacing.xs, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
        ) {
            Text(
                if (offer.failed) {
                    stringResource(R.string.subs_undo_failed)
                } else {
                    aunString(R.string.subs_unsubscribed_from, isolate(offer.channel.label(currentLocale().language)))
                },
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            TextButton(
                onClick = {
                    vm.undo()
                    onLeave(offer.channel.id)
                },
                Modifier.focusRequester(
                    undo
                ).focusRing(CircleShape, MaterialTheme.colorScheme.inverseOnSurface).testTag("subscriptions-undo-button"),
                enabled = !offer.busy
            ) {
                Text(
                    stringResource(R.string.subs_undo),
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                    fontWeight = FontWeight.Bold,
                    textDecoration = TextDecoration.Underline
                )
            }
            IconButton(
                onClick = {
                    vm.dismissUndo()
                    onLeave(null)
                },
                Modifier.focusRing(CircleShape, MaterialTheme.colorScheme.inverseOnSurface)
            ) { Icon(Icons.Outlined.Close, stringResource(R.string.subs_dismiss)) }
        }
    }
}

private val MAX_WIDTH = 1200.dp
private val WIDE = 600.dp
private val CARD = 184.dp
private const val AHEAD = 8
private const val PLACEHOLDERS = 12
private const val UNDO_MS = 8_000L
