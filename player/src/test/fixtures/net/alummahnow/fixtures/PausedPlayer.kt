package net.alummahnow.fixtures

import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * A player that is ready and paused at [positionMs] of a [durationMs] video: what a screen looks like once the stream
 * has loaded and before (or after) someone presses play. Screenshot tests hand it to the real player UI, so the frames
 * show its settled controls (play button, seek bar, times) instead of a connecting loader. It never loads or plays
 * anything: setting a new item or preparing keeps the same paused state.
 */
@OptIn(UnstableApi::class)
internal class PausedPlayer(
    mediaId: String,
    durationMs: Long,
    private val positionMs: Long = 0,
    private val bufferedMs: Long = positionMs,
    /** The video has played to its end: the watch page shows its end screen. */
    private var ended: Boolean = false,
    /** Playback failed: the player shows its error screen. */
    private var failed: Boolean = false,
    /** The renditions, audio and caption tracks the stream offers (the settings sheet lists them). */
    tracks: Tracks = Tracks.EMPTY,
    /** The rendition playing now (Quality shows "Auto (720p)" for a 720-line one); unknown by default. */
    private val videoSize: VideoSize = VideoSize.UNKNOWN,
    /** The video plays on a Chromecast: this device draws no picture. */
    private val casting: Boolean = false,
    /** A stream on air. */
    live: Boolean = false,
    private val errorCode: Int = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    /** It plays until it is paused (still at [positionMs]), and says it plays whatever it was given last: the Shorts player's frames. */
    private val plays: Boolean = false
) :
    SimpleBasePlayer(Looper.getMainLooper()) {
    var lastSeekMs: Long? = null
        private set

    var playPauseRequests = 0
        private set

    /** One that [plays] can be paused. */
    private var wanted = plays

    private var cueGroup = CueGroup.EMPTY_TIME_ZERO

    /** Plays to the end now: what the end screen sees when a video finishes. */
    fun end() {
        ended = true
        invalidateState()
    }

    /** The addresses it was given, in order. */
    val loaded = mutableListOf<String>()

    /** And where each was to start. */
    val startsMs = mutableListOf<Long>()

    /** What it plays stops with an error; the next item starts well. */
    fun fail() {
        failed = true
        invalidateState()
    }

    fun showCaption(text: String?) = showCues(if (text == null) emptyList() else listOf(Cue.Builder().setText(text).build()))

    fun showCues(cues: List<Cue>) {
        cueGroup = CueGroup(cues, 0)
        invalidateState()
    }

    private var selection = TrackSelectionParameters.DEFAULT

    private var item = MediaItemData.Builder(mediaId)
        .setMediaItem(MediaItem.Builder().setMediaId(mediaId).build())
        .setDurationUs(durationMs * US_PER_MS)
        .setIsSeekable(true)
        .setTracks(tracks)
        .apply { if (live) setIsDynamic(true).setLiveConfiguration(MediaItem.LiveConfiguration.UNSET) }
        .build()

    override fun getState(): State = State.Builder()
        .setAvailableCommands(
            Player.Commands.Builder()
                .addAll(
                    COMMAND_PLAY_PAUSE,
                    COMMAND_PREPARE,
                    COMMAND_GET_CURRENT_MEDIA_ITEM,
                    COMMAND_GET_TIMELINE,
                    COMMAND_GET_METADATA,
                    COMMAND_SET_MEDIA_ITEM,
                    COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                    COMMAND_SEEK_TO_DEFAULT_POSITION,
                    COMMAND_SEEK_BACK,
                    COMMAND_SEEK_FORWARD,
                    COMMAND_GET_TRACKS,
                    COMMAND_GET_TEXT,
                    COMMAND_SET_TRACK_SELECTION_PARAMETERS,
                    COMMAND_SET_SPEED_AND_PITCH,
                    COMMAND_RELEASE
                )
                .build()
        )
        .setCurrentCues(cueGroup)
        .setTrackSelectionParameters(selection)
        .setVideoSize(videoSize)
        .setDeviceInfo(
            DeviceInfo.Builder(if (casting) DeviceInfo.PLAYBACK_TYPE_REMOTE else DeviceInfo.PLAYBACK_TYPE_LOCAL).build()
        )
        .setPlaylist(listOf(item))
        .setCurrentMediaItemIndex(0)
        .setPlaybackState(
            if (ended) {
                STATE_ENDED
            } else if (failed) {
                STATE_IDLE
            } else {
                STATE_READY
            }
        )
        .setPlayerError(if (failed) PlaybackException("fixture", null, errorCode) else null)
        .setPlayWhenReady(wanted, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        .setContentPositionMs(positionMs)
        .setContentBufferedPositionMs { bufferedMs }
        .build()

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        playPauseRequests++
        if (plays) wanted = playWhenReady
        return done()
    }

    override fun handlePrepare(): ListenableFuture<*> = done()

    override fun handleSetMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> {
        mediaItems.mapNotNullTo(loaded) { it.localConfiguration?.uri?.toString() }
        startsMs += startPositionMs
        failed = false
        if (plays) mediaItems.firstOrNull()?.let { item = item.buildUpon().setUid(it.mediaId).setMediaItem(it).build() }
        return done()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        lastSeekMs = positionMs
        return done()
    }

    override fun handleSetPlaybackParameters(playbackParameters: PlaybackParameters): ListenableFuture<*> = done()

    override fun handleRelease(): ListenableFuture<*> = done()

    override fun handleSetTrackSelectionParameters(
        trackSelectionParameters: TrackSelectionParameters
    ): ListenableFuture<*> {
        selection = trackSelectionParameters
        return done()
    }

    private fun done(): ListenableFuture<*> = Futures.immediateVoidFuture()

    private companion object {
        const val US_PER_MS = 1_000L
    }
}
