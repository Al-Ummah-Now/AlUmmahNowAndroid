package net.alummahnow.feature.live

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.window.core.layout.WindowSizeClass
import net.alummahnow.core.bridge.live.LiveChatMessage
import net.alummahnow.core.bridge.live.LiveEventType
import net.alummahnow.core.bridge.live.LiveStream
import net.alummahnow.core.bridge.model.VideoCredit
import net.alummahnow.design.components.ErrorState
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FanousMaterialKind
import net.alummahnow.design.components.FullScreenLoading
import net.alummahnow.design.components.LanternLoader
import net.alummahnow.design.components.SectionHeader
import net.alummahnow.design.components.fanousMaterial
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.isolate
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.player.MediaItems
import net.alummahnow.player.ui.AunVideoPlayer
import net.alummahnow.player.ui.PlayerPictureInPicture

/** Every stream on air and coming, with the event filter while event tags are on. */
@Composable
fun LiveListScreen(
    state: LiveListUiState,
    onOpen: (String) -> Unit,
    onEvent: (LiveEventType?) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        when (state) {
            LiveListUiState.Loading -> FullScreenLoading()
            is LiveListUiState.Error -> ErrorState(stringResource(state.kind.message), onRetry)
            is LiveListUiState.Content -> LazyVerticalGrid(
                columns = LiveColumns(longestRow = maxOf(state.list.onAir.size, state.list.coming.size)),
                modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars)
            ) {
                val list = state.list
                wide { SectionHeader(stringResource(R.string.live_title)) }
                if (list.hasEvents) wide { EventFilter(list.event, onEvent) }
                if (list.all.isEmpty()) wide { EmptyLive() }
                section(R.string.live_on_air, list.onAir, onOpen)
                section(R.string.live_coming, list.coming, onOpen)
            }
        }
    }
}

/**
 * Columns sized to the list, so a short list fills the screen with larger cards instead of a row of small cards over an
 * empty band. Each section aims for at least two rows (half its cards, rounded up), but a card is never wider than
 * 640 dp, so a 10" tablet keeps two columns; a 7" tablet showing two streams gets one column of large cards. Never more
 * columns than 260 dp cards fit: a long list still uses every column, and a phone keeps one.
 */
internal class LiveColumns(private val longestRow: Int) : GridCells {
    override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> {
        val fit = ((availableSize + spacing) / (LiveCardMinWidth.roundToPx() + spacing)).coerceAtLeast(1)
        val widest = ceilDiv(availableSize + spacing, LiveCardMaxWidth.roundToPx() + spacing)
        val count = ceilDiv(longestRow, ROWS_PER_SECTION).coerceAtLeast(widest).coerceIn(1, fit)
        val total = availableSize - spacing * (count - 1)
        val base = total / count
        return List(count) { if (it < total % count) base + 1 else base }
    }

    override fun equals(other: Any?) = other is LiveColumns && other.longestRow == longestRow
    override fun hashCode() = longestRow
}

private val LiveCardMinWidth = 260.dp
private val LiveCardMaxWidth = 640.dp
private const val ROWS_PER_SECTION = 2

private fun ceilDiv(a: Int, b: Int) = (a + b - 1) / b

private fun LazyGridScope.wide(content: @Composable () -> Unit) = item(span = { GridItemSpan(maxLineSpan) }) { content() }

private fun LazyGridScope.section(title: Int, streams: List<LiveStream>, onOpen: (String) -> Unit) {
    if (streams.isEmpty()) return
    wide { SectionHeader(stringResource(title)) }
    items(streams, key = { it.id }) { stream ->
        LiveCard(
            stream,
            onClick = { onOpen(stream.id) },
            modifier = Modifier.padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.sm)
        )
    }
}

