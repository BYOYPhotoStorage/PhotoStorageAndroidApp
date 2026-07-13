package com.hriyaan.photostorage.worker

import com.hriyaan.photostorage.data.UploadRecord

interface LocalDeletionPrefs {
    fun isSyncLocalDeletionsEnabled(): Boolean
    fun setSyncLocalDeletionsEnabled(enabled: Boolean)

    fun getFreeUpStorageAgeDays(): Int
    fun setFreeUpStorageAgeDays(days: Int)

    fun getLastLocalDeletionSyncAt(): Long?
    fun setLastLocalDeletionSyncAt(timestamp: Long?)
}

interface LocalDeletionDao {
    fun insert(record: UploadRecord): Long
    fun getLocalPresentUploaded(): List<UploadRecord>
    fun hardDelete(id: Long): Int
    fun getUploadedLocalPresentBefore(dateTaken: Long): List<UploadRecord>
    fun markPendingLocalDelete(ids: List<Long>): Int
    fun getPendingLocalDelete(): List<UploadRecord>
}

fun interface CloudObjectDeleter {
    suspend fun deleteObjectPermanently(path: String): Result<Unit>
}
