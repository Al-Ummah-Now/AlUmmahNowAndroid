package net.alummahnow.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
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
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.Player
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.isBlockedBy
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.components.VideoPoster
import net.alummahnow.design.theme.DarkHeaderBehindStatusBar
import net.alummahnow.feature.viewer.R as ViewerR
import net.alummahnow.feature.viewer.shorts.QueuedShort
import net.alummahnow.feature.viewer.shorts.ReadShortAhead
import net.alummahnow.feature.viewer.shorts.RenewShortOnce
import net.alummahnow.feature.viewer.shorts.ShortsQueue
import net.alummahnow.feature.viewer.shorts.ShortsStart
import net.alummahnow.feature.viewer.shorts.opensAsShort
import net.alummahnow.feature.viewer.shorts.rememberShortClip
import net.alummahnow.player.ui.PlayShort
import net.alummahnow.player.ui.ShortVideoSurface
import net.alummahnow.player.ui.StopLeftAlone
import net.alummahnow.player.ui.rememberPlayerUiState

/**
 * The Shorts player: one Short fills the page, starts at once and repeats; a swipe goes to the next or the previous
 * one ([ShortsQueue] says which). A tap pauses. It never leaves for a normal video by itself. In the small window the
 * picture shows alone. [first] is the Short opened, when it is read already. Without [onBack] it is a place of the app's bar.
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
    // Kept when the system ends the app in the background: it opens again on the Short that was swiped to
    var savedId by rememberSaveable(start) { mutableStateOf(start.id) }
    val queue = viewModel(key = "shorts-$start") {
        ShortsQueue(repository, start.copy(id = savedId), first?.takeIf { it.id == savedId })
    }
    SideEffect { savedId = queue.shownId }
    val shorts = queue.shorts.filterNot { it.isBlocked(blocked) }
    // The pager asks for its count and its keys at different moments: both come from the same list
    val pagesNow by rememberUpdatedState(shorts)
    // While the search waits, a page after the last Short says so, and a move past that one goes on with it
    val pager = remember(queue) {
        val near = queue.near(queue.shownId, blocked)
        PagerState(shorts.indexOfFirst { it.id == near }.coerceAtLeast(0)) { pagesNow.size + if (queue.isPaused) 2 else 0 }
    }
    FollowPages(queue, pager, shorts, blocked)
    // By its id, not by its place: that moves when a channel before it is blocked
    val near = queue.near(queue.shownId, blocked)
    val at = when {
        pager.settledPage >= shorts.size -> pager.settledPage
        else -> shorts.indexOfFirst { it.id == near }.takeIf { it >= 0 } ?: pager.settledPage
    }
    val id = shorts.getOrNull(at)?.id
    var attempt by remember(id) { mutableIntStateOf(0) }
    val clip = rememberShortClip(queue, id, attempt)
    // A Shorts address of a normal video opens the video's own page
    val other = clip?.getOrNull()?.takeIf { it.id == start.id && !start.hasOwnList && !it.opensAsShort && hooks.onOtherVideo != null }
    LaunchedEffect(other?.id) { if (other != null) hooks.onOtherVideo?.invoke(other.id) }
    val video = clip?.getOrNull()?.takeIf { other == null }
    val isProcessing = video?.isProcessing == true
    val active = video?.takeUnless { isProcessing || it.playUrl.isNullOrBlank() || it.summary.isBlockedBy(blocked) }
    val ui = if (player == null) null else rememberPlayerUiState(player)
    val hasError = active != null && ui?.failedId == active.id
    if (player != null) {
        PlayShort(player, active, hooks.takePlace, isInWindow = hooks.window.decidesPlayback)
        RenewShortOnce(queue, active?.id, hasError) { attempt++ }
        // It goes on behind a locked screen, where nobody sees it
        if (hooks.window.isOpen) StopLeftAlone(player, ui?.playWhenReady)
    }
    if (active != null) hooks.record(active)

    LaunchedEffect(at, shorts.size, queue.isLoading, queue.hasFailed) {
        if (at >= shorts.size - 2 && !queue.hasFailed && !queue.isPaused) queue.loadMore(blocked)
    }
    LaunchedEffect(queue.isPaused, pager.settledPage) {
        if (queue.isPaused && pager.settledPage > pagesNow.size) {
            // Asked first: the page it goes back to ends this effect
            queue.loadMore(blocked)
            pager.scrollToPage(pagesNow.size)
        }
    }
    // The next one is read while this one plays, so it starts at once
    ReadShortAhead(queue, shorts.getOrNull(at + 1)?.id, isOn = active != null)

    // The page's open sheet, and the comment that is being written in it, wait while the small window is there
    val pageState = rememberSaveableStateHolder()
    if (hooks.window.isOpen && player != null) {
        if (active != null) {
            ShortVideoSurface(
                player,
                active.summary.thumbnailUrl,
                Modifier.fillMaxSize(),
                credits = hooks.credits,
                pip = hooks.window.pip,
                isInPictureInPicture = true
            )
        } else {
            // It is read, or gets a new address: nothing of the page shows meanwhile
            Box(Modifier.fillMaxSize().background(Color.Black).testTag("short-window-waits")) {
                VideoPoster(shorts.getOrNull(at)?.thumbnailUrl, Modifier.fillMaxSize(), hasBackdrop = false)
            }
        }
        return
    }

    DarkHeaderBehindStatusBar()
    pageState.SaveableStateProvider("page") {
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
                                    if (layout.isBeside) ViewerR.string.shorts_nothing_new_buttons else ViewerR.string.shorts_nothing_new,
                                    pages
                                )
                            }
                            page != at -> VideoPoster(shorts.getOrNull(page)?.thumbnailUrl, layout.picture, hasBackdrop = false)
                            isProcessing -> {
                                VideoPoster(shorts.getOrNull(page)?.thumbnailUrl, layout.picture, hasBackdrop = false)
                                ShortNotice(ViewerR.string.shorts_processing, pages)
                            }
                            failed -> ShortNotice(ViewerR.string.shorts_not_loaded, pages, again)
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
                                if (hasError) ShortNotice(ViewerR.string.shorts_not_loaded, pages, again)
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
                    val place = Modifier.align(Alignment.TopCenter).besidePicture(layout)
                    ShortTurns(pages, place.windowInsetsPadding(WindowInsets.safeDrawing).padding(top = TURNS_TOP))
                }
                // The next ones did not come: this Short plays on, and the way to them stays
                if (queue.hasFailed && !queue.isPaused && at == shorts.lastIndex) {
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
}

/**
 * The Short on screen ([ShortsQueue.shownId]) follows the pages as the viewer turns them. When a channel is blocked, here or
 * on another page, the pages follow it instead: it stays, or the one after it comes when it is gone itself.
 */
