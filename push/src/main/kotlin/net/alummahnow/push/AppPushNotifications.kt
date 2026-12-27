package net.alummahnow.push

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import net.alummahnow.design.R
import net.alummahnow.design.format.NotificationTexts

/**
 * Push notifications for the viewer and Studio (`E22`).
 *
 * - Both apps register the server's Android channel IDs at startup. [show] uses the same channel in the foreground.
 *   [CHANNEL_GENERAL] is also the manifest default for pushes with missing or unknown channel IDs.
 * - The server sends `body_loc_key = notification_<key>`. The system resolves that string while the app is in the
 *   background. In the foreground, FCM calls the app instead, and [show] posts the same text from the key.
 * - A tap opens the app on the server's site-relative `url` (`data.url`); anything else opens the app's home.
 */
object AppPushNotifications {
    const val CHANNEL_GENERAL = "general"
    private val SAFE_ID = Regex("^[A-Za-z0-9_-]{8,64}$")
    private val SAFE_KEY = Regex("^[A-Za-z][A-Za-z0-9]{0,63}$")

    private data class Channel(val name: Int, val description: Int, val importance: Int)

    private val channels = mapOf(
        CHANNEL_GENERAL to Channel(
            R.string.aun_notif_channel_general,
            R.string.aun_notif_channel_general_description,
            NotificationManager.IMPORTANCE_DEFAULT
        ),
        "live" to Channel(
            R.string.aun_notif_channel_live,
            R.string.aun_notif_channel_live_description,
            NotificationManager.IMPORTANCE_HIGH
        ),
        "new_videos" to Channel(
            R.string.aun_notif_channel_new_videos,
            R.string.aun_notif_channel_new_videos_description,
            NotificationManager.IMPORTANCE_DEFAULT
        ),
        "comments" to Channel(
            R.string.aun_notif_channel_comments,
            R.string.aun_notif_channel_comments_description,
            NotificationManager.IMPORTANCE_DEFAULT
        ),
        "account" to Channel(
            R.string.aun_notif_channel_account,
            R.string.aun_notif_channel_account_description,
            NotificationManager.IMPORTANCE_HIGH
        )
    )

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannels(
            channels.map { (id, spec) ->
                NotificationChannel(id, context.getString(spec.name), spec.importance).apply {
                    description = context.getString(spec.description)
                    lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                    setShowBadge(true)
                }
            }
        )
    }

    /** The app link a push opens: `https://<webHost><url>` for a site-relative path, else null (opens home). */
    fun openUri(webHost: String, url: String?): Uri? {
        val path = url?.takeIf { it.startsWith("/") && !it.startsWith("//") && !it.contains('\\') } ?: return null
        return Uri.parse("https://$webHost$path")
    }

    /**
     * The link a launch intent carries: its data URI, or the `url` extra FCM copies from a background push's data
     * when the person taps the system-shown notification.
     */
    fun launchUri(webHost: String, intent: Intent): Uri? =
        intent.data ?: intent.getStringExtra("url")?.takeIf { intent.hasExtra("notificationId") }?.let { openUri(webHost, it) }

    /** Shows one foreground push. [launch] is the activity to open; the message text never comes from the payload. */
    fun show(context: Context, payload: Map<String, String>, launch: Class<*>, webHost: String, channelId: String?) {
        val id = payload["notificationId"]?.takeIf { SAFE_ID.matches(it) } ?: return
        val key = payload["key"]?.takeIf { SAFE_KEY.matches(it) } ?: ""
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        ensureChannels(context)
        val intent = Intent(context, launch).apply {
            action = Intent.ACTION_VIEW
            data = openUri(webHost, payload["url"])
            // As in the launch intent of a push the system showed: what kind it is.
            putExtra("key", key)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val tap = PendingIntent.getActivity(
            context,
            id.hashCode(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = Notification.Builder(context, channelId?.takeIf { it in channels } ?: CHANNEL_GENERAL)
            .setSmallIcon(R.drawable.aun_launcher_foreground)
            .setContentText(context.getString(NotificationTexts.resFor(key)))
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java)?.notify(id, 0, notification)
    }
}