@Composable
private fun EmptyLive() {
    Box(Modifier.fillMaxWidth().padding(FanousTokens.Spacing.xl), contentAlignment = Alignment.Center) {
        Text(
            stringResource(R.string.live_empty),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** One menu, so it takes the same room in every language. */
@Composable
private fun EventFilter(chosen: LiveEventType?, onEvent: (LiveEventType?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.sm)) {
        FanousButton(
            aunString(R.string.live_event_filter, stringResource(eventLabel(chosen))),
            onClick = { open = true },
            kind = FanousButtonKind.Secondary,
            modifier = Modifier.testTag("live-event-filter")
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            (listOf(null) + LiveEventType.entries).forEach { event ->
                DropdownMenuItem(
                    text = { Text(stringResource(eventLabel(event))) },
                    modifier = Modifier.semantics { selected = event == chosen },
                    onClick = {
                        open = false
                        onEvent(event)
                    }
                )
            }
        }
    }
}

private fun eventLabel(event: LiveEventType?): Int = event?.label() ?: R.string.live_event_all

/** Report and block actions shown in the live stream details and chat overflow menus. */
data class LiveSafetyActions(
    val onReportStream: (LiveStream) -> Unit,
    val onReportChannel: (LiveStream) -> Unit,
    val onBlockChannel: (LiveStream) -> Unit,
    val onReportMessage: (LiveStream, LiveChatMessage) -> Unit,
    val onBlockUser: (LiveChatMessage) -> Unit,
    /** The signed-in account manages the stream's channel: its own, so no Report or Block (the website's rule). */
    val isOwnStream: (LiveStream) -> Boolean = { false },
    /** The signed-in account wrote the message: no Report or Block. */
    val isOwnMessage: (LiveChatMessage) -> Boolean = { false }
)

/**
 * What a signed-in viewer adds to the chat, drawn by the app: the [composer] under the messages while the stream is live
 * or about to start, a channel moderator's actions in each message's menu ([moderation]), and Remove on the viewer's own
 * message ([onRemoveOwn], as on the website: the server lets an author remove what they wrote).
 */
class LiveChatControls(
    val composer: @Composable () -> Unit,
    val moderation: LiveChatModeration? = null,
    val onRemoveOwn: ((LiveChatMessage) -> Unit)? = null
)

/** A channel moderator's actions on a message (the website's moderator menu). */
data class LiveChatModeration(
    val onRemove: (LiveChatMessage) -> Unit,
    val onPin: (LiveChatMessage) -> Unit,
    val onUnpin: (LiveChatMessage) -> Unit,
    val onBlockAuthor: (LiveChatMessage) -> Unit
)

/**
 * One live stream or premiere. [player] is the shared MediaController (null while connecting, or in screenshot tests).
 */
@Composable
fun LiveWatchScreen(
    state: LiveWatchUiState,
    player: Player?,
    isFullscreen: Boolean,
    isInPictureInPicture: Boolean,
    onToggleFullscreen: () -> Unit,
    onReturnToLive: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    safety: LiveSafetyActions? = null,
    isChannelBlocked: Boolean = false,
    onUnblockChannel: (() -> Unit)? = null,
    chatControls: LiveChatControls? = null,
    /** The blocked channel's name, when it is not the stream's own but one credited on the recording. */
    blockedChannelName: String? = null,
    /** The channel block of a recording of two channels or more, drawn by the app. */
    credit: (@Composable (LiveStream, VideoCredit) -> Unit)? = null,
    /** The picture-in-picture button; null leaves it out (the device has none). */
    pip: PlayerPictureInPicture? = null
) {
    // The page's scroll position, kept while the player alone fills the screen or the small window.
    val pageState = rememberSaveableStateHolder()
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        when (state) {
            LiveWatchUiState.Loading -> FullScreenLoading()
            is LiveWatchUiState.Error -> ErrorState(stringResource(state.kind.message), onRetry)
            is LiveWatchUiState.Content -> {
                val content = state.content
                LaunchedEffect(player, isChannelBlocked) {
                    if (isChannelBlocked) {
                        player?.stop()
                        player?.clearMediaItems()
                    }
                }
                if (isChannelBlocked) {
                    val blockedName = blockedChannelName ?: content.stream.channelName
                    Box(
                        Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(WindowInsets.systemBars)
                            .padding(FanousTokens.Spacing.xl)
                            .testTag("live-channel-blocked"),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
                        ) {
                            Text(
                                if (blockedName.isNullOrBlank()) {
                                    stringResource(R.string.live_channel_blocked_unnamed)
                                } else {
                                    aunString(R.string.live_channel_blocked, isolate(blockedName))
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            if (onUnblockChannel != null) {
                                FanousButton(
                                    stringResource(R.string.live_unblock),
                                    onClick = onUnblockChannel,
                                    kind = FanousButtonKind.Secondary,
                                    modifier = Modifier.testTag("live-unblock-channel")
                                )
                            }
                        }
                    }
                } else {
                    if (player != null) PlayMediaEffect(player, content)
                    val isPlayerShown = content.mode == LiveMode.LIVE || content.mode == LiveMode.RECORDING
                    val top: @Composable (Modifier) -> Unit = { m ->
                        if (isPlayerShown) {
                            LivePlayer(player, content, isFullscreen, onToggleFullscreen, m, pip, isInPictureInPicture)
                        } else {
                            Box(
                                m.padding(FanousTokens.Spacing.lg).fanousMaterial(FanousMaterialKind.Card, MaterialTheme.shapes.large),
                                contentAlignment = Alignment.Center
                            ) { LiveNotice(content) }
                        }
                    }
                    // A stream that ends in the small window leaves its notice there, not the whole page.
                    if (isInPictureInPicture || isPlayerShown && isFullscreen) {
                        top(Modifier.fillMaxSize())
                    } else {
                        pageState.SaveableStateProvider(content.stream.id) {
                            LiveLayout(content, top, onReturnToLive, safety, chatControls, credit)
                        }
                    }
                }
            }
        }
    }
}

/**
 * The clock, the polls and the premiere's moment, while the screen is on. One run for the screen: the player connecting
 * or coming back does not end it, which would count the viewer out.
 */
@Composable
fun RunLive(vm: LiveWatchViewModel, player: Player?) {
    val current by rememberUpdatedState(player)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(vm, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            vm.run(
                reading = {
                    val content = (vm.state.value as? LiveWatchUiState.Content)?.content
                    current?.let { p -> content?.let { readingOf(p, it) } }
                },
                apply = { actions -> current?.let { applyTo(it, actions) } }
            )
        }
    }
}

@Composable
private fun LiveLayout(
    content: LiveWatchContent,
    top: @Composable (Modifier) -> Unit,
    onReturnToLive: () -> Unit,
    safety: LiveSafetyActions?,
    chatControls: LiveChatControls?,
    credit: (@Composable (LiveStream, VideoCredit) -> Unit)?
) {
    val details: @Composable () -> Unit = {
        Column(Modifier.padding(FanousTokens.Spacing.lg)) {
            if (content.isBehind) {
                FanousButton(
                    stringResource(R.string.live_return),
                    onClick = onReturnToLive,
                    modifier = Modifier.align(Alignment.End).padding(bottom = FanousTokens.Spacing.sm).testTag("live-return")
                )
            }
            LiveDetails(content, safety = safety, credit = credit)
        }
    }
    val chat: @Composable (Modifier) -> Unit = { m ->
        LiveChat(content, m.fanousMaterial(FanousMaterialKind.Card, MaterialTheme.shapes.large), safety = safety, controls = chatControls)
    }
    // Upright, even a large tablet has the chat under the player: beside it the video would be small
    val window = LocalWindowInfo.current.containerSize
    val isWide = currentWindowAdaptiveInfo().windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND)
    val twoPane = isWide && window.width > window.height
    if (twoPane && content.hasChat) {
        Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Column(Modifier.weight(MAIN_WEIGHT).verticalScroll(rememberScrollState())) {
                top(Modifier.fillMaxWidth().aspectRatio(VIDEO_RATIO))
                details()
            }
            chat(Modifier.weight(1 - MAIN_WEIGHT).fillMaxHeight().padding(FanousTokens.Spacing.md))
        }
    } else {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars).verticalScroll(rememberScrollState())) {
            top(Modifier.fillMaxWidth().aspectRatio(VIDEO_RATIO))
            details()
            if (content.hasChat) {
                chat(Modifier.fillMaxWidth().padding(horizontal = FanousTokens.Spacing.lg).height(CHAT_HEIGHT))
            }
        }
    }
}

