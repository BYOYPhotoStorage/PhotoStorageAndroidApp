package com.hriyaan.photostorage.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.hriyaan.photostorage.PhotoBackupApp
import com.hriyaan.photostorage.b2.S3ClientFactory
import com.hriyaan.photostorage.b2.S3Config
import com.hriyaan.photostorage.b2.S3KeyBuilder
import com.hriyaan.photostorage.b2.S3Uploader
import com.hriyaan.photostorage.data.FileLogger
import com.hriyaan.photostorage.data.MediaStorePhoto
import com.hriyaan.photostorage.data.UploadDao
import com.hriyaan.photostorage.data.UploadRecord
import com.hriyaan.photostorage.dedup.DuplicateDetector
import com.hriyaan.photostorage.media.MediaItem
import com.hriyaan.photostorage.media.MediaStoreScanner
import com.hriyaan.photostorage.notification.UploadNotificationManager
import com.hriyaan.photostorage.thumbnail.ThumbnailGen

class NightlyScanWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as PhotoBackupApp
        val indexShardManager = app.indexShardManager
        indexShardManager.loadAllArchives()
        val uploadDao = UploadDao(indexShardManager)
        val prefsStore = app.prefsStore
        val scanner = MediaStoreScanner(applicationContext)
        val duplicateDetector = DuplicateDetector(applicationContext, uploadDao)
        val logger = FileLogger.getInstance(applicationContext)

        val deletedPhotoDao = app.metadataDatabase.deletedPhotoDao

        val s3Uploader = prefsStore.getCredentials()?.let { creds ->
            try {
                val config = S3Config.forBucket(creds.bucketName)
                val client = S3ClientFactory.create(creds, config)
                S3Uploader(client, creds.bucketName)
            } catch (e: Exception) {
                logger.e(TAG, "doWork failed to create s3Uploader", e)
                null
            }
        }

        val selectedBuckets = prefsStore.getEffectiveBucketIds()
        val sinceFromInput = inputData.getLong(KEY_SINCE, -1L).takeIf { it >= 0L }
        val sinceArg = (sinceFromInput ?: prefsStore.getLastScanTimestamp()).takeIf { it > 0L }
        val firstBackupSince = prefsStore.getFirstBackupSince()
        logger.i(TAG, "doWork start | since=$sinceArg bucketCount=${selectedBuckets.size} firstBackupSince=$firstBackupSince")

        val items = scanner.scanImages(sinceArg, bucketIds = selectedBuckets) +
            scanner.scanVideos(sinceArg, bucketIds = selectedBuckets)
        logger.i(TAG, "scan complete | items=${items.size}")

        var enqueuedCount = 0
        var duplicateCount = 0
        var outOfScope = 0
        for (item in items) {
            if (firstBackupSince > 0 && item.dateTaken < firstBackupSince) {
                outOfScope++
                continue
            }
            val dupResult = duplicateDetector.isDuplicate(item.toMediaStorePhoto())
            if (dupResult is com.hriyaan.photostorage.dedup.DuplicateResult.Duplicate) {
                duplicateCount++
                continue
            }

            val photoPath = S3KeyBuilder.photoKey(item.filename, item.dateTaken)
            val thumbPath = S3KeyBuilder.thumbnailKey(item.filename, item.dateTaken)

            uploadDao.insert(
                UploadRecord(
                    localUri = item.uri.toString(),
                    filename = item.filename,
                    size = item.size,
                    dateTaken = item.dateTaken,
                    photoB2Path = photoPath,
                    thumbnailB2Path = thumbPath,
                    status = UploadDao.STATUS_PENDING,
                    uploadedAt = null,
                    mediaType = item.mediaType.toDbValue(),
                    bucketId = item.bucketId
                )
            )
            enqueuedCount++
        }

        prefsStore.setLastScanTimestamp(System.currentTimeMillis())
        logger.i(TAG, "enqueue complete | enqueued=$enqueuedCount duplicates=$duplicateCount outOfScope=$outOfScope")

        if (enqueuedCount > 0) {
            IndexSyncDebouncer.trigger(applicationContext)
            val uploader = s3Uploader
            if (uploader != null) {
                val worker = UploadWorker(
                    applicationContext,
                    indexShardManager,
                    uploader,
                    ThumbnailGen(applicationContext),
                    UploadNotificationManager(applicationContext)
                )
                logger.i(TAG, "triggering processQueue | enqueued=$enqueuedCount")
                worker.processQueue()
            } else {
                logger.w(TAG, "doWork: no credentials, skipping processQueue")
            }
        }

        val uploader = s3Uploader
        if (uploader != null) {
            try {
                val stats = LocalDeletionSyncHelper.sync(applicationContext, prefsStore, indexShardManager, deletedPhotoDao, uploader)
                logger.i(TAG, "localDeletionSync | checked=${stats.checked} cloudDeleted=${stats.cloudDeleted}")
                if (stats.cloudDeleted > 0) {
                    IndexSyncDebouncer.trigger(applicationContext)
                    MetadataSyncDebouncer.trigger(applicationContext)
                }
            } catch (e: Exception) {
                logger.e(TAG, "localDeletionSync failed", e)
            }
        }

        val restoredCount = RestoreDetectionHelper.checkRestored(applicationContext, indexShardManager, deletedPhotoDao, logger)
        if (restoredCount > 0) {
            logger.i(TAG, "restored photos | count=$restoredCount")
            IndexSyncDebouncer.trigger(applicationContext)
            val uploader = s3Uploader
            if (uploader != null) {
                val worker = UploadWorker(
                    applicationContext,
                    indexShardManager,
                    uploader,
                    ThumbnailGen(applicationContext),
                    UploadNotificationManager(applicationContext)
                )
                worker.processQueue()
            }
        }

        logger.i(TAG, "doWork success")
        return Result.success()
    }

    private fun MediaItem.toMediaStorePhoto(): MediaStorePhoto = MediaStorePhoto(
        id = 0L,
        uri = uri,
        filename = filename,
        size = size,
        dateTakenMs = dateTaken
    )

    companion object {
        private const val TAG = "NightlyScanWorker"
        const val KEY_SINCE = "since"
    }
}
