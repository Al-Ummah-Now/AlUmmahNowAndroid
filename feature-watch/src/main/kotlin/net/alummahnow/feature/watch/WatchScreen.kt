package net.alummahnow.feature.watch

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.window.core.layout.WindowSizeClass
import java.util.Locale
import net.alummahnow.core.bridge.model.Chapter
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.design.components.ChannelAvatar
import net.alummahnow.design.components.ConfirmDialog
import net.alummahnow.design.components.ErrorState
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FullScreenLoading
import net.alummahnow.design.components.LanternLoader
import net.alummahnow.design.components.SectionHeader
import net.alummahnow.design.components.Thumbnail
import net.alummahnow.design.components.VIDEO_CARD_TAG
import net.alummahnow.design.components.VerifiedBadge
import net.alummahnow.design.components.VideoPoster
import net.alummahnow.design.components.WatchActionPill
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.durationLabel
import net.alummahnow.design.format.exactDateTimeLabel
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.joinWatchMeta
import net.alummahnow.design.format.relativeTimeLabel
import net.alummahnow.design.format.subscribersLabel
import net.alummahnow.design.format.viewsExactLabel
import net.alummahnow.design.format.viewsLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.fanous.FanousThemeId
import net.alummahnow.player.MediaItems
import net.alummahnow.player.UpNext
import net.alummahnow.player.UpNextChoice
import net.alummahnow.player.WatchedThisSession
import net.alummahnow.player.captionDownloadUrl
import net.alummahnow.player.ui.AunVideoPlayer
import net.alummahnow.player.ui.AutoplayToggle
import net.alummahnow.player.ui.EndCard
import net.alummahnow.player.ui.EndScreenModel
import net.alummahnow.player.ui.PlayerExtras

/** Report and block actions shown in the watch screen's overflow menu when supplied by the app. */
data class WatchSafetyActions(
    val onReportVideo: (VideoDetail) -> Unit,
    val onReportChannel: (VideoDetail) -> Unit,
    val onBlockChannel: (VideoDetail) -> Unit,
    val onCopyLink: ((VideoDetail) -> Unit)? = null
)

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
 * action row (Like, Watch later, Save …), before the ⋯ menu; [below] comes after the description (comments).
 */
