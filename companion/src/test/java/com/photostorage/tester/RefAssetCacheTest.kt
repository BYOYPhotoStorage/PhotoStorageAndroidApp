package com.photostorage.tester

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RefAssetCacheTest {

    @Test
    fun `save and load round trip preserves assets`() {
        val dir = createTempDir()
        val cache = RefAssetCache(dir)
        val assets = listOf(
            RefAsset(
                key = "smoke/photo.jpg",
                bucket = "refImages0307",
                contentType = "image/jpeg",
                sizeBytes = 1024L,
                lastModified = 1_750_000_000L
            ),
            RefAsset(
                key = "smoke/video.mp4",
                bucket = "refImages0307",
                contentType = "video/mp4",
                sizeBytes = 2048L,
                lastModified = null
            )
        )

        cache.save("refImages0307", "smoke/", assets)
        val loaded = cache.load("refImages0307", "smoke/")

        assertEquals(assets, loaded)
    }

    @Test
    fun `load returns null when cache missing`() {
        val dir = createTempDir()
        val cache = RefAssetCache(dir)
        assertNull(cache.load("refImages0307", "missing/"))
    }

    @Test
    fun `clear removes cached listing for prefix`() {
        val dir = createTempDir()
        val cache = RefAssetCache(dir)
        val assets = listOf(RefAsset("a.jpg", "refImages0307", "image/jpeg", 100L, null))

        cache.save("refImages0307", "prefix/", assets)
        assertTrue(cache.clear("refImages0307", "prefix/"))
        assertNull(cache.load("refImages0307", "prefix/"))
    }

    @Test
    fun `clear without prefix removes all listings for bucket`() {
        val dir = createTempDir()
        val cache = RefAssetCache(dir)
        val assets = listOf(RefAsset("a.jpg", "refImages0307", "image/jpeg", 100L, null))

        cache.save("refImages0307", "p1/", assets)
        cache.save("refImages0307", "p2/", assets)
        cache.save("otherBucket", "p1/", assets)

        assertTrue(cache.clear("refImages0307"))
        assertNull(cache.load("refImages0307", "p1/"))
        assertNull(cache.load("refImages0307", "p2/"))
        assertEquals(assets, cache.load("otherBucket", "p1/"))
    }

    @Test
    fun `different prefixes produce different cache files`() {
        val dir = createTempDir()
        val cache = RefAssetCache(dir)
        val assetsA = listOf(RefAsset("a.jpg", "refImages0307", "image/jpeg", 100L, null))
        val assetsB = listOf(RefAsset("b.jpg", "refImages0307", "image/png", 200L, null))

        cache.save("refImages0307", "foo/", assetsA)
        cache.save("refImages0307", "bar/", assetsB)

        assertEquals(assetsA, cache.load("refImages0307", "foo/"))
        assertEquals(assetsB, cache.load("refImages0307", "bar/"))
    }

    private fun createTempDir(): File {
        return File.createTempFile("ref-asset-cache-test", "").apply {
            delete()
            mkdirs()
        }
    }
}
