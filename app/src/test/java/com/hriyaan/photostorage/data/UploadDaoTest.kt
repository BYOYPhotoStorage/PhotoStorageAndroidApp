package com.hriyaan.photostorage.data

import android.content.Context
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class UploadDaoTest {

    private lateinit var context: Context
    private lateinit var dbFile: File
    private lateinit var database: UploadDatabase
    private lateinit var dao: UploadDao

    @Before
    fun setup() {
        context = RuntimeEnvironment.getApplication()
        dbFile = File(context.cacheDir, "uploads_test_${System.nanoTime()}.db")
        database = UploadDatabase(context, dbFile)
        dao = database.dao
    }

    @After
    fun teardown() {
        database.close()
        dbFile.delete()
    }

    @Test
    fun `countPending returns only records with pending status`() {
        dao.insert(record(status = UploadDao.STATUS_PENDING))
        dao.insert(record(status = UploadDao.STATUS_PENDING))
        dao.insert(record(status = UploadDao.STATUS_FAILED))
        dao.insert(record(status = UploadDao.STATUS_UPLOADED))

        assertEquals(2, dao.countPending())
    }

    @Test
    fun `countFailedRetryable excludes records with too many retries or future retry time`() {
        val now = System.currentTimeMillis()

        dao.insert(record(status = UploadDao.STATUS_FAILED, retryCount = 1, nextRetryAt = now - 1))
        dao.insert(record(status = UploadDao.STATUS_FAILED, retryCount = 4, nextRetryAt = now - 1))
        dao.insert(record(status = UploadDao.STATUS_FAILED, retryCount = 1, nextRetryAt = now + 60_000))
        dao.insert(record(status = UploadDao.STATUS_FAILED, retryCount = 5, nextRetryAt = now - 1))
        dao.insert(record(status = UploadDao.STATUS_PENDING))

        assertEquals(2, dao.countFailedRetryable(now))
    }

    private fun record(
        status: String,
        retryCount: Int = 0,
        nextRetryAt: Long? = null
    ): UploadRecord {
        return UploadRecord(
            localUri = "content://media/1",
            filename = "IMG_${System.nanoTime()}.jpg",
            size = 1000L,
            dateTaken = System.currentTimeMillis(),
            photoB2Path = null,
            thumbnailB2Path = null,
            status = status,
            uploadedAt = null,
            retryCount = retryCount,
            nextRetryAt = nextRetryAt,
            mediaType = UploadDao.MEDIA_TYPE_PHOTO
        )
    }
}
