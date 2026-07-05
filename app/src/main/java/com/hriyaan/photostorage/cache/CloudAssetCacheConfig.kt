package com.hriyaan.photostorage.cache

data class CloudAssetCacheConfig(
    val maxSizeBytes: Long = DEFAULT_MAX_SIZE_BYTES,
    val staleAgeMillis: Long = DEFAULT_STALE_AGE_MILLIS
) {
    companion object {
        private const val BYTES_PER_MB = 1024L * 1024L
        private const val DEFAULT_MAX_SIZE_MB = 1024L
        private const val DEFAULT_STALE_AGE_DAYS = 90L

        val DEFAULT_MAX_SIZE_BYTES = DEFAULT_MAX_SIZE_MB * BYTES_PER_MB
        val DEFAULT_STALE_AGE_MILLIS = DEFAULT_STALE_AGE_DAYS * 24L * 60L * 60L * 1000L
    }
}
