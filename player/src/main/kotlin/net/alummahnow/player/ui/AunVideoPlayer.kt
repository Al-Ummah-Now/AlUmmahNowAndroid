package net.alummahnow.player.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.media3.cast.MediaRouteButton
import androidx.media3.cast.rememberMediaRouteButtonState
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.ContentFrame
import kotlinx.coroutines.delay
import net.alummahnow.core.bridge.media.QuranCaptionCredit
import net.alummahnow.core.bridge.media.splitQuranCredit
import net.alummahnow.core.bridge.model.Chapter
import net.alummahnow.design.components.VideoPoster
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.durationLabel
import net.alummahnow.design.theme.siteLantern
import net.alummahnow.player.R
import net.alummahnow.player.ResumeRules
import net.alummahnow.player.SeekGestures
import net.alummahnow.player.SubtitleOption
import net.alummahnow.player.TouchRules
import net.alummahnow.player.TrackOptions
import net.alummahnow.player.captions.vowelMarkRuns

/**
 * Phone/tablet player: video, subtitles drawn in Compose (so Arabic cues get RTL alignment), and an
 * auto-hiding chrome. [poster] shows until the first frame is drawn. As on the website: double tap on the left/right third
 * seeks ∓10 s and in the middle third plays or pauses; a long press steps the speed; in full screen a vertical swipe sets
 * the volume. [extras] adds the watch page's parts (Next, chapters, resume, end and error screens). [pip] adds the
 * picture-in-picture button; in the small window itself ([isInPictureInPicture]) only the video and its captions show:
 * Android draws the controls and passes no touches on.
 */
