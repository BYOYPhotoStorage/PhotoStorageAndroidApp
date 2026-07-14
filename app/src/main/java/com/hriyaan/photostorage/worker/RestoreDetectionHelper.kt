package com.hriyaan.photostorage.worker

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.hriyaan.photostorage.b2.S3KeyBuilder
import com.hriyaan.photostorage.data.DeletedPhotoDao
import com.hriyaan.photostorage.data.DeletedPhotoRecord
import com.hriyaan.photostorage.data.FileLogger
import com.hriyaan.photostorage.data.UploadDao
import com.hriyaan.photostorage.data.UploadRecord
import com.hriyaan.photostorage.index.IndexShardManager
import java.util.concurrent.TimeUnit

object RestoreDetectionHelper {

    private const val TAG = "RestoreDetectionHelper"
    private val LOOKBACK_MS = TimeUnit.HOURS.toMillis(24)

    fun checkRestored(
        context: Context,
        indexShardManager: IndexShardManager,
        deletedPhotoDao: DeletedPhotoDao,
        logger: FileLogger? = null
    ): Int {
        indexShardManager.loadAllArchives()
        val uploadDao = UploadDao(indexShardManager)
        val cutoff = System.currentTimeMillis() - LOOKBACK_MS
        deletedPhotoDao.deleteOlderThan(cutoff)
        val candidates = deletedPhotoDao.getRecent(cutoff)
        if (candidates.isEmpty()) return 0

        logger?.i(TAG, "checkRestored start | candidates=${candidates.size}")

        var restored = 0
        for (candidate in candidates) {
            val uri = findRestoredUri(context, candidate, logger)
            if (uri == null) continue

            uploadDao.insert(
                UploadRecord(
                    localUri = uri.toString(),
                    filename = candidate.filename,
                    size = candidate.size,
                    dateTaken = candidate.dateTaken,
                    photoB2Path = S3KeyBuilder.photoKey(candidate.filename, candidate.dateTaken),
                    thumbnailB2Path = S3KeyBuilder.thumbnailKey(candidate.filename, candidate.dateTaken),
                    status = UploadDao.STATUS_PENDING,
                    uploadedAt = null,
                    mediaType = candidate.mediaType,
                    bucketId = candidate.bucketId
                )
            )
            deletedPhotoDao.delete(candidate.id)
            restored++
            logger?.i(TAG, "checkRestored restored | id=${candidate.id} filename=${candidate.filename} uri=$uri")
        }

        logger?.i(TAG, "checkRestored complete | restored=$restored")
        return restored
    }

    private fun findRestoredUri(
        context: Context,
        candidate: DeletedPhotoRecord,
        logger: FileLogger?
    ): Uri? {
        val contentUri = if (candidate.mediaType == UploadDao.MEDIA_TYPE_VIDEO) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val displayNameColumn = if (candidate.mediaType == UploadDao.MEDIA_TYPE_VIDEO) {
            MediaStore.Video.Media.DISPLAY_NAME
        } else {
            MediaStore.Images.Media.DISPLAY_NAME
        }
        val sizeColumn = if (candidate.mediaType == UploadDao.MEDIA_TYPE_VIDEO) {
            MediaStore.Video.Media.SIZE
        } else {
            MediaStore.Images.Media.SIZE
        }
        val dateTakenColumn = if (candidate.mediaType == UploadDao.MEDIA_TYPE_VIDEO) {
            MediaStore.Video.Media.DATE_TAKEN
        } else {
            MediaStore.Images.Media.DATE_TAKEN
        }

        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            displayNameColumn,
            sizeColumn,
            dateTakenColumn
        )

        context.contentResolver.query(
            contentUri,
            projection,
            "$displayNameColumn = ? AND (${MediaStore.MediaColumns.IS_TRASHED} = 0 OR ${MediaStore.MediaColumns.IS_TRASHED} IS NULL)",
            arrayOf(candidate.filename),
            null
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val sizeCol = cursor.getColumnIndexOrThrow(sizeColumn)
            val dateTakenCol = cursor.getColumnIndexOrThrow(dateTakenColumn)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val size = if (cursor.isNull(sizeCol)) 0L else cursor.getLong(sizeCol)
                val dateTaken = if (cursor.isNull(dateTakenCol)) {
                    0L
                } else {
                    cursor.getLong(dateTakenCol)
                }

                if (size == candidate.size && dateTaken == candidate.dateTaken) {
                    return Uri.withAppendedPath(contentUri, id.toString())
                }
            }
        }

        logger?.d(TAG, "checkRestored not found | filename=${candidate.filename}")
        return null
    }
}
