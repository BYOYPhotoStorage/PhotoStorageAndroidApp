package com.hriyaan.photostorage.gallery

import android.content.Context
import android.net.Uri
import com.hriyaan.photostorage.b2.S3KeyBuilder
import com.hriyaan.photostorage.data.UploadRecord

object ThumbnailSourceResolver {

    fun resolve(context: Context, localUri: Uri?, record: UploadRecord): ThumbnailSource {
        if (localUri != null && context.isUriResolvable(localUri)) {
            return ThumbnailSource.LocalUri(localUri)
        }
        return ThumbnailSource.B2Path(resolveCloudThumbnailPath(record))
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
}