@OptIn(UnstableApi::class)
@Composable
fun AunVideoPlayer(
    player: Player,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
    showCast: Boolean = true,
    controlsInitiallyVisible: Boolean = true,
    poster: String? = null,
    onOpenCaptionCredit: (Context, String) -> Unit = ::openQuranCredit,
    extras: PlayerExtras = PlayerExtras(),
    pip: PlayerPictureInPicture? = null,
    isInPictureInPicture: Boolean = false
) {
    val ui = rememberPlayerUiState(player)
    val captionStyle = rememberCaptionStyleState()
    var controlsVisible by remember { mutableStateOf(controlsInitiallyVisible) }
    var settingsOpen by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<Feedback?>(null) }
    val locale = currentLocale()
    val density = LocalDensity.current
    val volumeTemplate = stringResource(R.string.aun_player_volume_level)
    val volumeText = { v: Float -> volumeTemplate.replace("%1\$s", AunFormat.percent(v.toDouble(), locale)) }
    val speedText = { s: Float -> AunFormat.number(s.toDouble(), locale, maxFraction = 2) + "×" }

    LaunchedEffect(controlsVisible, ui.isPlaying, settingsOpen) {
        if (controlsVisible && ui.isPlaying && !settingsOpen) {
            delay(3_500)
            controlsVisible = false
        }
    }
    LaunchedEffect(feedback) {
        if (feedback != null) {
            delay(FEEDBACK_MS)
            feedback = null
        }
    }

    val showChrome = !isInPictureInPicture && (controlsVisible || !ui.isPlaying)
    BoxWithConstraints(
        modifier = modifier
            .reportBounds(pip)
            .background(Color.Black)
            .pointerInput(player) {
                detectTapGestures(
                    onTap = { controlsVisible = !controlsVisible },
                    onDoubleTap = { offset ->
                        val delta = SeekGestures.doubleTapDelta(offset.x, size.width.toFloat())
                        if (delta != 0L) {
                            player.seekTo(SeekGestures.clampedTarget(player.currentPosition, delta, player.duration))
                            feedback = Feedback(
                                (if (delta < 0) "−" else "+") + AunFormat.number(SeekGestures.SKIP_MS / 1000, locale),
                                if (delta < 0) Alignment.CenterStart else Alignment.CenterEnd
                            )
                        } else {
                            // The middle third plays and pauses, as on the website.
                            if (player.isPlaying) player.pause() else player.play()
                        }
                    },
                    onLongPress = {
                        val next = TouchRules.nextLongPressSpeed(player.playbackParameters.speed)
                        player.setPlaybackSpeed(next)
                        feedback = Feedback(speedText(next), Alignment.Center)
                    }
                )
            }
            .then(
                // In full screen a vertical swipe sets the volume; inline it scrolls the page.
                if (isFullscreen) {
                    Modifier.pointerInput(player) {
                        var start = 0f
                        var moved = 0f
                        detectVerticalDragGestures(
                            onDragStart = {
                                start = player.volume
                                moved = 0f
                            },
                            onVerticalDrag = { change, dy ->
                                change.consume()
                                moved -= dy
                                val volume = TouchRules.volumeAfterSwipe(start, with(density) { moved.toDp().value })
                                player.volume = volume
                                feedback = Feedback(volumeText(volume), Alignment.Center)
                            }
                        )
                    }
                } else {
                    Modifier
                }
            )
    ) {
        // Until the first video frame is drawn (loading, or paused before playing), the video's poster shows, not black.
        ContentFrame(player = remember(player) { net.alummahnow.player.LateSurface(player) }, modifier = Modifier.fillMaxSize(), shutter = { Shutter(poster) })
        val isTv = LocalConfiguration.current.uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION
        val credits = extras.credits
        // Where a link cannot be pressed (a TV, the small window) the credit stays a line of the caption.
        val plainCredits = isTv || isInPictureInPicture
        val cues = rememberCaptionCues(ui, plainCredits, credits)
        val linkCredits = cues.any { it.credit.credited }
        // On a short frame (a phone held upright) a caption has no room between the timeline and the buttons in the
        // middle: play and skip move into the bottom row, as the website's player has them, for as long as captions are on.
        val captionsOn = cues.isNotEmpty() || TrackOptions.selectedSubtitle(ui.params, ui.tracks).language != null
        val compactTransport = captionsOn && maxHeight < COMPACT_BELOW
        // On the shortest the caption also takes the empty edge of the rows: the icons and the bar are smaller than the
        // area they are pressed in, and text takes no touches, so all of that area still works.
        val tight = compactTransport && maxHeight < TIGHT_BELOW
        val buttonsBottom = when {
            tight -> TOP_ICONS
            compactTransport -> TOP_BAR
            else -> maxHeight / 2 + PLAY_BUTTON / 2
        }
        val controlsTop = if (tight) BOTTOM_ICONS else BOTTOM_BAR
        val resumedAt = extras.resumedAtMs
        val startOver = !isInPictureInPicture &&
            resumedAt != null &&
            !ui.hasEnded &&
            !ui.hasError &&
            ResumeRules.startOverStillRelevant(resumedAt / MS_PER_SECOND, ui.positionMs / MS_PER_SECOND)
        // The small window is a scaled-down player, captions included.
        val captionScale = if (isInPictureInPicture) (maxWidth / FULL_CAPTION_WIDTH).coerceIn(MIN_CAPTION_SCALE, 1f) else 1f
        CompositionLocalProvider(LocalDensity provides Density(density.density * captionScale, density.fontScale)) {
            CueOverlay(
                cues = cues,
                linkCredits = linkCredits,
                modifier = Modifier.align(Alignment.BottomCenter),
                bottomPadding = when {
                    showChrome -> controlsTop
                    startOver -> ABOVE_START_OVER
                    else -> 16.dp
                },
                sidePadding = if (tight && showChrome) 12.dp else 24.dp,
                maxHeight = if (showChrome) maxHeight - controlsTop - buttonsBottom else null,
                onOpenCredit = onOpenCaptionCredit,
                style = captionStyle.style
            )
        }
        if (!ui.hasEnded && !ui.hasError) {
            // Beside the buttons of the top row while they show, never behind them; without room for it, only under the player.
            // It keeps to the height of their icons there, so a caption under them stays clear of it.
            val buttons = listOf(showCast, pip != null, TrackOptions.subtitles(ui.tracks).size > 1, true, extras.autoplay != null)
            val room = if (showChrome) maxWidth - TOP_BUTTON * buttons.count { it } - 28.dp else maxWidth - 24.dp
            val toastScale = if (tight && showChrome) density.fontScale.coerceAtMost(1f) else density.fontScale
            if (room >= SHORTEST_CHAPTER) {
                CompositionLocalProvider(LocalDensity provides Density(density.density, toastScale)) {
                    ChapterToast(extras.chapters, ui.positionMs, Modifier.align(Alignment.TopStart).padding(12.dp).widthIn(max = room))
                }
            }
        }
        val endScreen = extras.endScreen
        when {
            ui.hasError -> PlayerErrorScreen(
                onRetry = {
                    // The place it stopped at is gone from the stream: the same error would come again.
                    if (player.playerError?.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) player.seekToDefaultPosition()
                    player.prepare()
                    player.play()
                },
                onReport = extras.onReportProblem,
                showActions = !isInPictureInPicture
            )

            ui.hasEnded && endScreen != null -> EndScreen(endScreen)

            else -> AnimatedVisibility(visible = showChrome, enter = fadeIn(), exit = fadeOut()) {
                Chrome(
                    player = player,
                    ui = ui,
                    isFullscreen = isFullscreen,
                    showCast = showCast,
                    compactTransport = compactTransport,
                    narrow = maxWidth < NARROW_BELOW,
                    onToggleFullscreen = onToggleFullscreen,
                    onOpenSettings = { settingsOpen = true },
                    extras = extras,
                    onStartOver = if (startOver) ({ player.seekTo(0) }) else null,
                    onEnterPip = pip?.onEnter?.takeIf { ui.hasPicture }
                )
            }
        }
        // With the controls showing, the button sits in their bottom row; without them, in the corner.
        if (startOver && !showChrome) {
            StartOverPill(onClick = { player.seekTo(0) }, modifier = Modifier.align(Alignment.BottomStart).padding(12.dp))
        }
        feedback?.let { GestureFeedback(it.text, Modifier.align(it.alignment).padding(horizontal = 32.dp)) }
    }
    if (settingsOpen && !isInPictureInPicture) {
        PlayerSettingsSheet(
            player = player,
            ui = ui,
            extras = extras,
            captionStyle = captionStyle,
            onDismiss = { settingsOpen = false }
        )
    }
}

