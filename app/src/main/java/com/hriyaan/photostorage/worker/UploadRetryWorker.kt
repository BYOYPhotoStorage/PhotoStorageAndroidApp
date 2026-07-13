package com.hriyaan.photostorage.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.hriyaan.photostorage.PhotoBackupApp
import com.hriyaan.photostorage.b2.S3ClientFactory
import com.hriyaan.photostorage.b2.S3Config
import com.hriyaan.photostorage.b2.S3Uploader
import com.hriyaan.photostorage.data.FileLogger
import com.hriyaan.photostorage.notification.UploadNotificationManager
import com.hriyaan.photostorage.thumbnail.ThumbnailGen

class UploadRetryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val logger = FileLogger.getInstance(applicationContext)
        logger.i(TAG, "doWork start")

        val app = applicationContext as PhotoBackupApp
        val prefsStore = app.prefsStore

        if (!prefsStore.isAutoUploadEnabled()) {
            logger.i(TAG, "autoUpload disabled, skipping")
            return Result.success()
        }

        app.indexShardManager.loadAllArchives()

        val creds = prefsStore.getCredentials()
        if (creds == null) {
            logger.w(TAG, "no credentials, skipping")
            return Result.success()
        }

        val uploader = try {
            val config = S3Config.forBucket(creds.bucketName)
            val client = S3ClientFactory.create(creds, config)
            S3Uploader(client, creds.bucketName)
        } catch (e: Exception) {
            logger.e(TAG, "failed to create uploader", e)
            return Result.success()
        }

        val worker = UploadWorker(
            applicationContext,
            app.indexShardManager,
            uploader,
            ThumbnailGen(applicationContext),
            UploadNotificationManager(applicationContext)
        )
        worker.processQueue()

        logger.i(TAG, "doWork success")
        return Result.success()
    }

    companion object {
        private const val TAG = "UploadRetryWorker"
    }
}
