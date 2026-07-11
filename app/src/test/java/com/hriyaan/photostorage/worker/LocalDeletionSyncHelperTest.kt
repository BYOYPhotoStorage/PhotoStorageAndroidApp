package com.hriyaan.photostorage.worker

import com.hriyaan.photostorage.data.UploadDao
import com.hriyaan.photostorage.data.UploadRecord
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class LocalDeletionSyncHelperTest {

    @Test
    fun `sync when disabled returns zeros and does nothing`() = runBlocking {
        val prefs = FakeLocalDeletionPrefs().apply { syncEnabled = false }
        val dao = FakeLocalDeletionDao().apply {
            insert(uploadedRecord(localUri = "content://gone"))
        }
        val deletedPhotoDao = FakeDeletedPhotoDao()
        val deleter = FakeCloudObjectDeleter()

        val stats = LocalDeletionSyncHelper.sync(
            prefs = prefs,
            dao = dao,
            deletedPhotoDao = deletedPhotoDao,
            cloudObjectDeleter = deleter,
            isLocalUriAvailable = { false },
            logger = null
        )

        assertEquals(0, stats.checked)
        assertEquals(0, stats.cloudDeleted)
        assertEquals(0, deleter.deletedPaths.size)
        assertEquals(0, deletedPhotoDao.all().size)
    }

    @Test
    fun `sync deletes cloud objects and hard deletes record when local uri gone`() = runBlocking {
        val prefs = FakeLocalDeletionPrefs().apply { syncEnabled = true }
        val dao = FakeLocalDeletionDao().apply {
            insert(
                uploadedRecord(
                    localUri = "content://gone",
                    photoB2Path = "photos/1.jpg",
                    thumbnailB2Path = "thumbs/1.jpg",
                    originalPathB2 = "originals/1.jpg"
                )
            )
        }
        val deletedPhotoDao = FakeDeletedPhotoDao()
        val deleter = FakeCloudObjectDeleter()

        val stats = LocalDeletionSyncHelper.sync(
            prefs = prefs,
            dao = dao,
            deletedPhotoDao = deletedPhotoDao,
            cloudObjectDeleter = deleter,
            isLocalUriAvailable = { false },
            logger = null
        )

        assertEquals(1, stats.checked)
        assertEquals(1, stats.cloudDeleted)
        assertEquals(setOf("photos/1.jpg", "thumbs/1.jpg", "originals/1.jpg"), deleter.deletedPaths.toSet())
        assertEquals(0, dao.all().size)
        assertEquals(1, deletedPhotoDao.all().size)
    }

    @Test
    fun `sync does nothing when local uri still present`() = runBlocking {
        val prefs = FakeLocalDeletionPrefs().apply { syncEnabled = true }
        val dao = FakeLocalDeletionDao().apply {
            insert(uploadedRecord(localUri = "content://present", photoB2Path = "photos/1.jpg"))
        }
        val deletedPhotoDao = FakeDeletedPhotoDao()
        val deleter = FakeCloudObjectDeleter()

        val stats = LocalDeletionSyncHelper.sync(
            prefs = prefs,
            dao = dao,
            deletedPhotoDao = deletedPhotoDao,
            cloudObjectDeleter = deleter,
            isLocalUriAvailable = { it.contains("present") },
            logger = null
        )

        assertEquals(1, stats.checked)
        assertEquals(0, stats.cloudDeleted)
        assertEquals(0, deleter.deletedPaths.size)
        assertEquals(1, dao.all().size)
        assertEquals(0, deletedPhotoDao.all().size)
    }

    @Test
    fun `sync leaves record unchanged when cloud delete fails`() = runBlocking {
        val prefs = FakeLocalDeletionPrefs().apply { syncEnabled = true }
        val dao = FakeLocalDeletionDao().apply {
            insert(
                uploadedRecord(
                    localUri = "content://gone",
                    photoB2Path = "photos/1.jpg",
                    thumbnailB2Path = "thumbs/1.jpg"
                )
            )
        }
        val deletedPhotoDao = FakeDeletedPhotoDao()
        val deleter = FakeCloudObjectDeleter().apply { failPath = "photos/1.jpg" }

        val stats = LocalDeletionSyncHelper.sync(
            prefs = prefs,
            dao = dao,
            deletedPhotoDao = deletedPhotoDao,
            cloudObjectDeleter = deleter,
            isLocalUriAvailable = { false },
            logger = null
        )

        assertEquals(1, stats.checked)
        assertEquals(0, stats.cloudDeleted)
        assertEquals(1, dao.all().size)
        assertEquals(0, deletedPhotoDao.all().size)
    }

    @Test
    fun `sync skips records with null uploadedAt`() = runBlocking {
        val prefs = FakeLocalDeletionPrefs().apply { syncEnabled = true }
        val dao = FakeLocalDeletionDao().apply {
            insert(
                uploadedRecord(localUri = "content://gone", uploadedAt = null)
            )
        }
        val deletedPhotoDao = FakeDeletedPhotoDao()
        val deleter = FakeCloudObjectDeleter()

        val stats = LocalDeletionSyncHelper.sync(
            prefs = prefs,
            dao = dao,
            deletedPhotoDao = deletedPhotoDao,
            cloudObjectDeleter = deleter,
            isLocalUriAvailable = { false },
            logger = null
        )

        assertEquals(0, stats.checked)
        assertEquals(0, deleter.deletedPaths.size)
        assertEquals(0, deletedPhotoDao.all().size)
    }

    @Test
    fun `sync skips records marked pendingLocalDelete`() = runBlocking {
        val prefs = FakeLocalDeletionPrefs().apply { syncEnabled = true }
        val dao = FakeLocalDeletionDao().apply {
            insert(uploadedRecord(localUri = "content://gone", pendingLocalDelete = true))
        }
        val deletedPhotoDao = FakeDeletedPhotoDao()
        val deleter = FakeCloudObjectDeleter()

        val stats = LocalDeletionSyncHelper.sync(
            prefs = prefs,
            dao = dao,
            deletedPhotoDao = deletedPhotoDao,
            cloudObjectDeleter = deleter,
            isLocalUriAvailable = { false },
            logger = null
        )

        assertEquals(0, stats.checked)
        assertEquals(0, deleter.deletedPaths.size)
        assertEquals(0, deletedPhotoDao.all().size)
    }

    private fun uploadedRecord(
        localUri: String,
        photoB2Path: String? = null,
        thumbnailB2Path: String? = null,
        originalPathB2: String? = null,
        uploadedAt: Long? = System.currentTimeMillis(),
        pendingLocalDelete: Boolean = false
    ): UploadRecord = UploadRecord(
        localUri = localUri,
        filename = "test.jpg",
        size = 1_000_000L,
        dateTaken = System.currentTimeMillis(),
        photoB2Path = photoB2Path,
        thumbnailB2Path = thumbnailB2Path,
        status = UploadDao.STATUS_UPLOADED,
        uploadedAt = uploadedAt,
        originalPathB2 = originalPathB2,
        pendingLocalDelete = pendingLocalDelete
    )
}
