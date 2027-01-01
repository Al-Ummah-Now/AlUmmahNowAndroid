package net.alummahnow.viewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.Player
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import net.alummahnow.player.MediaItems
import net.alummahnow.player.ResumeRules
import net.alummahnow.player.ui.ShortPlace

/**
 * Whose the app's one player is: the page on top, as the navigation names it, and no other page's. While one page fades
 * into another both are composed, so the one leaving is given no player from the moment it is left: it cannot start,
 * seek, pause or cover what the newer page plays.
 *
 * Leaving a page ends its sound, as on the website: Back stops the video, and a page opened over it (a channel, another
 * video) holds it until the way back. What nobody left goes on: playing with the app in the background, in
 * picture-in-picture, on a Chromecast or in the car.
 *
 * Kept over a new activity (another language), which goes on with the video it shows.
 */
internal class PagePlayback : ViewModel() {
    /** A page that plays: one opening of a video, Short or stream. A link can change the video of the same entry. */
    private data class Page(val key: String, val entryId: String, val mediaId: String?, val isShort: Boolean)

    /** Where a page was left: gone on from there on the way back to it. */
    private class Left(val mediaId: String, val startMs: Long, val playing: Boolean)

    private var top by mutableStateOf<Page?>(null)
    private var player by mutableStateOf<Player?>(null)

    /** The player is connected once the first page asks for it, not when the app opens. */
    var isWanted by mutableStateOf(false)
        private set

    private val left = mutableMapOf<String, Left>()

    /** The page under the one on top, whose video waits for the way back. */
    private var held: Page? = null

    private val castEnds = object : Player.Listener {
        /** The phone takes over what the TV played. With no page that shows it, it must not be heard. */
        override fun onDeviceInfoChanged(deviceInfo: DeviceInfo) {
            val player = player ?: return
            if (top != null || player.currentMediaItem == null || playsElsewhere(player)) return
            player.pause()
            if (held == null) close(player)
        }
    }

    /** Told once the player connects: the page on top came, or the last one went, before it did. */
    private var unsettled = false

    /** The player, for the page on top; null for every other page and until it is connected. */
    fun playerFor(entry: NavBackStackEntry): Player? = player.takeIf { top != null && top == pageOf(entry) }

    /** Where [entry] was left, for the way back to it; null for a page not left yet. 0 is "no start of its own". */
    fun startMsFor(entry: NavBackStackEntry): Long? {
        val page = pageOf(entry) ?: return null
        return left[page.key]?.takeIf { it.mediaId == page.mediaId }?.startMs
    }

    /** The pages whose link named a time (`?t=`) that was gone to already. */
    private val timed = mutableSetOf<String>()

    /**
     * How the Shorts player of [entry] was left, for the way back to the same Short ([mediaId]), or the time its link
     * names. Said once: a Short that is swiped away and back starts again.
     */
    fun takePlace(entry: NavBackStackEntry, mediaId: String): ShortPlace? {
        val page = pageOf(entry) ?: return null
        val startMs = (entry.arguments?.getLong("t") ?: 0) * MILLIS
        val isFirst = timed.add(page.key)
        left.remove(page.key)?.let { mine -> return ShortPlace(mine.startMs, mine.playing).takeIf { mine.mediaId == mediaId } }
        return ShortPlace(startMs).takeIf { isFirst && startMs > 0 && page.mediaId == mediaId }
    }

    /** The navigation moved: [under] is the entry below the one on top. Called before the new page is drawn. */
    fun onTop(entry: NavBackStackEntry?, under: NavBackStackEntry?) {
        val page = entry?.let(::pageOf)
        val before = top
        if (page == before) return
        top = page
        if (page != null) isWanted = true
        val isHeld = before != null && under?.id == before.entryId
        held = null
        if (isHeld && page == null) hold(before, under)
        val player = player
        if (player == null) {
            unsettled = true
        } else {
            if (before != null) leave(before, player)
            if (page != null) {
                arrive(page, player, first = before == null)
            } else if (before != null && !isHeld) {
                close(player)
            }
        }
        if (before != null && !isHeld) {
            left -= before.key
            timed -= before.key
        }
    }

