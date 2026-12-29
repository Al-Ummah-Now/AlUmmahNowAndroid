package net.alummahnow.feature.upload

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import net.alummahnow.core.bridge.studio.UploadItem
import net.alummahnow.core.bridge.studio.UploadPhase
import net.alummahnow.core.bridge.studio.UploadStop
import net.alummahnow.core.bridge.studio.UploadWaiting
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.displayLocale
import net.alummahnow.design.format.isolate
import net.alummahnow.design.language.AppLanguage

object UploadNotifications {
    private const val CHANNEL_ID = "uploads"
    internal const val NOTIFICATION_ID = 4101
    private const val DONE_NOTIFICATION_ID = 4102
    internal const val SIGN_IN_NOTIFICATION_ID = 4103
    internal const val STOPPED_NOTIFICATION_ID = 4104
    internal const val WAITING_NOTIFICATION_ID = 4105
    internal const val TOLD_NOTIFICATION_ID = 4106
    internal const val NOTIFY_EVERY_MS = 1_000L
    private const val PERCENT = 100

    /** Says how the background work ended: what is uploaded, what needs the person, what stopped. */
    internal fun notifyEnded(context: Context, run: UploadRun) {
        cancel(context, WAITING_NOTIFICATION_ID)
        val res = AppLanguage.wrap(context).resources
        val (told, done) = run.ended.filter { it.phase == UploadPhase.DONE }.partition { it.notice != null }
        val stopped = run.ended.filter { it.phase == UploadPhase.FAILED }
        val signIn = run.items.firstOrNull { it.waiting == UploadWaiting.SIGN_IN }
        when (done.size) {
            0 -> Unit
            1 -> post(
                context,
                DONE_NOTIFICATION_ID,
                res.aunString(R.string.upload_notify_done_one, isolate(done.single().title)),
                res.getString(R.string.upload_notify_done_one_body),
                android.R.drawable.stat_sys_upload_done
            )
            else -> post(
                context,
                DONE_NOTIFICATION_ID,
                res.aunPlural(R.plurals.upload_notify_done, done.size, done.size),
                res.getString(R.string.upload_notify_done_body),
                android.R.drawable.stat_sys_upload_done
            )
        }
        told.lastOrNull()?.let {
            post(
                context,
                TOLD_NOTIFICATION_ID,
                res.aunString(R.string.upload_notify_done_one, isolate(it.title)),
                res.uploadRow(it, RowContext(System.currentTimeMillis())).main,
                android.R.drawable.stat_sys_upload_done
            )
        }
        signIn?.let {
            post(
                context,
                SIGN_IN_NOTIFICATION_ID,
                res.getString(R.string.upload_notify_sign_in),
                res.aunString(R.string.upload_notify_sign_in_body, isolate(it.title), res.savedPercentText(it))
            )
        }
        stopped.lastOrNull()?.let {
            val text = if (it.stop == UploadStop.FILE_GONE) {
                res.aunString(R.string.upload_notify_gone_body, isolate(it.title))
            } else {
                res.uploadRow(it, RowContext(System.currentTimeMillis())).main
            }
            post(context, STOPPED_NOTIFICATION_ID, res.getString(R.string.upload_notify_stopped), text)
        }
    }

    /** The system took the work away while uploads were unfinished: for want of internet, or because the person ended it. */
    internal fun notifyInterrupted(context: Context, items: List<UploadItem>, byPerson: Boolean) {
        val left = items.filter { it.isActive && !it.rests }
        if (left.isEmpty()) return
        val res = AppLanguage.wrap(context).resources
        val percent = percentOf(left)
        val saved = AunFormat.percent(percent / PERCENT.toDouble(), res.displayLocale())
        val (title, body) = if (byPerson) {
            R.string.upload_notify_paused to R.string.upload_notify_paused_body
        } else {
            R.string.upload_notify_waiting to R.string.upload_notify_waiting_body
        }
        post(context, WAITING_NOTIFICATION_ID, res.getString(title), res.aunString(body, saved), percent = percent)
    }

    /** The work runs (again): what was said while it did not is over. */
    internal fun started(context: Context) {
        cancel(context, WAITING_NOTIFICATION_ID)
        cancel(context, SIGN_IN_NOTIFICATION_ID)
    }

