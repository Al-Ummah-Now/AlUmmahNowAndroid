package net.alummahnow.player.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.DeviceInfo
import androidx.media3.common.Player
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.design.format.currentLocale
import net.alummahnow.player.MediaItems
import net.alummahnow.player.TrackOptions

/** Where a Short starts, and whether it plays there: one that was paused when it was left stays paused. */
class ShortPlace(val startMs: Long, val plays: Boolean = true)

/**
 * Plays [clip] over and over, from its start or, back from another page, as it was left ([takePlace]), while it is on
 * screen; it waits while the app is in the background, and with [goesOn] plays again after it. In the small window
 * ([isInWindow]) it goes on: that window stops the player itself when it is closed. A Short the viewer paused stays paused
 * when the activity is made anew (another language or text size), and when it gets a new address.
 */
@Composable
fun PlayShort(
    player: Player,
    clip: VideoDetail?,
    takePlace: (String) -> ShortPlace? = { null },
    goesOn: Boolean = true,
    isInWindow: () -> Boolean = { false }
) {
    val locale = currentLocale()
    var pausedId by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(player, clip) {
        if (clip == null) return@LaunchedEffect
        val place = takePlace(clip.id)
        val plays = place?.plays ?: (pausedId != clip.id)
        pausedId = null
        val isNew = player.currentMediaItem?.mediaId != clip.id
        if (isNew || player.playerError != null) {
            // With a new address it goes on from where the old one stopped
            val startMs = place?.startMs ?: if (isNew) 0 else player.currentPosition
            player.trackSelectionParameters = TrackOptions.forNewVideo(player.trackSelectionParameters)
            player.setMediaItem(MediaItems.playable(clip, locale), startMs)
            player.prepare()
        }
        player.repeatMode = Player.REPEAT_MODE_ONE
        player.playWhenReady = plays
    }
    val inWindow by rememberUpdatedState(isInWindow)
    // The app's, not the page's: a page that another one covers is stopped before it is noted whether its Short played
    val lifecycle = (LocalActivity.current as? LifecycleOwner ?: LocalLifecycleOwner.current).lifecycle
    DisposableEffect(player, clip?.id, lifecycle) {
        fun isPlayingThis() = clip != null && player.currentMediaItem?.mediaId == clip.id
        var plays = false
        val observer = LifecycleEventObserver { _, event ->
            // On a Chromecast it goes on: the picture is not on this device
            val isHere = player.deviceInfo.playbackType != DeviceInfo.PLAYBACK_TYPE_REMOTE && !inWindow()
            // Before the state is saved, and before anything here pauses it
            if (event == Lifecycle.Event.ON_PAUSE && isPlayingThis()) pausedId = clip?.id.takeIf { !player.playWhenReady }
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
            if (isPlayingThis()) {
                // It may come back with a new address: paused, if the viewer had paused it
                if (!player.playWhenReady && !plays) pausedId = clip?.id
                player.pause()
            }
            // Also when the page's video was cleared as it was left: nothing after it repeats
            if (clip != null) player.repeatMode = Player.REPEAT_MODE_OFF
        }
    }
}
