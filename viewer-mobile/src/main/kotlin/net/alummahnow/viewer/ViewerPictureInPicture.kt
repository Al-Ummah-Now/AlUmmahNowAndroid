package net.alummahnow.viewer

import android.app.AppOpsManager
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.player.PictureInPictureRules
import net.alummahnow.player.R as PlayerR
import net.alummahnow.player.ui.PlayerPictureInPicture

/**
 * The activity's picture-in-picture, for the page whose player is on screen: entered from the player's button or by leaving
 * the app while a video plays. The window has the video's shape, grows out of the player and carries play/pause. Expanding
 * it goes back to the page; closing it pauses playback, at the same position.
 *
 * While one page slides over another both are composed, so the page that came last owns the window: the one leaving
 * cannot turn it off for the one that arrived.
 */
@OptIn(UnstableApi::class)
internal class ViewerPictureInPicture(
    private val activity: ComponentActivity,
    private val enterMode: (PictureInPictureParams) -> Boolean = activity::enterPictureInPictureMode,
    private val applyParams: (PictureInPictureParams) -> Unit = activity::setPictureInPictureParams
) {
    /** The device has picture-in-picture (some phones with little memory do not) and is not a TV. */
    val isSupported: Boolean = activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) &&
        activity.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK != Configuration.UI_MODE_TYPE_TELEVISION

    /** The app is in the small window. */
    var isActive by mutableStateOf(false)
        private set

    private var page: Page? = null
    private var applied: Look? = null

    /** The window went away and the activity has not come back yet: closed if it stops, expanded if it resumes. */
    private var leaving = false

    /** The window is there, or is just being closed or expanded: what stops the player then is decided here. */
    val decidesPlayback: Boolean get() = isActive || leaving

    private val controls = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val player = page?.player ?: return
            when (intent.action) {
                playAction -> Util.handlePlayButtonAction(player)
                pauseAction -> Util.handlePauseButtonAction(player)
            }
        }
    }
    private val playAction = "${activity.packageName}.pip.PLAY"
    private val pauseAction = "${activity.packageName}.pip.PAUSE"

    init {
        activity.addOnPictureInPictureModeChangedListener(
            Consumer<PictureInPictureModeChangedInfo> { onModeChanged(it.isInPictureInPictureMode) }
        )
    }

    /** Leaving the app. Android 12 and later enter by themselves (the auto-enter parameter); older versions are asked here. */
    fun onUserLeaveHint() {
        val look = page?.look() ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && look.playing) enter(look)
    }

    /** The player's button. A refusal (turned off in the system settings, a locked screen) is told, never a crash. */
    private fun enterFromButton(from: Page) {
        val look = from.look()
        if (look != null && enter(look)) return
        val message = if (isAllowed()) R.string.pip_unavailable else R.string.pip_turned_off
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
    }

    private fun enter(look: Look): Boolean = try {
        enterMode(paramsOf(look))
    } catch (e: IllegalStateException) {
        refused(e)
    } catch (e: IllegalArgumentException) {
        refused(e)
    }

    private fun refused(e: RuntimeException): Boolean {
        AunLog.w("player", "picture-in-picture refused", "type" to e.javaClass.simpleName)
        return false
    }

    private fun isAllowed(): Boolean {
        val ops = activity.getSystemService(AppOpsManager::class.java)
        val uid = activity.applicationInfo.uid
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_PICTURE_IN_PICTURE, uid, activity.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_PICTURE_IN_PICTURE, uid, activity.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED || mode == AppOpsManager.MODE_DEFAULT
    }

    private fun onModeChanged(active: Boolean) {
        if (active == isActive) return
        isActive = active
        if (active) {
            val filter = IntentFilter(playAction).apply { addAction(pauseAction) }
            ContextCompat.registerReceiver(activity, controls, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        } else {
            activity.unregisterReceiver(controls)
            // Closing stops the activity before this call on most versions, and just after it on others.
            if (activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) leaving = true else page?.player?.pause()
        }
    }

    private fun onLifecycle(event: Lifecycle.Event) {
        when (event) {
            Lifecycle.Event.ON_RESUME -> leaving = false
            Lifecycle.Event.ON_STOP -> if (leaving) {
                leaving = false
                page?.player?.pause()
            }
            // Closed together with its activity: no mode change is sent.
            Lifecycle.Event.ON_DESTROY -> if (isActive) {
                isActive = false
                activity.unregisterReceiver(controls)
                if (!activity.isChangingConfigurations) page?.player?.pause()
            }
            else -> Unit
        }
    }

    fun pageFor(player: Player) = Page(player)

    /** Sends the window's look to Android when it changed. */
    private fun refresh() {
        val look = page?.look()
        if (look == applied) return
        applied = look
        try {
            applyParams(look?.let(::paramsOf) ?: noAutoEnter())
        } catch (e: IllegalStateException) {
            refused(e)
        } catch (e: IllegalArgumentException) {
            refused(e)
        }
    }

    private fun paramsOf(look: Look): PictureInPictureParams = PictureInPictureParams.Builder()
        .setAspectRatio(look.shape)
        .setSourceRectHint(look.bounds)
        .setActions(listOf(playPause(look.playing)))
        .apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setAutoEnterEnabled(look.playing) }
        .build()

    private fun noAutoEnter(): PictureInPictureParams = PictureInPictureParams.Builder()
        .apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setAutoEnterEnabled(false) }
        .build()

    private fun playPause(playing: Boolean): RemoteAction {
        val label = activity.getString(if (playing) PlayerR.string.aun_player_pause else PlayerR.string.aun_player_play)
        val intent = Intent(if (playing) pauseAction else playAction).setPackage(activity.packageName)
        return RemoteAction(
            Icon.createWithResource(activity, if (playing) R.drawable.pip_pause else R.drawable.pip_play),
            label,
            label,
            PendingIntent.getBroadcast(activity, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        )
    }

    /** What Android is told about the window. */
    internal data class Look(val shape: Rational, val bounds: Rect?, val playing: Boolean)

    /** One page's player. */
    inner class Page(val player: Player) {
        private var playerBounds: Rect? = null

        val controls = PlayerPictureInPicture(
            onEnter = { enterFromButton(this) },
            onPlayerBounds = { bounds ->
                // In the small window the player fills it: the place on the page is kept, for the way back.
                if (!activity.isInPictureInPictureMode) {
                    playerBounds = bounds
                    refreshIfOwner()
                }
            }
        )

        private val playerListener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) = refreshIfOwner()
        }
        private val lifecycleObserver = LifecycleEventObserver { _, event -> if (page === this) onLifecycle(event) }

        fun attach() {
            page = this
            player.addListener(playerListener)
            activity.lifecycle.addObserver(lifecycleObserver)
            refresh()
        }

        fun detach() {
            player.removeListener(playerListener)
            activity.lifecycle.removeObserver(lifecycleObserver)
            if (page === this) {
                page = null
                refresh()
            }
        }

        private fun refreshIfOwner() {
            if (page === this) refresh()
        }

        /** Null while there is no picture to put in the window. */
        fun look(): Look? {
            if (!PictureInPictureRules.hasPicture(player)) return null
            val size = player.videoSize
            val shape = PictureInPictureRules.aspectRatio(size) ?: return null
            return Look(shape, playerBounds?.let { PictureInPictureRules.pictureBounds(it, size) }, !Util.shouldShowPlayButton(player))
        }
    }
}

/** Offers [player] to the small window while this page is shown; null when the device has no picture-in-picture. */
@Composable
internal fun rememberPlayerPictureInPicture(pip: ViewerPictureInPicture?, player: Player?): PlayerPictureInPicture? {
    if (pip == null || !pip.isSupported || player == null) return null
    val page = remember(pip, player) { pip.pageFor(player) }
    DisposableEffect(page) {
        page.attach()
        onDispose { page.detach() }
    }
    return page.controls
}
