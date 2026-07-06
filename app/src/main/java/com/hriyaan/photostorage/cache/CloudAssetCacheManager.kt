package com.hriyaan.photostorage.cache

import android.content.Context
import com.hriyaan.photostorage.b2.S3Uploader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

class CloudAssetCacheManager(
    context: Context,
    private val s3Uploader: S3Uploader,
    private val dao: CloudAssetCacheDao,
    private val config: CloudAssetCacheConfig = CloudAssetCacheConfig(),
    private val egressRecorder: ((Long) -> Unit)? = null
) {

    private val cacheDir = File(context.filesDir, "cloud_assets").apply { mkdirs() }
    private val keyLocks = ConcurrentHashMap<String, Mutex>()

    suspend fun getCachedFile(s3Key: String): File? = withContext(Dispatchers.IO) {
        val entry = dao.findByS3Key(s3Key) ?: return@withContext null
        val file = File(entry.localPath)
        if (!file.exists() || !file.isFile) {
            dao.delete(entry.id)
            file.parentFile?.takeIf { it.list().isNullOrEmpty() }?.delete()
            return@withContext null
        }
        dao.updateLastAccessedAt(entry.id, System.currentTimeMillis())
        file
    }

    suspend fun downloadVideo(
        s3Key: String,
        filename: String,
        onProgress: ((bytesRead: Long, totalBytes: Long) -> Unit)? = null
    ): Result<File> = downloadAsset(s3Key, filename, AssetType.VIDEO, onProgress)

    suspend fun downloadPhoto(
        s3Key: String,
        filename: String,
        onProgress: ((bytesRead: Long, totalBytes: Long) -> Unit)? = null
    ): Result<File> = downloadAsset(s3Key, filename, AssetType.PHOTO, onProgress)

    private suspend fun downloadAsset(
        s3Key: String,
        filename: String,
        assetType: AssetType,
        onProgress: ((bytesRead: Long, totalBytes: Long) -> Unit)? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        val lock = keyLocks.computeIfAbsent(s3Key) { Mutex() }
        lock.lock()
        try {
            getCachedFile(s3Key)?.let { return@withContext Result.success(it) }

            val sizeResult = s3Uploader.headObjectSize(s3Key)
            ensureActive()
            val totalBytes = sizeResult.getOrNull() ?: -1L

            evictIfNeeded(requiredBytes = totalBytes.coerceAtLeast(0L))
            ensureActive()

            val destDir = File(cacheDir, hashS3Key(s3Key)).apply { mkdirs() }
            val destFile = File(destDir, safeFilename(filename))
            val tempFile = File(destDir, "${destFile.name}.tmp")

            val downloadResult = s3Uploader.downloadObject(
                s3Key,
                tempFile
            ) { bytesRead, reportedTotal ->
                ensureActive()
                onProgress?.invoke(bytesRead, reportedTotal)
            }
            ensureActive()

            downloadResult.fold(
                onSuccess = {
                    if (!tempFile.renameTo(destFile)) {
                        tempFile.delete()
                        return@withContext Result.failure(
                            IllegalStateException("Failed to move downloaded file to cache")
                        )
                    }
                    val now = System.currentTimeMillis()
                    val entry = CloudAssetCacheEntry(
                        s3Key = s3Key,
                        assetType = assetType,
                        localPath = destFile.absolutePath,
                        sizeBytes = destFile.length(),
                        createdAt = now,
                        lastAccessedAt = now
                    )
                    dao.deleteByS3Key(s3Key)
                    dao.insert(entry)
                    egressRecorder?.invoke(destFile.length())
                    Result.success(destFile)
                },
                onFailure = {
                    tempFile.delete()
                    Result.failure(it)
                }
            )
        } finally {
            lock.unlock()
        }
    }

    suspend fun evictIfNeeded(requiredBytes: Long = 0L) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val staleCutoff = now - config.staleAgeMillis

        dao.getEntriesCreatedBefore(staleCutoff).forEach { entry ->
            deleteEntry(entry)
        }

        var currentSize = dao.sumSizeBytes()
        if (currentSize + requiredBytes <= config.maxSizeBytes) return@withContext

        val candidates = dao.getEntriesOrderedByCreatedAtAsc()
        for (entry in candidates) {
            if (currentSize + requiredBytes <= config.maxSizeBytes) break
            deleteEntry(entry)
            currentSize -= entry.sizeBytes
        }
    }

    private fun deleteEntry(entry: CloudAssetCacheEntry) {
        val file = File(entry.localPath)
        file.delete()
        file.parentFile?.takeIf { it.list().isNullOrEmpty() }?.delete()
        dao.delete(entry.id)
    }

    private fun hashS3Key(s3Key: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val hash = digest.digest(s3Key.toByteArray())
        return hash.joinToString("") { "%02x".format(it) }
    }

    private fun safeFilename(filename: String): String {
        val sanitized = filename.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return if (sanitized.isBlank()) "asset" else sanitized
    }
}
