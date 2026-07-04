package com.photostorage.tester

import aws.sdk.kotlin.services.s3.S3Client
import aws.sdk.kotlin.services.s3.model.GetObjectRequest
import aws.sdk.kotlin.services.s3.model.ListObjectsV2Request
import aws.smithy.kotlin.runtime.content.writeToFile
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class RefBucketClient(
    private val client: S3Client,
    private val bucket: String
) {

    suspend fun listAssets(prefix: String? = null): Result<List<RefAsset>> = withContext(Dispatchers.IO) {
        runCatching {
            val request = ListObjectsV2Request {
                this.bucket = this@RefBucketClient.bucket
                this.prefix = prefix
            }
            val response = client.listObjectsV2(request)
            response.contents?.mapNotNull { obj ->
                val contentType = obj.key?.let { key ->
                    inferContentType(key)
                }.orEmpty()
                if (contentType.isBlank()) return@mapNotNull null
                RefAsset(
                    key = obj.key ?: return@mapNotNull null,
                    bucket = bucket,
                    contentType = contentType,
                    sizeBytes = obj.size ?: 0L,
                    lastModified = obj.lastModified?.epochSeconds
                )
            } ?: emptyList()
        }
    }

    suspend fun download(key: String, destination: File): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            destination.parentFile?.mkdirs()
            client.getObject(GetObjectRequest {
                this.bucket = this@RefBucketClient.bucket
                this.key = key
            }) { response ->
                val body = response.body ?: throw IOException("Empty response body for $key")
                body.writeToFile(destination)
            }
            Unit
        }.onFailure {
            runCatching { destination.delete() }
        }
    }

    fun close() {
        client.close()
    }

    private fun inferContentType(key: String): String {
        val lower = key.lowercase()
        return when {
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> "image/jpeg"
            lower.endsWith(".png") -> "image/png"
            lower.endsWith(".webp") -> "image/webp"
            lower.endsWith(".gif") -> "image/gif"
            lower.endsWith(".mp4") -> "video/mp4"
            lower.endsWith(".mov") -> "video/quicktime"
            lower.endsWith(".webm") -> "video/webm"
            lower.endsWith(".3gp") -> "video/3gpp"
            else -> ""
        }
    }
}