private class Feedback(val text: String, val alignment: Alignment)

private const val FEEDBACK_MS = 900L

/** The rows of controls, with a little air: a caption stays between them while they show. */
private val TOP_BAR = 54.dp
private val TOP_BUTTON = 48.dp
private val SHORTEST_CHAPTER = 96.dp
private val BOTTOM_BAR = 100.dp

/** The same rows as they are drawn, without the empty edge of what is pressed in them. */
private val TOP_ICONS = 46.dp
private val BOTTOM_ICONS = 84.dp
private val TIGHT_BELOW = 220.dp
private val PLAY_BUTTON = 64.dp
private val SMALLEST_TIMES = 10.dp
private val COMPACT_BELOW = 368.dp
private val NARROW_BELOW = 560.dp

/** Clears "Start from beginning" in the corner while the controls are away. */
private val ABOVE_START_OVER = 56.dp

/** The narrowest phone's player width: captions keep their size down to it, and shrink with the small window below it. */
private val FULL_CAPTION_WIDTH = 360.dp
private const val MIN_CAPTION_SCALE = 0.4f

/** Tells [pip] where the player is in the app window: the small window grows out of it. */
private fun Modifier.reportBounds(pip: PlayerPictureInPicture?): Modifier = if (pip == null) {
    this
} else {
    onGloballyPositioned { place ->
        val at = place.positionInWindow().round()
        pip.onPlayerBounds(Rect(at.x, at.y, at.x + place.size.width, at.y + place.size.height))
    }
}

/** The chapter that starts, shown for a few seconds over the video's top corner. */
@Composable
private fun ChapterToast(chapters: List<Chapter>, positionMs: Long, modifier: Modifier) {
    if (chapters.isEmpty()) return
    val index = chapterIndexAt(chapters, positionMs)
    var shown by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(index) {
        shown = index
        delay(CHAPTER_TOAST_MS)
        shown = null
    }
    val chapter = shown?.let { chapters.getOrNull(it) } ?: return
    Text(
        chapter.title.resolve(currentLocale()),
        color = Color.White,
        style = MaterialTheme.typography.labelLarge,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.6f), MaterialTheme.shapes.small)
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .testTag("player-chapter-toast")
    )
}

private const val CHAPTER_TOAST_MS = 3_000L

