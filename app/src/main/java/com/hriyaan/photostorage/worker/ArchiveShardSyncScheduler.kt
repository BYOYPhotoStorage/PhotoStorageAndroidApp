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

object ArchiveShardSyncScheduler {
    private const val ONE_SHOT_NAME = "archive_shard_sync_now"

    fun scheduleNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<ArchiveShardSyncWorker>()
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
