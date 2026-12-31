package net.alummahnow.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.DeviceInfo
import androidx.media3.common.Player
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.isBlockedBy
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.components.VideoPoster
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.theme.DarkHeaderBehindStatusBar
import net.alummahnow.feature.viewer.R as ViewerR
import net.alummahnow.player.MediaItems
import net.alummahnow.player.TrackOptions
import net.alummahnow.player.ui.rememberPlayerUiState

/**
 * The Shorts player: one Short fills the page, starts at once and repeats; a swipe goes to the next or the previous
 * one ([ShortsQueue] says which). A tap pauses. It never leaves for a normal video by itself and has no small window.
 * [first] is the Short opened, when it is read already. Without [onBack] it is a place of the app's bar.
 */
@Composable
internal fun ShortsReel(
    repository: CatalogRepository,
    start: ShortsStart,
    player: Player?,
    onBack: (() -> Unit)?,
    onSearch: () -> Unit,
    blocked: (String?, String?) -> Boolean,
    onChannel: ((String) -> Unit)? = null,
    viewer: ViewerRepository? = null,
    userId: String? = null,
    community: CommunityHooks? = null,
    onSignIn: () -> Unit = {},
    first: VideoDetail? = null,
    hooks: ShortsHooks = ShortsHooks()
) {
    val queue = viewModel(key = "shorts-$start") { ShortsQueue(repository, start, first) }
    val shorts = queue.shorts.filterNot { it.isBlocked(blocked) }
    // The pager asks for its count and its keys at different moments: both come from the same list
    val pagesNow by rememberUpdatedState(shorts)
    // While the search waits, a page after the last Short says so, and a move past that one goes on with it
    val pager = rememberPagerState(pageCount = { pagesNow.size + if (queue.isPaused) 2 else 0 })
    val id = shorts.getOrNull(pager.settledPage)?.id
    var attempt by remember(id) { mutableIntStateOf(0) }
    var clip by remember(queue, id, attempt) { mutableStateOf(id?.let(queue::known)?.let { Result.success(it) }) }
    LaunchedEffect(queue, id, attempt) {
        if (id == null || clip != null) return@LaunchedEffect
        clip = try {
            Result.success(queue.read(id))
        } catch (error: CoreError) {
            Result.failure(error)
        }
    }
    // A Shorts address of a normal video opens the video's own page
    val other = clip?.getOrNull()?.takeIf { it.id == start.id && !start.hasOwnList && !it.opensAsShort && hooks.onOtherVideo != null }
    LaunchedEffect(other?.id) { if (other != null) hooks.onOtherVideo?.invoke(other.id) }
    val video = clip?.getOrNull()?.takeIf { other == null }
    val isProcessing = video?.isProcessing == true
    // It plays here as soon as it is ready
    LaunchedEffect(queue, id, isProcessing) {
        while (isProcessing && id != null) {
            delay(PROCESSING_POLL_MS)
            queue.forget(id)
            try {
                clip = Result.success(queue.read(id))
            } catch (_: CoreError) {
                // Asked again after the next wait
            }
        }
    }
    val active = video?.takeUnless { isProcessing || it.playUrl.isNullOrBlank() || it.summary.isBlockedBy(blocked) }
    if (player != null) PlayShort(player, active, hooks.takeStart)
    if (active != null) hooks.record(active)

    LaunchedEffect(pager.settledPage, shorts.size, queue.isLoading, queue.hasFailed) {
        if (pager.settledPage >= shorts.size - 2 && !queue.hasFailed && !queue.isPaused) queue.loadMore(blocked)
    }
    LaunchedEffect(queue.isPaused, pager.settledPage) {
        if (queue.isPaused && pager.settledPage > pagesNow.size) {
            // Asked first: the page it goes back to ends this effect
            queue.loadMore(blocked)
            pager.scrollToPage(pagesNow.size)
        }
    }
    // The next one is read while this one plays, so it starts at once
    val next = shorts.getOrNull(pager.settledPage + 1)?.id
    LaunchedEffect(queue, active?.id, next) {
        if (active != null && next != null) {
            try {
                queue.read(next)
            } catch (_: CoreError) {
                // It is read again, with a Try again, when it is on screen
            }
        }
    }

    DarkHeaderBehindStatusBar()
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .pagesWithKeys(pager, attempt)
            .testTag("shorts-player")
    ) {
        val layout = shortLayout(maxWidth, maxHeight)
        val pages = ShortPages(pager.settledPage > 0, pager.settledPage < pager.pageCount - 1, rememberPageBy(pager))
        if (shorts.isEmpty() && !queue.isPaused) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                when {
                    queue.hasFailed -> TryAgain({ queue.loadMore(blocked) })
                    queue.isLoading || queue.hasMore -> CircularProgressIndicator()
                    else -> Text(stringResource(ViewerR.string.discovery_empty), color = Color.White)
                }
            }
        } else {
            VerticalPager(
                state = pager,
                modifier = Modifier.fillMaxSize(),
                key = { pagesNow.getOrNull(it)?.id ?: (it - pagesNow.size) }
            ) { page ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val failed = clip?.isFailure == true || (video != null && video.playUrl.isNullOrBlank())
                    val again = {
                        id?.let(queue::forget)
                        attempt++
                        Unit
                    }
                    when {
                        page >= shorts.size -> when {
                            queue.isLoading -> CircularProgressIndicator()
                            queue.hasFailed -> TryAgain({ queue.loadMore(blocked) })
                            else -> ShortNotice(
                                if (layout.isBeside) R.string.shorts_nothing_new_buttons else R.string.shorts_nothing_new,
                                pages
                            )
                        }
                        page != pager.settledPage -> VideoPoster(shorts.getOrNull(page)?.thumbnailUrl, layout.picture, hasBackdrop = false)
                        isProcessing -> {
                            VideoPoster(shorts.getOrNull(page)?.thumbnailUrl, layout.picture, hasBackdrop = false)
                            ShortNotice(R.string.shorts_processing, pages)
                        }
                        failed -> ShortNotice(R.string.shorts_not_loaded, pages, again)
                        video != null && active == null ->
                            Text(stringResource(ViewerR.string.collection_channel_hidden), color = Color.White)
                        player != null && active != null -> {
                            ShortPage(
                                clip = active,
                                player = player,
                                layout = layout,
                                pages = pages,
                                people = ShortPeople(viewer, userId, community, onSignIn, onChannel),
                                hooks = hooks.copy(
                                    onBlock = hooks.onBlock?.let { block ->
                                        { blockedVideo ->
                                            queue.learn(blockedVideo)
                                            block(blockedVideo)
                                        }
                                    }
                                )
                            )
                            if (rememberPlayerUiState(player).hasError) ShortNotice(R.string.shorts_not_loaded, pages, again)
                        }
                        else -> {
                            VideoPoster(shorts.getOrNull(page)?.thumbnailUrl, layout.picture, hasBackdrop = false)
                            CircularProgressIndicator()
                        }
                    }
                }
            }
            // In one place, whatever the page shows
            if (layout.isBeside) {
                val place = if (layout.isLow) {
                    Modifier.align(Alignment.BottomStart).offset(x = layout.end + LOW_ACTIONS_WIDTH)
                } else {
                    Modifier.align(Alignment.TopCenter).besidePicture(layout)
                }
                val clear = if (layout.isLow) PaddingValues(start = 12.dp, bottom = 12.dp) else PaddingValues(top = TURNS_TOP)
                ShortTurns(pages, place.windowInsetsPadding(WindowInsets.safeDrawing).padding(clear))
            }
            // The next ones did not come: this Short plays on, and the way to them stays
            if (queue.hasFailed && !queue.isPaused && pager.settledPage == shorts.lastIndex) {
                TryAgain(
                    { queue.loadMore(blocked) },
                    Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = 8.dp)
                )
            }
        }
        Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing).padding(8.dp)) {
            if (onBack != null) ShortButton(Icons.AutoMirrored.Filled.ArrowBack, stringResource(ViewerR.string.discovery_back), onBack)
            Spacer(Modifier.weight(1f))
            ShortButton(Icons.Filled.Search, stringResource(ViewerR.string.discovery_search), onSearch)
        }
    }
}