/** The captions on screen, each with its Quran credit apart; [plain] keeps the credit a line of the caption. */
@Composable
private fun rememberCaptionCues(ui: PlayerUiState, plain: Boolean, credits: Boolean): List<CaptionCue> =
    remember(ui.cues, plain, credits) {
        ui.cues.mapNotNull { it.text }.map {
            // With `playerCredits` off the credit line is left out of the caption, as the website does.
            val split = splitQuranCredit(it.toString())
            val credit = when {
                !credits -> QuranCaptionCredit(split.text)
                plain -> QuranCaptionCredit(it.toString())
                else -> split
            }
            CaptionCue(credit, vowelMarkRuns(it))
        }
    }

/**
 * The Shorts player's picture with its captions: a tap pauses and plays. [captionRoom] is what the page's own words and
 * buttons take from the caption; [actions] are more things TalkBack offers on it (the next and the previous Short). [pip]
 * learns where the picture is; in the small window itself ([isInPictureInPicture]) only the video and its captions show.
 */
@OptIn(UnstableApi::class)
@Composable
fun ShortVideoSurface(
    player: Player,
    poster: String?,
    modifier: Modifier = Modifier,
    captionRoom: PaddingValues = PaddingValues(16.dp),
    credits: Boolean = true,
    actions: List<CustomAccessibilityAction> = emptyList(),
    pip: PlayerPictureInPicture? = null,
    isInPictureInPicture: Boolean = false
) {
    val ui = rememberPlayerUiState(player)
    val captionStyle = rememberCaptionStyleState()
    // While it still loads it is on its way to play, and a tap stops that as well
    val plays = ui.isPlaying || player.playWhenReady
    val label = stringResource(if (plays) R.string.aun_player_pause else R.string.aun_player_play)
    BoxWithConstraints(
        modifier
            .reportBounds(pip)
            .background(Color.Black)
            .clickable(interactionSource = null, indication = null, onClickLabel = label, role = Role.Button) {
                if (player.playWhenReady) player.pause() else player.play()
            }
            .semantics { customActions = actions }
            .testTag("short-video"),
        contentAlignment = Alignment.Center
    ) {
        ContentFrame(player = remember(player) { net.alummahnow.player.LateSurface(player) }, modifier = Modifier.fillMaxSize(), shutter = { Shutter(poster) })
        if (!plays && !ui.hasError && !isInPictureInPicture) {
            Icon(
                Icons.Filled.PlayArrow,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(PLAY_BUTTON).background(Color.Black.copy(alpha = 0.5f), CircleShape).padding(12.dp)
            )
        }
        val cues = rememberCaptionCues(ui, plain = isInPictureInPicture, credits = credits)
        val density = LocalDensity.current
        val scale = if (isInPictureInPicture) (maxWidth / FULL_CAPTION_WIDTH).coerceIn(MIN_CAPTION_SCALE, 1f) else 1f
        CompositionLocalProvider(LocalDensity provides Density(density.density * scale, density.fontScale)) {
            CueOverlay(
                cues = cues,
                linkCredits = cues.any { it.credit.credited },
                modifier = Modifier.align(Alignment.BottomCenter).padding(captionRoom),
                bottomPadding = 0.dp,
                sidePadding = 0.dp,
                maxHeight = null,
                onOpenCredit = ::openQuranCredit,
                style = captionStyle.style
            )
        }
    }
}

/** The captions button's state: [isOn], and [toggle] for on and off. */
class CaptionsSwitch internal constructor(val isOn: Boolean, val toggle: () -> Unit)

/** The captions of what plays, on or off, the last ones chosen again; null when the video has none. */
@Composable
fun rememberCaptionsSwitch(player: Player, ui: PlayerUiState = rememberPlayerUiState(player)): CaptionsSwitch? {
    val shown = TrackOptions.selectedSubtitle(ui.params, ui.tracks).takeIf { it.language != null }
    var last by remember(player) { mutableStateOf<SubtitleOption?>(null) }
    LaunchedEffect(shown) { if (shown != null) last = shown }
    if (TrackOptions.subtitles(ui.tracks).size <= 1) return null
    return CaptionsSwitch(shown != null) {
        player.trackSelectionParameters = TrackOptions.toggleSubtitle(player.trackSelectionParameters, ui.tracks, last)
    }
}

