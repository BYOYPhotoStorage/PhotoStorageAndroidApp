package com.hriyaan.photostorage.thumbnail

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import aws.sdk.kotlin.services.s3.S3Client
import coil.ImageLoader
import coil.request.Options
import com.hriyaan.photostorage.b2.S3Uploader
import com.hriyaan.photostorage.gallery.ThumbnailSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.security.MessageDigest

@RunWith(AndroidJUnit4::class)
class B2ThumbnailFetcherTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.cacheDir, "thumbnails").deleteRecursively()
    }

    @Test
    fun firstFetch_downloadsAndCachesThumbnail() = runBlocking {
        val content = ByteArray(256) { it.toByte() }
        val uploader = FakeS3Uploader(mapOf("thumbnails/img.webp" to content))
        var recorded = 0L
        val fetcher = B2ThumbnailFetcher(
            "thumbnails/img.webp",
            context,
            uploader,
            egressRecorder = { recorded += it }
        )

        val result = fetcher.fetch()

        assertTrue(result is coil.fetch.SourceResult)
        assertEquals(1, uploader.downloadCount("thumbnails/img.webp"))
        assertEquals(content.size.toLong(), recorded)

        val cacheFile = File(context.cacheDir, "thumbnails")
            .listFiles()
            ?.first { !it.name.endsWith(".tmp") }
        assertTrue(cacheFile != null && cacheFile.length() == content.size.toLong())
    }

    @Test
    fun secondFetch_returnsCachedFileWithoutDownloading() = runBlocking {
        val content = ByteArray(256) { it.toByte() }
        val uploader = FakeS3Uploader(mapOf("thumbnails/img.webp" to content))
        val fetcherFactory = B2ThumbnailFetcher.Factory(context, uploader, null)
        val imageLoader = ImageLoader.Builder(context).build()
        val options = Options(context)

        val first = fetcherFactory.create(
            ThumbnailSource.B2Path("thumbnails/img.webp"),
            options,
            imageLoader
        ).fetch()
        assertTrue(first is coil.fetch.SourceResult)
        assertEquals(1, uploader.downloadCount("thumbnails/img.webp"))

        val second = fetcherFactory.create(
            ThumbnailSource.B2Path("thumbnails/img.webp"),
            options,
            imageLoader
        ).fetch()
        assertTrue(second is coil.fetch.SourceResult)
        assertEquals(1, uploader.downloadCount("thumbnails/img.webp"))
    }

    @Test
    fun zeroByteCacheFile_isDiscardedAndReDownloaded() = runBlocking {
        val content = ByteArray(256) { it.toByte() }
        val uploader = FakeS3Uploader(mapOf("thumbnails/img.webp" to content))
        val cacheDir = File(context.cacheDir, "thumbnails").apply { mkdirs() }
        val key = MessageDigest.getInstance("SHA-256")
            .digest("thumbnails/img.webp".toByteArray())
            .joinToString("") { "%02x".format(it) }
        File(cacheDir, key).writeBytes(ByteArray(0))

        val fetcher = B2ThumbnailFetcher("thumbnails/img.webp", context, uploader, null)
        fetcher.fetch()

        assertEquals(1, uploader.downloadCount("thumbnails/img.webp"))
        val cacheFile = File(cacheDir, key)
        assertEquals(content.size.toLong(), cacheFile.length())
    }

    private class FakeS3Uploader(
        private val objects: Map<String, ByteArray>
    ) : S3Uploader(fakeClient(), "test-bucket") {
        private val downloads = mutableMapOf<String, Int>()

        override suspend fun downloadObject(
            path: String,
            dest: File,
            onProgress: ((bytesRead: Long, totalBytes: Long) -> Unit)?
        ): Result<Unit> = runCatching {
            val data = objects[path] ?: error("Object not found: $path")
            dest.parentFile?.mkdirs()
            dest.writeBytes(data)
            downloads[path] = (downloads[path] ?: 0) + 1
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
