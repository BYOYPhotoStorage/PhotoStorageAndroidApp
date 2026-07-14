package com.hriyaan.photostorage.worker

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.hriyaan.photostorage.PhotoBackupApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ArchiveShardSyncWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): androidx.work.ListenableWorker.Result = withContext(Dispatchers.IO) {
        val app = applicationContext as PhotoBackupApp
        val prefs = app.prefsStore
        prefs.getCredentials() ?: return@withContext androidx.work.ListenableWorker.Result.success()

        return@withContext try {
            app.indexShardManager.uploadDirtyArchives()
            androidx.work.ListenableWorker.Result.success()
        } catch (t: Throwable) {
            Log.w(TAG, "Archive shard sync failed", t)
            androidx.work.ListenableWorker.Result.retry()
        }
    }

    companion object {
        const val MANIFEST_B2_PATH = "index/manifest.json"
        const val ARCHIVE_SHARD_B2_PREFIX = "index/archive-"
        private const val TAG = "ArchiveShardSyncWorker"
    }
}
