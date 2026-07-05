package com.hriyaan.photostorage.thumbnail

import android.content.Context
import android.util.Log
import coil.ImageLoader
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.request.Options
import com.hriyaan.photostorage.b2.S3Uploader
import com.hriyaan.photostorage.gallery.ThumbnailSource
import okio.buffer
import okio.source
import java.io.File
import java.security.MessageDigest

class B2ThumbnailFetcher(
    private val source: ThumbnailSource.B2Path,
    private val context: Context,
    private val s3Uploader: S3Uploader,
    private val egressRecorder: ((Long) -> Unit)? = null
) : Fetcher {

    override suspend fun fetch(): FetchResult {
        val primary = tryFetch(source.path)
        if (primary.isSuccess) {
            return primary.getOrThrow()
        }

        val fallbackPath = source.fallbackPath
        if (!fallbackPath.isNullOrBlank()) {
            Log.d(TAG, "fetch fallback | primary=${source.path} fallback=$fallbackPath")
            val fallback = tryFetch(fallbackPath)
            if (fallback.isSuccess) {
                return fallback.getOrThrow()
            }
        }

        throw primary.exceptionOrNull()
            ?: IllegalStateException("Could not fetch ${source.path}")
    }

    private suspend fun tryFetch(path: String): Result<FetchResult> = runCatching {
        Log.d(TAG, "fetch start | path=$path")
        if (path.isBlank()) {
            throw IllegalArgumentException("Cannot fetch blank B2 thumbnail path")
        }
        val cacheDir = File(context.cacheDir, "thumbnails").also { it.mkdirs() }
        val cacheFile = File(cacheDir, cacheKey(path))

        if (!cacheFile.exists()) {
            val tmp = File(cacheDir, "${cacheKey(path)}.tmp")
            try {
                Log.d(TAG, "fetch download | path=$path tmp=${tmp.absolutePath}")
                s3Uploader.downloadObject(path, tmp).getOrThrow()
                Log.d(TAG, "fetch downloaded | path=$path size=${tmp.length()}")
                egressRecorder?.invoke(tmp.length())
                if (!tmp.renameTo(cacheFile)) {
                    tmp.delete()
                    throw java.io.IOException("Could not finalize thumbnail cache entry for $path")
                }
            } catch (t: Throwable) {
                Log.w(TAG, "fetch error | path=$path", t)
                tmp.delete()
                throw t
            }
        } else {
            Log.d(TAG, "fetch cache hit | path=$path cache=${cacheFile.absolutePath}")
        }

        cacheFile.setLastModified(System.currentTimeMillis())

        SourceResult(
            source = ImageSource(cacheFile.source().buffer(), context),
            mimeType = "image/webp",
            dataSource = DataSource.DISK
        )
    }

    private fun cacheKey(p: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(p.toByteArray())
            .joinToString("") { "%02x".format(it) }

    class Factory(
        private val context: Context,
        private val s3Uploader: S3Uploader,
        private val egressRecorder: ((Long) -> Unit)? = null
    ) : Fetcher.Factory<ThumbnailSource.B2Path> {
        override fun create(
            data: ThumbnailSource.B2Path,
            options: Options,
            imageLoader: ImageLoader
        ): Fetcher = B2ThumbnailFetcher(data, context, s3Uploader, egressRecorder)
    }

    companion object {
        private const val TAG = "B2ThumbnailFetcher"
    }
}
