package com.hriyaan.photostorage.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.hriyaan.photostorage.data.PrefsStore
import java.util.concurrent.TimeUnit

object FolderChangeScheduler {

    fun runNow(
        context: Context,
        addedBucketIds: Set<String>,
        removedBucketIds: Set<String>
    ) {
        val prefsStore = PrefsStore(context)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(
                if (prefsStore.isWifiOnly()) NetworkType.UNMETERED
                else NetworkType.CONNECTED
            )
            .build()

        val inputData = Data.Builder()
            .putStringArray(
                FolderChangeWorker.KEY_ADDED_BUCKET_IDS,
                addedBucketIds.toTypedArray()
            )
            .putStringArray(
                FolderChangeWorker.KEY_REMOVED_BUCKET_IDS,
                removedBucketIds.toTypedArray()
            )
            .build()

        val request = OneTimeWorkRequestBuilder<FolderChangeWorker>()
            .setConstraints(constraints)
            .setInputData(inputData)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            "folder_change_now",
            ExistingWorkPolicy.REPLACE,
            request
        )
    }
}
