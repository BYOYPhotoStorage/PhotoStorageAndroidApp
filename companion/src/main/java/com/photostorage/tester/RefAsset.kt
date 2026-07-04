package com.photostorage.tester

data class RefAsset(
    val key: String,
    val bucket: String,
    val contentType: String,
    val sizeBytes: Long,
    val lastModified: Long?
) {
    val filename: String get() = key.substringAfterLast('/')

    val kind: Kind get() = when {
        contentType.startsWith("image/") -> Kind.PHOTO
        contentType.startsWith("video/") -> Kind.VIDEO
        else -> Kind.UNKNOWN
    }

    enum class Kind {
        PHOTO, VIDEO, UNKNOWN
    }
}
