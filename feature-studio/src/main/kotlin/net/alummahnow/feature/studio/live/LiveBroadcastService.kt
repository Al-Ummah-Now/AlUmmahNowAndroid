package net.alummahnow.feature.studio.live

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import java.lang.ref.WeakReference
import net.alummahnow.core.bridge.AunLog

/**
 * Foreground service (`camera|microphone`) that keeps a live stream on air when the creator leaves the app,
 * with an ongoing notification carrying an "End stream" action.
 */
class LiveBroadcastService : LifecycleService() {
    private var isForeground = false

    override fun onCreate() {
        super.onCreate()
        LiveBroadcastNotifications.ensureChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val action = intent?.action
        when (action) {
            ACTION_END_STREAM -> handleEndAction()
            ACTION_STOP -> {
                if (!isForeground) {
                    promoteToForeground("", LiveBroadcasterState.Ending)
                }
                stopServiceCleanly()
            }
            ACTION_UPDATE -> {
                val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
                val state = LiveBroadcastRegistry.active()?.state?.value ?: LiveBroadcasterState.Live
                if (isForeground) {
                    updateNotification(title, state)
                } else {
                    promoteToForeground(title, state)
                }
            }
            else -> {
                val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty()
                val state = LiveBroadcastRegistry.active()?.state?.value ?: LiveBroadcasterState.Preparing
                promoteToForeground(title, state)
            }
        }
        return START_NOT_STICKY
    }

    private fun promoteToForeground(title: String, state: LiveBroadcasterState) {
        LiveBroadcastNotifications.ensureChannel(this)
        val notification = LiveBroadcastNotifications.buildNotification(this, title, state)
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            0
        }
        ServiceCompat.startForeground(this, LiveBroadcastNotifications.NOTIFICATION_ID, notification, fgsType)
        isForeground = true
    }

    private fun updateNotification(title: String, state: LiveBroadcasterState) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(
            LiveBroadcastNotifications.NOTIFICATION_ID,
            LiveBroadcastNotifications.buildNotification(this, title, state)
        )
    }

    private fun handleEndAction() {
        val active = LiveBroadcastRegistry.active()
        if (active == null) {
            stopServiceCleanly()
            return
        }
        if (isForeground) {
            updateNotification(active.streamTitle.value, LiveBroadcasterState.Ending)
        } else {
            promoteToForeground(active.streamTitle.value, LiveBroadcasterState.Ending)
        }
        active.requestEnd()
    }

    private fun stopServiceCleanly() {
        isForeground = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "net.alummahnow.feature.studio.live.ACTION_START"
        const val ACTION_UPDATE = "net.alummahnow.feature.studio.live.ACTION_UPDATE"
        const val ACTION_END_STREAM = "net.alummahnow.feature.studio.live.ACTION_END_STREAM"
        const val ACTION_STOP = "net.alummahnow.feature.studio.live.ACTION_STOP"
        const val EXTRA_TITLE = "title"
    }
}

/** In-process link between the active [LiveBroadcaster] and [LiveBroadcastService]. */
internal object LiveBroadcastRegistry {
    @Volatile
    private var current: WeakReference<LiveBroadcaster>? = null

    fun attach(broadcaster: LiveBroadcaster) {
        current = WeakReference(broadcaster)
    }

    fun detach(broadcaster: LiveBroadcaster) {
        if (current?.get() === broadcaster) current = null
    }

    fun active(): LiveBroadcaster? = current?.get()
}

/** Production [LiveForegroundController] backed by [LiveBroadcastService]. */
class AndroidLiveForegroundController(context: Context) : LiveForegroundController {
    private val appContext = context.applicationContext

    override fun start(broadcaster: LiveBroadcaster, title: String, state: LiveBroadcasterState): Boolean {
        LiveBroadcastRegistry.attach(broadcaster)
        LiveBroadcastNotifications.ensureChannel(appContext)
        val intent = Intent(appContext, LiveBroadcastService::class.java).apply {
            action = LiveBroadcastService.ACTION_START
            putExtra(LiveBroadcastService.EXTRA_TITLE, title)
        }
        return try {
            ContextCompat.startForegroundService(appContext, intent)
            true
        } catch (error: IllegalStateException) {
            // Android 12 and up: not from the background
            AunLog.w("studio.live", "foreground service not allowed", "type" to error.javaClass.simpleName)
            LiveBroadcastRegistry.detach(broadcaster)
            false
        }
    }

    override fun update(title: String, state: LiveBroadcasterState) {
        val intent = Intent(appContext, LiveBroadcastService::class.java).apply {
            action = LiveBroadcastService.ACTION_UPDATE
            putExtra(LiveBroadcastService.EXTRA_TITLE, title)
        }
        runCatching { appContext.startService(intent) }
    }

    override fun stop(broadcaster: LiveBroadcaster) {
        LiveBroadcastRegistry.detach(broadcaster)
        val intent = Intent(appContext, LiveBroadcastService::class.java).apply {
            action = LiveBroadcastService.ACTION_STOP
        }
        runCatching { appContext.startService(intent) }
    }
}
