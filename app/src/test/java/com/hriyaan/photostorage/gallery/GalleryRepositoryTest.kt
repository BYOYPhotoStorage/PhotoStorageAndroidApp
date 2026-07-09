package com.hriyaan.photostorage.gallery

import android.net.Uri
import com.hriyaan.photostorage.data.MediaStorePhoto
import com.hriyaan.photostorage.data.UploadDao
import com.hriyaan.photostorage.data.UploadRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class GalleryRepositoryTest {

    @Test
    fun `mergeGalleryItems emits Synced and no LocalOnly duplicate when localPresent is false but local file matches`() {
        val record = UploadRecord(
            id = 1L,
            localUri = "content://media/old/1",
            filename = "IMG_0001.jpg",
            size = 1_000L,
            dateTaken = 1_700_000_000_000L,
            photoB2Path = "photos/IMG_0001.jpg",
            thumbnailB2Path = "thumbnails/IMG_0001.webp",
            status = UploadDao.STATUS_UPLOADED,
            uploadedAt = 1_700_000_000_000L,
            localPresent = false
        )
        val photo = MediaStorePhoto(
            id = 100L,
            uri = Uri.parse("content://media/100"),
            filename = "IMG_0001.jpg",
            size = 1_000L,
            dateTakenMs = 1_700_000_000_000L,
            mediaType = UploadDao.MEDIA_TYPE_PHOTO,
            bucketId = null,
            bucketName = null
        )

        val items = GalleryRepository.mergeGalleryItems(
            uploaded = listOf(record),
            allRecords = listOf(record),
            mediaAll = listOf(photo),
            firstBackupSince = 0L,
            isLocalUriAvailable = { true }
        )

        assertEquals(1, items.size)
        assertTrue(items[0] is GalleryItem.Synced)
        val synced = items[0] as GalleryItem.Synced
        assertEquals(photo.uri, synced.mediaStoreUri)
        assertEquals(record, synced.uploadRecord)
    }

    @Test
    fun `mergeGalleryItems emits CloudOnly and LocalOnly when local match is not available`() {
        val record = UploadRecord(
            id = 1L,
            localUri = "content://media/old/1",
            filename = "IMG_0001.jpg",
            size = 1_000L,
            dateTaken = 1_700_000_000_000L,
            photoB2Path = "photos/IMG_0001.jpg",
            thumbnailB2Path = "thumbnails/IMG_0001.webp",
            status = UploadDao.STATUS_UPLOADED,
            uploadedAt = 1_700_000_000_000L,
            localPresent = true
        )
        val photo = MediaStorePhoto(
            id = 100L,
            uri = Uri.parse("content://media/100"),
            filename = "IMG_0001.jpg",
            size = 1_000L,
            dateTakenMs = 1_700_000_000_000L,
            mediaType = UploadDao.MEDIA_TYPE_PHOTO,
            bucketId = null,
            bucketName = null
        )

        val items = GalleryRepository.mergeGalleryItems(
            uploaded = listOf(record),
            allRecords = listOf(record),
            mediaAll = listOf(photo),
            firstBackupSince = 0L,
            isLocalUriAvailable = { false }
        )

        assertEquals(2, items.size)
        assertTrue(items.any { it is GalleryItem.CloudOnly })
        assertTrue(items.any { it is GalleryItem.LocalOnly })
    }

    @Test
    fun `mergeGalleryItems filters local photos before firstBackupSince`() {
        val photo = MediaStorePhoto(
            id = 100L,
            uri = Uri.parse("content://media/100"),
            filename = "IMG_0001.jpg",
            size = 1_000L,
            dateTakenMs = 1_000L,
            mediaType = UploadDao.MEDIA_TYPE_PHOTO,
            bucketId = null,
            bucketName = null
        )

        val items = GalleryRepository.mergeGalleryItems(
            uploaded = emptyList(),
            allRecords = emptyList(),
            mediaAll = listOf(photo),
            firstBackupSince = 2_000L,
            isLocalUriAvailable = { true }
        )

        assertTrue(items.isEmpty())
    }
}
