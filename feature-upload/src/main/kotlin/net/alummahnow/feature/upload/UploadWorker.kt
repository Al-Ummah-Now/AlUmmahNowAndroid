package net.alummahnow.feature.upload

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkInfo
import androidx.work.WorkerParameters
import kotlin.coroutines.cancellation.CancellationException
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.studio.UploadItem

/**
 * Keeps uploads running with the app in the background: a WorkManager foreground worker
 * (`dataSync`) with a progress notification. The transfer itself (resumable TUS) is aun-upload's;
 * if the process dies, the next run resumes from the last confirmed offset.
 */
class UploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val host get() = applicationContext as UploadHost
    private var lastNotified = 0L

    override suspend fun getForegroundInfo(): ForegroundInfo = foreground(emptyList())

    override suspend fun doWork(): Result {
        // Work scheduled before an OS update must not start a dataSync service on API 34+.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return Result.success()
        UploadNotifications.ensureChannel(applicationContext)
        UploadNotifications.started(applicationContext)
        runCatching { setForeground(foreground(emptyList())) }
            .onFailure {
                if (it is CancellationException) throw it
                AunLog.w("upload", "foreground not allowed now", "type" to it.javaClass.simpleName)
            }
        val outcome = runCatching {
            host.processUploads { items ->
                run.update(items)
                val now = System.currentTimeMillis()
                if (now - lastNotified >= UploadNotifications.NOTIFY_EVERY_MS) {
                    lastNotified = now
                    runCatching { setForegroundAsync(foreground(run.shown)) }
                }
            }
        }
        outcome.exceptionOrNull()?.let {
            if (it is CancellationException) {
                // WorkManager runs it again once the internet is back.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || stopReason == WorkInfo.STOP_REASON_CONSTRAINT_CONNECTIVITY) {
                    UploadNotifications.notifyInterrupted(applicationContext, run.items, byPerson = false)
                }
                throw it
            }
            AunLog.e("upload", "worker failed", it)
            return Result.retry()
        }
        UploadNotifications.notifyEnded(applicationContext, run)
        return Result.success()
    }

    private val run = UploadRun()

    private fun foreground(items: List<UploadItem>): ForegroundInfo {
        val notification = UploadNotifications.progressNotification(applicationContext, items)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(UploadNotifications.NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(UploadNotifications.NOTIFICATION_ID, notification)
        }
    }
}
