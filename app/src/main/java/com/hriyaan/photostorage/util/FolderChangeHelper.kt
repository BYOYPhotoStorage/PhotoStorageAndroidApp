package com.hriyaan.photostorage.util

import android.content.Context
import android.provider.MediaStore
import com.hriyaan.photostorage.data.PhotoFolder
import com.hriyaan.photostorage.media.MediaStoreScanner

object FolderChangeHelper {

    data class FolderChanges(
        val added: Set<String>,
        val removed: Set<String>
    )

    fun computeEffectiveBuckets(
        allFolders: List<PhotoFolder>,
        backupAllFolders: Boolean,
        selectedIds: Set<String>
    ): Set<String> {
        val allIds = allFolders.map { it.bucketId }.toSet()
        return when {
            backupAllFolders -> allIds
            selectedIds.isEmpty() -> allIds
            else -> selectedIds
        }
    }

    fun computeFolderChanges(
        oldBuckets: Set<String>,
        newBuckets: Set<String>
    ): FolderChanges {
        return FolderChanges(
            added = newBuckets - oldBuckets,
            removed = oldBuckets - newBuckets
        )
    }

    suspend fun countUploadCandidates(
        context: Context,
        bucketIds: Set<String>,
        firstBackupSince: Long
    ): Int {
        if (bucketIds.isEmpty()) return 0
        val scanner = MediaStoreScanner(context)
        val since = firstBackupSince.takeIf { it > 0L }
        val photos = scanner.scanImages(
            since = since,
            dateColumn = MediaStore.Images.Media.DATE_TAKEN,
            bucketIds = bucketIds
        )
        val videos = scanner.scanVideos(
            since = since,
            dateColumn = MediaStore.Video.Media.DATE_TAKEN,
            bucketIds = bucketIds
        )
        return photos.size + videos.size
    }
}
