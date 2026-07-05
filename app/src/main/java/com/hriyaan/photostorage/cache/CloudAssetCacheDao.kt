package com.hriyaan.photostorage.cache

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteOpenHelper
import com.hriyaan.photostorage.data.UploadDatabase

class CloudAssetCacheDao internal constructor(
    private val helper: SQLiteOpenHelper
) {

    fun insert(entry: CloudAssetCacheEntry): Long {
        val values = ContentValues().apply {
            put(UploadDatabase.COL_CACHE_S3_KEY, entry.s3Key)
            put(UploadDatabase.COL_CACHE_ASSET_TYPE, entry.assetType.name)
            put(UploadDatabase.COL_CACHE_LOCAL_PATH, entry.localPath)
            put(UploadDatabase.COL_CACHE_SIZE_BYTES, entry.sizeBytes)
            put(UploadDatabase.COL_CACHE_CREATED_AT, entry.createdAt)
            put(UploadDatabase.COL_CACHE_LAST_ACCESSED_AT, entry.lastAccessedAt)
        }
        return helper.writableDatabase.insertOrThrow(
            UploadDatabase.TABLE_CLOUD_ASSET_CACHE,
            null,
            values
        )
    }

    fun findByS3Key(s3Key: String): CloudAssetCacheEntry? {
        helper.readableDatabase.query(
            UploadDatabase.TABLE_CLOUD_ASSET_CACHE,
            null,
            "${UploadDatabase.COL_CACHE_S3_KEY} = ?",
            arrayOf(s3Key),
            null,
            null,
            null,
            "1"
        ).use { c ->
            return if (c.moveToFirst()) c.toEntry() else null
        }
    }

    fun updateLastAccessedAt(id: Long, lastAccessedAt: Long): Int {
        val values = ContentValues().apply {
            put(UploadDatabase.COL_CACHE_LAST_ACCESSED_AT, lastAccessedAt)
        }
        return helper.writableDatabase.update(
            UploadDatabase.TABLE_CLOUD_ASSET_CACHE,
            values,
            "${UploadDatabase.COL_CACHE_ID} = ?",
            arrayOf(id.toString())
        )
    }

    fun getEntriesCreatedBefore(cutoff: Long): List<CloudAssetCacheEntry> {
        helper.readableDatabase.query(
            UploadDatabase.TABLE_CLOUD_ASSET_CACHE,
            null,
            "${UploadDatabase.COL_CACHE_CREATED_AT} < ?",
            arrayOf(cutoff.toString()),
            null,
            null,
            "${UploadDatabase.COL_CACHE_CREATED_AT} ASC"
        ).use { c ->
            val out = ArrayList<CloudAssetCacheEntry>(c.count)
            while (c.moveToNext()) out += c.toEntry()
            return out
        }
    }

    fun getEntriesOrderedByCreatedAtAsc(): List<CloudAssetCacheEntry> {
        helper.readableDatabase.query(
            UploadDatabase.TABLE_CLOUD_ASSET_CACHE,
            null,
            null,
            null,
            null,
            null,
            "${UploadDatabase.COL_CACHE_CREATED_AT} ASC"
        ).use { c ->
            val out = ArrayList<CloudAssetCacheEntry>(c.count)
            while (c.moveToNext()) out += c.toEntry()
            return out
        }
    }

    fun sumSizeBytes(): Long {
        helper.readableDatabase.rawQuery(
            "SELECT COALESCE(SUM(${UploadDatabase.COL_CACHE_SIZE_BYTES}), 0) " +
                "FROM ${UploadDatabase.TABLE_CLOUD_ASSET_CACHE}",
            null
        ).use { c ->
            return if (c.moveToFirst()) c.getLong(0) else 0L
        }
    }

    fun delete(id: Long): Int {
        return helper.writableDatabase.delete(
            UploadDatabase.TABLE_CLOUD_ASSET_CACHE,
            "${UploadDatabase.COL_CACHE_ID} = ?",
            arrayOf(id.toString())
        )
    }

    fun deleteByS3Key(s3Key: String): Int {
        return helper.writableDatabase.delete(
            UploadDatabase.TABLE_CLOUD_ASSET_CACHE,
            "${UploadDatabase.COL_CACHE_S3_KEY} = ?",
            arrayOf(s3Key)
        )
    }

    private fun Cursor.toEntry(): CloudAssetCacheEntry = CloudAssetCacheEntry(
        id = getLong(getColumnIndexOrThrow(UploadDatabase.COL_CACHE_ID)),
        s3Key = getString(getColumnIndexOrThrow(UploadDatabase.COL_CACHE_S3_KEY)),
        assetType = AssetType.valueOf(
            getString(getColumnIndexOrThrow(UploadDatabase.COL_CACHE_ASSET_TYPE))
        ),
        localPath = getString(getColumnIndexOrThrow(UploadDatabase.COL_CACHE_LOCAL_PATH)),
        sizeBytes = getLong(getColumnIndexOrThrow(UploadDatabase.COL_CACHE_SIZE_BYTES)),
        createdAt = getLong(getColumnIndexOrThrow(UploadDatabase.COL_CACHE_CREATED_AT)),
        lastAccessedAt = getLong(getColumnIndexOrThrow(UploadDatabase.COL_CACHE_LAST_ACCESSED_AT))
    )
}
