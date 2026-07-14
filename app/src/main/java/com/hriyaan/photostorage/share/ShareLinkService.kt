package com.hriyaan.photostorage.share

import android.content.Context
import com.hriyaan.photostorage.b2.S3Uploader
import com.hriyaan.photostorage.data.ShareLinkDao
import com.hriyaan.photostorage.data.ShareLinkRecord
import com.hriyaan.photostorage.data.UploadDao
import com.hriyaan.photostorage.gallery.GalleryItem
import com.hriyaan.photostorage.index.IndexShardManager
import com.hriyaan.photostorage.worker.MetadataSyncDebouncer

class ShareLinkService(
    private val context: Context,
    private val s3Uploader: S3Uploader,
    private val shareLinkDao: ShareLinkDao,
    private val indexShardManager: IndexShardManager
) {

    private val uploadDao = UploadDao(indexShardManager)

    suspend fun createLink(item: GalleryItem, ttl: ShareLinkTtl): Result<ShareLinkRecord> {
        val record = when (item) {
            is GalleryItem.CloudOnly -> item.uploadRecord
            is GalleryItem.Synced -> item.uploadRecord
            is GalleryItem.LocalOnly -> return Result.failure(IllegalStateException("Not cloud-backed"))
        }

        val loadedRecord = if (record.shardName == null || record.shardName == "active.sqlite") {
            record
        } else {
            indexShardManager.ensureArchiveLoaded(record.dateTaken)
            uploadDao.getById(record.id) ?: record
        }

        val b2Path = loadedRecord.photoB2Path ?: return Result.failure(IllegalStateException("No B2 path"))

        val url = s3Uploader.presignGetUrl(b2Path, ttl.seconds).getOrElse {
            return Result.failure(it)
        }

        val now = System.currentTimeMillis()
        val linkRecord = ShareLinkRecord(
            uploadId = loadedRecord.id,
            photoB2Path = b2Path,
            url = url,
            createdAt = now,
            expiresAt = ttl.expiryFromNow(now)
        )

        val newId = shareLinkDao.insert(linkRecord)
        MetadataSyncDebouncer.trigger(context)
        return Result.success(linkRecord.copy(id = newId))
    }

    suspend fun activeLinks(now: Long = System.currentTimeMillis()): List<ShareLinkRecord> {
        return shareLinkDao.getActive(now)
    }
}
