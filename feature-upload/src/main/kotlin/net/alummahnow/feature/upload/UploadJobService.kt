package net.alummahnow.feature.upload

import android.annotation.SuppressLint
import android.app.job.JobParameters
import android.app.job.JobService
import android.os.Build
import android.os.SystemClock
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.studio.UploadItem

/**
 * Runs uploads on Android 14 and later as a user-initiated transfer: no daily limit and no quota, unlike a `dataSync`
 * service. The system still ends it when the internet goes, the device is too hot, or it ran for long; each time it is
 * started again by itself, and the transfer goes on from what the server has saved. Only the person's own Stop in the
 * list of active apps is not undone: then it goes on when Studio is opened.
 */
// On API 34+ WorkManager uses its own JobScheduler namespace.
@SuppressLint("SpecifyJobSchedulerIdRange")
class UploadJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val host get() = application as UploadHost
    private var transfer: Job? = null
    private var run = UploadRun()

    @Suppress("TooGenericExceptionCaught") // A failed run leaves the saved queue available for JobScheduler to retry.
    override fun onStartJob(params: JobParameters): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
        stopTransfer()
        UploadNotifications.ensureChannel(this)
        UploadNotifications.started(this)
        val run = UploadRun().also { this.run = it }
        showProgress(params, emptyList())
        host.setTransferRunning(true)
        transfer = scope.launch {
            val current = coroutineContext[Job]
            try {
                var lastNotified = SystemClock.elapsedRealtime()
                // Dequeuing an empty queue tells JobScheduler this job is finished. Keep the
                // work item until the saved queue has drained so an interrupted job can retry it.
                while (true) {
                    val work = params.dequeueWork() ?: break
                    withContext(Dispatchers.IO) {
                        host.processUploads { items ->
                            run.update(items)
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastNotified >= UploadNotifications.NOTIFY_EVERY_MS) {
                                lastNotified = now
                                scope.launch {
                                    if (transfer === current) showProgress(params, run.shown)
                                }
                            }
                        }
                    }
                    params.completeWork(work)
                }
                UploadNotifications.notifyEnded(this@UploadJobService, run)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AunLog.e("upload", "transfer job failed", e)
                jobFinished(params, true)
            } finally {
                // onStopJob can cancel this coroutine before a new run takes ownership.
                if (transfer === current) stopTransfer()
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
        stopTransfer()
        when (params.stopReason) {
            JobParameters.STOP_REASON_CONSTRAINT_CONNECTIVITY -> UploadNotifications.notifyInterrupted(this, run.items, byPerson = false)
            JobParameters.STOP_REASON_USER -> UploadNotifications.notifyInterrupted(this, run.items, byPerson = true)
        }
        return params.stopReason != JobParameters.STOP_REASON_CANCELLED_BY_APP &&
            params.stopReason != JobParameters.STOP_REASON_USER
    }

    override fun onDestroy() {
        stopTransfer()
        scope.cancel()
        super.onDestroy()
    }

    private fun stopTransfer() {
        if (transfer == null) return
        host.setTransferRunning(false)
        transfer?.cancel()
        transfer = null
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun showProgress(params: JobParameters, items: List<UploadItem>) {
        setNotification(
            params,
            UploadNotifications.NOTIFICATION_ID,
            UploadNotifications.progressNotification(this, items),
            JOB_END_NOTIFICATION_POLICY_REMOVE
        )
    }
}
