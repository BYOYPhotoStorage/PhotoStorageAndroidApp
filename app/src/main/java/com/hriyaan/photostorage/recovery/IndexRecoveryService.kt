package com.hriyaan.photostorage.recovery

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import com.hriyaan.photostorage.b2.S3Uploader
import com.hriyaan.photostorage.data.MetadataDatabase
import com.hriyaan.photostorage.data.PrefsStore
import com.hriyaan.photostorage.data.UploadDao
import com.hriyaan.photostorage.data.UploadDatabase
import com.hriyaan.photostorage.worker.ArchiveShardSyncWorker
import com.hriyaan.photostorage.index.IndexShardManager
import com.hriyaan.photostorage.index.IndexShardManifest
import com.hriyaan.photostorage.worker.IndexSyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class RemoteIndexInfo(val lastModified: Long?)
data class RestoreOutcome(val photoCount: Int, val latestUploadedAt: Long?)

class IndexRecoveryService(
    private val context: Context,
    private val s3Uploader: S3Uploader,
    private val indexShardManager: IndexShardManager,
    private val prefsStore: PrefsStore
) {

    private val uploadDao = UploadDao(indexShardManager)

    suspend fun hasRemoteIndex(): Result<RemoteIndexInfo?> = withContext(Dispatchers.IO) {
        s3Uploader.headObject(ArchiveShardSyncWorker.MANIFEST_B2_PATH).map { exists ->
            if (exists) RemoteIndexInfo(lastModified = null) else null
        }
    }

    suspend fun downloadAndRestore(
        progress: (Float) -> Unit = {}
    ): Result<RestoreOutcome> = withContext(Dispatchers.IO) {
        val logger = com.hriyaan.photostorage.data.FileLogger.getInstance(context)
        val tempDir = File(context.cacheDir, "restore-${System.currentTimeMillis()}").apply { mkdirs() }

        try {
            val manifestResult = s3Uploader.downloadObject(
                ArchiveShardSyncWorker.MANIFEST_B2_PATH,
                File(tempDir, "manifest.json")
            )

            val manifest: IndexShardManifest
            if (manifestResult.isSuccess) {
                manifest = IndexShardManifest.fromJson(File(tempDir, "manifest.json").readText())
            } else {
                logger.i(TAG, "Manifest not found, falling back to legacy index")
                val legacyResult = s3Uploader.downloadObject(
                    IndexSyncWorker.INDEX_B2_PATH,
                    File(tempDir, LEGACY_FILE)
                )
                if (legacyResult.isFailure) {
                    return@withContext Result.failure(
                        legacyResult.exceptionOrNull() ?: IllegalStateException("download failed")
                    )
                }
                manifest = legacyToManifest(File(tempDir, LEGACY_FILE))
            }

            val filesToDownload = mutableListOf(
                manifest.activeShard.remotePath to manifest.activeShard.localFile,
                manifest.metadata.remotePath to manifest.metadata.localFile
            )
            for (archive in manifest.archives) {
                filesToDownload += archive.remotePath to archive.localFile
            }

            val destDir = indexShardManager.shardsDir
            val oldDir = File(context.cacheDir, "index-backup-${System.currentTimeMillis()}")
            if (destDir.exists()) {
                destDir.renameTo(oldDir)
            }
            destDir.mkdirs()

            var downloaded = 0
            val total = filesToDownload.size
            for ((remotePath, fileName) in filesToDownload) {
                val destFile = File(destDir, fileName)
                val result = s3Uploader.downloadObject(remotePath, destFile)
                if (result.isFailure) {
                    val ex = result.exceptionOrNull() ?: RuntimeException("Download failed")
                    logger.e(TAG, "Failed to download $remotePath", ex)
                    return@withContext Result.failure(ex)
                }
                downloaded++
                progress(downloaded / total.toFloat())
            }

            val metadataDest = context.getDatabasePath(MetadataDatabase.DB_NAME)
            val metadataSrc = File(destDir, manifest.metadata.localFile)
            if (metadataSrc.exists()) {
                metadataSrc.copyTo(metadataDest, overwrite = true)
            }

            indexShardManager.saveManifest(manifest)
            indexShardManager.refreshManifestFromDisk()
            indexShardManager.loadAllArchives()

            prefsStore.setIndexSyncPendingChanges(0)
            prefsStore.setMetadataSyncPendingChanges(0)

            val photoCount = uploadDao.getCloudView().size
            val latestUploadedAt = uploadDao.getLatestUploadedAt()
            Result.success(RestoreOutcome(photoCount, latestUploadedAt))
        } finally {
            tempDir.deleteRecursively()
        }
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

        if (records.any { it.mediaType == UploadDao.MEDIA_TYPE_VIDEO }) {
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

    private fun legacyToManifest(legacyFile: File): IndexShardManifest {
        val db = android.database.sqlite.SQLiteDatabase.openDatabase(
            legacyFile.absolutePath,
            null,
            android.database.sqlite.SQLiteDatabase.OPEN_READONLY
        )
        db.use {
            val hasUploads = it.rawQuery(
                "SELECT name FROM sqlite_master WHERE type='table' AND name='uploads'",
                null
            ).use { c -> c.moveToFirst() }
            if (!hasUploads) throw IllegalStateException("Legacy index is missing the uploads table")
            val version = it.version
            if (version > UploadDatabase.DB_VERSION) {
                throw IndexTooNewException(version, UploadDatabase.DB_VERSION)
            }
        }

        val dest = File(indexShardManager.shardsDir, "active.sqlite")
        legacyFile.copyTo(dest, overwrite = true)
        return IndexShardManifest(
            activeShard = IndexShardManifest.ShardEntry(
                generation = 0,
                minDateTaken = 0L,
                maxDateTaken = 0L,
                recordCount = 0,
                localFile = "active.sqlite",
                remotePath = IndexSyncWorker.INDEX_B2_PATH,
                lastSyncedHash = null
            ),
            metadata = IndexShardManifest.MetadataEntry(
                localFile = MetadataDatabase.DB_NAME,
                remotePath = "index/metadata.sqlite",
                lastSyncedHash = null
            ),
            archives = emptyList()
        )
    }

    private fun bucketSelection(bucketIds: Set<String>?, isImage: Boolean): Pair<String?, Array<String>?> {
        if (bucketIds.isNullOrEmpty()) return null to null
        val column = if (isImage) MediaStore.Images.Media.BUCKET_ID else MediaStore.Video.Media.BUCKET_ID
        val placeholders = bucketIds.joinToString(",") { "?" }
        return "$column IN ($placeholders)" to bucketIds.toTypedArray()
    }

    class IndexTooNewException(val fileVersion: Int, val appVersion: Int) :
        IllegalStateException("Index schema $fileVersion is newer than app schema $appVersion")

    companion object {
        private const val TAG = "IndexRecoveryService"
        private const val LEGACY_FILE = "legacy-index.sqlite"
    }
}
