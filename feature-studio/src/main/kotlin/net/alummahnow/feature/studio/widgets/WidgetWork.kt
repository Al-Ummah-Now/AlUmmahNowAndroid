package net.alummahnow.feature.studio.widgets

import android.content.Context
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit
import net.alummahnow.core.bridge.studio.widgets.WidgetOutcome
import net.alummahnow.core.bridge.studio.widgets.WidgetRound

/** Updates the widgets in the app's own process, with the app's own session: there is no second place that signs in. */
class StudioWidgetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val widgets = applicationContext.studioWidgets ?: return Result.failure()
        val askedAt = inputData.getLong(ASKED_AT, 0)
        val round = if (askedAt > 0) WidgetRound.MANUAL else WidgetRound.BACKGROUND
        val outcome = if (askedAt > 0) widgets.refresh(round, askedAt) else widgets.refresh(round)
        return when (outcome) {
            WidgetOutcome.DONE, WidgetOutcome.SIGNED_OUT -> Result.success()
            // The widgets say what is the matter already; a few tries with longer waits, then the next regular time.
            WidgetOutcome.OFFLINE, WidgetOutcome.FAILED ->
                if (round == WidgetRound.BACKGROUND && runAttemptCount < MOST_RETRIES) Result.retry() else Result.success()
        }
    }

    internal companion object {
        const val ASKED_AT = "askedAt"
        const val MOST_RETRIES = 3
    }
}

/**
 * When the widgets update by themselves. WorkManager batches the work with the device's own and holds it in Doze; nothing
 * runs with a low battery or without a network, nor when no widget is placed. No alarm, foreground service or permission.
 */
object WidgetSchedule {
    const val REGULAR = "studio-widgets"
    const val NOW = "studio-widgets-now"

    /** [changed]: the time between updates is another; otherwise work that is already planned keeps its time. */
    fun plan(context: Context, pace: WidgetPace, placed: Boolean, changed: Boolean) {
        val work = WorkManager.getInstance(context)
        val minutes = pace.minutes
        if (!placed || minutes == null) {
            work.cancelUniqueWork(REGULAR)
            return
        }
        val request = PeriodicWorkRequestBuilder<StudioWidgetWorker>(minutes.toLong(), TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        work.enqueueUniquePeriodicWork(
            REGULAR,
            if (changed) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    /** At once and whatever the network, so a widget can say that there is none. [askedAt]: the person asked for it, then. */
    fun now(context: Context, askedAt: Long?) {
        val request = OneTimeWorkRequestBuilder<StudioWidgetWorker>()
            .setInputData(workDataOf(StudioWidgetWorker.ASKED_AT to askedAt))
            // Before Android 12 expedited work is a foreground service, which this app does not start for a widget.
            .apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST) }
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }
}
