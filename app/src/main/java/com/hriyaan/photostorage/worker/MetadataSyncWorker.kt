package com.hriyaan.photostorage.worker

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import aws.smithy.kotlin.runtime.content.ByteStream
import com.hriyaan.photostorage.PhotoBackupApp
import com.hriyaan.photostorage.b2.S3ClientFactory
import com.hriyaan.photostorage.b2.S3Config
import com.hriyaan.photostorage.b2.S3Uploader
import com.hriyaan.photostorage.data.MetadataDatabase
import com.hriyaan.photostorage.util.HashUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class MetadataSyncWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext as PhotoBackupApp
        val prefs = app.prefsStore
        val creds = prefs.getCredentials() ?: return@withContext successAndReset(prefs)
        val metadataDb = app.metadataDatabase

        metadataDb.writableDatabase.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }

        val metadataFile = applicationContext.getDatabasePath(MetadataDatabase.DB_NAME)
        if (!metadataFile.exists()) return@withContext successAndReset(prefs)

        val temp = File(applicationContext.cacheDir, "metadata-index-${System.currentTimeMillis()}.sqlite")
        var uploader: S3Uploader? = null
        try {
            metadataFile.copyTo(temp, overwrite = true)
            val hash = HashUtils.sha256Hex(temp)

            val manifest = app.indexShardManager.manifest()
            if (hash == manifest.metadata.lastSyncedHash) {
                Log.i(TAG, "Metadata unchanged, skipping upload")
                return@withContext successAndReset(prefs)
            }

            val bytes = temp.readBytes()
            val config = S3Config.forBucket(creds.bucketName)
            val client = S3ClientFactory.create(creds, config)
            uploader = S3Uploader(client, creds.bucketName)
            val uploadResult = uploader.upload(
                key = METADATA_B2_PATH,
                contentType = "application/octet-stream",
                contentLength = bytes.size.toLong(),
                body = ByteStream.fromBytes(bytes)
            )
            if (uploadResult.isFailure) {
                Log.w(TAG, "Metadata upload failed", uploadResult.exceptionOrNull())
                return@withContext Result.retry()
            }

            manifest.metadata.lastSyncedHash = hash
            app.indexShardManager.saveManifest(manifest)

            Log.i(TAG, "Metadata uploaded to $METADATA_B2_PATH")
            successAndReset(prefs)
        } catch (t: Throwable) {
            Log.w(TAG, "Metadata sync failed", t)
            Result.retry()
        } finally {
            uploader?.close()
            temp.delete()
        }
    }

    private fun successAndReset(prefs: com.hriyaan.photostorage.data.PrefsStore): Result {
        prefs.setMetadataSyncPendingChanges(0)
        return Result.success()
    }

    companion object {
        const val METADATA_B2_PATH = "index/metadata.sqlite"
        private const val TAG = "MetadataSyncWorker"
    }
}
