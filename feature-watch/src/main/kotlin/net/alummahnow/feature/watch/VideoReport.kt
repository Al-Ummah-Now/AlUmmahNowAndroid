package net.alummahnow.feature.watch

import androidx.annotation.StringRes
import kotlin.coroutines.cancellation.CancellationException
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.viewer.ReportReason
import net.alummahnow.core.bridge.viewer.ReportTarget
import net.alummahnow.core.bridge.viewer.ViewerRejected
import net.alummahnow.core.bridge.viewer.ViewerRepository

/** Sends the report of a video and gives what to say about it: thanks, already reported, or that it did not go. */
@Suppress("TooGenericExceptionCaught") // Any failure other than "already reported" gets the same "failed" note.
@StringRes
suspend fun reportVideo(repository: ViewerRepository, videoId: String, reason: ReportReason, details: String?): Int = try {
    repository.report(ReportTarget.VIDEO, videoId, reason, details)
    R.string.watch_report_thanks
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    if ((e as? ViewerRejected)?.status == HTTP_CONFLICT) {
        R.string.watch_report_duplicate
    } else {
        AunLog.w("watch", "report failed", "error" to e.message)
        R.string.watch_report_failed
    }
}

private const val HTTP_CONFLICT = 409