@Composable
private fun Shutter(poster: String?) {
    androidx.compose.runtime.DisposableEffect(Unit) {
        net.alummahnow.player.BlackTest.isCovered = true
        onDispose { net.alummahnow.player.BlackTest.isCovered = false }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        VideoPoster(poster, Modifier.fillMaxSize(), hasBackdrop = false)
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun Chrome(
    player: Player,
    ui: PlayerUiState,
    isFullscreen: Boolean,
    showCast: Boolean,
    compactTransport: Boolean,
    narrow: Boolean,
    onToggleFullscreen: () -> Unit,
    onOpenSettings: () -> Unit,
    extras: PlayerExtras,
    onStartOver: (() -> Unit)?,
    onEnterPip: (() -> Unit)?
) {
    val locale = currentLocale()
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent, Color.Black.copy(alpha = 0.65f)))
            )
    ) {
        Row(Modifier.align(Alignment.TopEnd).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            extras.autoplay?.let { AutoplaySwitch(it) }
            if (showCast) {
                MediaRouteButton(modifier = Modifier.size(48.dp), state = rememberMediaRouteButtonState())
            }
            onEnterPip?.let { enter ->
                IconButton(onClick = enter, modifier = Modifier.size(48.dp).testTag("player-pip")) {
                    Icon(Icons.Filled.PictureInPictureAlt, contentDescription = stringResource(R.string.aun_player_pip), tint = Color.White)
                }
            }
            CaptionsButton(player, ui)
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.aun_player_settings), tint = Color.White)
            }
        }
        if (!compactTransport) {
            TransportButtons(player, ui, Modifier.align(Alignment.Center))
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 12.dp)) {
            val chapters = extras.chapters
            SeekBar(
                positionMs = ui.positionMs,
                bufferedMs = ui.bufferedMs,
                durationMs = ui.durationMs,
                onSeek = { player.seekTo(it) },
                contentDescription = stringResource(R.string.aun_player_seek),
                markers = remember(chapters, ui.durationMs) {
                    if (ui.durationMs <= 0) emptyList() else chapters.map { (it.startSeconds * MS_PER_SECOND / ui.durationMs).toFloat() }
                },
                tooltip = { at ->
                    val time = AunFormat.timecode(at, locale)
                    val chapter = chapterIndexAt(chapters, at)?.let { chapters[it].title.resolve(locale) }
                    AunFormat.joinMeta(listOf(time, chapter), locale)
                }
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (compactTransport) {
                    TransportButtons(player, ui, compact = true)
                }
                extras.onNext?.let { next ->
                    IconButton(onClick = next, modifier = Modifier.testTag("player-next")) {
                        Icon(
                            Icons.Filled.SkipNext,
                            contentDescription = stringResource(R.string.aun_player_next),
                            tint = Color.White,
                            modifier = Modifier.graphicsLayer { if (locale.isRtl()) scaleX = -1f }
                        )
                    }
                }
                // Beside play and skip a phone held upright has no room for the words "Start from beginning": the icon
                // stands for them, and for the times, for the short while it is there.
                val crowded = compactTransport && narrow && onStartOver != null
                if (crowded) {
                    Spacer(Modifier.weight(1f))
                } else {
                    // On two lines where play and skip leave little room, and never taller than the row: it would lift the timeline.
                    val times = MaterialTheme.typography.labelSmall
                    val smallest = with(LocalDensity.current) { SMALLEST_TIMES.toSp() }
                    Text(
                        "${durationLabel(ui.positionMs / 1000)} / ${durationLabel(ui.durationMs / 1000)}",
                        color = Color.White,
                        style = times,
                        autoSize = if (compactTransport) FitText(smallest, times.fontSize) else null,
                        modifier = Modifier.weight(1f).heightIn(max = 48.dp)
                    )
                }
                onStartOver?.let { startOver ->
                    if (crowded) {
                        IconButton(onClick = startOver, modifier = Modifier.testTag("player-start-over")) {
                            Icon(
                                Icons.Filled.Replay,
                                contentDescription = stringResource(R.string.aun_player_start_over),
                                tint = Color.White
                            )
                        }
                    } else {
                        StartOverPill(onClick = startOver, modifier = Modifier.padding(horizontal = 4.dp))
                    }
                }
                IconButton(onClick = onToggleFullscreen) {
                    Icon(
                        if (isFullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                        contentDescription = stringResource(
                            if (isFullscreen) R.string.aun_player_exit_fullscreen else R.string.aun_player_fullscreen
                        ),
                        tint = Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun TransportButtons(player: Player, ui: PlayerUiState, modifier: Modifier = Modifier, compact: Boolean = false) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 32.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { player.seekBack() }) {
                SkipIcon(
                    forward = false,
                    contentDescription = aunString(R.string.aun_player_back10, SeekGestures.SKIP_MS / 1000),
                    tint = Color.White,
                    size = if (compact) 24.dp else 36.dp
                )
            }
            IconButton(
                onClick = { if (ui.isPlaying) player.pause() else player.play() },
                modifier = Modifier.size(if (compact) 48.dp else PLAY_BUTTON)
            ) {
                Icon(
                    if (ui.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = stringResource(if (ui.isPlaying) R.string.aun_player_pause else R.string.aun_player_play),
                    tint = siteLantern,
                    modifier = Modifier.size(if (compact) 32.dp else 56.dp)
                )
            }
            IconButton(onClick = { player.seekForward() }) {
                SkipIcon(
                    forward = true,
                    contentDescription = aunString(R.string.aun_player_forward10, SeekGestures.SKIP_MS / 1000),
                    tint = Color.White,
                    size = if (compact) 24.dp else 36.dp
                )
            }
        }
    }
}

/** The website's captions button: on and off, the last captions chosen again; absent when the video has none. */
@Composable
private fun CaptionsButton(player: Player, ui: PlayerUiState) {
    val captions = rememberCaptionsSwitch(player, ui) ?: return
    val on = captions.isOn
    val label = stringResource(R.string.aun_player_subtitles)
    val state = stringResource(if (on) R.string.aun_player_subtitles_on else R.string.aun_player_subtitles_off)
    val lantern = siteLantern
    IconToggleButton(
        checked = on,
        onCheckedChange = { captions.toggle() },
        modifier = Modifier.testTag("player-captions").semantics { stateDescription = state }
    ) {
        Icon(
            Icons.Outlined.ClosedCaption,
            contentDescription = label,
            tint = if (on) lantern else Color.White,
            // On also has a line under it: the colour alone would not tell everyone.
            modifier = Modifier.drawBehind {
                if (!on) return@drawBehind
                val line = 2.dp.toPx()
                drawRoundRect(
                    lantern,
                    topLeft = Offset(3.dp.toPx(), size.height + 1.dp.toPx()),
                    size = Size(size.width - 6.dp.toPx(), line),
                    cornerRadius = CornerRadius(line / 2)
                )
            }
        )
    }
}

/** The website's Autoplay switch: on by default, saved for the account. */
@Composable
private fun AutoplaySwitch(toggle: AutoplayToggle) {
    val label = stringResource(if (toggle.on) R.string.aun_player_autoplay_on else R.string.aun_player_autoplay_off)
    Switch(
        checked = toggle.on,
        onCheckedChange = toggle.onChange,
        thumbContent = {
            Icon(
                if (toggle.on) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                contentDescription = null,
                modifier = Modifier.size(SwitchDefaults.IconSize)
            )
        },
        colors = SwitchDefaults.colors(
            checkedTrackColor = Color.White.copy(alpha = 0.45f),
            checkedThumbColor = Color.White,
            checkedIconColor = Color.Black,
            uncheckedTrackColor = Color.White.copy(alpha = 0.18f),
            uncheckedThumbColor = Color.White.copy(alpha = 0.8f),
            uncheckedBorderColor = Color.Transparent
        ),
        modifier = Modifier
            .scale(0.75f)
            .testTag("player-autoplay")
            .semantics {
                contentDescription = label
                stateDescription = label
            }
    )
}

private fun java.util.Locale.isRtl(): Boolean =
    android.text.TextUtils.getLayoutDirectionFromLocale(this) == android.view.View.LAYOUT_DIRECTION_RTL

internal val InactiveSeekTrack = Color(0xFF858585)
