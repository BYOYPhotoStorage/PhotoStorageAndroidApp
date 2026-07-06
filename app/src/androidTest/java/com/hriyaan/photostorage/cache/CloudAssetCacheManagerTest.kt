package com.hriyaan.photostorage.cache

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import aws.sdk.kotlin.services.s3.S3Client
import com.hriyaan.photostorage.b2.S3Uploader
import com.hriyaan.photostorage.data.UploadDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

@RunWith(AndroidJUnit4::class)
class CloudAssetCacheManagerTest {

    private lateinit var context: Context
    private lateinit var database: UploadDatabase
    private lateinit var dao: CloudAssetCacheDao
    private lateinit var manager: CloudAssetCacheManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = UploadDatabase(context)
        dao = database.cloudAssetCacheDao
        clearCacheTable()
        File(context.filesDir, "cloud_assets").deleteRecursively()
    }

    @After
    fun tearDown() {
        clearCacheTable()
        File(context.filesDir, "cloud_assets").deleteRecursively()
        database.close()
    }

    private fun clearCacheTable() {
        dao.getEntriesOrderedByCreatedAtAsc().forEach { dao.delete(it.id) }
    }

    @Test
    fun downloadPhoto_writesPhotoEntryAndFile() = runBlocking {
        val content = ByteArray(1024) { it.toByte() }
        val uploader = FakeS3Uploader(mapOf("photos/img.jpg" to content))
        manager = CloudAssetCacheManager(context, uploader, dao)

        val result = manager.downloadPhoto("photos/img.jpg", "img.jpg")

        assertTrue(result.isSuccess)
        val file = result.getOrThrow()
        assertTrue(file.exists())
        assertEquals(content.size.toLong(), file.length())
        assertEquals(content.toList(), file.readBytes().toList())

        val entry = dao.findByS3Key("photos/img.jpg")
        assertEquals(AssetType.PHOTO, entry?.assetType)
        assertEquals(file.absolutePath, entry?.localPath)
        assertEquals(content.size.toLong(), entry?.sizeBytes)
    }

    @Test
    fun downloadPhoto_returnsCachedFileOnSecondCall() = runBlocking {
        val content = ByteArray(1024) { it.toByte() }
        val uploader = FakeS3Uploader(mapOf("photos/img.jpg" to content))
        manager = CloudAssetCacheManager(context, uploader, dao)

        val first = manager.downloadPhoto("photos/img.jpg", "img.jpg").getOrThrow()
        val second = manager.downloadPhoto("photos/img.jpg", "img.jpg").getOrThrow()

        assertEquals(first.absolutePath, second.absolutePath)
        assertEquals(1, uploader.downloadCount("photos/img.jpg"))
    }

    @Test
    fun downloadPhoto_recordsEgress() = runBlocking {
        val content = ByteArray(512) { it.toByte() }
        val uploader = FakeS3Uploader(mapOf("photos/img.jpg" to content))
        var recorded = 0L
        manager = CloudAssetCacheManager(context, uploader, dao, egressRecorder = { recorded += it })

        manager.downloadPhoto("photos/img.jpg", "img.jpg")

        assertEquals(content.size.toLong(), recorded)
    }

    @Test
    fun getCachedFile_returnsNullAndRemovesRowWhenFileDeleted() = runBlocking {
        val content = ByteArray(1024) { it.toByte() }
        val uploader = FakeS3Uploader(mapOf("photos/img.jpg" to content))
        manager = CloudAssetCacheManager(context, uploader, dao)
        val file = manager.downloadPhoto("photos/img.jpg", "img.jpg").getOrThrow()
        file.delete()

        val cached = manager.getCachedFile("photos/img.jpg")

        assertEquals(null, cached)
        assertEquals(null, dao.findByS3Key("photos/img.jpg"))
    }

    @Test
    fun downloadVideo_stillWritesVideoEntry() = runBlocking {
        val content = ByteArray(1024) { it.toByte() }
        val uploader = FakeS3Uploader(mapOf("videos/mov.mp4" to content))
        manager = CloudAssetCacheManager(context, uploader, dao)

        manager.downloadVideo("videos/mov.mp4", "mov.mp4")

        val entry = dao.findByS3Key("videos/mov.mp4")
        assertEquals(AssetType.VIDEO, entry?.assetType)
    }

    private class FakeS3Uploader(
        private val objects: Map<String, ByteArray>
    ) : S3Uploader(fakeClient(), "test-bucket") {
        private val downloads = mutableMapOf<String, Int>()

        override suspend fun headObjectSize(path: String): Result<Long?> =
            Result.success(objects[path]?.size?.toLong())

        override suspend fun downloadObject(
            path: String,
            dest: File,
            onProgress: ((bytesRead: Long, totalBytes: Long) -> Unit)?
        ): Result<Unit> = runCatching {
            val data = objects[path] ?: error("Object not found: $path")
            dest.parentFile?.mkdirs()
            dest.writeBytes(data)
            downloads[path] = (downloads[path] ?: 0) + 1
            onProgress?.invoke(data.size.toLong(), data.size.toLong())
        }

        fun downloadCount(path: String): Int = downloads[path] ?: 0
    }
}

private class NoOpS3Handler : InvocationHandler {
    override fun invoke(proxy: Any?, method: Method, args: Array<out Any>?): Any? {
        return when (method.name) {
            "equals" -> proxy === args?.firstOrNull()
            "hashCode" -> System.identityHashCode(proxy)
            "toString" -> "FakeS3Client"
            "close" -> null
            else -> throw UnsupportedOperationException("Unexpected call: ${method.name}")
        }
    }
}

private fun fakeClient(): S3Client {
    return Proxy.newProxyInstance(
        S3Client::class.java.classLoader,
        arrayOf(S3Client::class.java),
        NoOpS3Handler()
    ) as S3Client
}
