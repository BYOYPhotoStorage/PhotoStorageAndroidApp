package com.hriyaan.photostorage.worker

import android.content.Context
import android.content.Intent
import com.hriyaan.photostorage.data.FileLogger
import com.hriyaan.photostorage.data.PrefsStore
import com.hriyaan.photostorage.data.UploadDao
import com.hriyaan.photostorage.index.IndexShardManager
import com.hriyaan.photostorage.ui.LocalDeleteReviewActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object FreeUpStorageHelper {
    private const val TAG = "FreeUpStorageHelper"
    private const val DAY_MS = 86_400_000L

    suspend fun launchReview(
        context: Context,
        prefs: PrefsStore,
        indexShardManager: IndexShardManager
    ): Result<Int> {
        val logger = FileLogger.getInstance(context)
        val result = launchReview(
            prefs = prefs,
            dao = UploadDao(indexShardManager),
            startReview = {
                val intent = Intent(context, LocalDeleteReviewActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                context.startActivity(intent)
            },
            logger = logger
        )
        if (result.isSuccess) {
            IndexSyncDebouncer.trigger(context)
        }
        return result
    }

    internal suspend fun launchReview(
        prefs: LocalDeletionPrefs,
        dao: LocalDeletionDao,
        startReview: () -> Unit,
        logger: FileLogger?
    ): Result<Int> = withContext(Dispatchers.IO) {
        val ageDays = prefs.getFreeUpStorageAgeDays().coerceIn(0, 365)
        val now = System.currentTimeMillis()
        val cutoff = if (ageDays > 0) now - ageDays * DAY_MS else Long.MAX_VALUE

        val pending = dao.getPendingLocalDelete()
        if (pending.isNotEmpty()) {
            logger?.i(TAG, "launchReview existing pending | count=${pending.size} ageDays=$ageDays")
            startReview()
            return@withContext Result.success(pending.size)
        }

        val records = dao.getUploadedLocalPresentBefore(cutoff)
        if (records.isEmpty()) {
            logger?.i(TAG, "launchReview no records | ageDays=$ageDays")
            return@withContext Result.failure(RuntimeException("No backed-up photos to free up"))
        }

        dao.markPendingLocalDelete(records.map { it.id })

        val totalSize = records.sumOf { it.size }
        logger?.i(TAG, "launchReview | count=${records.size} totalSize=$totalSize ageDays=$ageDays")

        startReview()

        Result.success(records.size)
    }
}
