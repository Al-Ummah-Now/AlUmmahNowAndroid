package net.alummahnow.tv

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.Player
import kotlinx.coroutines.delay
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.model.credit
import net.alummahnow.core.bridge.model.isBlockedBy
import net.alummahnow.core.bridge.safety.ViewerBlockStore
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.components.VideoPoster
import net.alummahnow.design.format.creditText
import net.alummahnow.design.format.currentLocale
import net.alummahnow.feature.viewer.R as ViewerR
import net.alummahnow.feature.viewer.shorts.QueuedShort
import net.alummahnow.feature.viewer.shorts.ReadShortAhead
import net.alummahnow.feature.viewer.shorts.RenewShortOnce
import net.alummahnow.feature.viewer.shorts.ShortsQueue
import net.alummahnow.feature.viewer.shorts.ShortsStart
import net.alummahnow.feature.viewer.shorts.rememberShortClip
import net.alummahnow.player.R as PlayerR
import net.alummahnow.player.ui.PlayShort
import net.alummahnow.player.ui.ShortVideoSurface
import net.alummahnow.player.ui.rememberPlayerUiState

/** An open Shorts player: where it was opened, the Short on screen, and its view models, which end with it. */
@Stable
internal class TvShortsSession(val start: ShortsStart, val first: VideoDetail? = null) : ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()
    var shownId by mutableStateOf(start.id)

    /** Past the last Short read so far: the next ones are on their way, or the search waits for the viewer. */
    var isPastLast by mutableStateOf(false)
    var isSigningIn by mutableStateOf(false)
}

/** A page over the one it was opened from, which stays as it is under it: after Back the remote is on the same card. */
@Composable
internal fun TvFullScreen(onBack: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onBack, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) { content() }
    }
}

/** The Shorts in line, without those of [blocked] channels, and the remote's way through them. */
private class TvShortsLine(
    private val queue: ShortsQueue,
    private val session: TvShortsSession,
    private val blocked: (String?, String?) -> Boolean
) {
    // Looked up each time: a second press can come before the first one is drawn
    val shorts: List<QueuedShort> get() = queue.shorts.filterNot { it.isBlocked(blocked) }
    val at get() = shorts.indexOfFirst { it.id == session.shownId }.coerceAtLeast(0)
    val shown get() = shorts.getOrNull(at)
    val next get() = shorts.getOrNull(at + 1)
    val hasPrevious get() = session.isPastLast || at > 0
    val hasNext get() = next != null || queue.hasMore

    fun more() = queue.loadMore(blocked)

    fun step(by: Int) {
        val to = shorts.getOrNull(at + by)
        when {
            session.isPastLast && by < 0 -> session.isPastLast = false
            session.isPastLast || shorts.isEmpty() -> more()
            to != null -> session.shownId = to.id
            by > 0 && queue.hasMore -> {
                session.isPastLast = true
                if (!queue.isPaused) more()
            }
        }
    }

    /** Leaves the Short on screen, whose channel is [blocked] now, for the one after it, or the one before. */
    fun leave(blocked: (String?, String?) -> Boolean) {
        session.shownId = queue.near(shown?.id, blocked)
    }
}

/**
 * The Shorts player on a TV (wiki AUN-FEED-RANKING §10.4): the whole picture in the middle, its buttons beside it and the
 * title and channel under it. On the picture, down and up change the Short, select plays or pauses, and the way to the
 * buttons (right, left in Arabic) leads to them and back. The page it was opened from shows again on Back.
 */
