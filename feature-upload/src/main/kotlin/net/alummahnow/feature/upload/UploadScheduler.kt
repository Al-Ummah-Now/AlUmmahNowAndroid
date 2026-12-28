package net.alummahnow.feature.upload

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.app.job.JobWorkItem
import android.content.ComponentName
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit
import net.alummahnow.core.bridge.AunLog

/** The durable queue owns the uploads. Each work request tells the platform to drain that queue. */
object UploadScheduler {
    private const val WORK_NAME = "studio-uploads"
    private const val JOB_ID = 0x41554E55

    /** The shortest both schedulers take. */
    private const val BACKOFF_MS = 10_000L

    fun start(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            enqueueTransfer(context)
        } else {
            enqueueWork(context, ExistingWorkPolicy.APPEND_OR_REPLACE)
        }
    }

    /** A visible Activity can recover saved uploads if their work was lost, ended, or its scheduling was deferred. */
    fun recover(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            enqueueWork(context, ExistingWorkPolicy.KEEP)
        } else if (requireNotNull(context.getSystemService(JobScheduler::class.java)).getPendingJob(JOB_ID) == null) {
            enqueueTransfer(context)
        }
    }

    private fun enqueueWork(context: Context, policy: ExistingWorkPolicy) {
        val request = OneTimeWorkRequestBuilder<UploadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setBackoffCriteria(BackoffPolicy.LINEAR, BACKOFF_MS, TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, policy, request)
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun enqueueTransfer(context: Context) {
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, UploadJobService::class.java))
            .setUserInitiated(true)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true)
            // Each stop by the system counts towards the wait before the next start: on a line that comes and goes the
            // usual one, doubled each time, would soon be hours.
            .setBackoffCriteria(BACKOFF_MS, JobInfo.BACKOFF_POLICY_LINEAR)
            // No size is given: the system would hold back a job it thinks can't get through on a slow line.
            .build()
        // Appending work preserves a running job and wakes it again if a batch arrives as it finishes.
        val scheduler = requireNotNull(context.getSystemService(JobScheduler::class.java))
        if (scheduler.enqueue(job, JobWorkItem.Builder().build()) == JobScheduler.RESULT_FAILURE) {
            AunLog.w("upload", "transfer scheduling deferred until Studio is visible")
        }
    }
}
