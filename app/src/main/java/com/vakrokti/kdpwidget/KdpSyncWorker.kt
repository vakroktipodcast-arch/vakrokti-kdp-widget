package com.vakrokti.kdpwidget

import android.content.Context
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
import java.util.concurrent.TimeUnit

class KdpSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        KdpStore.setSyncing(applicationContext, syncing = true, status = "Syncing...")
        KdpWidgetProvider.updateAllWidgets(applicationContext)

        return when (val fetchResult = KdpWebViewFetcher.fetch(applicationContext)) {
            is FetchResult.Success -> {
                KdpStore.save(applicationContext, fetchResult.snapshot)
                KdpWidgetProvider.updateAllWidgets(applicationContext)
                Result.success()
            }

            is FetchResult.AuthRequired -> {
                val current = KdpStore.load(applicationContext)
                KdpStore.save(
                    applicationContext,
                    current.copy(
                        isSyncing = false,
                        authRequired = true,
                        statusMessage = "Session expired. Tap to sign in"
                    )
                )
                KdpWidgetProvider.updateAllWidgets(applicationContext)
                Result.success()
            }

            is FetchResult.Failure -> {
                val current = KdpStore.load(applicationContext)
                KdpStore.save(
                    applicationContext,
                    current.copy(
                        isSyncing = false,
                        statusMessage = fetchResult.reason
                    )
                )
                KdpWidgetProvider.updateAllWidgets(applicationContext)
                Result.retry()
            }
        }
    }

    companion object {
        private const val UNIQUE_PERIODIC_WORK = "vakrokti_kdp_periodic_sync"
        private const val UNIQUE_IMMEDIATE_WORK = "vakrokti_kdp_immediate_sync"

        fun enqueueImmediate(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = OneTimeWorkRequestBuilder<KdpSyncWorker>()
                .setConstraints(constraints)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_IMMEDIATE_WORK,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }

        fun schedulePeriodic(context: Context, intervalHours: Long) {
            val wm = WorkManager.getInstance(context)
            if (intervalHours <= 0L) {
                wm.cancelUniqueWork(UNIQUE_PERIODIC_WORK)
                return
            }

            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = PeriodicWorkRequestBuilder<KdpSyncWorker>(
                intervalHours,
                TimeUnit.HOURS
            )
                .setConstraints(constraints)
                .build()

            wm.enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_WORK,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }
    }
}
