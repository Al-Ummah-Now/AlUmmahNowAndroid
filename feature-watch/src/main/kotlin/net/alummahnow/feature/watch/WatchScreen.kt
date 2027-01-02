package net.alummahnow.feature.watch

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Comment
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.window.core.layout.WindowSizeClass
import java.util.Locale
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.links.ShortLinks
import net.alummahnow.core.bridge.model.Chapter
import net.alummahnow.core.bridge.model.VideoCredit
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.model.credit
import net.alummahnow.design.components.ActionRowFit
import net.alummahnow.design.components.CardCredit
import net.alummahnow.design.components.ChannelAvatar
import net.alummahnow.design.components.ChannelCreditBlock
import net.alummahnow.design.components.ConfirmDialog
import net.alummahnow.design.components.ErrorState
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FittingActionRow
import net.alummahnow.design.components.FullScreenLoading
import net.alummahnow.design.components.LanternLoader
import net.alummahnow.design.components.LinkedText
import net.alummahnow.design.components.LocalActionRowFit
import net.alummahnow.design.components.SectionHeader
import net.alummahnow.design.components.Thumbnail
import net.alummahnow.design.components.VIDEO_CARD_TAG
import net.alummahnow.design.components.VerifiedBadge
import net.alummahnow.design.components.VideoPoster
import net.alummahnow.design.components.WatchActionPill
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.compactCount
import net.alummahnow.design.format.creditText
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.durationLabel
import net.alummahnow.design.format.exactDateTimeLabel
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.joinWatchMeta
import net.alummahnow.design.format.numberLabel
import net.alummahnow.design.format.relativeTimeLabel
import net.alummahnow.design.format.subscribersLabel
import net.alummahnow.design.format.titleAtStart
import net.alummahnow.design.format.viewerViewsLabel
import net.alummahnow.design.format.viewsExactLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.fanous.FanousThemeId
import net.alummahnow.player.MediaItems
import net.alummahnow.player.TrackOptions
import net.alummahnow.player.UpNext
import net.alummahnow.player.UpNextChoice
import net.alummahnow.player.WatchedThisSession
import net.alummahnow.player.captionDownloadUrl
import net.alummahnow.player.ui.AunVideoPlayer
import net.alummahnow.player.ui.AutoplayToggle
import net.alummahnow.player.ui.EndCard
import net.alummahnow.player.ui.EndScreenModel
import net.alummahnow.player.ui.PlayerExtras
import net.alummahnow.player.ui.PlayerPictureInPicture

/**
 * The watch page's ⋯ menu, as the website's: Report (in the app's report form, only for a signed-in viewer) and
 * Block channel. The viewer's own video has no menu; Edit video takes its place ([WatchActions.onEditVideo]).
 */
data class WatchSafetyActions(
    val onReportVideo: (VideoDetail) -> Unit,
    val onBlockChannel: (VideoDetail) -> Unit,
    /** The signed-in account manages the video's channel: its own, so no Report or Block (the website's rule). */
    val isOwn: (VideoDetail) -> Boolean = { false }
)

/**
 * The rest of the website's action row, provided by the app. [viewerUserId] is the signed-in account (null for a
 * guest): Report needs it and the video's owner gets Edit video. Share builds the website's links from [siteOrigin];
 * [download] (null when `offlineDownloads` is off or the viewer is signed out) asks for the video's file and answers
 * whether the download started.
 */
class WatchActions(
    val siteOrigin: String,
    val viewerUserId: String? = null,
    val onCopy: (label: String, text: String) -> Unit = { _, _ -> },
    val onShareSheet: (title: String, url: String) -> Unit = { _, _ -> },
    val onOpenUrl: (String) -> Unit = {},
    val download: (suspend (VideoDetail) -> Boolean)? = null,
    val onEditVideo: ((VideoDetail) -> Unit)? = null
)

/**
 * The comments under the video: [open] shows the comments (the action row's comment pill opens them too) and
 * [onSeek] moves the player to a time written in a comment, in seconds. The page draws the comments twice: the entry
 * in the list ([sheet] false) and, outside the list so it opens wherever the list is scrolled, the sheet ([sheet] true).
 */
class WatchComments(val open: Boolean, val onOpenChange: (Boolean) -> Unit, val onSeek: (Long) -> Unit, val sheet: Boolean = false)

/**
 * How the watch page plays, beyond the video itself: the Autoplay switch (saved by the app), the `/api/me/features`
 * switches the player follows (`playerCredits`, `viewerCaptionDownload`), "Report a problem" on the error screen, and
 * how links the player offers open.
 */
class WatchPlayback(
    val autoplay: Boolean = true,
    val onAutoplayChange: ((Boolean) -> Unit)? = null,
    val credits: Boolean = true,
    val captionDownload: Boolean = false,
    val onReportProblem: ((VideoDetail) -> Unit)? = null,
    val onOpenUrl: ((String) -> Unit)? = null
)