private const val PROCESSING_POLL_MS = 15_000L

/**
 * Plays [clip] over and over, from its start or, back from another page, from where it was left ([takeStart]), while it is
 * on screen; it waits while the app is in the background.
 */
@Composable
private fun PlayShort(player: Player, clip: VideoDetail?, takeStart: (String) -> Long?) {
    val locale = currentLocale()
    LaunchedEffect(player, clip) {
        if (clip == null) return@LaunchedEffect
        val startMs = takeStart(clip.id)
        if (player.currentMediaItem?.mediaId != clip.id || player.playerError != null) {
            player.trackSelectionParameters = TrackOptions.forNewVideo(player.trackSelectionParameters)
            player.setMediaItem(MediaItems.playable(clip, locale), startMs ?: 0)
            player.prepare()
        }
        player.repeatMode = Player.REPEAT_MODE_ONE
        player.playWhenReady = true
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(player, clip?.id, lifecycle) {
        fun isPlayingThis() = clip != null && player.currentMediaItem?.mediaId == clip.id
        var plays = false
        val observer = LifecycleEventObserver { _, event ->
            // On a Chromecast it goes on: the picture is not on this device
            val isHere = player.deviceInfo.playbackType != DeviceInfo.PLAYBACK_TYPE_REMOTE
            if (event == Lifecycle.Event.ON_STOP && isHere && isPlayingThis()) {
                plays = player.playWhenReady
                player.pause()
            }
            if (event == Lifecycle.Event.ON_START && plays && isPlayingThis()) {
                plays = false
                player.play()
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (isPlayingThis()) player.pause()
            // Also when the page's video was cleared as it was left: nothing after it repeats
            if (clip != null) player.repeatMode = Player.REPEAT_MODE_OFF
        }
    }
}

@Composable
private fun rememberPageBy(pager: PagerState): (Int) -> Unit {
    val scope = rememberCoroutineScope()
    return remember(pager, scope) {
        { step -> scope.launch { pager.animateScrollToPage((pager.settledPage + step).coerceIn(0, maxOf(pager.pageCount - 1, 0))) } }
    }
}

/** The website's keys: up and down, Page Up and Page Down. */
@Composable
private fun Modifier.pagesWithKeys(pager: PagerState, attempt: Int): Modifier {
    val pageBy = rememberPageBy(pager)
    val focus = remember { FocusRequester() }
    // Try again goes away with the focus on it: the keys go on working
    LaunchedEffect(attempt) { focus.requestFocus() }
    return onKeyEvent { event ->
        val step = when (event.key) {
            Key.DirectionDown, Key.PageDown -> 1
            Key.DirectionUp, Key.PageUp -> -1
            else -> return@onKeyEvent false
        }
        if (event.type == KeyEventType.KeyDown) pageBy(step)
        true
    }.focusRequester(focus).focusable()
}

/** Words in the video's place, read out as they come, with [onRetry] where trying again can help. */
@Composable
private fun ShortNotice(text: Int, pages: ShortPages, onRetry: (() -> Unit)? = null) {
    val turns = shortTurns(pages)
    Column(
        Modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            stringResource(text),
            Modifier
                .widthIn(max = 360.dp)
                .background(Color.Black.copy(alpha = .6f), MaterialTheme.shapes.medium)
                .padding(12.dp)
                .semantics {
                    liveRegion = LiveRegionMode.Polite
                    customActions = turns
                }
                .testTag("shorts-notice"),
            color = Color.White,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center
        )
        if (onRetry != null) TryAgain(onRetry)
    }
}

@Composable
private fun TryAgain(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(onClick, modifier.testTag("shorts-retry")) { Text(stringResource(DesignR.string.aun_retry)) }
}
