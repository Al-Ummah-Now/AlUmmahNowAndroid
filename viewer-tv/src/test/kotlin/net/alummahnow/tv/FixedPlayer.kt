package net.alummahnow.tv

import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/** A paused player at [positionMs] of a [durationMs] video, for the TV controls' tests and frames. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class FixedPlayer(private val positionMs: Long, private val durationMs: Long) : SimpleBasePlayer(Looper.getMainLooper()) {
    override fun getState(): State = State.Builder()
        .setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
        .setPlaylist(
            listOf(
                MediaItemData.Builder("fixture")
                    .setMediaItem(MediaItem.fromUri("https://example.test/v.m3u8"))
                    .setDurationUs(durationMs * 1_000)
                    .build()
            )
        )
        .setContentPositionMs(positionMs)
        .setPlaybackState(Player.STATE_READY)
        .setPlayWhenReady(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        .build()

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> = Futures.immediateVoidFuture()
}