/**
 * The signed-in (or guest) viewer's parts of the watch page, drawn by the app: each slot gets the video and reads the
 * same engagement state. [subscriberCount] is the channel's count once known (null while loading or without a channel),
 * shown under the channel name; [subscribe] sits at the end of the channel row; [actions] are the pills of the one-line
 * action row (Like, Watch later, Save …), with the page's comment count and Share drawn by `afterLike` right after
 * Like, as on the website; [below] comes after the description (comments).
 */
class WatchEngagementSlots(
    val subscriberCount: @Composable (VideoDetail) -> Long?,
    val subscribe: @Composable (VideoDetail) -> Unit,
    val actions: @Composable (video: VideoDetail, afterLike: @Composable () -> Unit) -> Unit,
    val below: @Composable (VideoDetail, WatchComments) -> Unit = { _, _ -> },
    /** The channel row of a video of two channels or more; it replaces the row with [subscribe] in it. */
    val credit: @Composable (VideoDetail, VideoCredit) -> Unit = { _, credit -> ChannelCreditBlock(credit.forCard(), null, null) }
)

/**
 * Watch page (spec 12.3). [player] is the shared MediaController (null while connecting, or in previews
 * and screenshot tests, where a placeholder is drawn instead).
 */
@Composable
fun WatchScreen(
    state: WatchUiState,
    player: Player?,
    isFullscreen: Boolean,
    isInPictureInPicture: Boolean,
    onToggleFullscreen: () -> Unit,
    onVideoClick: (String) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    safety: WatchSafetyActions? = null,
    isChannelBlocked: Boolean = false,
    /** The blocked channel's name, when it is not the video's own but one credited on it. */
    blockedChannelName: String? = null,
    onUnblockChannel: (() -> Unit)? = null,
    /** Where a fresh load starts (a link's `?t=`), in ms. Ignored when the player already has this video. */
    startPositionMs: Long = 0L,
    /** The viewer's channel-row and action-row parts (subscribe, like, save …) and the comments, drawn by the app. */
    engagement: WatchEngagementSlots? = null,
    /** Opens a channel's page (the watch page's channel row and the Up next cards' channel names). */
    onChannelClick: ((String) -> Unit)? = null,
    playback: WatchPlayback = WatchPlayback(),
    /** Share, Download and Edit video in the action row; null leaves them out (previews). */
    actions: WatchActions? = null,
    /** The playlist the video is watched from (`?list=`): its pane, and its next video plays next. */
    playlist: WatchPlaylist? = null,
    /** Try again on the related list. */
    onRetryRelated: () -> Unit = {},
    /** One of our own ads, below the details and above the comments. Gets the page's list and the row's key in it. */
    ad: (@Composable (list: LazyListState, key: Any) -> (@Composable () -> Unit))? = null,
    /** The ad is about to be known: what stands below its place comes together with it. */
    belowAdWaits: Boolean = false,
    /** The picture-in-picture button; null leaves it out (the device has none). */
    pip: PlayerPictureInPicture? = null
) {
    // The page's scroll position and open parts, kept while the player alone fills the screen or the small window.
    val pageState = rememberSaveableStateHolder()
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        when (state) {
            WatchUiState.Loading -> FullScreenLoading()
            is WatchUiState.Error -> ErrorState(stringResource(state.kind.message), onRetry)
            is WatchUiState.Content -> {
                LaunchedEffect(player, isChannelBlocked) {
                    if (isChannelBlocked) {
                        player?.stop()
                        player?.clearMediaItems()
                    }
                }
                if (isChannelBlocked) {
                    BlockedChannelView(
                        channelName = blockedChannelName ?: state.video.summary.channelLabel(currentLocale().language),
                        onUnblock = onUnblockChannel
                    )
                } else {
                    val video = state.video
                    // A link's `?t=` wins over the saved position, as on the website.
                    val startAt = if (startPositionMs > 0) startPositionMs else state.resumeAtMs ?: 0L
                    if (player != null) PlayVideoEffect(player, video, startAt)
                    LaunchedEffect(video.id) { WatchedThisSession.record(video.id) }
                    val upNext = remember(video.id, state.related) {
                        UpNext.pick(video.id, video.isShort, state.related, WatchedThisSession.ids().filter { it != video.id })
                    }
                    // In a playlist the list's next video plays next, never a related one (the website's rule).
                    val listNext = playlistNext(playlist, state.playlist, video.id)
                    val extras = playerExtras(
                        video,
                        upNext,
                        playback,
                        player,
                        onVideoClick,
                        startAt.takeIf {
                            state.resumeAtMs != null &&
                                startPositionMs <= 0
                        },
                        listNext
                    )
                    val playerBox: @Composable (Modifier) -> Unit = { m ->
                        PlayerArea(
                            player,
                            video.summary.thumbnailUrl,
                            isFullscreen,
                            onToggleFullscreen,
                            modifier = m,
                            extras = if (isInPictureInPicture) PlayerExtras(credits = playback.credits) else extras,
                            pip = pip,
                            isInPictureInPicture = isInPictureInPicture
                        )
                    }
                    when {
                        isInPictureInPicture || isFullscreen -> playerBox(Modifier.fillMaxSize())
                        else -> pageState.SaveableStateProvider(video.id) {
                            WatchLayout(
                                state.copy(related = upNext.ordered),
                                player,
                                playerBox,
                                WatchLayoutHooks(
                                    onVideoClick,
                                    safety,
                                    engagement,
                                    onChannelClick,
                                    actions,
                                    playlist,
                                    onRetryRelated,
                                    ad,
                                    belowAdWaits
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BlockedChannelView(channelName: String?, onUnblock: (() -> Unit)?) {
    Box(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.systemBars)
            .padding(FanousTokens.Spacing.xl)
            .testTag("watch-channel-blocked"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
        ) {
            Text(
                if (channelName != null) {
                    aunString(R.string.watch_channel_blocked, isolate(channelName))
                } else {
                    stringResource(R.string.watch_channel_blocked_unnamed)
                },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (onUnblock != null) {
                FanousButton(
                    stringResource(R.string.watch_unblock),
                    onClick = onUnblock,
                    kind = FanousButtonKind.Secondary,
                    modifier = Modifier.testTag("watch-unblock-channel")
                )
            }
        }
    }
}

/** The player's watch-page parts: Next, chapters, resume, the end screen, the error screen and the switches. */
@Composable
private fun playerExtras(
    video: VideoDetail,
    upNext: UpNextChoice,
    playback: WatchPlayback,
    player: Player?,
    onVideoClick: (String) -> Unit,
    resumedAtMs: Long?,
    listNext: Pair<VideoSummary, () -> Unit>?
): PlayerExtras {
    val locale = currentLocale()
    val language = locale.language
    val resources = LocalResources.current
    val channels = { v: VideoSummary ->
        v.credit(language)?.let { c -> resources.creditText(c.channels.map { it.name }) } ?: v.channelLabel(language)
    }
    val card = { v: VideoSummary ->
        EndCard(v.id, v.title.resolve(locale), channels(v), v.thumbnailUrl) { onVideoClick(v.id) }
    }
    val next = listNext?.first ?: upNext.next
    val playNext: (() -> Unit)? = listNext?.second ?: next?.let { { onVideoClick(it.id) } }
    return remember(video, upNext, playback, player, resumedAtMs, language, listNext?.first?.id) {
        PlayerExtras(
            onNext = playNext,
            chapters = video.chapters,
            credits = playback.credits,
            captionDownloadUrl = if (playback.captionDownload) {
                { index -> video.subtitles.getOrNull(index)?.url?.let(::captionDownloadUrl) }
            } else {
                null
            },
            audioTracks = video.audioTracks,
            resumedAtMs = resumedAtMs,
            endScreen = if (video.isLive) {
                null
            } else {
                EndScreenModel(
                    upNext = next?.let { v ->
                        EndCard(v.id, v.title.resolve(locale), channels(v), v.thumbnailUrl) { playNext?.invoke() }
                    },
                    // A playlist shows no suggestions on its end screen, as on the website.
                    suggestions = if (listNext != null) emptyList() else upNext.ordered.filter { it.id != next?.id }.take(2).map(card),
                    autoAdvanceSeconds = if (playback.autoplay) AUTO_ADVANCE_SECONDS else 0,
                    onReplay = {
                        player?.seekTo(0)
                        player?.play()
                    }
                )
            },
            onReportProblem = playback.onReportProblem?.let { report -> { report(video) } },
            autoplay = playback.onAutoplayChange?.let { AutoplayToggle(playback.autoplay, it) },
            onOpenUrl = playback.onOpenUrl
        )
    }
}

/** The list's next video and how it opens, when the video is watched from a loaded playlist. */
private fun playlistNext(playlist: WatchPlaylist?, load: PlaylistLoad?, currentId: String): Pair<VideoSummary, () -> Unit>? {
    val ready = load as? PlaylistLoad.Ready ?: return null
    playlist ?: return null
    val next = PlaylistQueue(ready.videos, currentId, PlaylistChoicesStore.of(playlist.listId)).next ?: return null
    return next to { playlist.onPlay(next, ready.videos.indexOf(next)) }
}

/** Seconds the end screen counts down before the next video plays (the website's `AUTO_ADVANCE_SECONDS`). */
private const val AUTO_ADVANCE_SECONDS = 3

/** Loads the video into the shared player once; returning to the same video keeps the position. */
@Composable
private fun PlayVideoEffect(player: Player, video: VideoDetail, startPositionMs: Long) {
    val locale = currentLocale()
    LaunchedEffect(player, video.id) {
        if (player.currentMediaItem?.mediaId != video.id) {
            player.trackSelectionParameters = TrackOptions.forNewVideo(player.trackSelectionParameters)
            // The Shorts player repeats its Short; this page plays on
            player.repeatMode = Player.REPEAT_MODE_OFF
            val item = MediaItems.playable(video, locale)
            if (startPositionMs > 0 && !video.isShort) player.setMediaItem(item, startPositionMs) else player.setMediaItem(item)
            player.prepare()
            player.playWhenReady = true
        }
    }
}

@Composable
private fun PlayerArea(
    player: Player?,
    poster: String?,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier,
    extras: PlayerExtras,
    pip: PlayerPictureInPicture?,
    isInPictureInPicture: Boolean
) {
    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        if (player == null) {
            // Until the player is connected: the video's poster with the loader over it, not an empty black box.
            VideoPoster(poster, Modifier.fillMaxSize(), hasBackdrop = false)
            LanternLoader()
        } else {
            AunVideoPlayer(
                player = player,
                isFullscreen = isFullscreen,
                onToggleFullscreen = onToggleFullscreen,
                controlsInitiallyVisible = !isInPictureInPicture,
                modifier = Modifier.fillMaxSize(),
                poster = poster,
                extras = extras,
                pip = pip,
                isInPictureInPicture = isInPictureInPicture
            )
        }
    }
}

/** What the page under the player needs from [WatchScreen]'s caller. */
private class WatchLayoutHooks(
    val onVideoClick: (String) -> Unit,
    val safety: WatchSafetyActions?,
    val engagement: WatchEngagementSlots?,
    val onChannelClick: ((String) -> Unit)?,
    val actions: WatchActions?,
    val playlist: WatchPlaylist?,
    val onRetryRelated: () -> Unit,
    val ad: (@Composable (LazyListState, Any) -> (@Composable () -> Unit))?,
    val belowAdWaits: Boolean
)

@Composable
private fun WatchLayout(
    state: WatchUiState.Content,
    player: Player?,
    playerBox: @Composable (Modifier) -> Unit,
    hooks: WatchLayoutHooks
) {
    val locale = currentLocale()
    var seekRequest by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(seekRequest) {
        seekRequest?.let {
            player?.seekTo(it)
            seekRequest = null
        }
    }
    val seekSeconds: (Long) -> Unit = { seekRequest = it * 1000 }
    val onChapter: (Chapter) -> Unit = { seekRequest = (it.startSeconds * 1000).toLong() }
    var commentsOpen by rememberSaveable(state.video.id) { mutableStateOf(false) }
    val comments = WatchComments(commentsOpen, { commentsOpen = it }, { seconds ->
        commentsOpen = false
        seekSeconds(seconds)
    })
    val list = rememberLazyListState()
    val page = WatchPage(state, locale, player, onChapter, seekSeconds, comments, hooks, hooks.ad?.invoke(list, WATCH_AD))
    // The comments sheet belongs to the page, not to the list's comments row, which is not drawn while scrolled away.
    hooks.engagement?.below?.invoke(state.video, WatchComments(commentsOpen, comments.onOpenChange, comments.onSeek, sheet = true))
    // A Short watched in a playlist keeps this page, in a tall frame
    val isTall = state.video.isShort || state.video.summary.isShortFormat
    val twoPane = currentWindowAdaptiveInfo().windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND)
    val playlistLoad = state.playlist.takeIf { hooks.playlist != null }
    // With nothing to hold (no playlist, nothing related) the side column goes and the player takes the width.
    val side = playlistLoad != null || state.relatedStatus != RelatedStatus.LOADED || state.related.isNotEmpty()

    if (twoPane) {
        // Tablets, unfolded foldables, large landscape: player + details start, playlist + related end (spec 12.12).
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            // The website's side column, `clamp(300px, 30%, 402px)`: the details keep the website's width, so its
            // action row shows the same labels at the same window width.
            val sideWidth = (maxWidth * SIDE_COLUMN_FRACTION).coerceIn(SIDE_COLUMN_MIN, SIDE_COLUMN_MAX)
            Row(Modifier.fillMaxSize()) {
                LazyColumn(Modifier.weight(1f).testTag("watch-list"), list) {
                    item { playerBox(Modifier.playerFrame(isTall, this@BoxWithConstraints.maxHeight)) }
                    details(page)
                }
                if (side) {
                    LazyColumn(
                        Modifier
                            .width(sideWidth + FanousTokens.Spacing.sm * 2)
                            .padding(horizontal = FanousTokens.Spacing.sm)
                            .testTag("watch-related-list")
                    ) {
                        if (playlistLoad != null && hooks.playlist != null) {
                            item(key = "playlist-pane") {
                                PlaylistPane(
                                    hooks.playlist,
                                    playlistLoad,
                                    state.video.id,
                                    locale,
                                    Modifier.padding(bottom = FanousTokens.Spacing.md)
                                )
                            }
                        }
                        related(state, locale, hooks, twoPane = true)
                    }
                }
            }
        }
    } else {
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars)) {
            val pageHeight = maxHeight
            Column(Modifier.fillMaxSize()) {
                playerBox(Modifier.playerFrame(isTall, pageHeight))
                LazyColumn(Modifier.fillMaxSize().testTag("watch-list"), list) {
                    details(page, playlistBelow = playlistLoad)
                    if (!hooks.belowAdWaits) related(state, locale, hooks)
                }
            }
        }
    }
}

/** The player across the page: 16:9, or for a Short most of the page's height, so its tall picture is not a stamp. */
private fun Modifier.playerFrame(isTall: Boolean, pageHeight: Dp): Modifier =
    if (isTall) fillMaxWidth().height(pageHeight * TALL_PLAYER) else fillMaxWidth().aspectRatio(16f / 9f)

/** The key of the ad's row in the page's list. */
private const val WATCH_AD = "watch-ad"

private const val TALL_PLAYER = 0.62f

/** Everything the details column draws, gathered once per composition. */
private class WatchPage(
    val state: WatchUiState.Content,
    val locale: Locale,
    val player: Player?,
    val onChapter: (Chapter) -> Unit,
    val onSeek: (Long) -> Unit,
    val comments: WatchComments,
    val hooks: WatchLayoutHooks,
    val ad: (@Composable () -> Unit)?
) {
    val video: VideoDetail get() = state.video
}

private fun LazyListScope.details(page: WatchPage, playlistBelow: PlaylistLoad? = null) {
    val video = page.video
    val locale = page.locale
    if (video.chapters.isNotEmpty()) item(key = "chapter-bar") { ChapterBar(video.chapters, page.player, locale, page.onChapter) }
    item(key = "details") { WatchDetailsHeader(page) }
    // Below the wide layout the playlist sits under the details, above the comments (the website's order).
    val list = page.hooks.playlist
    if (playlistBelow != null && list != null) {
        item(key = "playlist-pane") {
            PlaylistPane(
                list,
                playlistBelow,
                video.id,
                locale,
                Modifier.padding(horizontal = FanousTokens.Spacing.lg).padding(top = FanousTokens.Spacing.md)
            )
        }
    }
    if (video.chapters.isNotEmpty()) {
        item(key = "chapters-title") { SectionHeader(stringResource(R.string.watch_chapters)) }
        items(video.chapters, key = { "ch-" + it.id }) { chapter ->
            Row(
                Modifier.fillMaxWidth().clickable {
                    page.onChapter(chapter)
                }.padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.md),
                horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
            ) {
                Text(
                    durationLabel(chapter.startSeconds.toLong()),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.width(56.dp)
                )
                Text(
                    chapter.title.resolve(locale),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
        }
        item(key = "chapters-divider") { HorizontalDivider(Modifier.padding(vertical = FanousTokens.Spacing.sm)) }
    }
    page.ad?.let { item(key = WATCH_AD) { it() } }
    val engagement = page.hooks.engagement
    if (engagement != null && !page.hooks.belowAdWaits) {
        item(key = "below") {
            Box(Modifier.padding(horizontal = FanousTokens.Spacing.lg).padding(top = FanousTokens.Spacing.md)) {
                engagement.below(video, page.comments)
            }
        }
    }
}

/**
 * The website's watch details (`VideoDetails` + `.watch-actions` + `.watch-desc`): the title; one channel row with the
 * logo, the name in the app's language (verified badge after it) over the subscriber count, and Subscribe at the end;
 * the action pills on one line that scrolls sideways when it is wider than the screen (never wraps); then the
 * description box, whose summary is "views، how long ago" and which opens on the exact count and date and the text.
 */
@Composable
private fun WatchDetailsHeader(page: WatchPage) {
    val video = page.video
    val hooks = page.hooks
    var downloadError by remember(video.id) { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = FanousTokens.Spacing.lg).padding(top = FanousTokens.Spacing.md)) {
        Text(
            video.summary.title.resolve(page.locale),
            style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.fillMaxWidth().semantics { heading() }.testTag("watch-title")
        )
        val credit = video.summary.credit(page.locale.language)
        if (credit != null) {
            Box(Modifier.padding(top = 10.dp)) {
                hooks.engagement?.credit?.invoke(video, credit) ?: ChannelCreditBlock(credit.forCard(), null, null)
            }
        } else {
            WatchChannelRow(video, page.locale, hooks.engagement, hooks.onChannelClick, Modifier.padding(top = 10.dp))
        }
        WatchActionRow(page, onDownloadFailed = { downloadError = it }, modifier = Modifier.padding(top = FanousTokens.Spacing.md))
        if (downloadError) {
            Text(
                stringResource(R.string.watch_download_failed),
                style = MaterialTheme.typography.bodyMedium,
                color = LocalFanous.current.colors.errorText.color,
                modifier = Modifier
                    .padding(top = FanousTokens.Spacing.sm)
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .background(LocalFanous.current.colors.errorFill.color.copy(alpha = ERROR_TINT))
                    .padding(horizontal = FanousTokens.Spacing.md, vertical = 10.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite }
                    .testTag("watch-download-error")
            )
        }
        WatchDescription(video, page.locale, page.onSeek, hooks.actions?.onOpenUrl, Modifier.padding(top = FanousTokens.Spacing.md))
    }
}

@Composable
private fun WatchChannelRow(
    video: VideoDetail,
    locale: Locale,
    engagement: WatchEngagementSlots?,
    onChannelClick: ((String) -> Unit)?,
    modifier: Modifier = Modifier
) {
    val summary = video.summary
    val name = summary.channelLabel(locale.language).orEmpty()
    val channelId = summary.channelId?.takeIf { it.isNotBlank() }
    val open = if (channelId != null && onChannelClick != null) ({ onChannelClick(channelId) }) else null
    val openLabel = stringResource(R.string.watch_open_channel)
    Row(
        modifier.fillMaxWidth().heightIn(min = 42.dp).testTag("watch-channel"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ChannelAvatar(
            summary.channelAvatarUrl,
            name,
            Modifier
                .then(if (open != null) Modifier.clip(CircleShape).clickable(onClick = open) else Modifier)
                // The name next to it is the link people hear; the logo is the same link for the finger.
                .clearAndSetSemantics {}
                .testTag("watch-channel-avatar")
        )
        Column(
            Modifier
                .weight(1f)
                .then(
                    if (open != null) {
                        Modifier.clip(MaterialTheme.shapes.small).clickable(onClickLabel = openLabel, role = Role.Button, onClick = open)
                    } else {
                        Modifier
                    }
                )
                .testTag("watch-channel-link")
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    name,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 15.sp,
                        lineHeight = 24.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).testTag("watch-channel-name")
                )
                if (summary.channelVerified) VerifiedBadge(Modifier.padding(start = 4.dp))
            }
            val count = if (channelId != null) engagement?.subscriberCount?.invoke(video) else null
            if (count != null && count > 0) {
                Text(
                    subscribersLabel(count),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                    color = LocalFanous.current.colors.textMuted.color,
                    maxLines = 1,
                    modifier = Modifier.testTag("watch-subscriber-count")
                )
            }
        }
        if (channelId != null && engagement != null) engagement.subscribe(video)
    }
}

/**
 * The website's `.watch-actions`: Like, the comment count and Share, Watch later and Save (signed in), Download (when
 * the switch and the video allow it), then Edit video on the viewer's own video or else the ⋯ menu. One line that
 * scrolls sideways when wider than the screen.
 */
@Composable
private fun WatchActionRow(page: WatchPage, onDownloadFailed: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val video = page.video
    val hooks = page.hooks
    val actions = hooks.actions
    val engagement = hooks.engagement
    if (engagement == null && hooks.safety == null && actions == null) return
    var shareOpen by remember { mutableStateOf(false) }
    var sharePosition by remember { mutableStateOf(0L) }
    val own = actions?.viewerUserId != null && actions.viewerUserId == video.ownerUserId
    val afterLike: @Composable () -> Unit = {
        CommentsPill(video.commentsCount) { page.comments.onOpenChange(true) }
        if (actions != null && !video.isPrivate) {
            WatchActionPill(
                Icons.Outlined.Share,
                stringResource(R.string.watch_share),
                onClick = {
                    sharePosition = sharePosition(video, page.player)
                    shareOpen = true
                },
                modifier = Modifier.testTag("share-button"),
                collapsible = true
            )
        }
    }
    val download = actions?.download?.takeIf { actions.viewerUserId != null && video.downloadable }
    // One line, never scrolled: labels give way to icons, then to tighter pills (the website's useActionRowFit).
    FittingActionRow(
        video.id,
        actions?.viewerUserId,
        own,
        download != null,
        currentLocale().language,
        modifier = modifier
            .fillMaxWidth()
            .testTag("watch-actions")
    ) {
        if (engagement != null) engagement.actions(video, afterLike) else afterLike()
        if (download != null) DownloadPill(video, download, onDownloadFailed)
        val edit = actions?.onEditVideo
        when {
            own && edit != null -> WatchActionPill(
                Icons.Outlined.Edit,
                stringResource(R.string.watch_edit_video),
                onClick = { edit(video) },
                modifier = Modifier.testTag("video-owner-edit-link"),
                collapsible = true
            )
            own -> Unit
            hooks.safety != null -> WatchSafetyMenu(video, hooks.safety, signedIn = actions?.viewerUserId != null)
        }
    }
    if (shareOpen && actions != null) {
        val list = (page.state.playlist as? PlaylistLoad.Ready)?.let { ready ->
            hooks.playlist?.let { p ->
                ShortLinks.PublicPlaylist(p.listId, ready.videos.indexOfFirst { it.id == video.id }.takeIf { it >= 0 })
            }
        }
        WatchShareSheet(
            video = video,
            siteOrigin = actions.siteOrigin,
            positionSeconds = sharePosition,
            list = list,
            onCopy = actions.onCopy,
            onShareSheet = actions.onShareSheet,
            onOpenUrl = actions.onOpenUrl,
            onDismiss = { shareOpen = false }
        )
    }
}

/** The comment count as a pill, opening the comments (the website's `.wa-comments`, zero included). */
@Composable
private fun CommentsPill(count: Long, onClick: () -> Unit) {
    // The tightest row drops the count, as the website's `.wa-comments` does (the comments card still opens them).
    if (LocalActionRowFit.current == ActionRowFit.TIGHT) return
    WatchActionPill(
        Icons.AutoMirrored.Outlined.Comment,
        compactCount(count),
        onClick = onClick,
        contentDescription = aunPlural(R.plurals.watch_comments_count, count.toInt().coerceAtLeast(0), countArg(count)),
        modifier = Modifier.testTag("video-comments-count")
    )
}

@Composable
private fun countArg(count: Long): String = numberLabel(count)

/** Download (the website's `DownloadVideoButton`): asks for the file, shows "Preparing download…" meanwhile. */
@Composable
private fun DownloadPill(video: VideoDetail, download: suspend (VideoDetail) -> Boolean, onFailed: (Boolean) -> Unit) {
    var busy by remember(video.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    WatchActionPill(
        Icons.Outlined.Download,
        stringResource(if (busy) R.string.watch_downloading else R.string.watch_download),
        onClick = {
            if (!busy) {
                busy = true
                onFailed(false)
                scope.launch {
                    val ok = download(video)
                    busy = false
                    onFailed(!ok)
                }
            }
        },
        enabled = !busy,
        modifier = Modifier.testTag("watch-download-button"),
        collapsible = true
    )
}

@Composable
private fun WatchDescription(
    video: VideoDetail,
    locale: Locale,
    onSeek: (Long) -> Unit,
    onOpenUrl: ((String) -> Unit)?,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable(video.id) { mutableStateOf(false) }
    val f = LocalFanous.current
    val summary = video.summary
    val fill = when {
        f.tokens.id == FanousThemeId.FAWANEES && f.dark -> f.colors.surfaceRaised.color
        f.tokens.id == FanousThemeId.FAWANEES -> f.colors.heroStart.color
        else -> f.colors.textPrimary.color.copy(alpha = DESC_TINT)
    }
    val description = video.description.resolve(locale)
    val clickLabel = stringResource(if (expanded) R.string.watch_show_less else R.string.watch_show_more)
    Column(
        modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(fill)
            .then(
                if (f.tokens.id == FanousThemeId.FAWANEES &&
                    !f.dark
                ) {
                    Modifier.border(1.dp, f.colors.divider.color, MaterialTheme.shapes.large)
                } else {
                    Modifier
                }
            )
            .clickable(onClickLabel = clickLabel) { expanded = !expanded }
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("watch-description")
    ) {
        val time = if (video.isLive) stringResource(R.string.watch_live_now) else relativeTimeLabel(summary.publishedAt)
        Text(
            // Neither views nor a date: the box still says what a tap does.
            joinWatchMeta(viewerViewsLabel(summary.views), time).ifEmpty { clickLabel },
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.testTag("watch-meta-summary")
        )
        if (expanded) {
            val exact = exactDateTimeLabel(summary.publishedAt)?.let { aunString(R.string.watch_published_on, it) }
            val published = joinWatchMeta(summary.views.takeIf { it > 0 }?.let { viewsExactLabel(it) }, exact)
            if (published.isNotEmpty()) {
                Text(
                    published,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp),
                    color = f.colors.textSecondary.color,
                    modifier = Modifier.testTag("watch-published")
                )
            }
            if (description.isNotBlank()) {
                // Times in the text seek the player and web addresses open, as in comments.
                LinkedText(
                    description,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        textDirection = TextDirection.Content
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                    onSeek = onSeek,
                    onOpenUrl = onOpenUrl,
                    maxSeconds = video.summary.durationSeconds,
                    modifier = Modifier.padding(top = FanousTokens.Spacing.sm).testTag("watch-description-text")
                )
            }
        }
    }
}

@Composable
private fun WatchSafetyMenu(video: VideoDetail, safety: WatchSafetyActions, signedIn: Boolean) {
    var menuOpen by remember { mutableStateOf(false) }
    var confirmBlock by remember { mutableStateOf(false) }
    val channelName = video.summary.channelLabel(currentLocale().language)
    val hasChannelId = !video.summary.channelId.isNullOrBlank()
    // Signed out with no channel to block: nothing to offer (the website shows no ⋯ then).
    if (!signedIn && !hasChannelId && channelName == null) return
    // The viewer's own video: no Report or Block, so no menu (the website's rule).
    if (safety.isOwn(video)) return
    Box {
        WatchActionPill(
            Icons.Filled.MoreHoriz,
            label = null,
            onClick = { menuOpen = true },
            contentDescription = stringResource(R.string.watch_more_actions),
            modifier = Modifier.testTag("watch-more-actions")
        )
        DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
            // The card under it can have the same colour: the edge tells them apart.
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            if (signedIn) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.watch_report)) },
                    leadingIcon = { Icon(Icons.Outlined.Flag, contentDescription = null) },
                    modifier = Modifier.testTag("watch-more-report"),
                    onClick = {
                        menuOpen = false
                        safety.onReportVideo(video)
                    }
                )
            }
            if (channelName != null || hasChannelId) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.watch_block_channel)) },
                    leadingIcon = { Icon(Icons.Outlined.Block, contentDescription = null) },
                    modifier = Modifier.testTag("watch-block-channel-item"),
                    onClick = {
                        menuOpen = false
                        confirmBlock = true
                    }
                )
            }
        }
    }
    if (confirmBlock) {
        ConfirmDialog(
            title = if (channelName != null) {
                aunString(R.string.watch_block_channel_title, isolate(channelName))
            } else {
                stringResource(R.string.watch_block_channel_title_unnamed)
            },
            message = stringResource(R.string.watch_block_channel_body),
            confirmLabel = stringResource(R.string.watch_block_confirm),
            onConfirm = {
                confirmBlock = false
                safety.onBlockChannel(video)
            },
            onDismiss = { confirmBlock = false }
        )
    }
}