/** Loads the stream, recording or premiere into the shared player once; returning to it keeps the position. */
@Composable
private fun PlayMediaEffect(player: Player, content: LiveWatchContent) {
    val locale = currentLocale()
    val media = content.media ?: return
    val id = mediaIdOf(media)
    LaunchedEffect(player, id) {
        if (player.currentMediaItem?.mediaId == id) return@LaunchedEffect
        when (media) {
            is LiveMedia.Address -> player.setMediaItem(
                MediaItem.Builder()
                    .setMediaId(media.mediaId)
                    .setUri(media.url.toUri())
                    .setMimeType(MimeTypes.APPLICATION_M3U8)
                    .setMediaMetadata(
                        MediaMetadata.Builder().setTitle(content.stream.title).setArtist(
                            content.stream.credit(locale.language)?.let { c -> AunFormat.joinList(c.channels.map { it.name }, locale) }
                                ?: content.stream.channelName
                        ).build()
                    )
                    .build()
            )
            is LiveMedia.Premiere -> player.setMediaItem(MediaItems.playable(media.video, locale), media.startMs)
        }
        player.prepare()
        player.playWhenReady = true
    }
}

/** The player's item for this stream: nothing else it plays is followed or counted. */
fun mediaIdOf(media: LiveMedia): String = when (media) {
    is LiveMedia.Address -> media.mediaId
    is LiveMedia.Premiere -> media.video.id
}

