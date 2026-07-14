package com.hriyaan.photostorage.index

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class IndexShardManifestTest {

    @Test
    fun `round trip serializes and deserializes manifest`() {
        val manifest = IndexShardManifest(
            activeShard = IndexShardManifest.ShardEntry(
                generation = 0,
                minDateTaken = 1000L,
                maxDateTaken = 5000L,
                recordCount = 42,
                localFile = "active.sqlite",
                remotePath = "index/active.sqlite",
                lastSyncedHash = "abc123"
            ),
            metadata = IndexShardManifest.MetadataEntry(
                localFile = "metadata.sqlite",
                remotePath = "index/metadata.sqlite",
                lastSyncedHash = "def456"
            ),
            archives = listOf(
                IndexShardManifest.ShardEntry(
                    generation = 1,
                    minDateTaken = 100L,
                    maxDateTaken = 999L,
                    recordCount = 10,
                    localFile = "archive_999.sqlite",
                    remotePath = "index/archive_999.sqlite",
                    lastSyncedHash = null
                )
            )
        )

        val json = manifest.toJson()
        val restored = IndexShardManifest.fromJson(json)

        assertEquals(manifest.version, restored.version)
        assertEquals(manifest.activeShard.generation, restored.activeShard.generation)
        assertEquals(manifest.activeShard.minDateTaken, restored.activeShard.minDateTaken)
        assertEquals(manifest.activeShard.maxDateTaken, restored.activeShard.maxDateTaken)
        assertEquals(manifest.activeShard.recordCount, restored.activeShard.recordCount)
        assertEquals(manifest.activeShard.localFile, restored.activeShard.localFile)
        assertEquals(manifest.activeShard.remotePath, restored.activeShard.remotePath)
        assertEquals(manifest.activeShard.lastSyncedHash, restored.activeShard.lastSyncedHash)
        assertEquals(manifest.metadata.localFile, restored.metadata.localFile)
        assertEquals(manifest.metadata.remotePath, restored.metadata.remotePath)
        assertEquals(manifest.metadata.lastSyncedHash, restored.metadata.lastSyncedHash)
        assertEquals(1, restored.archives.size)
        assertEquals(999L, restored.archives[0].maxDateTaken)
        assertNull(restored.archives[0].lastSyncedHash)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects unsupported manifest version`() {
        val json = """
            {
                "version": 99,
                "activeShard": {
                    "generation": 0,
                    "minDateTaken": 0,
                    "maxDateTaken": 0,
                    "recordCount": 0,
                    "localFile": "active.sqlite",
                    "remotePath": "index/active.sqlite"
                },
                "metadata": {
                    "localFile": "metadata.sqlite",
                    "remotePath": "index/metadata.sqlite"
                },
                "archives": []
            }
        """.trimIndent()
        IndexShardManifest.fromJson(json)
    }
}