/**
 * The website's related shelf (`components/related`): while loading a placeholder, on failure "We couldn't load
 * related videos right now." with Try again, and nothing at all when there is nothing related.
 */
private fun LazyListScope.related(state: WatchUiState.Content, locale: Locale, hooks: WatchLayoutHooks, twoPane: Boolean = false) {
    val videos = state.related
    if (state.relatedStatus == RelatedStatus.LOADED && videos.isEmpty()) return
    item(key = "related-title") {
        SectionHeader(
            stringResource(R.string.watch_related),
            modifier = Modifier.testTag("watch-related-title"),
            topPadding = if (twoPane) 0.dp else FanousTokens.Spacing.sm
        )
    }
    when (state.relatedStatus) {
        RelatedStatus.LOADING -> item(key = "related-loading") {
            Box(
                Modifier.fillMaxWidth().padding(FanousTokens.Spacing.xl).testTag("watch-related-loading"),
                contentAlignment = Alignment.Center
            ) { LanternLoader() }
        }
        RelatedStatus.FAILED -> item(key = "related-failed") {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (twoPane) 0.dp else FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.sm)
                    .testTag("watch-related-failed"),
                verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
            ) {
                Text(
                    stringResource(R.string.watch_related_failed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalFanous.current.colors.textSecondary.color
                )
                FanousButton(
                    stringResource(R.string.watch_try_again),
                    onClick = hooks.onRetryRelated,
                    kind = FanousButtonKind.Secondary,
                    modifier = Modifier.testTag("watch-related-retry")
                )
            }
        }
        RelatedStatus.LOADED -> items(videos, key = { "rel-" + it.id }) { v ->
            RelatedVideoCard(
                video = v,
                locale = locale,
                row = twoPane,
                onClick = { hooks.onVideoClick(v.id) },
                onChannelClick = hooks.onChannelClick,
                modifier = Modifier.padding(
                    horizontal = if (twoPane) 0.dp else FanousTokens.Spacing.lg,
                    vertical = if (twoPane) 2.dp else FanousTokens.Spacing.sm
                )
            )
        }
    }
}