@Composable
internal fun TvShorts(
    catalog: CatalogRepository,
    session: TvShortsSession,
    viewer: TvCreditViewer = TvCreditViewer(),
    blocks: ViewerBlockStore = remember { ViewerBlockStore() },
    player: Player = rememberTvShortsPlayer()
) = CompositionLocalProvider(LocalViewModelStoreOwner provides session) {
    val queue = viewModel(key = "queue") { ShortsQueue(catalog, session.start, session.first) }
    val entries by blocks.entries.collectAsStateWithLifecycle()
    val blocked: (String?, String?) -> Boolean = remember(blocks, entries) { { id, name -> blocks.isChannelBlocked(id, name) } }
    val line = TvShortsLine(queue, session, blocked)
    val isBetween = session.isPastLast || line.shown == null
    val id = line.shown?.id?.takeUnless { isBetween }
    var attempt by remember(id) { mutableIntStateOf(0) }
    val clip = rememberShortClip(queue, id, attempt)
    val video = clip?.getOrNull()
    val active = video?.takeUnless { it.isProcessing || it.playUrl.isNullOrBlank() || it.summary.isBlockedBy(blocked) }
    val ui = rememberPlayerUiState(player)
    PlayShort(player, active, goesOn = false)
    val hasError = active != null && ui.failedId == active.id
    RenewShortOnce(queue, active?.id, hasError) { attempt++ }
    // A Short repeats for ever: left alone it stops, so the TV's screen saver can come
    var presses by remember { mutableIntStateOf(0) }
    LaunchedEffect(presses) {
        delay(LEFT_ALONE_MS)
        player.pause()
    }
    ReadShortAhead(queue, line.next?.id, isOn = active != null)
    KeepScreenOn(ui.isPlaying)

    LaunchedEffect(line.at, line.shorts.size, queue.isLoading, queue.hasFailed) {
        if (line.at >= line.shorts.size - 2 && !queue.hasFailed && !queue.isPaused) line.more()
    }
    LaunchedEffect(session.isPastLast, line.shorts.size, queue.isLoading) {
        if (!session.isPastLast) return@LaunchedEffect
        val next = line.next
        if (next != null) session.shownId = next.id
        if (next != null || (!queue.hasMore && !queue.isLoading)) session.isPastLast = false
    }

    val notice = when {
        isBetween -> when {
            queue.isLoading -> null
            queue.hasFailed -> ViewerR.string.shorts_not_loaded
            queue.isPaused -> ViewerR.string.shorts_nothing_new_buttons
            queue.hasMore -> null
            else -> ViewerR.string.discovery_empty
        }
        video?.isProcessing == true -> ViewerR.string.shorts_processing
        clip?.isFailure == true || (video != null && video.playUrl.isNullOrBlank()) || hasError ->
            ViewerR.string.shorts_not_loaded
        video != null && active == null -> ViewerR.string.collection_channel_hidden
        else -> null
    }
    val retry = {
        if (isBetween) {
            line.more()
        } else {
            id?.let(queue::forget)
            attempt++
        }
    }
    val stage = remember { FocusRequester() }
    val buttons = remember { FocusRequester() }
    val page = Modifier
        .fillMaxSize()
        .background(Color.Black)
        .onPreviewKeyEvent {
            presses++
            false
        }
        .mediaKeys(player, line::step)
        .testTag("tv-shorts")
    BoxWithConstraints(page) {
        // In here, where the picture's place is there to take it
        LaunchedEffect(Unit) { stage.requestFocus() }
        // The buttons are gone with the Short they were for, and the focus with them
        LaunchedEffect(active == null) { if (active == null) stage.requestFocus() }
        // Text can grow: the picture leaves it its room
        val infoHeight = with(LocalDensity.current) { INFO_TEXT.toDp() }
        val height = maxHeight - SAFE_EDGE * 2 - INFO_GAP - infoHeight
        val width = (height - RING_ROOM * 2) * SHORT_RATIO
        Stage(
            Modifier.align(Alignment.TopCenter).padding(top = SAFE_EDGE).size(width + RING_ROOM * 2, height),
            focus = Modifier.focusRequester(stage),
            title = active?.summary?.title?.resolve(currentLocale()).orEmpty(),
            notice = notice,
            canRetry = notice == ViewerR.string.shorts_not_loaded,
            isPlaying = player.playWhenReady && active != null,
            line = line,
            onButtons = { if (active != null) buttons.requestFocus() },
            onPress = {
                when {
                    notice == ViewerR.string.shorts_not_loaded -> retry()
                    notice == ViewerR.string.shorts_nothing_new_buttons -> line.step(1)
                    active == null -> Unit
                    player.playWhenReady -> player.pause()
                    else -> player.play()
                }
            }
        ) {
            if (active != null) {
                ShortVideoSurface(player, active.summary.thumbnailUrl, Modifier.fillMaxSize())
            } else {
                if (!isBetween) VideoPoster(line.shown?.thumbnailUrl, Modifier.fillMaxSize(), hasBackdrop = false)
                if (notice == null) CircularProgressIndicator()
            }
        }
        if (active != null) {
            ShortText(active.summary, Modifier.align(Alignment.BottomCenter).padding(bottom = SAFE_EDGE).size(INFO_WIDTH, infoHeight))
            TvShortButtons(
                clip = active,
                player = player,
                viewer = viewer,
                first = buttons,
                stage = stage,
                onBlock = {
                    queue.learn(active)
                    blocks.blockChannel(active.summary.channelId, active.summary.channelName)
                    line.leave(blocks::isChannelBlocked)
                },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = SAFE_EDGE)
                    .offset(x = (width + BUTTONS_WIDTH) / 2 + BUTTONS_GAP)
                    .size(BUTTONS_WIDTH, height)
            )
        }
    }
}

