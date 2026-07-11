package com.hriyaan.photostorage.data

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteOpenHelper
import com.hriyaan.photostorage.data.UploadDatabase.Companion.COL_BUCKET_ID
import com.hriyaan.photostorage.data.UploadDatabase.Companion.COL_DATE_TAKEN
import com.hriyaan.photostorage.data.UploadDatabase.Companion.COL_DELETED_AT
import com.hriyaan.photostorage.data.UploadDatabase.Companion.COL_FILENAME
import com.hriyaan.photostorage.data.UploadDatabase.Companion.COL_ID
import com.hriyaan.photostorage.data.UploadDatabase.Companion.COL_MEDIA_TYPE
import com.hriyaan.photostorage.data.UploadDatabase.Companion.COL_SIZE
import com.hriyaan.photostorage.data.UploadDatabase.Companion.TABLE_DELETED_PHOTOS

interface DeletedPhotoDao {
    fun insert(record: DeletedPhotoRecord): Long
    fun getRecent(cutoff: Long): List<DeletedPhotoRecord>
    fun delete(id: Long): Int
    fun deleteOlderThan(cutoff: Long): Int
}

class DeletedPhotoDaoImpl internal constructor(private val helper: SQLiteOpenHelper) : DeletedPhotoDao {

    override fun insert(record: DeletedPhotoRecord): Long {
        val values = ContentValues().apply {
            put(COL_FILENAME, record.filename)
            put(COL_SIZE, record.size)
            put(COL_DATE_TAKEN, record.dateTaken)
            put(COL_MEDIA_TYPE, record.mediaType)
            put(COL_BUCKET_ID, record.bucketId)
            put(COL_DELETED_AT, record.deletedAt)
        }
        return helper.writableDatabase.insertOrThrow(TABLE_DELETED_PHOTOS, null, values)
    }

    override fun getRecent(cutoff: Long): List<DeletedPhotoRecord> {
        helper.readableDatabase.query(
            TABLE_DELETED_PHOTOS,
            null,
            "$COL_DELETED_AT >= ?",
            arrayOf(cutoff.toString()),
            null,
            null,
            "$COL_DELETED_AT DESC"
        ).use { c ->
            val out = ArrayList<DeletedPhotoRecord>(c.count)
            while (c.moveToNext()) out += c.toRecord()
            return out
        }
    }

    override fun delete(id: Long): Int {
        return helper.writableDatabase.delete(
            TABLE_DELETED_PHOTOS,
            "$COL_ID = ?",
            arrayOf(id.toString())
        )
    }

    override fun deleteOlderThan(cutoff: Long): Int {
        return helper.writableDatabase.delete(
            TABLE_DELETED_PHOTOS,
            "$COL_DELETED_AT < ?",
            arrayOf(cutoff.toString())
        )
    }

    private fun Cursor.toRecord(): DeletedPhotoRecord = DeletedPhotoRecord(
        id = getLong(getColumnIndexOrThrow(COL_ID)),
        filename = getString(getColumnIndexOrThrow(COL_FILENAME)),
        size = getLong(getColumnIndexOrThrow(COL_SIZE)),
        dateTaken = getLong(getColumnIndexOrThrow(COL_DATE_TAKEN)),
        mediaType = getString(getColumnIndexOrThrow(COL_MEDIA_TYPE)),
        bucketId = getStringOrNull(COL_BUCKET_ID),
        deletedAt = getLong(getColumnIndexOrThrow(COL_DELETED_AT))
    )

    private fun Cursor.getStringOrNull(column: String): String? {
        val idx = getColumnIndexOrThrow(column)
        return if (isNull(idx)) null else getString(idx)
    }
}
