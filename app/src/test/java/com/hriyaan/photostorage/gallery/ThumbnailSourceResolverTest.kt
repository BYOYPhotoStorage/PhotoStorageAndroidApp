package com.hriyaan.photostorage.gallery

import com.hriyaan.photostorage.b2.S3KeyBuilder
import com.hriyaan.photostorage.data.UploadRecord
import org.junit.Assert.assertEquals
import org.junit.Test

class ThumbnailSourceResolverTest {

    @Test
    fun `resolveCloudThumbnailPath returns stored thumbnail path when present`() {
        val record = UploadRecord(
            id = 1L,
            localUri = "content://media/1",
            filename = "IMG_0001.jpg",
            size = 1_000L,
            dateTaken = 1_700_000_000_000L,
            photoB2Path = "photos/2023/11/14/IMG_0001.jpg",
            thumbnailB2Path = "thumbnails/2023/11/14/IMG_0001.webp",
            status = "uploaded",
            uploadedAt = null
        )

        assertEquals("thumbnails/2023/11/14/IMG_0001.webp", ThumbnailSourceResolver.resolveCloudThumbnailPath(record))
    }

    @Test
    fun `resolveCloudThumbnailPath reconstructs path when stored thumbnail path is blank`() {
        val record = UploadRecord(
            id = 2L,
            localUri = "content://media/2",
            filename = "IMG_0002.jpg",
            size = 2_000L,
            dateTaken = 1_700_000_000_000L,
            photoB2Path = "photos/2023/11/14/IMG_0002.jpg",
            thumbnailB2Path = "",
            status = "uploaded",
            uploadedAt = null
        )

        val expected = S3KeyBuilder.thumbnailKey(record.filename, record.dateTaken)
        assertEquals(expected, ThumbnailSourceResolver.resolveCloudThumbnailPath(record))
    }

    @Test
    fun `resolveCloudThumbnailPath reconstructs path when stored thumbnail path is null`() {
        val record = UploadRecord(
            id = 3L,
            localUri = "content://media/3",
            filename = "IMG_0003.jpg",
            size = 3_000L,
            dateTaken = 1_700_000_000_000L,
            photoB2Path = "photos/2023/11/14/IMG_0003.jpg",
            thumbnailB2Path = null,
            status = "uploaded",
            uploadedAt = null
        )

        val expected = S3KeyBuilder.thumbnailKey(record.filename, record.dateTaken)
        assertEquals(expected, ThumbnailSourceResolver.resolveCloudThumbnailPath(record))
    }
}
