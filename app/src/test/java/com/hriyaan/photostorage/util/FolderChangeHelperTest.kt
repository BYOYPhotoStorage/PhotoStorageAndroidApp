package com.hriyaan.photostorage.util

import com.hriyaan.photostorage.data.PhotoFolder
import org.junit.Assert.assertEquals
import org.junit.Test

class FolderChangeHelperTest {

    private val folders = listOf(
        PhotoFolder(bucketId = "a", bucketName = "A", itemCount = 10),
        PhotoFolder(bucketId = "b", bucketName = "B", itemCount = 5),
        PhotoFolder(bucketId = "c", bucketName = "C", itemCount = 3)
    )

    @Test
    fun `computeEffectiveBuckets returns all folders when backupAllFolders is true`() {
        val result = FolderChangeHelper.computeEffectiveBuckets(
            folders,
            backupAllFolders = true,
            selectedIds = setOf("a")
        )
        assertEquals(setOf("a", "b", "c"), result)
    }

    @Test
    fun `computeEffectiveBuckets returns all folders when selected is empty`() {
        val result = FolderChangeHelper.computeEffectiveBuckets(
            folders,
            backupAllFolders = false,
            selectedIds = emptySet()
        )
        assertEquals(setOf("a", "b", "c"), result)
    }

    @Test
    fun `computeEffectiveBuckets returns selected folders`() {
        val result = FolderChangeHelper.computeEffectiveBuckets(
            folders,
            backupAllFolders = false,
            selectedIds = setOf("a", "c")
        )
        assertEquals(setOf("a", "c"), result)
    }

    @Test
    fun `computeFolderChanges returns added and removed buckets`() {
        val old = setOf("a", "b")
        val new = setOf("b", "c")
        val result = FolderChangeHelper.computeFolderChanges(old, new)
        assertEquals(setOf("c"), result.added)
        assertEquals(setOf("a"), result.removed)
    }

    @Test
    fun `computeFolderChanges returns empty when nothing changes`() {
        val buckets = setOf("a", "b")
        val result = FolderChangeHelper.computeFolderChanges(buckets, buckets)
        assertEquals(emptySet<String>(), result.added)
        assertEquals(emptySet<String>(), result.removed)
    }
}
