package com.hriyaan.photostorage.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.hriyaan.photostorage.PhotoBackupApp
import com.hriyaan.photostorage.data.UploadDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class SoftDeleteCleanupWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext as PhotoBackupApp
        val indexShardManager = app.indexShardManager
        val dao = UploadDao(indexShardManager)
        val cutoff = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(24)

        val stale = dao.getSoftDeletedOlderThan(cutoff)
        var deleted = 0
        for (record in stale) {
            deleted += dao.hardDelete(record.id)
        }
        if (deleted > 0) {
            IndexSyncDebouncer.trigger(applicationContext)
            ArchiveShardSyncScheduler.scheduleNow(applicationContext)
        }
        Result.success()
    }
}
