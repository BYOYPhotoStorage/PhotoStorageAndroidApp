package com.hriyaan.photostorage.b2

import aws.sdk.kotlin.services.s3.S3Client
import aws.sdk.kotlin.services.s3.model.DeleteMarkerEntry
import aws.sdk.kotlin.services.s3.model.DeleteObjectRequest
import aws.sdk.kotlin.services.s3.model.DeleteObjectResponse
import aws.sdk.kotlin.services.s3.model.ListObjectVersionsRequest
import aws.sdk.kotlin.services.s3.model.ListObjectVersionsResponse
import aws.sdk.kotlin.services.s3.model.NoSuchKey
import aws.sdk.kotlin.services.s3.model.NotFound
import aws.sdk.kotlin.services.s3.model.ObjectVersion
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

class S3UploaderTest {

    @Test
    fun `deleteObjectPermanently deletes versions and delete markers`() = runBlocking {
        val handler = RecordingS3Handler().apply {
            listObjectVersionsResponses = listOf(
                ListObjectVersionsResponse {
                    versions = listOf(
                        ObjectVersion { key = "photos/img.jpg"; versionId = "v1" },
                        ObjectVersion { key = "photos/img.jpg"; versionId = "v2" }
                    )
                    deleteMarkers = listOf(
                        DeleteMarkerEntry { key = "photos/img.jpg"; versionId = "v3" }
                    )
                    isTruncated = false
                }
            )
        }

        val uploader = S3Uploader(fakeClient(handler), "test-bucket")
        val result = uploader.deleteObjectPermanently("photos/img.jpg")

        assertTrue(result.isSuccess)
        assertEquals(1, handler.listObjectVersionsRequests.size)
        assertEquals("test-bucket", handler.listObjectVersionsRequests[0].bucket)
        assertEquals("photos/img.jpg", handler.listObjectVersionsRequests[0].prefix)
        assertEquals(3, handler.deleteObjectRequests.size)
        assertEquals(setOf("v1", "v2", "v3"), handler.deleteObjectRequests.map { it.versionId }.toSet())
        handler.deleteObjectRequests.forEach { assertEquals("photos/img.jpg", it.key) }
    }

    @Test
    fun `deleteObjectPermanently follows pagination markers`() = runBlocking {
        val handler = RecordingS3Handler().apply {
            listObjectVersionsResponses = listOf(
                ListObjectVersionsResponse {
                    versions = listOf(ObjectVersion { key = "photos/img.jpg"; versionId = "v1" })
                    isTruncated = true
                    nextKeyMarker = "marker-key"
                    nextVersionIdMarker = "marker-version"
                },
                ListObjectVersionsResponse {
                    versions = listOf(ObjectVersion { key = "photos/img.jpg"; versionId = "v2" })
                    isTruncated = false
                }
            )
        }

        val uploader = S3Uploader(fakeClient(handler), "test-bucket")
        uploader.deleteObjectPermanently("photos/img.jpg")

        assertEquals(2, handler.listObjectVersionsRequests.size)
        assertEquals("marker-key", handler.listObjectVersionsRequests[1].keyMarker)
        assertEquals("marker-version", handler.listObjectVersionsRequests[1].versionIdMarker)
    }

    @Test
    fun `deleteObjectPermanently falls back to unversioned delete when no versions`() = runBlocking {
        val handler = RecordingS3Handler().apply {
            listObjectVersionsResponses = listOf(
                ListObjectVersionsResponse { isTruncated = false }
            )
        }

        val uploader = S3Uploader(fakeClient(handler), "test-bucket")
        val result = uploader.deleteObjectPermanently("photos/img.jpg")

        assertTrue(result.isSuccess)
        assertEquals(1, handler.deleteObjectRequests.size)
        assertEquals("photos/img.jpg", handler.deleteObjectRequests[0].key)
    }

    @Test
    fun `deleteObjectPermanently treats missing object as success`() = runBlocking {
        val handler = RecordingS3Handler().apply {
            listObjectVersionsResponses = listOf(
                ListObjectVersionsResponse { isTruncated = false }
            )
            deleteObjectBehavior = DeleteObjectBehavior.Throw(NoSuchKey { })
        }

        val uploader = S3Uploader(fakeClient(handler), "test-bucket")
        val result = uploader.deleteObjectPermanently("photos/img.jpg")

        assertTrue(result.isSuccess)
    }