class WatchEngagementSlots(
    val subscriberCount: @Composable (VideoDetail) -> Long?,
    val subscribe: @Composable (VideoDetail) -> Unit,
    val actions: @Composable (VideoDetail) -> Unit,
    val below: @Composable (VideoDetail) -> Unit = {}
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
    onUnblockChannel: (() -> Unit)? = null,
    /** Where a fresh load starts (a link's `?t=`), in ms. Ignored when the player already has this video. */
    startPositionMs: Long = 0L,
    /** The viewer's channel-row and action-row parts (subscribe, like, save …) and the comments, drawn by the app. */
    engagement: WatchEngagementSlots? = null,
    /** Opens a channel's page (the watch page's channel row and the Up next cards' channel names). */
    onChannelClick: ((String) -> Unit)? = null,
    playback: WatchPlayback = WatchPlayback()
) {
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
                        channelName = state.video.summary.channelLabel(currentLocale().language),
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
                    val extras = playerExtras(
                        video,
                        upNext,
                        playback,
                        player,
                        onVideoClick,
                        startAt.takeIf {
                            state.resumeAtMs != null &&
                                startPositionMs <= 0
                        }
                    )
                    val playerBox: @Composable (Modifier) -> Unit = { m ->
                        PlayerArea(
                            player,
                            video.summary.thumbnailUrl,
                            isFullscreen,
                            onToggleFullscreen,
                            controls = !isInPictureInPicture,
                            modifier = m,
                            extras = if (isInPictureInPicture) PlayerExtras() else extras
                        )
                    }
                    when {
                        isInPictureInPicture || isFullscreen -> playerBox(Modifier.fillMaxSize())
                        else -> WatchLayout(
                            state.copy(related = upNext.ordered),
                            player,
                            playerBox,
                            onVideoClick,
                            safety,
                            engagement,
                            onChannelClick
                        )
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
    resumedAtMs: Long?
): PlayerExtras {
    val locale = currentLocale()
    val language = locale.language
    val card = { v: VideoSummary ->
        EndCard(v.id, v.title.resolve(locale), v.channelLabel(language), v.thumbnailUrl) { onVideoClick(v.id) }
    }
    val next = upNext.next
    return remember(video, upNext, playback, player, resumedAtMs, language) {
        PlayerExtras(
            onNext = next?.let { { onVideoClick(it.id) } },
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
                    upNext = next?.let(card),
                    suggestions = upNext.ordered.filter { it.id != next?.id }.take(2).map(card),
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

/** Seconds the end screen counts down before the next video plays (the website's `AUTO_ADVANCE_SECONDS`). */
private const val AUTO_ADVANCE_SECONDS = 3

/** Loads the video into the shared player once; returning to the same video keeps the position. */
@Composable
private fun PlayVideoEffect(player: Player, video: VideoDetail, startPositionMs: Long) {
    val locale = currentLocale()
    LaunchedEffect(player, video.id) {
        if (player.currentMediaItem?.mediaId != video.id) {
            // Only the API's default caption track starts on (the website's rule): no language preference from the app,
            // no override or Off carried over from the last video.
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setPreferredTextLanguage(null)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .build()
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
    controls: Boolean,
    modifier: Modifier,
    extras: PlayerExtras
) {
    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        if (player == null) {
            // Until the player is connected: the video's poster with the loader over it, not an empty black box.
            VideoPoster(poster, Modifier.fillMaxSize())
            LanternLoader()
        } else {
            AunVideoPlayer(
                player = player,
                isFullscreen = isFullscreen,
                onToggleFullscreen = onToggleFullscreen,
                controlsInitiallyVisible = controls,
                modifier = Modifier.fillMaxSize(),
                poster = poster,
                extras = extras
            )
        }
    }
}

@Composable
private fun WatchLayout(
    state: WatchUiState.Content,
    player: Player?,
    playerBox: @Composable (Modifier) -> Unit,
    onVideoClick: (String) -> Unit,
    safety: WatchSafetyActions?,
    engagement: WatchEngagementSlots?,
    onChannelClick: ((String) -> Unit)?
) {
    val locale = currentLocale()
    var seekRequest by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(seekRequest) { seekRequest?.let { player?.seekTo(it) } }
    val onChapter: (Chapter) -> Unit = { seekRequest = (it.startSeconds * 1000).toLong() }
    val twoPane = currentWindowAdaptiveInfo().windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND)

    if (twoPane) {
        // Tablets, unfolded foldables, large landscape: player + details start, related end (spec 12.12).
        Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            LazyColumn(Modifier.weight(0.64f).testTag("watch-list")) {
                item { playerBox(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) }
                details(state.video, locale, player, onChapter, safety, engagement, onChannelClick)
            }
            LazyColumn(Modifier.weight(0.36f).padding(horizontal = FanousTokens.Spacing.sm).testTag("watch-related-list")) {
                related(state.related, locale, onVideoClick, onChannelClick, twoPane = true)
            }
        }
    } else {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars)) {
            playerBox(Modifier.fillMaxWidth().aspectRatio(16f / 9f))
            LazyColumn(Modifier.fillMaxSize().testTag("watch-list")) {
                details(state.video, locale, player, onChapter, safety, engagement, onChannelClick)
                related(state.related, locale, onVideoClick, onChannelClick)
            }
        }
    }
}

private fun LazyListScope.details(
    video: VideoDetail,
    locale: Locale,
    player: Player?,
    onChapter: (Chapter) -> Unit,
    safety: WatchSafetyActions?,
    engagement: WatchEngagementSlots?,
    onChannelClick: ((String) -> Unit)?
) {
    if (video.chapters.isNotEmpty()) item(key = "chapter-bar") { ChapterBar(video.chapters, player, locale, onChapter) }
    item(key = "details") { WatchDetailsHeader(video, locale, safety, engagement, onChannelClick) }
    if (video.chapters.isNotEmpty()) {
        item(key = "chapters-title") { SectionHeader(stringResource(R.string.watch_chapters)) }
        items(video.chapters, key = { "ch-" + it.id }) { chapter ->
            Row(
                Modifier.fillMaxWidth().clickable {
                    onChapter(chapter)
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
    if (engagement != null) {
        item(key = "below") {
            Box(Modifier.padding(horizontal = FanousTokens.Spacing.lg)) { engagement.below(video) }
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
private fun WatchDetailsHeader(
    video: VideoDetail,
    locale: Locale,
    safety: WatchSafetyActions?,
    engagement: WatchEngagementSlots?,
    onChannelClick: ((String) -> Unit)?
) {
    Column(Modifier.padding(horizontal = FanousTokens.Spacing.lg).padding(top = FanousTokens.Spacing.md)) {
        Text(
            video.summary.title.resolve(locale),
            style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.fillMaxWidth().semantics { heading() }.testTag("watch-title")
        )
        WatchChannelRow(video, locale, engagement, onChannelClick, Modifier.padding(top = 10.dp))
        WatchActionRow(video, safety, engagement, Modifier.padding(top = FanousTokens.Spacing.md))
        WatchDescription(video, locale, Modifier.padding(top = FanousTokens.Spacing.md))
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
            if (count != null) {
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

@Composable
private fun WatchActionRow(
    video: VideoDetail,
    safety: WatchSafetyActions?,
    engagement: WatchEngagementSlots?,
    modifier: Modifier = Modifier
) {
    if (engagement == null && safety == null) return
    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .testTag("watch-actions"),
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        engagement?.actions?.invoke(video)
        if (safety != null) WatchSafetyMenu(video, safety)
    }
}

@Composable
private fun WatchDescription(video: VideoDetail, locale: Locale, modifier: Modifier = Modifier) {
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
            joinWatchMeta(viewsLabel(summary.views), time),
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.testTag("watch-meta-summary")
        )
        if (expanded) {
            val exact = exactDateTimeLabel(summary.publishedAt)?.let { aunString(R.string.watch_published_on, it) }
            Text(
                joinWatchMeta(viewsExactLabel(summary.views), exact),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp),
                color = f.colors.textSecondary.color,
                modifier = Modifier.testTag("watch-published")
            )
            if (description.isNotBlank()) {
                Text(
                    description,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        textDirection = TextDirection.Content
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(top = FanousTokens.Spacing.sm).testTag("watch-description-text")
                )
            }
        }
    }
}

@Composable
private fun WatchSafetyMenu(video: VideoDetail, safety: WatchSafetyActions) {
    var menuOpen by remember { mutableStateOf(false) }
    var confirmBlock by remember { mutableStateOf(false) }
    val channelName = video.summary.channelLabel(currentLocale().language)
    val hasChannelId = !video.summary.channelId.isNullOrBlank()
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
            val onCopyLink = safety.onCopyLink
            if (onCopyLink != null && !video.isPrivate) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.watch_copy_link)) },
                    modifier = Modifier.testTag("watch-copy-link-item"),
                    onClick = {
                        menuOpen = false
                        onCopyLink(video)
                    }
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.watch_report_video)) },
                onClick = {
                    menuOpen = false
                    safety.onReportVideo(video)
                }
            )
            if (hasChannelId) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.watch_report_channel)) },
                    modifier = Modifier.testTag("watch-report-channel-item"),
                    onClick = {
                        menuOpen = false
                        safety.onReportChannel(video)
                    }
                )
            }
            if (channelName != null || hasChannelId) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.watch_block_channel)) },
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

