package com.hriyaan.photostorage.index

import android.database.sqlite.SQLiteOpenHelper
import com.hriyaan.photostorage.data.UploadDao
import com.hriyaan.photostorage.data.UploadRecord

object ShardQueryEngine {

    fun queryAllUploadRecords(shards: List<SQLiteOpenHelper>): List<UploadRecord> {
        return queryAndSort(shards, compareByDescending { it.dateTaken }) { it.getAll() }
    }

    fun queryCloudView(shards: List<SQLiteOpenHelper>): List<UploadRecord> {
        return queryAndSort(shards, compareByDescending { it.dateTaken }) { it.getCloudView() }
    }

    fun queryCloudViewBefore(shards: List<SQLiteOpenHelper>, dateTaken: Long): List<UploadRecord> {
        return queryAndSort(shards, compareByDescending { it.dateTaken }) { it.getCloudViewBefore(dateTaken) }
    }

    fun queryPendingQueue(shards: List<SQLiteOpenHelper>): List<UploadRecord> {
        return queryAndSort(shards, compareBy { it.createdAt }) { it.getPendingQueue() }
    }

    fun queryFailedRetryable(shards: List<SQLiteOpenHelper>, now: Long): List<UploadRecord> {
        return queryAndSort(shards, compareBy { it.nextRetryAt ?: 0L }) { it.getFailedRetryable(now) }
    }

    fun queryCountPending(shards: List<SQLiteOpenHelper>): Int {
        return shards.sumOf { daoFor(it).countPending() }
    }

    fun queryCountFailedRetryable(shards: List<SQLiteOpenHelper>, now: Long): Int {
        return shards.sumOf { daoFor(it).countFailedRetryable(now) }
    }

    fun queryByFilenameAndSize(shards: List<SQLiteOpenHelper>, filename: String, size: Long): UploadRecord? {
        return shards.firstNotNullOfOrNull { shard ->
            daoFor(shard).findByFilenameAndSize(filename, size)
        }
    }

    fun queryBySha256(shards: List<SQLiteOpenHelper>, sha256: String): UploadRecord? {
        return shards.firstNotNullOfOrNull { shard ->
            daoFor(shard).findBySha256(sha256)
        }
    }

    fun queryById(shards: List<SQLiteOpenHelper>, id: Long): UploadRecord? {
        return shards.firstNotNullOfOrNull { shard ->
            daoFor(shard).getById(id)
        }
    }

    fun queryUploadedByBucketIds(shards: List<SQLiteOpenHelper>, bucketIds: Set<String>): List<UploadRecord> {
        return queryAndSort(shards, compareByDescending { it.dateTaken }) { it.getUploadedByBucketIds(bucketIds) }
    }

    fun queryCountUploadedByBucketIds(shards: List<SQLiteOpenHelper>, bucketIds: Set<String>): Int {
        return shards.sumOf { daoFor(it).countUploadedByBucketIds(bucketIds) }
    }

    fun queryEligibleForLocalDelete(shards: List<SQLiteOpenHelper>, olderThanDateTaken: Long): List<UploadRecord> {
        return queryAndSort(shards, compareBy { it.dateTaken }) {
            it.getEligibleForLocalDelete(olderThanDateTaken)
        }
    }

    fun queryLocalPresentUploaded(shards: List<SQLiteOpenHelper>): List<UploadRecord> {
        return queryAndSort(shards, compareBy { it.uploadedAt ?: Long.MAX_VALUE }) {
            it.getLocalPresentUploaded()
        }
    }

    fun queryUploadedLocalPresentBefore(shards: List<SQLiteOpenHelper>, dateTaken: Long): List<UploadRecord> {
        return queryAndSort(shards, compareBy { it.dateTaken }) {
            it.getUploadedLocalPresentBefore(dateTaken)
        }
    }

    fun queryOldestUploaded(shards: List<SQLiteOpenHelper>, limit: Int): List<UploadRecord> {
        return queryAndSort(shards, compareBy { it.dateTaken }) {
            it.getOldestUploaded(limit)
        }.take(limit)
    }

    fun queryPendingLocalDelete(shards: List<SQLiteOpenHelper>): List<UploadRecord> {
        return queryAndSort(shards, compareByDescending { it.dateTaken }) { it.getPendingLocalDelete() }
    }

    fun querySoftDeletedOlderThan(shards: List<SQLiteOpenHelper>, cutoff: Long): List<UploadRecord> {
        return queryAndSort(shards, compareBy { it.cloudDeletedAt ?: 0L }) {
            it.getSoftDeletedOlderThan(cutoff)
        }
    }

    fun queryByMediaType(shards: List<SQLiteOpenHelper>, mediaType: String): List<UploadRecord> {
        return queryAndSort(shards, compareByDescending { it.dateTaken }) { it.getByMediaType(mediaType) }
    }

    fun queryCountByMediaType(shards: List<SQLiteOpenHelper>, mediaType: String): Int {
        return shards.sumOf { daoFor(it).countByMediaType(mediaType) }
    }

    fun querySumSizeByMediaType(shards: List<SQLiteOpenHelper>, mediaType: String): Long {
        return shards.sumOf { daoFor(it).sumSizeByMediaType(mediaType) }
    }

    fun queryLatestUploadedAt(shards: List<SQLiteOpenHelper>): Long? {
        return shards.mapNotNull { daoFor(it).getLatestUploadedAt() }.maxOrNull()
    }

    fun queryCountUploadsSince(shards: List<SQLiteOpenHelper>, timestamp: Long): Int {
        return shards.sumOf { daoFor(it).countUploadsSince(timestamp) }
    }

    private fun queryAndSort(
        shards: List<SQLiteOpenHelper>,
        comparator: Comparator<UploadRecord>,
        query: (UploadDao) -> List<UploadRecord>
    ): List<UploadRecord> {
        val all = ArrayList<UploadRecord>()
        for (shard in shards) {
            all += query(daoFor(shard))
        }
        return all.sortedWith(comparator)
    }

    private fun daoFor(shard: SQLiteOpenHelper): UploadDao {
        return UploadDao(shard).apply {
            shardName = shardNameFrom(shard)
        }
    }

    private fun shardNameFrom(shard: SQLiteOpenHelper): String {
        return shard.databaseName?.substringAfterLast('/') ?: "unknown"
    }
}
