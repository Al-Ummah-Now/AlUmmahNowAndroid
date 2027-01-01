package net.alummahnow.player.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import kotlinx.coroutines.delay
import net.alummahnow.player.PictureInPictureRules

/** Snapshot of the player that the Compose chrome renders. Updated from listener callbacks + a 500 ms ticker. */
class PlayerUiState internal constructor(private val player: Player) {
    var isPlaying by mutableStateOf(player.isPlaying)
        internal set

    /** It plays, or goes on by itself once it has loaded: false only where someone paused it. */
    var playWhenReady by mutableStateOf(player.playWhenReady)
        internal set
    var isBuffering by mutableStateOf(player.playbackState == Player.STATE_BUFFERING)
        internal set
    var positionMs by mutableStateOf(player.currentPosition)
        internal set
    var durationMs by mutableStateOf(player.duration.coerceAtLeast(0))
        internal set
    var bufferedMs by mutableStateOf(player.bufferedPosition)
        internal set
    var speed by mutableStateOf(player.playbackParameters.speed)
        internal set
    var tracks by mutableStateOf(player.currentTracks)
        internal set
    var params by mutableStateOf(player.trackSelectionParameters)
        internal set
    var cues by mutableStateOf<List<Cue>>(if (player.isCommandAvailable(Player.COMMAND_GET_TEXT)) player.currentCues.cues else emptyList())
        internal set
    var hasError by mutableStateOf(player.playerError != null)
        internal set

    /** The video that [hasError] is about. The player shows the last one for a moment after the page has gone on to the next. */
    var failedId by mutableStateOf(player.failedItem())
        internal set
    var hasEnded by mutableStateOf(player.playbackState == Player.STATE_ENDED)
        internal set

    /** The height of the rendition playing now (the Quality row's "Auto (720p)"), or null before the first frame. */
    var playingHeight by mutableStateOf(player.videoSize.height.takeIf { it > 0 })
        internal set

    /** A picture is drawn on this device, so the small window has something to show. */
    var hasPicture by mutableStateOf(PictureInPictureRules.hasPicture(player))
        internal set

    internal fun refresh() {
        isPlaying = player.isPlaying
        playWhenReady = player.playWhenReady
        isBuffering = player.playbackState == Player.STATE_BUFFERING
        positionMs = player.currentPosition
        durationMs = player.duration.coerceAtLeast(0)
        bufferedMs = player.bufferedPosition
        speed = player.playbackParameters.speed
        params = player.trackSelectionParameters
        hasError = player.playerError != null
        failedId = player.failedItem()
        hasEnded = player.playbackState == Player.STATE_ENDED
        playingHeight = player.videoSize.height.takeIf { it > 0 }
        hasPicture = PictureInPictureRules.hasPicture(player)
    }

    internal val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = refresh()
        override fun onTracksChanged(tracks: Tracks) {
            this@PlayerUiState.tracks = tracks
        }
        override fun onCues(cueGroup: CueGroup) {
            cues = cueGroup.cues
        }
    }
}

private fun Player.failedItem(): String? = currentMediaItem?.mediaId?.takeIf { playerError != null }

@Composable
fun rememberPlayerUiState(player: Player): PlayerUiState {
    val state = remember(player) { PlayerUiState(player) }
    DisposableEffect(player) {
        player.addListener(state.listener)
        state.refresh()
        state.tracks = player.currentTracks
        onDispose { player.removeListener(state.listener) }
    }
    LaunchedEffect(player) {
        while (true) {
            state.refresh()
            delay(500)
        }
    }
    return state
}
