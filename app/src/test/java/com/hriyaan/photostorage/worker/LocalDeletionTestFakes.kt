package com.hriyaan.photostorage.worker

import com.hriyaan.photostorage.data.DeletedPhotoDao
import com.hriyaan.photostorage.data.DeletedPhotoRecord
import com.hriyaan.photostorage.data.UploadDao
import com.hriyaan.photostorage.data.UploadRecord

class FakeLocalDeletionPrefs : LocalDeletionPrefs {
    var syncEnabled = false
    var ageDays = 30
    var lastSyncAt: Long? = null

    override fun isSyncLocalDeletionsEnabled(): Boolean = syncEnabled

    override fun setSyncLocalDeletionsEnabled(enabled: Boolean) {
        syncEnabled = enabled
    }

    override fun getFreeUpStorageAgeDays(): Int = ageDays

    override fun setFreeUpStorageAgeDays(days: Int) {
        ageDays = days
    }

    override fun getLastLocalDeletionSyncAt(): Long? = lastSyncAt

    override fun setLastLocalDeletionSyncAt(timestamp: Long?) {
        lastSyncAt = timestamp
    }
}

class FakeLocalDeletionDao : LocalDeletionDao {
    private val records = mutableListOf<UploadRecord>()
    private var nextId = 1L

    override fun insert(record: UploadRecord): Long {
        val withId = if (record.id == 0L) record.copy(id = nextId++) else record
        records.add(withId)
        return withId.id
    }

    fun get(id: Long): UploadRecord? = records.find { it.id == id }

    fun all(): List<UploadRecord> = records.toList()

    override fun getLocalPresentUploaded(): List<UploadRecord> =
        records.filter {
            it.status == UploadDao.STATUS_UPLOADED &&
                it.cloudDeletedAt == null &&
                it.localPresent &&
                !it.pendingLocalDelete &&
                it.uploadedAt != null
        }

    override fun hardDelete(id: Long): Int =
        if (records.removeAll { it.id == id }) 1 else 0

    override fun getUploadedLocalPresentBefore(dateTaken: Long): List<UploadRecord> =
        getLocalPresentUploaded().filter { it.dateTaken <= dateTaken }

    override fun markPendingLocalDelete(ids: List<Long>): Int {
        var affected = 0
        for (i in records.indices) {
            val record = records[i]
            if (record.id in ids) {
                records[i] = record.copy(pendingLocalDelete = true)
                affected++
            }
        }
        return affected
    }

    override fun getPendingLocalDelete(): List<UploadRecord> =
        records.filter {
            it.status == UploadDao.STATUS_UPLOADED && it.pendingLocalDelete
        }
}

class FakeCloudObjectDeleter : CloudObjectDeleter {
    val deletedPaths = mutableListOf<String>()
    var failPath: String? = null

    override suspend fun deleteObjectPermanently(path: String): Result<Unit> {
        return if (path == failPath) {
            Result.failure(RuntimeException("Fake delete failure: $path"))
        } else {
            deletedPaths.add(path)
            Result.success(Unit)
        }
    }
}

class FakeDeletedPhotoDao : DeletedPhotoDao {
    private val records = mutableListOf<DeletedPhotoRecord>()
    private var nextId = 1L

    override fun insert(record: DeletedPhotoRecord): Long {
        val withId = record.copy(id = nextId++)
        records.add(withId)
        return withId.id
    }

    override fun getRecent(cutoff: Long): List<DeletedPhotoRecord> =
        records.filter { it.deletedAt >= cutoff }

    override fun delete(id: Long): Int =
        if (records.removeAll { it.id == id }) 1 else 0

    override fun deleteOlderThan(cutoff: Long): Int {
        val before = records.size
        records.removeAll { it.deletedAt < cutoff }
        return before - records.size
    }

    fun all(): List<DeletedPhotoRecord> = records.toList()
}
