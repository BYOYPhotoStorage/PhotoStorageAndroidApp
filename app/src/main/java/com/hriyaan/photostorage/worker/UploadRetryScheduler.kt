package com.hriyaan.photostorage.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.hriyaan.photostorage.data.PrefsStore

object UploadRetryScheduler {
    private const val WORK_NAME = "upload_retry"

    fun schedule(context: Context) {
        val prefsStore = PrefsStore(context)
        if (!prefsStore.isAutoUploadEnabled()) return
        if (prefsStore.getUploadMode() == UploadModeGate.MODE_SCHEDULED) return

        val networkType = if (prefsStore.isWifiOnly()) NetworkType.UNMETERED else NetworkType.CONNECTED
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .build()

        val request = OneTimeWorkRequestBuilder<UploadRetryWorker>()
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request
        )
    }
}
