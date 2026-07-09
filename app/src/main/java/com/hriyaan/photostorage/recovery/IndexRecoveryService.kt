package com.hriyaan.photostorage.recovery

import android.content.ContentUris
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.provider.MediaStore
import com.hriyaan.photostorage.b2.S3Uploader
import com.hriyaan.photostorage.data.PrefsStore
import com.hriyaan.photostorage.data.UploadDao
import com.hriyaan.photostorage.data.UploadDatabase
import com.hriyaan.photostorage.worker.IndexSyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class RemoteIndexInfo(val lastModified: Long?)
data class RestoreOutcome(val photoCount: Int, val latestUploadedAt: Long?)

class IndexRecoveryService(
    private val context: Context,
    private val s3Uploader: S3Uploader,
    private val uploadDao: UploadDao,
    private val uploadDatabase: UploadDatabase,
    private val prefsStore: PrefsStore
) {

    suspend fun hasRemoteIndex(): Result<RemoteIndexInfo?> = withContext(Dispatchers.IO) {
        s3Uploader.headObject(IndexSyncWorker.INDEX_B2_PATH).map { exists ->
            if (exists) RemoteIndexInfo(lastModified = null) else null
        }
    }

    suspend fun downloadAndRestore(
        @Suppress("UNUSED_PARAMETER") progress: (Float) -> Unit = {}
    ): Result<RestoreOutcome> = withContext(Dispatchers.IO) {
        val temp = File(context.cacheDir, "restore-${System.currentTimeMillis()}.sqlite")

        val downloadResult = s3Uploader.downloadObject(IndexSyncWorker.INDEX_B2_PATH, temp)
        if (downloadResult.isFailure) {
            runCatching { temp.delete() }
            return@withContext Result.failure(
                downloadResult.exceptionOrNull() ?: IllegalStateException("download failed")
            )
        }

        val validationError = validateRestoredFile(temp)
        if (validationError != null) {
            runCatching { temp.delete() }
            return@withContext Result.failure(validationError)
        }

        try {
            uploadDatabase.close()
            val dest = context.getDatabasePath(UploadDatabase.DB_NAME)
            dest.parentFile?.mkdirs()
            temp.copyTo(dest, overwrite = true)
            temp.delete()
        } catch (t: Throwable) {
            runCatching { temp.delete() }
            return@withContext Result.failure(t)
        }

        prefsStore.setLastSyncedIndexHash(null)

        val photoCount = uploadDao.getCloudView().size
        val latestUploadedAt = uploadDao.getLatestUploadedAt()
        Result.success(RestoreOutcome(photoCount, latestUploadedAt))
    }

    suspend fun reconcileLocalPresent() = withContext(Dispatchers.IO) {
        val records = uploadDao.getCloudView()
        if (records.isEmpty()) return@withContext

        data class Key(val filename: String, val size: Long, val mediaType: String)
        val recordsByKey = records.associateBy { Key(it.filename, it.size, it.mediaType) }

        val found = mutableMapOf<Long, String>()
        val selectedBuckets = prefsStore.getEffectiveBucketIds()

        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.SIZE
        )
        val (selection, selectionArgs) = bucketSelection(selectedBuckets, isImage = true)
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            null
        )?.use { c ->
            val idIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val nameIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val sizeIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
            while (c.moveToNext()) {
                val filename = c.getString(nameIdx) ?: continue
                val size = c.getLong(sizeIdx)
                val match = recordsByKey[Key(filename, size, UploadDao.MEDIA_TYPE_PHOTO)] ?: continue
                val id = c.getLong(idIdx)
                val uri = ContentUris.withAppendedId(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    id
                ).toString()
                found[match.id] = uri
            }
        }

        if (prefsStore.getVideosEnabled()) {
            val videoProjection = arrayOf(
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.SIZE
            )
            val (videoSelection, videoSelectionArgs) = bucketSelection(selectedBuckets, isImage = false)
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                videoProjection,
                videoSelection,
                videoSelectionArgs,
                null
            )?.use { c ->
                val idIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val sizeIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                while (c.moveToNext()) {
                    val filename = c.getString(nameIdx) ?: continue
                    val size = c.getLong(sizeIdx)
                    val match = recordsByKey[Key(filename, size, UploadDao.MEDIA_TYPE_VIDEO)] ?: continue
                    val id = c.getLong(idIdx)
                    val uri = ContentUris.withAppendedId(
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                        id
                    ).toString()
                    found[match.id] = uri
                }
            }
        }

        val notFound = records.map { it.id }.toSet() - found.keys
        for ((id, uri) in found) {
            uploadDao.setLocalPresentAndUri(id, true, uri)
        }
        for (id in notFound) {
            val record = records.first { it.id == id }
            uploadDao.setLocalPresentAndUri(id, false, record.localUri)
        }
    }

    private fun bucketSelection(bucketIds: Set<String>?, isImage: Boolean): Pair<String?, Array<String>?> {
        if (bucketIds.isNullOrEmpty()) return null to null
        val column = if (isImage) MediaStore.Images.Media.BUCKET_ID else MediaStore.Video.Media.BUCKET_ID
        val placeholders = bucketIds.joinToString(",") { "?" }
        return "$column IN ($placeholders)" to bucketIds.toTypedArray()
    }

    private fun validateRestoredFile(file: File): Throwable? {
        return try {
            SQLiteDatabase.openDatabase(
                file.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY
            ).use { db ->
                val hasUploads = db.rawQuery(
                    "SELECT name FROM sqlite_master WHERE type='table' AND name='uploads'",
                    null
                ).use { c -> c.moveToFirst() }
                if (!hasUploads) {
                    return IllegalStateException("Index is missing the uploads table")
                }
                val version = db.version
                if (version > UploadDatabase.DB_VERSION) {
                    return IndexTooNewException(version, UploadDatabase.DB_VERSION)
                }
            }
            null
        } catch (t: Throwable) {
            t
        }
    }

    class IndexTooNewException(val fileVersion: Int, val appVersion: Int) :
        IllegalStateException("Index schema $fileVersion is newer than app schema $appVersion")
}