    @Test
    fun `deleteObjectPermanently treats NotFound as success`() = runBlocking {
        val handler = RecordingS3Handler().apply {
            listObjectVersionsResponses = listOf(
                ListObjectVersionsResponse { isTruncated = false }
            )
            deleteObjectBehavior = DeleteObjectBehavior.Throw(NotFound { })
        }

        val uploader = S3Uploader(fakeClient(handler), "test-bucket")
        val result = uploader.deleteObjectPermanently("photos/img.jpg")

        assertTrue(result.isSuccess)
    }

    @Test
    fun `deleteObjectPermanently fails on non-404 delete error`() = runBlocking {
        val handler = RecordingS3Handler().apply {
            listObjectVersionsResponses = listOf(
                ListObjectVersionsResponse {
                    versions = listOf(ObjectVersion { key = "photos/img.jpg"; versionId = "v1" })
                    isTruncated = false
                }
            )
            deleteObjectBehavior = DeleteObjectBehavior.Throw(RuntimeException("AccessDenied"))
        }

        val uploader = S3Uploader(fakeClient(handler), "test-bucket")
        val result = uploader.deleteObjectPermanently("photos/img.jpg")

        assertTrue(result.isFailure)
    }

    @Test
    fun `deleteObjectPermanently fails when listObjectVersions fails`() = runBlocking {
        val handler = RecordingS3Handler().apply {
            listObjectVersionsBehavior = ListObjectVersionsBehavior.Throw(RuntimeException("AccessDenied"))
        }

        val uploader = S3Uploader(fakeClient(handler), "test-bucket")
        val result = uploader.deleteObjectPermanently("photos/img.jpg")

        assertTrue(result.isFailure)
    }

    private fun fakeClient(handler: RecordingS3Handler): S3Client {
        return Proxy.newProxyInstance(
            S3Client::class.java.classLoader,
            arrayOf(S3Client::class.java),
            handler
        ) as S3Client
    }
}

private sealed class DeleteObjectBehavior {
    object ReturnSuccess : DeleteObjectBehavior()
    data class Throw(val exception: Throwable) : DeleteObjectBehavior()
}

private sealed class ListObjectVersionsBehavior {
    object ReturnResponses : ListObjectVersionsBehavior()
    data class Throw(val exception: Throwable) : ListObjectVersionsBehavior()
}

private class RecordingS3Handler : InvocationHandler {
    val listObjectVersionsRequests = mutableListOf<ListObjectVersionsRequest>()
    val deleteObjectRequests = mutableListOf<DeleteObjectRequest>()

    var listObjectVersionsResponses: List<ListObjectVersionsResponse> = emptyList()
    var listObjectVersionsBehavior: ListObjectVersionsBehavior = ListObjectVersionsBehavior.ReturnResponses
    var deleteObjectBehavior: DeleteObjectBehavior = DeleteObjectBehavior.ReturnSuccess

    private var listObjectVersionsIndex = 0

    override fun invoke(proxy: Any?, method: Method, args: Array<out Any>?): Any? {
        val nonContinuationArgs = args
            ?.filter { it !is kotlin.coroutines.Continuation<*> }
            ?.toTypedArray()
            ?: emptyArray()

        return when (method.name) {
            "listObjectVersions" -> {
                val request = nonContinuationArgs[0] as ListObjectVersionsRequest
                listObjectVersionsRequests += request
                when (val behavior = listObjectVersionsBehavior) {
                    is ListObjectVersionsBehavior.Throw -> throw behavior.exception
                    ListObjectVersionsBehavior.ReturnResponses -> {
                        listObjectVersionsResponses[listObjectVersionsIndex++]
                    }
                }
            }
            "deleteObject" -> {
                val request = nonContinuationArgs[0] as DeleteObjectRequest
                deleteObjectRequests += request
                when (val behavior = deleteObjectBehavior) {
                    is DeleteObjectBehavior.Throw -> throw behavior.exception
                    DeleteObjectBehavior.ReturnSuccess -> DeleteObjectResponse { }
                }
            }
            "equals" -> proxy === args?.firstOrNull()
            "hashCode" -> System.identityHashCode(proxy)
            "toString" -> "FakeS3Client"
            "close" -> null
            else -> throw UnsupportedOperationException("Unexpected call: ${method.name}")
        }
    }
}
