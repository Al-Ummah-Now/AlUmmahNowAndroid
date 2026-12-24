package net.alummahnow.widgets

import android.content.Context
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.time.Duration

/**
 * When an app's widgets update by themselves. WorkManager batches the work with the device's own and holds it in Doze; nothing
 * runs with a low battery or without a network, nor when no widget is placed. No alarm, foreground service or permission.
 */
class WidgetTimes(name: String, private val worker: Class<out ListenableWorker>) {
    val regular = name
    val now = "$name-now"
    val redraw = "$name-redraw"

    /** [changed]: the time between updates is another; otherwise work that is already planned keeps its time. */
    fun plan(context: Context, pace: WidgetPace, placed: Boolean, changed: Boolean) {
        val work = WorkManager.getInstance(context)
        val minutes = pace.minutes
        if (!placed || minutes == null) {
            work.cancelUniqueWork(regular)
            return
        }
        val request = PeriodicWorkRequest.Builder(worker, Duration.ofMinutes(minutes.toLong()))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, Duration.ofMinutes(1))
            .build()
        work.enqueueUniquePeriodicWork(
            regular,
            if (changed) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    /** At once and whatever the network, so a widget can say that there is none. [askedAt]: the person asked for it, then. */
    fun now(context: Context, askedAt: Long?) {
        val request = OneTimeWorkRequest.Builder(worker)
            .setInputData(workDataOf(ASKED_AT to askedAt))
            // Before Android 12 expedited work is a foreground service, which no app starts for a widget.
            .apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST) }
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(now, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    /** Only draws, [after] this long and whatever the network: for what a widget must stop showing by itself. */
    fun redraw(context: Context, after: Duration) {
        val request = OneTimeWorkRequest.Builder(worker)
            .setInputData(workDataOf(ONLY_DRAW to true))
            .setInitialDelay(after)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(redraw, ExistingWorkPolicy.REPLACE, request)
    }

    companion object {
        /** In the work's data: when the person asked for it. */
        const val ASKED_AT = "askedAt"
        const val ONLY_DRAW = "onlyDraw"
    }
}