/**
 * An Up next card, as the website's `RelatedVideo`: the thumbnail with its duration, the title (two lines), the channel
 * in the app's language (its own tap opens the channel), then "views، how long ago". Below the wide layout the
 * thumbnail spans the card; beside the player ([row]) it sits at the start, 42% of the card up to 168dp.
 */
@Composable
internal fun RelatedVideoCard(
    video: VideoSummary,
    locale: Locale,
    row: Boolean,
    onClick: () -> Unit,
    onChannelClick: ((String) -> Unit)?,
    modifier: Modifier = Modifier
) {
    val body: @Composable (Modifier) -> Unit = { m ->
        Column(m, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                video.title.resolve(locale),
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
                    .titleAtStart(),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 2.dp)
            )
            val channel = video.channelLabel(locale.language)
            val channelId = video.channelId?.takeIf { it.isNotBlank() }
            val credit = video.credit(locale.language)
            if (credit != null) CardCredit(credit.forCard(), RELATED_SUB, LocalFanous.current.colors.textSecondary.color)
            if (channel != null && credit == null) {
                val open = if (channelId != null && onChannelClick != null) ({ onChannelClick(channelId) }) else null
                Text(
                    channel,
                    style = RELATED_SUB,
                    color = LocalFanous.current.colors.textSecondary.color,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .then(
                            if (open != null) {
                                Modifier.clickable(onClickLabel = stringResource(R.string.watch_open_channel), onClick = open)
                            } else {
                                Modifier
                            }
                        )
                        .testTag("related-channel")
                )
            }
            val meta = joinWatchMeta(viewerViewsLabel(video.views), relativeTimeLabel(video.publishedAt))
            if (meta.isNotEmpty()) {
                Text(
                    meta,
                    style = RELATED_SUB,
                    color = LocalFanous.current.colors.textSecondary.color,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
    val card = modifier
        .fillMaxWidth()
        .clip(MaterialTheme.shapes.large)
        .clickable(onClick = onClick)
        .testTag(VIDEO_CARD_TAG)
    if (row) {
        BoxWithConstraints(card.padding(6.dp)) {
            val thumb = (maxWidth * RELATED_THUMB_SHARE).coerceIn(120.dp, 168.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Thumbnail(video.thumbnailUrl, video.durationSeconds, Modifier.width(thumb))
                body(Modifier.weight(1f))
            }
        }
    } else {
        Column(card.padding(bottom = FanousTokens.Spacing.sm)) {
            Thumbnail(video.thumbnailUrl, video.durationSeconds)
            body(Modifier.padding(top = 10.dp))
        }
    }
}

private val RELATED_SUB = TextStyle(fontSize = 12.sp, lineHeight = 16.sp)
private const val RELATED_THUMB_SHARE = 0.42f
private const val DESC_TINT = 0.07f
private const val ERROR_TINT = 0.14f

/** The website's `watch-secondary` width on a wide window: `clamp(300px, 30%, 402px)`. */
private const val SIDE_COLUMN_FRACTION = 0.3f
private val SIDE_COLUMN_MIN = 300.dp
private val SIDE_COLUMN_MAX = 402.dp
