package com.hriyaan.photostorage.worker

import com.hriyaan.photostorage.data.UploadDao
import com.hriyaan.photostorage.data.UploadRecord
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeUpStorageHelperTest {

    @Test
    fun `launchReview returns failure when no eligible records`() = runBlocking {
        val prefs = FakeLocalDeletionPrefs()
        val dao = FakeLocalDeletionDao()
        var reviewStarted = false

        val result = FreeUpStorageHelper.launchReview(
            prefs = prefs,
            dao = dao,
            startReview = { reviewStarted = true },
            logger = null
        )

        assertTrue(result.isFailure)
        assertEquals(false, reviewStarted)
    }

    @Test
    fun `launchReview with age filter 0 includes all uploaded records`() = runBlocking {
        val now = System.currentTimeMillis()
        val prefs = FakeLocalDeletionPrefs().apply { ageDays = 0 }
        val dao = FakeLocalDeletionDao().apply {
            insert(uploadedRecord(dateTaken = now - 1_000L))
            insert(uploadedRecord(dateTaken = now - 10_000_000_000L))
        }
        var reviewStarted = false

        val result = FreeUpStorageHelper.launchReview(
            prefs = prefs,
            dao = dao,
            startReview = { reviewStarted = true },
            logger = null
        )

        assertTrue(result.isSuccess)
        assertEquals(2, result.getOrNull())
        assertEquals(true, reviewStarted)
        assertEquals(2, dao.all().count { it.pendingLocalDelete })
    }

    @Test
    fun `launchReview with age filter 30 includes only records before cutoff`() = runBlocking {
        val now = System.currentTimeMillis()
        val prefs = FakeLocalDeletionPrefs().apply { ageDays = 30 }
        val dao = FakeLocalDeletionDao().apply {
            insert(uploadedRecord(dateTaken = now - 31L * 86_400_000L))
            insert(uploadedRecord(dateTaken = now - 29L * 86_400_000L))
        }
        var reviewStarted = false

        val result = FreeUpStorageHelper.launchReview(
            prefs = prefs,
            dao = dao,
            startReview = { reviewStarted = true },
            logger = null
        )

        assertTrue(result.isSuccess)
        assertEquals(1, result.getOrNull())
        assertEquals(true, reviewStarted)
        assertEquals(1, dao.all().count { it.pendingLocalDelete })
    }

    @Test
    fun `launchReview shows existing pending local delete records`() = runBlocking {
        val now = System.currentTimeMillis()
        val prefs = FakeLocalDeletionPrefs().apply { ageDays = 0 }
        val dao = FakeLocalDeletionDao().apply {
            insert(uploadedRecord(dateTaken = now - 1_000L))
            insert(uploadedRecord(dateTaken = now - 2_000L, pendingLocalDelete = true))
        }
        var reviewStarted = false

        val result = FreeUpStorageHelper.launchReview(
            prefs = prefs,
            dao = dao,
            startReview = { reviewStarted = true },
            logger = null
        )

        assertTrue(result.isSuccess)
        assertEquals(1, result.getOrNull())
        assertEquals(true, reviewStarted)
        assertEquals(1, dao.all().count { it.pendingLocalDelete })
    }

    @Test
    fun `launchReview marks included records as pending local delete`() = runBlocking {
        val now = System.currentTimeMillis()
        val prefs = FakeLocalDeletionPrefs().apply { ageDays = 0 }
        val dao = FakeLocalDeletionDao().apply {
            insert(uploadedRecord(dateTaken = now - 1_000L))
            insert(uploadedRecord(dateTaken = now - 2_000L))
        }

        FreeUpStorageHelper.launchReview(
            prefs = prefs,
            dao = dao,
            startReview = {},
            logger = null
        )

        assertEquals(2, dao.all().count { it.pendingLocalDelete })
    }

    @Test
    fun `launchReview exposes total size of records to be freed`() = runBlocking {
        val now = System.currentTimeMillis()
        val prefs = FakeLocalDeletionPrefs().apply { ageDays = 0 }
        val dao = FakeLocalDeletionDao().apply {
            insert(uploadedRecord(dateTaken = now - 1_000L, size = 1_000L))
            insert(uploadedRecord(dateTaken = now - 2_000L, size = 2_500L))
        }

        FreeUpStorageHelper.launchReview(
            prefs = prefs,
            dao = dao,
            startReview = {},
            logger = null
        )

        val pending = dao.all().filter { it.pendingLocalDelete }
        assertEquals(3_500L, pending.sumOf { it.size })
    }

    @Test
    fun `launchReview invokes startReview exactly once on success`() = runBlocking {
        val now = System.currentTimeMillis()
        val prefs = FakeLocalDeletionPrefs().apply { ageDays = 0 }
        val dao = FakeLocalDeletionDao().apply {
            insert(uploadedRecord(dateTaken = now - 1_000L))
        }
        var startCount = 0

        FreeUpStorageHelper.launchReview(
            prefs = prefs,
            dao = dao,
            startReview = { startCount++ },
            logger = null
        )

        assertEquals(1, startCount)
    }

    private fun uploadedRecord(
        dateTaken: Long,
        size: Long = 1_000_000L,
        pendingLocalDelete: Boolean = false
    ): UploadRecord = UploadRecord(
        localUri = "content://test",
        filename = "test.jpg",
        size = size,
        dateTaken = dateTaken,
        photoB2Path = null,
        thumbnailB2Path = null,
        status = UploadDao.STATUS_UPLOADED,
        uploadedAt = System.currentTimeMillis(),
        pendingLocalDelete = pendingLocalDelete
    )
}
