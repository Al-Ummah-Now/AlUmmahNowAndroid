package net.alummahnow.admin.media

import android.content.Context
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.state.rememberProgressStateWithTickInterval
import net.alummahnow.admin.R
import net.alummahnow.admin.ui.Labels
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.admin.ReviewStream
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.player.SeekGestures
import net.alummahnow.player.ui.SkipIcon

private val SPEEDS = listOf(1f, 1.5f, 2f, 3f)

/**
 * Makes the review player: [PrivateMedia.newPlayer] in the app. Screenshot tests provide a paused player instead, as
 * Robolectric cannot stream.
 */
val LocalReviewPlayerFactory = staticCompositionLocalOf<(Context, StaffToken?) -> Player> { PrivateMedia::newPlayer }

/** A place in the video to go to; a new one each time, so that the same moment can be asked for twice. */
class PlayAt(val ms: Long)

/** Where the player on the page is now; null while there is none. */
class PlayerPosition {
    internal var read: (() -> Long)? = null
    val ms: Long? get() = read?.invoke()
}

/**
 * The review player: streams the first of [urls] that plays (short-lived, signed, held only by this composable) through [PrivateMedia]. The
 * player is released when the item closes; nothing is cached or downloaded. [poster] (the first frame, decoded in
 * memory) shows until the video draws its first frame. A new [playAt] plays from there; [onFailed] is told when it cannot play;
 * [position] says where it is.
 */
@OptIn(UnstableApi::class)
@Composable
fun PrivateVideoPlayer(
    urls: List<String>,
    modifier: Modifier = Modifier,
    poster: ImageBitmap? = null,
    playAt: PlayAt? = null,
    position: PlayerPosition? = null,
    onFailed: () -> Unit = {}
) {
    val player = rememberPrivatePlayer(urls, playAt, position, onFailed)
    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
            ContentFrame(player = player, modifier = Modifier.fillMaxSize(), shutter = {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    if (poster != null) {
                        Image(poster, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                }
            })
        }
        PlayerButtons(player)
    }
}

/** The player of one item: its copies are tried in order, and it is released with the page. */
@Composable
private fun rememberPrivatePlayer(
    urls: List<String>,
    playAt: PlayAt?,
    position: PlayerPosition?,
    onFailed: () -> Unit,
    token: StaffToken? = null
): Player {
    val context = LocalContext.current
    val factory = LocalReviewPlayerFactory.current
    val left = remember(urls) { ArrayDeque(urls) }
    val player = remember(urls) {
        factory(context, token).apply {
            setMediaItem(MediaItem.fromUri(left.removeFirst()))
            prepare()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    val failed by rememberUpdatedState(onFailed)
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                AunLog.w("admin", "the video stopped", "code" to error.errorCodeName)
                val next = left.removeFirstOrNull() ?: return failed()
                // Another copy of the same video goes on from the same moment.
                player.setMediaItem(MediaItem.fromUri(next), player.currentPosition)
                player.prepare()
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    DisposableEffect(player, position) {
        position?.read = { player.currentPosition }
        onDispose { position?.read = null }
    }
    LaunchedEffect(player, playAt) {
        if (playAt != null) {
            player.seekTo(playAt.ms)
            player.play()
        }
    }
    return player
}

@Composable
private fun PlayerButtons(player: Player) {
    var playing by remember(player) { mutableStateOf(player.isPlaying) }
    var speed by remember(player) { mutableFloatStateOf(1f) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(player, speed) { player.setPlaybackSpeed(speed) }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = { player.seekTo((player.currentPosition - SeekGestures.SKIP_MS).coerceAtLeast(0)) }) {
            SkipIcon(forward = false, contentDescription = aunString(R.string.player_back_10, SeekGestures.SKIP_MS / 1000))
        }
        IconButton(onClick = { if (player.isPlaying) player.pause() else player.play() }) {
            Icon(
                if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = stringResource(if (playing) R.string.player_pause else R.string.player_play)
            )
        }
        IconButton(onClick = { player.seekTo(player.currentPosition + SeekGestures.SKIP_MS) }) {
            SkipIcon(forward = true, contentDescription = aunString(R.string.player_forward_10, SeekGestures.SKIP_MS / 1000))
        }
        TextButton(onClick = { speed = SPEEDS[(SPEEDS.indexOf(speed) + 1) % SPEEDS.size] }) {
            Text(
                aunString(R.string.player_speed, AunFormat.number(speed.toDouble(), currentLocale(), maxFraction = 2)),
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

/** An audio track in the same private player: no picture, so its place is a line to drag. */
@OptIn(UnstableApi::class)
@Composable
fun PrivateAudioPlayer(stream: ReviewStream, playAt: PlayAt? = null, position: PlayerPosition? = null) {
    var hasFailed by remember(stream) { mutableStateOf(false) }
    if (hasFailed) {
        Text(stringResource(R.string.audio_failed))
        FanousButton(stringResource(R.string.retry), { hasFailed = false })
        return
    }
    val player = rememberPrivatePlayer(stream.urls, playAt, position, onFailed = { hasFailed = true }, token = stream.token)
    val place = rememberProgressStateWithTickInterval(player, TICK_MS)
    val length = place.durationMs.coerceAtLeast(0)
    Column(Modifier.fillMaxWidth().testTag("audio-player")) {
        var dragged by remember(player) { mutableStateOf<Float?>(null) }
        val at = dragged ?: if (length > 0) place.currentPositionMs.toFloat() / length else 0f
        val name = stringResource(R.string.audio_track)
        Slider(
            value = at.coerceIn(0f, 1f),
            onValueChange = { dragged = it },
            modifier = Modifier.semantics { contentDescription = name },
            enabled = length > 0,
            onValueChangeFinished = {
                dragged?.let { player.seekTo((it * length).toLong()) }
                dragged = null
            }
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            for (ms in listOf((at * length).toLong(), length)) Text(Labels.position(ms), style = MaterialTheme.typography.labelSmall)
        }
        PlayerButtons(player)
    }
}

private const val TICK_MS = 500L
