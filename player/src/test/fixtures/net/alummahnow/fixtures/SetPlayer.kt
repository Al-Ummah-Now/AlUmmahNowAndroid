package net.alummahnow.fixtures

import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/** A player with one video, in the state it is set to. */
@OptIn(UnstableApi::class)
internal class SetPlayer : SimpleBasePlayer(Looper.getMainLooper()) {
    private var wanted = true
    private var state = STATE_READY
    private var suppression = PLAYBACK_SUPPRESSION_REASON_NONE
    private var error: PlaybackException? = null
    private var isCasting = false
    private var item: MediaItem? = MediaItem.Builder().setMediaId("video").build()

    /** Sent to the newest moment of the stream. */
    var atLiveEdge = false
        private set

    fun set(
        wanted: Boolean = true,
        state: Int = STATE_READY,
        suppression: Int = PLAYBACK_SUPPRESSION_REASON_NONE,
        errorCode: Int? = null,
        isCasting: Boolean = false
    ) {
        this.wanted = wanted
        this.state = state
        this.suppression = suppression
        error = errorCode?.let { PlaybackException("fixture", null, it) }
        this.isCasting = isCasting
        invalidateState()
    }

    override fun getState(): State = State.Builder()
        .setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
        .setPlaylist(listOfNotNull(item).map { MediaItemData.Builder(it.mediaId).setMediaItem(it).build() })
        .setPlayWhenReady(wanted, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        .setPlaybackState(if (item == null && state != STATE_IDLE) STATE_ENDED else state)
        .setPlaybackSuppressionReason(suppression)
        .setPlayerError(error)
        .setDeviceInfo(DeviceInfo.Builder(if (isCasting) DeviceInfo.PLAYBACK_TYPE_REMOTE else DeviceInfo.PLAYBACK_TYPE_LOCAL).build())
        .build()

    override fun handleSetPlayWhenReady(playWhenReady: Boolean) = done { wanted = playWhenReady }
    override fun handlePrepare() = done {
        state = STATE_BUFFERING
        error = null
    }
    override fun handleStop() = done { state = STATE_IDLE }
    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int) = done { atLiveEdge = positionMs == C.TIME_UNSET }
    override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int) = done { item = null }
    override fun handleRelease() = done()

    private fun done(change: () -> Unit = {}): ListenableFuture<*> {
        change()
        return Futures.immediateVoidFuture()
    }
}
