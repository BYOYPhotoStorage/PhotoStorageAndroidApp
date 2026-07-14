package com.hriyaan.photostorage.worker

import android.content.Context
import android.net.Uri
import com.hriyaan.photostorage.b2.S3Uploader
import com.hriyaan.photostorage.data.DeletedPhotoDao
import com.hriyaan.photostorage.data.DeletedPhotoRecord
import com.hriyaan.photostorage.data.FileLogger
import com.hriyaan.photostorage.data.PrefsStore
import com.hriyaan.photostorage.data.UploadDao
import com.hriyaan.photostorage.gallery.ThumbnailSourceResolver
import com.hriyaan.photostorage.index.IndexShardManager
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

object LocalDeletionSyncHelper {
    data class SyncStats(val checked: Int, val cloudDeleted: Int)

    private const val TAG = "LocalDeletionSyncHelper"

    suspend fun sync(
        context: Context,
        prefs: PrefsStore,
        indexShardManager: IndexShardManager,
        deletedPhotoDao: DeletedPhotoDao,
        s3Uploader: S3Uploader
    ): SyncStats {
        val logger = FileLogger.getInstance(context)
        indexShardManager.loadAllArchives()
        return sync(
            prefs = prefs,
            dao = UploadDao(indexShardManager),
            deletedPhotoDao = deletedPhotoDao,
            cloudObjectDeleter = CloudObjectDeleter { path -> s3Uploader.deleteObjectPermanently(path) },
            isLocalUriAvailable = { uriString ->
                val uri = runCatching { Uri.parse(uriString) }.getOrNull()
                uri != null && ThumbnailSourceResolver.isLocalUriAvailable(context, uri)
            },
            logger = logger
        )
    }

    internal suspend fun sync(
        prefs: LocalDeletionPrefs,
        dao: LocalDeletionDao,
        deletedPhotoDao: DeletedPhotoDao,
        cloudObjectDeleter: CloudObjectDeleter,
        isLocalUriAvailable: (String) -> Boolean,
        logger: FileLogger?
    ): SyncStats {
        if (!prefs.isSyncLocalDeletionsEnabled()) {
            logger?.i(TAG, "sync skipped | disabled")
            return SyncStats(0, 0)
        }

        val records = dao.getLocalPresentUploaded()
        logger?.i(TAG, "sync start | count=${records.size}")

        var checked = 0
        var cloudDeleted = 0
        for (record in records) {
            checked++
            if (isLocalUriAvailable(record.localUri)) {
                logger?.d(TAG, "sync local present | id=${record.id} uri=${record.localUri}")
                continue
            }

            val paths = listOfNotNull(
                record.photoB2Path?.takeIf { it.isNotEmpty() },
                record.thumbnailB2Path?.takeIf { it.isNotEmpty() },
                record.originalPathB2?.takeIf { it.isNotEmpty() }
            )
            if (paths.isEmpty()) {
                logger?.w(TAG, "sync no cloud paths | id=${record.id}")
                continue
            }

            val result = deleteCloudObjects(cloudObjectDeleter, paths)
            result.fold(
                onSuccess = {
                    dao.hardDelete(record.id)
                    deletedPhotoDao.insert(
                        DeletedPhotoRecord(
                            filename = record.filename,
                            size = record.size,
                            dateTaken = record.dateTaken,
                            mediaType = record.mediaType,
                            bucketId = record.bucketId
                        )
                    )
                    cloudDeleted++
                    logger?.i(TAG, "sync cloud deleted | id=${record.id}")
                },
                onFailure = { e ->
                    logger?.e(TAG, "sync cloud delete failed | id=${record.id}", e)
                }
            )
        }

        logger?.i(TAG, "sync complete | checked=$checked cloudDeleted=$cloudDeleted")
        return SyncStats(checked, cloudDeleted)
    }

    private suspend fun deleteCloudObjects(
        cloudObjectDeleter: CloudObjectDeleter,
        paths: List<String>
    ): Result<Unit> = coroutineScope {
        val jobs = paths.map { path -> async { cloudObjectDeleter.deleteObjectPermanently(path) } }
        val results = jobs.awaitAll()
        val failure = results.firstOrNull { it.isFailure }
        if (failure != null) {
            Result.failure(failure.exceptionOrNull() ?: RuntimeException("Cloud delete failed"))
        } else {
            Result.success(Unit)
        }
    }
}
