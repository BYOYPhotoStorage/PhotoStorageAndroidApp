package com.hriyaan.photostorage.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.hriyaan.photostorage.PhotoBackupApp
import java.util.concurrent.TimeUnit

object MetadataSyncScheduler {
    private const val ONE_SHOT_NAME = "metadata_sync_now"
    private const val DEBOUNCE_MS = 10_000L

    fun scheduleDebounced(context: Context) {
        val request = OneTimeWorkRequestBuilder<MetadataSyncWorker>()
            .setInitialDelay(DEBOUNCE_MS, TimeUnit.MILLISECONDS)
            .setConstraints(buildConstraints(context))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            ONE_SHOT_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun runNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<MetadataSyncWorker>()
            .setConstraints(buildConstraints(context))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            ONE_SHOT_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun buildConstraints(context: Context): Constraints {
        val prefs = (context.applicationContext as PhotoBackupApp).prefsStore
        val networkType = if (prefs.isWifiOnly()) NetworkType.UNMETERED else NetworkType.CONNECTED
        return Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .build()
    }
}
