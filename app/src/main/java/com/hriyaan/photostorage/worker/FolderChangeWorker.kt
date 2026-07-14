package com.hriyaan.photostorage.worker

import android.content.Context
import android.provider.MediaStore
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class FolderChangeWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext as PhotoBackupApp
        val prefs = app.prefsStore
        val indexShardManager = app.indexShardManager
        indexShardManager.loadAllArchives()
        val dao = UploadDao(indexShardManager)
        val scanner = MediaStoreScanner(applicationContext)
        val duplicateDetector = DuplicateDetector(applicationContext, dao)
        val logger = FileLogger.getInstance(applicationContext)

        val added = inputData.getStringArray(KEY_ADDED_BUCKET_IDS)?.toSet() ?: emptySet()
        val removed = inputData.getStringArray(KEY_REMOVED_BUCKET_IDS)?.toSet() ?: emptySet()
        logger.i(TAG, "doWork start | added=${added.size} removed=${removed.size}")

        if (added.isNotEmpty()) {
            backfillUploads(added, prefs, dao, scanner, duplicateDetector, app, logger)
        }

        if (removed.isNotEmpty()) {
            removeCloudCopies(removed, dao, app, logger)
        }

        logger.i(TAG, "doWork success")
        Result.success()
    }

    private suspend fun backfillUploads(
        added: Set<String>,
        prefs: com.hriyaan.photostorage.data.PrefsStore,
        dao: UploadDao,
        scanner: MediaStoreScanner,
        duplicateDetector: DuplicateDetector,
        app: PhotoBackupApp,
        logger: FileLogger
    ) {
        val firstBackupSince = prefs.getFirstBackupSince()
        val since = firstBackupSince.takeIf { it > 0L }

        val photos = scanner.scanImages(
            since = since,
            dateColumn = MediaStore.Images.Media.DATE_TAKEN,
            bucketIds = added
        )
        val videos = scanner.scanVideos(
            since = since,
            dateColumn = MediaStore.Video.Media.DATE_TAKEN,
            bucketIds = added
        )
        val items = photos + videos
        logger.i(TAG, "backfill scan | items=${items.size} photos=${photos.size} videos=${videos.size}")

        var enqueued = 0
        for (item in items) {
            if (firstBackupSince > 0L && item.dateTaken < firstBackupSince) {
                continue
            }
            if (duplicateDetector.isDuplicate(item.toMediaStorePhoto()) is com.hriyaan.photostorage.dedup.DuplicateResult.Duplicate) {
                continue
            }

            val photoPath = S3KeyBuilder.photoKey(item.filename, item.dateTaken)
            val thumbPath = S3KeyBuilder.thumbnailKey(item.filename, item.dateTaken)

            dao.insert(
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
            enqueued++
        }

        logger.i(TAG, "backfill enqueued | count=$enqueued")
        if (enqueued > 0) {
            IndexSyncDebouncer.trigger(applicationContext)
            app.galleryRepository.invalidate()
            val creds = prefs.getCredentials()
            if (creds != null) {
                val config = S3Config.forBucket(creds.bucketName)
                val client = S3ClientFactory.create(creds, config)
                val s3Uploader = S3Uploader(client, creds.bucketName)
                val worker = UploadWorker(
                    applicationContext,
                    app.indexShardManager,
                    s3Uploader,
                    ThumbnailGen(applicationContext),
                    UploadNotificationManager(applicationContext)
                )
                worker.processQueue()
            } else {
                logger.w(TAG, "backfill: no credentials, skipping processQueue")
            }
        }
    }

    private suspend fun removeCloudCopies(
        removed: Set<String>,
        dao: UploadDao,
        app: PhotoBackupApp,
        logger: FileLogger
    ) {
        val records = dao.getUploadedByBucketIds(removed)
        logger.i(TAG, "removeCloudCopies | records=${records.size}")
        if (records.isEmpty()) return

        val creds = app.prefsStore.getCredentials()
        if (creds == null) {
            logger.w(TAG, "removeCloudCopies: no credentials, skipping")
            return
        }

        val config = S3Config.forBucket(creds.bucketName)
        val client = S3ClientFactory.create(creds, config)
        val s3Uploader = S3Uploader(client, creds.bucketName)

        var deleted = 0
        var failed = 0
        for (record in records) {
            val paths = listOfNotNull(
                record.photoB2Path?.takeIf { it.isNotEmpty() },
                record.thumbnailB2Path?.takeIf { it.isNotEmpty() },
                record.originalPathB2?.takeIf { it.isNotEmpty() }
            )
            val allDeleted = paths.all { path ->
                s3Uploader.deleteObjectPermanently(path).isSuccess
            }
            if (allDeleted) {
                dao.hardDelete(record.id)
                deleted++
            } else {
                failed++
            }
        }

        logger.i(TAG, "removeCloudCopies done | deleted=$deleted failed=$failed")
        if (deleted > 0) {
            IndexSyncDebouncer.trigger(applicationContext)
            ArchiveShardSyncScheduler.scheduleNow(applicationContext)
            app.galleryRepository.invalidate()
        }
    }

    private fun MediaItem.toMediaStorePhoto(): MediaStorePhoto = MediaStorePhoto(
        id = 0L,
        uri = uri,
        filename = filename,
        size = size,
        dateTakenMs = dateTaken
    )

    companion object {
        private const val TAG = "FolderChangeWorker"
        const val KEY_ADDED_BUCKET_IDS = "added_bucket_ids"
        const val KEY_REMOVED_BUCKET_IDS = "removed_bucket_ids"
    }
}
