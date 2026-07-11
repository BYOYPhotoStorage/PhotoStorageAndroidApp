package com.hriyaan.photostorage.data

data class DeletedPhotoRecord(
    val id: Long = 0L,
    val filename: String,
    val size: Long,
    val dateTaken: Long,
    val mediaType: String,
    val bucketId: String? = null,
    val deletedAt: Long = System.currentTimeMillis()
)
