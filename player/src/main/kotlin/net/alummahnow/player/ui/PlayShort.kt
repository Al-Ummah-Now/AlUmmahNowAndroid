package net.alummahnow.player.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.DeviceInfo
import androidx.media3.common.Player
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.design.format.currentLocale
import net.alummahnow.player.MediaItems
import net.alummahnow.player.TrackOptions

/**
 * Plays [clip] over and over, from its start or, back from another page, from where it was left ([takeStart]), while it is
 * on screen; it waits while the app is in the background, and with [goesOn] plays again after it.
 */
@Composable
fun PlayShort(player: Player, clip: VideoDetail?, takeStart: (String) -> Long? = { null }, goesOn: Boolean = true) {
    val locale = currentLocale()
    LaunchedEffect(player, clip) {
        if (clip == null) return@LaunchedEffect
        val startMs = takeStart(clip.id)
        if (player.currentMediaItem?.mediaId != clip.id || player.playerError != null) {
            player.trackSelectionParameters = TrackOptions.forNewVideo(player.trackSelectionParameters)
            player.setMediaItem(MediaItems.playable(clip, locale), startMs ?: 0)
            player.prepare()
        }
        player.repeatMode = Player.REPEAT_MODE_ONE
        player.playWhenReady = true
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(player, clip?.id, lifecycle) {
        fun isPlayingThis() = clip != null && player.currentMediaItem?.mediaId == clip.id
        var plays = false
        val observer = LifecycleEventObserver { _, event ->
            // On a Chromecast it goes on: the picture is not on this device
            val isHere = player.deviceInfo.playbackType != DeviceInfo.PLAYBACK_TYPE_REMOTE
            if (event == Lifecycle.Event.ON_STOP && isHere && isPlayingThis()) {
                plays = goesOn && player.playWhenReady
                player.pause()
            }
            if (event == Lifecycle.Event.ON_START && plays && isPlayingThis()) {
                plays = false
                player.play()
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (isPlayingThis()) player.pause()
            // Also when the page's video was cleared as it was left: nothing after it repeats
            if (clip != null) player.repeatMode = Player.REPEAT_MODE_OFF
        }
    }
}
