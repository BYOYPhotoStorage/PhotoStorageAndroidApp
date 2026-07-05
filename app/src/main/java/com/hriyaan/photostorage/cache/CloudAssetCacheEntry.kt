package com.hriyaan.photostorage.cache

data class CloudAssetCacheEntry(
    val id: Long = 0L,
    val s3Key: String,
    val assetType: AssetType,
    val localPath: String,
    val sizeBytes: Long,
    val createdAt: Long,
    val lastAccessedAt: Long
)
