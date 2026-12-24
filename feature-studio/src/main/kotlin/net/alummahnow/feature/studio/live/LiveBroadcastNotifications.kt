package net.alummahnow.feature.studio.live

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import androidx.core.app.NotificationCompat
import net.alummahnow.design.language.AppLanguage
import net.alummahnow.feature.studio.R

/** Channel and ongoing notification for [LiveBroadcastService], localized in English and Arabic. */
object LiveBroadcastNotifications {
    const val CHANNEL_ID = "live_broadcast"
    const val NOTIFICATION_ID = 4201
    private const val END_ACTION_REQUEST_CODE = 4202

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        // Again at each start: Android keeps the user's choices and takes the new name after a language change.
        val res = AppLanguage.wrap(context).resources
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                res.getString(R.string.studio_live_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = res.getString(R.string.studio_live_channel_description)
                setShowBadge(false)
            }
        )
    }

    fun buildNotification(context: Context, title: String, state: LiveBroadcasterState): Notification {
        val res = AppLanguage.wrap(context).resources
        val contentTitle = title.trim().ifEmpty { res.getString(R.string.studio_live_notify_title) }
        val statusText = statusText(res, state)

        val endIntent = Intent(context, LiveBroadcastService::class.java).apply {
            action = LiveBroadcastService.ACTION_END_STREAM
        }
        val endPendingIntent = PendingIntent.getService(
            context,
            END_ACTION_REQUEST_CODE,
            endIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle(contentTitle)
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

        openAppIntent(context)?.let { builder.setContentIntent(it) }

        if (state != LiveBroadcasterState.Ending) {
            builder.addAction(
                0,
                res.getString(R.string.studio_live_notify_end_action),
                endPendingIntent
            )
        }
        return builder.build()
    }

    private fun statusText(res: Resources, state: LiveBroadcasterState): String = when (state) {
        LiveBroadcasterState.Preparing -> res.getString(R.string.studio_live_notify_preparing)
        LiveBroadcasterState.Live -> res.getString(R.string.studio_live_notify_on_air)
        LiveBroadcasterState.Reconnecting -> res.getString(R.string.studio_live_notify_reconnecting)
        is LiveBroadcasterState.Interrupted -> res.getString(R.string.studio_live_notify_interrupted)
        LiveBroadcasterState.Ending -> res.getString(R.string.studio_live_notify_ending)
        else -> res.getString(R.string.studio_live_notify_on_air)
    }

    private fun openAppIntent(context: Context): PendingIntent? =
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
}
