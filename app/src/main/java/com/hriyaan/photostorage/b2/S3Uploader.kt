package com.hriyaan.photostorage.b2

import android.util.Log
import aws.sdk.kotlin.services.s3.S3Client
import aws.sdk.kotlin.services.s3.model.DeleteMarkerEntry
import aws.sdk.kotlin.services.s3.model.DeleteObjectRequest
import aws.sdk.kotlin.services.s3.model.GetObjectRequest
import aws.sdk.kotlin.services.s3.model.HeadObjectRequest
import aws.sdk.kotlin.services.s3.model.ListBucketsRequest
import aws.sdk.kotlin.services.s3.model.ListObjectVersionsRequest
import aws.sdk.kotlin.services.s3.model.NoSuchKey
import aws.sdk.kotlin.services.s3.model.NotFound
import aws.sdk.kotlin.services.s3.model.ObjectVersion
import aws.sdk.kotlin.services.s3.model.PutObjectRequest
import aws.sdk.kotlin.services.s3.presigners.presignGetObject
import aws.smithy.kotlin.runtime.content.ByteStream
import aws.smithy.kotlin.runtime.content.toInputStream
import aws.smithy.kotlin.runtime.content.writeToFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.time.Duration.Companion.seconds

open class S3Uploader(
    private val client: S3Client,
    private val bucket: String
) {

    suspend fun validateCredentials(): Result<Unit> = runCatching {
        client.listBuckets(ListBucketsRequest { })
        Unit
    }

    suspend fun upload(
        key: String,
        contentType: String,
        contentLength: Long,
        body: ByteStream
    ): Result<Unit> = runCatching {
        client.putObject(PutObjectRequest {
            this.bucket = this@S3Uploader.bucket
            this.key = key
            this.body = body
            this.contentType = contentType
            this.contentLength = contentLength
            this.checksumAlgorithm = null
        })
        Unit
    }

    suspend fun deleteObject(path: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            try {
                client.deleteObject(DeleteObjectRequest {
                    this.bucket = this@S3Uploader.bucket
                    this.key = path
                })
            } catch (_: NoSuchKey) {
            } catch (_: NotFound) {
            }
            Unit
        }
    }

    suspend fun deleteObjectPermanently(path: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val versionIds = mutableListOf<String>()
            var keyMarker: String? = null
            var versionIdMarker: String? = null

            do {
                val response = client.listObjectVersions(ListObjectVersionsRequest {
                    bucket = this@S3Uploader.bucket
                    prefix = path
                    this.keyMarker = keyMarker
                    this.versionIdMarker = versionIdMarker
                })

                response.versions
                    ?.filter { it.key == path }
                    ?.mapNotNullTo(versionIds) { it.versionId }

                response.deleteMarkers
                    ?.filter { it.key == path }
                    ?.mapNotNullTo(versionIds) { it.versionId }

                keyMarker = response.nextKeyMarker
                versionIdMarker = response.nextVersionIdMarker
            } while (response.isTruncated == true)

            if (versionIds.isEmpty()) {
                deleteObject(path).getOrThrow()
            } else {
                versionIds.forEach { versionId ->
                    try {
                        client.deleteObject(DeleteObjectRequest {
                            bucket = this@S3Uploader.bucket
                            key = path
                            this.versionId = versionId
                        })
                    } catch (_: NoSuchKey) {
                    } catch (_: NotFound) {
                    }
                }
            }
        }
    }

    suspend fun headObject(path: String): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            try {
                client.headObject(HeadObjectRequest {
                    this.bucket = this@S3Uploader.bucket
                    this.key = path
                })
                true
            } catch (_: NotFound) {
                false
            } catch (_: NoSuchKey) {
                false
            }
        }
    }

    open suspend fun headObjectSize(path: String): Result<Long?> = withContext(Dispatchers.IO) {
        runCatching {
            try {
                val response = client.headObject(HeadObjectRequest {
                    this.bucket = this@S3Uploader.bucket
                    this.key = path
                })
                response.contentLength
            } catch (_: NotFound) {
                null
            } catch (_: NoSuchKey) {
                null
            }
        }
    }

    open suspend fun downloadObject(path: String, dest: File): Result<Unit> =
        downloadObject(path, dest, onProgress = null)

    open suspend fun downloadObject(
        path: String,
        dest: File,
        onProgress: ((bytesRead: Long, totalBytes: Long) -> Unit)?
    ): Result<Unit> = withContext(Dispatchers.IO) {
        Log.d("S3Uploader", "downloadObject | bucket=$bucket key=$path")
        try {
            client.getObject(GetObjectRequest {
                this.bucket = this@S3Uploader.bucket
                this.key = path
            }) { response ->
                val body = response.body ?: throw IOException("Empty response body for $path")
                val totalBytes = response.contentLength ?: -1L
                val parent = dest.parentFile
                parent?.mkdirs()
                val temp = File(parent, "${dest.name}.tmp")
                try {
                    writeStreamToFile(body, temp, totalBytes, onProgress)
                    if (!temp.renameTo(dest)) {
                        throw IOException("Failed to rename temp file to ${dest.absolutePath}")
                    }
                } catch (e: Throwable) {
                    runCatching { temp.delete() }
                    throw e
                }
            }
            Result.success(Unit)
        } catch (e: Throwable) {
            val errorCode = (e as? aws.sdk.kotlin.services.s3.model.S3Exception)?.sdkErrorMetadata?.errorCode
            Log.e("S3Uploader", "downloadObject failed | bucket=$bucket key=$path code=$errorCode", e)
            runCatching { dest.delete() }
            Result.failure(e)
        }
    }

    private suspend fun writeStreamToFile(
        stream: ByteStream,
        dest: File,
        totalBytes: Long,
        onProgress: ((bytesRead: Long, totalBytes: Long) -> Unit)?
    ) {
        stream.toInputStream().use { input ->
            FileOutputStream(dest).use { out ->
                val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)
                var bytesRead = 0L
                var read: Int
                while (input.read(buffer).also { read = it } != -1) {
                    currentCoroutineContext().ensureActive()
                    out.write(buffer, 0, read)
                    bytesRead += read
                    onProgress?.invoke(bytesRead, totalBytes)
                }
                out.flush()
            }
        }
    }

    suspend fun presignGetUrl(path: String, ttlSeconds: Long): Result<String> = withContext(Dispatchers.IO) {
        if (ttlSeconds !in MIN_PRESIGN_TTL_SECONDS..MAX_PRESIGN_TTL_SECONDS) {
            return@withContext Result.failure(IllegalArgumentException("ttl out of range"))
        }
        runCatching {
            val request = GetObjectRequest {
                this.bucket = this@S3Uploader.bucket
                this.key = path
            }
            val presigned = client.presignGetObject(request, ttlSeconds.seconds)
            presigned.url.toString()
        }
    }

    fun close() {
        client.close()
    }

    companion object {
        private const val MIN_PRESIGN_TTL_SECONDS = 60L
        private const val MAX_PRESIGN_TTL_SECONDS = 7L * 86_400L
        private const val DOWNLOAD_BUFFER_SIZE = 64 * 1024
    }
}