    private fun cancel(context: Context, id: Int) = NotificationManagerCompat.from(context).cancel(id)

    private fun post(
        context: Context,
        id: Int,
        title: String,
        text: String,
        icon: Int = android.R.drawable.stat_sys_upload_done,
        percent: Int? = null
    ) {
        if (!canNotify(context)) return
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(icon)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .apply { percent?.let { setProgress(PERCENT, it, false) } }
            .build()
        @Suppress("MissingPermission") // canNotify checked above.
        NotificationManagerCompat.from(context).notify(id, n)
    }

    fun canNotify(context: Context): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val res = AppLanguage.wrap(context).resources
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, res.getString(R.string.upload_channel_name), NotificationManager.IMPORTANCE_LOW).apply {
                description = res.getString(R.string.upload_channel_description)
            }
        )
    }

    private fun openApp(context: Context): PendingIntent? = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
        PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun percentOf(items: List<UploadItem>): Int {
        val total = items.sumOf { it.totalBytes }.coerceAtLeast(1)
        return (items.sumOf { it.sentBytes } * PERCENT / total).toInt().coerceIn(0, PERCENT)
    }

    /** [items]: this run's; what ended before it began is not counted. */
    internal fun progressNotification(context: Context, items: List<UploadItem>): android.app.Notification {
        val res = AppLanguage.wrap(context).resources
        val counted = items.filter { (it.isActive && !it.rests) || it.phase == UploadPhase.DONE }
        val running = counted.filter { it.isActive }
        val percent = percentOf(counted)
        val percentText = AunFormat.percent(percent / PERCENT.toDouble(), res.displayLocale())
        // Nothing is on its way and one waits for the internet: then all of them do.
        val offline = running.any { it.waiting == UploadWaiting.INTERNET } &&
            running.none { it.phase == UploadPhase.UPLOADING || it.phase == UploadPhase.FINISHING }
        val text: String
        val title: String
        if (offline) {
            title = res.getString(R.string.upload_notify_waiting)
            text = res.aunString(R.string.upload_notify_waiting_body, percentText)
        } else {
            title = running.singleOrNull()?.let { res.aunString(R.string.upload_notify_one, isolate(it.title)) }
                ?: res.aunPlural(R.plurals.upload_notify_running, running.size.coerceAtLeast(1), running.size.coerceAtLeast(1))
            text = res.uploadedText(percentText, timeLeft(running))
        }
        val slow = !offline && running.any { it.slow }
        val full = if (slow) text + "\n" + res.getString(R.string.upload_notify_slow) else text
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(if (offline) android.R.drawable.stat_sys_upload_done else android.R.drawable.stat_sys_upload)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(full))
            .setProgress(PERCENT, percent, items.isEmpty())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp(context))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    /** For all of [running]: told only for one upload, or when the others' share can be taken from its pace. */
    private fun timeLeft(running: List<UploadItem>): Long? {
        val timed = running.filter { it.secondsLeft != null }
        val seconds = timed.maxOfOrNull { it.secondsLeft ?: 0 } ?: return null
        if (running.size == 1) return seconds
        val timedBytes = timed.sumOf { it.totalBytes - it.sentBytes }
        val allBytes = running.sumOf { it.totalBytes - it.sentBytes }
        // A file that is still being prepared has no size yet.
        if (timedBytes <= 0 || running.any { it.totalBytes <= 0 }) return null
        return (seconds.toDouble() * allBytes / timedBytes).toLong()
    }
}

/** What one stretch of background work saw. */
internal class UploadRun {
    /** Ended before this run began: not this run's news. */
    private var before: Set<String>? = null

    @Volatile
    var items: List<UploadItem> = emptyList()
        private set

    /** The uploads of this run, for its notification. */
    val shown: List<UploadItem> get() = items.filterNot { it.id in before.orEmpty() }

    /** Those that ended while it ran. */
    val ended: List<UploadItem> get() = shown.filter { it.phase == UploadPhase.DONE || it.phase == UploadPhase.FAILED }

    fun update(now: List<UploadItem>) {
        if (before == null) before = now.filter { it.isFinished }.map { it.id }.toSet()
        items = now
    }
}
