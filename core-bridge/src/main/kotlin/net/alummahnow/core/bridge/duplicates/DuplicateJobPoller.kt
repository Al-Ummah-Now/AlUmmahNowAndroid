package net.alummahnow.core.bridge.duplicates

import kotlin.coroutines.cancellation.CancellationException
import kotlin.random.Random
import kotlinx.coroutines.delay
import net.alummahnow.core.bridge.AunLog

/**
 * Shared poller for duplicate-management background jobs (`AUN-DUPLICATES` §API contract).
 *
 * Polls `queued`, `running`, and `retrying` states with exponential backoff + jitter, starting at 2 seconds
 * and capped at 30 seconds. Returns the terminal [DuplicateJob] once it reaches `succeeded`, `failed`, or `cancelled`.
 */
class DuplicateJobPoller(
    private val fetchJob: suspend (String) -> DuplicateJob,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val jitterFraction: () -> Double = { Random.nextDouble(0.8, 1.2) }
) {
    /**
     * Polls [initialJob] until it reaches a terminal state, calling [onUpdate] on every update.
     * Transient poll errors are retried with the same backoff ceiling until cancelled or the job finishes.
     */
    suspend fun pollUntilTerminal(
        initialJob: DuplicateJob,
        onUpdate: (DuplicateJob) -> Unit = {},
        maxConsecutiveErrors: Int = MAX_CONSECUTIVE_ERRORS
    ): DuplicateJob {
        var current = initialJob
        onUpdate(current)
        if (current.status.isTerminal) return current

        var baseDelayMs = INITIAL_DELAY_MS
        var consecutiveErrors = 0
        while (current.status.isActive) {
            val waitMs = computeDelayMs(baseDelayMs, jitterFraction())
            sleep(waitMs)
            baseDelayMs = (baseDelayMs * 2).coerceAtMost(MAX_DELAY_MS)
            val result = runCatching { fetchJob(current.id) }
            val fetched = result.getOrNull()
            if (fetched != null) {
                current = fetched
                consecutiveErrors = 0
                onUpdate(current)
            } else {
                val e = result.exceptionOrNull()!!
                if (e is CancellationException || isFatalPollError(e)) throw e
                consecutiveErrors++
                AunLog.w("duplicates", "job poll error", "type" to e.javaClass.simpleName)
                if (consecutiveErrors >= maxConsecutiveErrors) throw e
            }
        }
        return current
    }

    private fun isFatalPollError(e: Throwable): Boolean =
        e is DuplicateApiException && e.errorCode in FATAL_POLL_CODES

    companion object {
        const val INITIAL_DELAY_MS = 2_000L
        const val MAX_DELAY_MS = 30_000L
        private const val MAX_CONSECUTIVE_ERRORS = 5
        private val FATAL_POLL_CODES = setOf(
            DuplicateErrorCode.FEATURE_OFF,
            DuplicateErrorCode.NOT_FOUND,
            DuplicateErrorCode.FORBIDDEN,
            DuplicateErrorCode.UNAUTHORIZED,
            DuplicateErrorCode.AUTHENTICATION_REQUIRED
        )

        internal fun computeDelayMs(baseMs: Long, factor: Double): Long =
            (baseMs * factor.coerceIn(0.5, 1.5)).toLong().coerceIn(INITIAL_DELAY_MS / 2, MAX_DELAY_MS)
    }
}
