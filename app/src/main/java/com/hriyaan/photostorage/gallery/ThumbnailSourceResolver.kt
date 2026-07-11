package com.hriyaan.photostorage.gallery

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import com.hriyaan.photostorage.b2.S3KeyBuilder
import com.hriyaan.photostorage.data.UploadRecord

object ThumbnailSourceResolver {

    fun resolve(context: Context, localUri: Uri?, record: UploadRecord): ThumbnailSource {
        val localAvailable = localUri != null && isLocalUriAvailable(context, localUri)
        Log.d(TAG, "resolve | id=${record.id} filename=${record.filename} localUri=$localUri localAvailable=$localAvailable")
        if (localAvailable) {
            return ThumbnailSource.LocalUri(localUri!!)
        }
        val cloudPath = resolveCloudThumbnailPath(record)
        Log.d(TAG, "resolve | id=${record.id} -> cloudPath=$cloudPath")
        return ThumbnailSource.B2Path(cloudPath)
    }

    fun resolveCloudThumbnailPath(record: UploadRecord): String {
        return record.thumbnailB2Path?.takeIf { it.isNotBlank() }
            ?: S3KeyBuilder.thumbnailKey(record.filename, record.dateTaken).takeIf { it.isNotBlank() }
            ?: record.photoB2Path.orEmpty()
    }

    fun isLocalUriAvailable(context: Context, uri: Uri): Boolean =
        context.isUriResolvable(uri) && !context.isUriTrashed(uri)

    private fun Context.isUriResolvable(uri: Uri): Boolean =
        runCatching {
            contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
        }.getOrDefault(false)

    private fun Context.isUriTrashed(uri: Uri): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        return runCatching {
            contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.IS_TRASHED),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(MediaStore.MediaColumns.IS_TRASHED)
                    idx >= 0 && cursor.getInt(idx) == 1
                } else {
                    true
                }
            } ?: true
        }.getOrDefault(false)
    }

    private const val TAG = "ThumbnailSourceResolver"
}
