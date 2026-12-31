package net.alummahnow.player

import androidx.annotation.OptIn
import androidx.media3.common.DeviceInfo
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession

/** The place in a stream is gone from it (paused for long, or no network for a while): on from its newest moment. */
internal class BackToLive(private val player: Player) : Player.Listener {
    override fun onPlayerError(error: PlaybackException) {
        if (error.errorCode != PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) return
        player.seekToDefaultPosition()
        player.prepare()
    }
}

/**
 * The app was swiped away while the TV played, and now the cast ends. The phone takes the video over, with nobody there
 * to see it: it must not be heard, and [onEnd] ends the service. An open app has a controller of its own connected and
 * decides itself.
 */
@OptIn(UnstableApi::class)
internal class CastEndsUnseen(
    private val session: MediaSession,
    private val ownPackage: String,
    private val onEnd: () -> Unit
) : Player.Listener {
    private var wasCasting = false

    override fun onDeviceInfoChanged(deviceInfo: DeviceInfo) {
        val isCasting = deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE
        val hasEnded = wasCasting && !isCasting
        wasCasting = isCasting
        if (!hasEnded || isAppOpen()) return
        val player = session.player
        player.pause()
        player.stop()
        player.clearMediaItems()
        onEnd()
    }

    private fun isAppOpen() =
        session.connectedControllers.any { it.packageName == ownPackage && !session.isMediaNotificationController(it) }
}