    /** Home from the page over it: the video under it goes too, and nothing is left to play from the notification. */
    private fun hold(page: Page, entry: NavBackStackEntry) {
        held = page
        entry.lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_DESTROY && held == page) {
                    held = null
                    // Not connected while the activity is made anew: closed once it is.
                    player?.let(::close) ?: run { unsettled = true }
                }
            }
        )
    }

    fun connect(player: Player?) {
        this.player?.removeListener(castEnds)
        this.player = player
        player?.addListener(castEnds)
        if (player == null || !unsettled) return
        unsettled = false
        val page = top
        if (page != null) arrive(page, player, first = true) else close(player)
    }

    private fun leave(page: Page, player: Player) {
        val item = player.currentMediaItem ?: return
        val elsewhere = playsElsewhere(player)
        left[page.key] = Left(item.mediaId, placeOf(player), playing = player.playWhenReady && !elsewhere)
        if (elsewhere) return
        // Before the item goes: pausing is when the page's listeners save the watch progress.
        player.pause()
    }

    private fun arrive(page: Page, player: Player, first: Boolean) {
        val item = player.currentMediaItem ?: return
        val mine = left[page.key]
        val loaded = player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING
        when {
            mine?.mediaId == item.mediaId -> {
                // Before the start of what the stream still has: the place it was left at is gone. Stopped first: with
                // what it had buffered then, the player would look for the part after that, and fail.
                if (player.isCurrentMediaItemLive && player.currentPosition < 0 && !playsElsewhere(player)) {
                    player.stop()
                    player.seekToDefaultPosition()
                    player.prepare()
                }
                // The Shorts player starts its clip itself, once it shows it: it may show another one now.
                if (mine.playing && !page.isShort) player.play()
            }
            // Playing in the background since before: its own page goes on with it.
            mine == null && first && loaded && item.mediaId == page.mediaId && !MediaItems.isAudioOnly(item) -> player.play()
            else -> {
                player.pause()
                close(player)
            }
        }
    }

    /** Nothing of the old video stays: no title in the media notification, no last picture, none of its track choices. */
    private fun close(player: Player) {
        if (playsElsewhere(player) && top == null) return
        player.stop()
        player.clearMediaItems()
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverrides()
            .setPreferredTextLanguage(null)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .build()
    }

    /** On a Chromecast, where the phone is the remote, or started from the car: not this page's sound to end. */
    private fun playsElsewhere(player: Player): Boolean =
        player.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE || MediaItems.isAudioOnly(player.currentMediaItem)

    /** The place to go on from; the start when it had (nearly) ended, by the website's rule. Never 0, see [startMsFor]. */
    private fun placeOf(player: Player): Long {
        val position = player.currentPosition
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 }
        val nearEnd = player.playbackState == Player.STATE_ENDED ||
            (duration != null && position.toDouble() / duration > ResumeRules.MAX_RATIO)
        return if (nearEnd) 1 else position.coerceAtLeast(1)
    }

    private fun pageOf(entry: NavBackStackEntry): Page? {
        val route = entry.destination.route
        if (route != Routes.WATCH && route != Routes.LIVE && route != Routes.SHORTS) return null
        val arguments = entry.arguments
        val id = arguments?.getString(if (route == Routes.SHORTS) "start" else "id")
        val from = "${arguments?.getLong("t")}/${arguments?.getString("list")}/${arguments?.getString("channel")}"
        return Page("${entry.id}/$id/$from", entry.id, id, isShort = route == Routes.SHORTS)
    }
}

private const val MILLIS = 1_000L

/** The page [nav] shows on top has the player that [rememberPlayer] connects. */
@Composable
internal fun rememberPagePlayback(nav: NavController, rememberPlayer: @Composable () -> Player?): PagePlayback {
    val playback = viewModel { PagePlayback() }
    if (playback.isWanted) {
        val player = rememberPlayer()
        DisposableEffect(player) {
            playback.connect(player)
            onDispose { playback.connect(null) }
        }
    }
    DisposableEffect(nav) {
        val listener = NavController.OnDestinationChangedListener { controller, _, _ ->
            playback.onTop(controller.currentBackStackEntry, controller.previousBackStackEntry)
        }
        nav.addOnDestinationChangedListener(listener)
        onDispose { nav.removeOnDestinationChangedListener(listener) }
    }
    return playback
}