/** The picture's place, one stop for the remote whatever it shows: the Short, the wait for it, or a [notice]. */
@Composable
private fun Stage(
    modifier: Modifier,
    focus: Modifier,
    title: String,
    notice: Int?,
    canRetry: Boolean,
    isPlaying: Boolean,
    line: TvShortsLine,
    onButtons: () -> Unit,
    onPress: () -> Unit,
    picture: @Composable () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val toButtons = if (LocalLayoutDirection.current == LayoutDirection.Rtl) Key.DirectionLeft else Key.DirectionRight
    val words = notice?.let { stringResource(it) }
    val again = stringResource(DesignR.string.aun_retry)
    val press = when {
        canRetry -> again
        notice != null -> null
        else -> stringResource(if (isPlaying) PlayerR.string.aun_player_pause else PlayerR.string.aun_player_play)
    }
    val nextLabel = stringResource(ViewerR.string.shorts_next)
    val previousLabel = stringResource(ViewerR.string.shorts_previous)
    Box(
        modifier
            .ring(isFocused, ON_BLACK, RectangleShape)
            .then(focus)
            .onFocusChanged { isFocused = it.isFocused }
            .onPreviewKeyEvent { event ->
                event.onDirection { key ->
                    when (key) {
                        Key.DirectionDown -> line.step(1)
                        Key.DirectionUp -> line.step(-1)
                        toButtons -> onButtons()
                    }
                }
            }
            .clickable(interactionSource = null, indication = null, onClickLabel = press, role = Role.Button, onClick = onPress)
            .semantics {
                // Said when another Short comes, and when its place says something else
                paneTitle = title
                contentDescription = words ?: title
                if (words != null) liveRegion = LiveRegionMode.Polite
                customActions = listOfNotNull(
                    turn(nextLabel) { line.step(1) }.takeIf { line.hasNext },
                    turn(previousLabel) { line.step(-1) }.takeIf { line.hasPrevious }
                )
            }
            .testTag("tv-short"),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.fillMaxSize().focusProperties { canFocus = false }.clearAndSetSemantics {},
            contentAlignment = Alignment.Center
        ) { picture() }
        if (words != null) {
            Column(
                Modifier.background(Color.Black.copy(alpha = .6f)).padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    words,
                    Modifier.testTag("tv-short-notice"),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center
                )
                // Not a stop of its own: select on the picture's place does it
                if (canRetry) {
                    Text(
                        again,
                        Modifier
                            .background(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.large)
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

private fun turn(label: String, act: () -> Unit) = CustomAccessibilityAction(label) {
    act()
    true
}

@Composable
private fun ShortText(video: VideoSummary, modifier: Modifier) {
    val locale = currentLocale()
    val names = video.credit(locale.language)?.channels?.map { it.name }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            video.title.resolve(locale),
            Modifier.testTag("tv-short-title"),
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        (names?.let { creditText(it) } ?: video.channelLabel(locale.language))?.let {
            Text(
                it,
                Modifier.testTag("tv-short-channel"),
                color = Color.White.copy(alpha = .8f),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Takes the four direction keys: [act] once for each press, however long it is held. */
internal fun KeyEvent.onDirection(act: (Key) -> Unit): Boolean {
    if (key !in DIRECTIONS) return false
    if (type == KeyEventType.KeyDown && nativeKeyEvent.repeatCount == 0) act(key)
    return true
}

/** The remote's own play, pause and skip buttons, wherever the focus is. */
private fun Modifier.mediaKeys(player: Player, step: (Int) -> Unit) = onKeyEvent { event ->
    val act: () -> Unit = when (event.nativeKeyEvent.keyCode) {
        AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> ({ player.playWhenReady = !player.playWhenReady })
        AndroidKeyEvent.KEYCODE_MEDIA_PLAY -> player::play
        AndroidKeyEvent.KEYCODE_MEDIA_PAUSE -> player::pause
        AndroidKeyEvent.KEYCODE_MEDIA_NEXT -> ({ step(1) })
        AndroidKeyEvent.KEYCODE_MEDIA_PREVIOUS -> ({ step(-1) })
        else -> return@onKeyEvent false
    }
    if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) act()
    true
}

@Composable
private fun rememberTvShortsPlayer(): Player {
    val context = LocalContext.current
    val player = remember { tvExoPlayer(context) }
    DisposableEffect(player) { onDispose { player.release() } }
    return player
}

/** No screen saver over a Short that plays. */
@Composable
private fun KeepScreenOn(isOn: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, isOn) {
        view.keepScreenOn = isOn
        onDispose { view.keepScreenOn = false }
    }
}

/** The focus ring here: the player is black in both themes, and the light theme's ring is too dark for it. */
internal val ON_BLACK = Color.White

private val DIRECTIONS = setOf(Key.DirectionDown, Key.DirectionUp, Key.DirectionLeft, Key.DirectionRight)

/** The outer 5% of a TV's height, which some TVs cut off. */
private val SAFE_EDGE: Dp = 27.dp
private val INFO_WIDTH = 560.dp
private val INFO_GAP = 10.dp

/** Two lines of the title and one of the channel. */
private val INFO_TEXT = 70.sp
private val BUTTONS_WIDTH = 96.dp
private val BUTTONS_GAP = 12.dp
private const val SHORT_RATIO = 9f / 16f

/** One hour without a press on the remote. */
internal const val LEFT_ALONE_MS = 60 * 60 * 1000L
