package com.hriyaan.photostorage.worker

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.hriyaan.photostorage.PhotoBackupApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class IndexSyncWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext as PhotoBackupApp
        val prefs = app.prefsStore
        val creds = prefs.getCredentials() ?: return@withContext successAndReset(prefs)

        return@withContext try {
            val uploaded = app.indexShardManager.uploadActiveShard()
            if (uploaded) {
                prefs.setLastIndexSyncAt(System.currentTimeMillis())
                successAndReset(prefs)
            } else {
                Log.w(TAG, "Active shard upload failed, retrying")
                Result.retry()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Index sync failed", t)
            Result.retry()
        } finally {
            scheduleArchiveAndMetadataSync(applicationContext)
        }
    }

    private fun successAndReset(prefs: com.hriyaan.photostorage.data.PrefsStore): Result {
        prefs.setIndexSyncPendingChanges(0)
        return Result.success()
    }

    private fun scheduleArchiveAndMetadataSync(context: Context) {
        ArchiveShardSyncScheduler.scheduleNow(context)
        MetadataSyncScheduler.scheduleDebounced(context)
    }

    companion object {
        const val ACTIVE_SHARD_B2_PATH = "index/active.sqlite"
        const val INDEX_B2_PATH = "index/photo-storage-index.sqlite"
        private const val TAG = "IndexSyncWorker"
    }
}