@Composable
private fun FollowPages(queue: ShortsQueue, pager: PagerState, shorts: List<QueuedShort>, blocked: (String?, String?) -> Boolean) {
    val listNow by rememberUpdatedState(shorts)
    val blockedNow by rememberUpdatedState(blocked)
    LaunchedEffect(queue, pager) {
        var before = emptyList<String>()
        var pageBefore = pager.settledPage
        snapshotFlow { listNow.map { it.id } to pager.settledPage }.collect { (ids, page) ->
            val isGrown = ids.take(before.size) == before
            val wasPastLast = pageBefore >= before.size
            before = ids
            pageBefore = page
            val stays = if (isGrown || wasPastLast) -1 else ids.indexOf(queue.near(queue.shownId, blockedNow))
            if (stays >= 0) {
                queue.shownId = ids[stays]
                pageBefore = stays
                if (stays != page) pager.scrollToPage(stays)
            } else if (page < ids.size) {
                queue.shownId = ids[page]
            }
        }
    }
}

@Composable
private fun rememberPageBy(pager: PagerState): (Int) -> Unit {
    val scope = rememberCoroutineScope()
    return remember(pager, scope) {
        { step -> scope.launch { pager.animateScrollToPage((pager.targetPage + step).coerceIn(0, maxOf(pager.pageCount - 1, 0))) } }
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
