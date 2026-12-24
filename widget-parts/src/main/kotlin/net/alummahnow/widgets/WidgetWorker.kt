package net.alummahnow.widgets

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import net.alummahnow.core.bridge.studio.widgets.WidgetOutcome
import net.alummahnow.core.bridge.studio.widgets.WidgetRound

/** An app's widgets, for the work that updates them. */
interface WidgetUpdates {
    /** Reads what the placed widgets need and draws them; [askedAt] is when the person asked, null for the app's own time. */
    suspend fun update(round: WidgetRound, askedAt: Long?): WidgetOutcome

    suspend fun draw()
}

/** Updates the widgets in the app's own process, with the app's own session: there is no second place that signs in. */
abstract class WidgetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    protected abstract val widgets: WidgetUpdates?

    override suspend fun doWork(): Result {
        val widgets = widgets ?: return Result.failure()
        if (inputData.getBoolean(WidgetTimes.ONLY_DRAW, false)) {
            widgets.draw()
            return Result.success()
        }
        val askedAt = inputData.getLong(WidgetTimes.ASKED_AT, 0).takeIf { it > 0 }
        val round = if (askedAt == null) WidgetRound.BACKGROUND else WidgetRound.MANUAL
        return when (widgets.update(round, askedAt)) {
            WidgetOutcome.DONE, WidgetOutcome.SIGNED_OUT -> Result.success()
            // The widgets say what is the matter already; a few tries with longer waits, then the next regular time.
            WidgetOutcome.OFFLINE, WidgetOutcome.FAILED ->
                if (round == WidgetRound.BACKGROUND && runAttemptCount < MOST_RETRIES) Result.retry() else Result.success()
        }
    }

    private companion object {
        const val MOST_RETRIES = 3
    }
}
