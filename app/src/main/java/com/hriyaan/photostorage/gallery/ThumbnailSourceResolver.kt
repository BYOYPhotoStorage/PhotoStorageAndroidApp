package com.hriyaan.photostorage.gallery

import android.content.Context
import android.net.Uri
import android.util.Log
import com.hriyaan.photostorage.b2.S3KeyBuilder
import com.hriyaan.photostorage.data.UploadRecord

object ThumbnailSourceResolver {

    fun resolve(context: Context, localUri: Uri?, record: UploadRecord): ThumbnailSource {
        val localAvailable = localUri != null && context.isUriResolvable(localUri)
        Log.d(TAG, "resolve | id=${record.id} filename=${record.filename} localUri=$localUri localAvailable=$localAvailable")
        if (localAvailable) {
            return ThumbnailSource.LocalUri(localUri!!)
        }
        return cloudSource(record)
    }

    fun cloudSource(record: UploadRecord): ThumbnailSource.B2Path {
        val thumbPath = resolveCloudThumbnailPath(record)
        val fallbackPath = record.photoB2Path?.takeIf { it.isNotBlank() && it != thumbPath }
        Log.d(TAG, "cloudSource | id=${record.id} thumb=$thumbPath fallback=$fallbackPath")
        return ThumbnailSource.B2Path(thumbPath, fallbackPath)
    }

    fun resolveCloudThumbnailPath(record: UploadRecord): String {
        return record.thumbnailB2Path?.takeIf { it.isNotBlank() }
            ?: S3KeyBuilder.thumbnailKey(record.filename, record.dateTaken).takeIf { it.isNotBlank() }
            ?: record.photoB2Path.orEmpty()
    }

    fun isLocalUriAvailable(context: Context, uri: Uri): Boolean =
        context.isUriResolvable(uri)

    private fun Context.isUriResolvable(uri: Uri): Boolean =
        runCatching {
            contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
        }.getOrDefault(false)

    private const val TAG = "ThumbnailSourceResolver"
}