private fun LazyListScope.related(
    videos: List<VideoSummary>,
    locale: Locale,
    onVideoClick: (String) -> Unit,
    onChannelClick: ((String) -> Unit)?,
    twoPane: Boolean = false
) {
    if (videos.isEmpty()) return
    item(key = "related-title") {
        SectionHeader(
            stringResource(R.string.watch_related),
            modifier = Modifier.testTag("watch-related-title"),
            topPadding = if (twoPane) 0.dp else FanousTokens.Spacing.sm
        )
    }
    items(videos, key = { "rel-" + it.id }) { v ->
        RelatedVideoCard(
            video = v,
            locale = locale,
            row = twoPane,
            onClick = { onVideoClick(v.id) },
            onChannelClick = onChannelClick,
            modifier = Modifier.padding(
                horizontal = if (twoPane) 0.dp else FanousTokens.Spacing.lg,
                vertical = if (twoPane) 2.dp else FanousTokens.Spacing.sm
            )
        )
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
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 2.dp)
            )
            val channel = video.channelLabel(locale.language)
            val channelId = video.channelId?.takeIf { it.isNotBlank() }
            if (channel != null) {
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
            Text(
                joinWatchMeta(viewsLabel(video.views), relativeTimeLabel(video.publishedAt)),
                style = RELATED_SUB,
                color = LocalFanous.current.colors.textSecondary.color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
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
