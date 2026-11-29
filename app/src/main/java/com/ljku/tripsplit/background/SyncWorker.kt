package com.ljku.tripsplit.background

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.ljku.tripsplit.appContainer
import com.ljku.tripsplit.notifications.Notifications
import java.util.concurrent.TimeUnit

/**
 * Background sync: uploads pending changes, downloads every trip, then lets [Notifications]
 * announce new activity and budget alerts and refresh the home-screen widget.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = applicationContext.appContainer
        val uploaded = container.sync.flush()
        val downloaded = container.sync.pullAll()
        runCatching { Notifications.afterBackgroundSync(applicationContext, container) }
        // Trips the server refuses for good don't count as failures (the sync engine marks them).
        // Anything else is retried with backoff, but not forever: the periodic sync picks it up again.
        return when {
            uploaded && downloaded -> Result.success()
            runAttemptCount >= MAX_RETRIES -> Result.success()
            else -> Result.retry()
        }
    }

    companion object {
        private const val MAX_RETRIES = 8
        private const val PERIODIC = "tripsplit-periodic-sync"
        private const val RETRY = "tripsplit-retry-sync"

        private val networkConstraint = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        fun schedulePeriodic(context: Context) {
            val request = PeriodicWorkRequestBuilder<SyncWorker>(30, TimeUnit.MINUTES)
                .setConstraints(networkConstraint)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        /** Retries an upload as soon as the phone is back online. */
        fun enqueueRetry(context: Context) {
            val request = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(networkConstraint)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(RETRY, ExistingWorkPolicy.KEEP, request)
        }
    }
}
