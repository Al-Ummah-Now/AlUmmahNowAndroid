package net.alummahnow.widgets

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** Runs WorkManager's work in the test's own [scope]: by itself it belongs to nobody and goes on when the test is over. */
internal class WidgetTestWork(private val scope: CoroutineScope) : WorkerFactory() {
    override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker {
        val worker = Class.forName(workerClassName).asSubclass(CoroutineWorker::class.java)
            .getDeclaredConstructor(Context::class.java, WorkerParameters::class.java)
            .newInstance(appContext, workerParameters)
        return Scoped(appContext, workerParameters, worker)
    }

    private inner class Scoped(context: Context, params: WorkerParameters, private val worker: CoroutineWorker) :
        CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            val work = scope.async { worker.doWork() }
            return try {
                work.await()
            } catch (_: CancellationException) {
                currentCoroutineContext().ensureActive()
                // The test is over. A failure is not tried again
                Result.failure()
            } finally {
                work.cancel()
            }
        }
    }
}

/** For a test's end: cancels its scope and waits until everything in it has stopped, so that nothing reaches the next test. */
internal fun CoroutineScope.end() {
    val job = coroutineContext.job
    runBlocking { withTimeout(END_AT_MOST_MS) { job.cancelAndJoin() } }
}

private const val END_AT_MOST_MS = 10_000L