/** What the player is doing, when it plays [content]'s media. */
internal fun readingOf(player: Player, content: LiveWatchContent): PlayerReading? {
    val media = content.media ?: return null
    if (player.currentMediaItem?.mediaId != mediaIdOf(media)) return null
    return PlayerReading(
        positionMs = player.currentPosition,
        isPlaying = player.playWhenReady,
        canKeepUp = player.playbackState == Player.STATE_READY,
        speed = player.playbackParameters.speed,
        behindLiveMs = player.currentLiveOffset.takeIf { player.isCurrentMediaItemLive && it != C.TIME_UNSET }
    )
}

internal fun applyTo(player: Player, actions: List<FollowAction>) = actions.forEach { action ->
    when (action) {
        is FollowAction.Seek -> player.seekTo(action.positionMs)
        FollowAction.NormalSpeed -> player.setPlaybackSpeed(1f)
    }
}

@Composable
private fun LivePlayer(
    player: Player?,
    content: LiveWatchContent,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier,
    pip: PlayerPictureInPicture?,
    isInPictureInPicture: Boolean
) {
    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        if (player == null) {
            LanternLoader()
        } else {
            AunVideoPlayer(
                player = player,
                isFullscreen = isFullscreen,
                onToggleFullscreen = onToggleFullscreen,
                controlsInitiallyVisible = !isInPictureInPicture,
                modifier = Modifier.fillMaxSize(),
                poster = content.stream.thumbnailUrl,
                pip = pip,
                isInPictureInPicture = isInPictureInPicture
            )
        }
    }
}

private const val MAIN_WEIGHT = 0.64f
private const val VIDEO_RATIO = 16f / 9f
private val CHAT_HEIGHT = 420.dp
