package net.alummahnow.admin.board

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import net.alummahnow.admin.R
import net.alummahnow.admin.media.PlayAt
import net.alummahnow.admin.media.PrivateMedia
import net.alummahnow.admin.media.PrivateVideoPlayer
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.design.components.FanousCardShape
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.durationLabel

private const val MILLIS = 1000L

/** The video of the open item. Its copies' addresses are asked for when somebody opens it, and go with the page. */
@Stable
class DecisionVideo(private val addresses: suspend () -> List<String>) {
    enum class State { CLOSED, OPENING, OPEN, NOTHING, FAILED }

    var state by mutableStateOf(State.CLOSED)
        private set
    var urls: List<String> = emptyList()
        private set
    var playAt by mutableStateOf<PlayAt?>(null)
        private set

    /** Plays from [seconds]; a video that is open already only moves. */
    suspend fun open(seconds: Long = 0) {
        playAt = PlayAt(seconds * MILLIS)
        if (state == State.OPEN || state == State.OPENING) return
        state = State.OPENING
        val found = runCatching { addresses() }
        // Closed while the answer was on its way.
        if (state != State.OPENING) return
        urls = found.getOrDefault(emptyList())
        val error = found.exceptionOrNull()
        state = when {
            error != null -> State.FAILED
            urls.isEmpty() -> State.NOTHING
            else -> State.OPEN
        }
        if (error is CancellationException) {
            close()
            throw error
        }
        if (error != null) AunLog.w("admin", "no address for the item's video", "type" to error.javaClass.simpleName)
    }

    /** Back to the covered picture, with nothing of the video left. */
    fun close() {
        urls = emptyList()
        playAt = null
        state = State.CLOSED
    }

    fun fail() {
        close()
        state = State.FAILED
    }
}

/** The picture, covered, until somebody opens the video; then the private player in its place. */
@Composable
internal fun DecisionVideoBox(video: DecisionVideo, picture: String?, load: suspend (String) -> ByteArray?, onOpen: () -> Unit) {
    if (video.state == DecisionVideo.State.OPEN) {
        // Its picture, uncovered now, until the video draws.
        val poster by produceState<ImageBitmap?>(null, picture) {
            value = picture?.let { load(it) }?.let { PrivateMedia.decode(it, blurred = false) }?.asImageBitmap()
        }
        PrivateVideoPlayer(
            video.urls,
            Modifier.clip(FanousCardShape).testTag("decision-player"),
            poster = poster,
            playAt = video.playAt,
            onFailed = video::fail
        )
        return
    }
    val (icon, words) = when (video.state) {
        DecisionVideo.State.NOTHING -> Icons.Outlined.VideocamOff to R.string.no_stream
        DecisionVideo.State.FAILED -> Icons.Outlined.Refresh to R.string.board_video_failed
        else -> Icons.Filled.PlayArrow to R.string.board_video_watch
    }
    val label = stringResource(words)
    val canOpen = video.state == DecisionVideo.State.CLOSED || video.state == DecisionVideo.State.FAILED
    CoveredStill(picture, load, isShown = false, label, Modifier.testTag("decision-video"), onClick = onOpen.takeIf { canOpen }) {
        if (video.state == DecisionVideo.State.OPENING) {
            CircularProgressIndicator(Modifier.size(30.dp))
        } else {
            Icon(icon, contentDescription = null, tint = gold, modifier = Modifier.size(30.dp))
            Text(label, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** A moment of the video: takes the player there. */
@Composable
internal fun PlayFrom(seconds: Long, onPlay: (Long) -> Unit) {
    TextButton({ onPlay(seconds) }, Modifier.testTag("play-from-$seconds")) {
        Icon(Icons.Outlined.PlayCircle, contentDescription = null, modifier = Modifier.size(20.dp))
        Text(aunString(R.string.board_video_play_at, durationLabel(seconds)), Modifier.padding(start = ButtonDefaults.IconSpacing))
    }
}
