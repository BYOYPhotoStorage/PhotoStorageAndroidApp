package com.hriyaan.photostorage.index

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import aws.smithy.kotlin.runtime.content.ByteStream
import com.hriyaan.photostorage.PhotoBackupApp
import com.hriyaan.photostorage.b2.S3ClientFactory
import com.hriyaan.photostorage.b2.S3Config
import com.hriyaan.photostorage.b2.S3Uploader
import com.hriyaan.photostorage.data.FileLogger
import com.hriyaan.photostorage.data.MetadataDatabase
import com.hriyaan.photostorage.data.PrefsStore
import com.hriyaan.photostorage.data.UploadDao
import com.hriyaan.photostorage.data.UploadDatabase
import com.hriyaan.photostorage.data.UploadRecord
import com.hriyaan.photostorage.gallery.GalleryRepository
import com.hriyaan.photostorage.worker.ArchiveShardSyncScheduler
import com.hriyaan.photostorage.util.HashUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

class IndexShardManager(
    private val context: Context,
    private val prefsStore: PrefsStore,
    val metadataDatabase: MetadataDatabase
) {
    val shardsDir: File = context.getDatabasePath("index").also { it.mkdirs() }

    private val activeDbFile = File(shardsDir, ACTIVE_FILE)
    private val manifestFile = File(shardsDir, MANIFEST_FILE)
    private val legacyDbFile = context.getDatabasePath(UploadDatabase.DB_NAME)

    private lateinit var activeDb: UploadDatabase
    private val archiveDbs = mutableMapOf<String, UploadDatabase>()
    private val idToShardName = java.util.concurrent.ConcurrentHashMap<Long, String>()

    private val rotationMutex = Mutex()
    private var invalidationListener: (() -> Unit)? = null

    fun setInvalidationListener(listener: () -> Unit) {
        invalidationListener = listener
    }

    private fun notifyInvalidation() {
        invalidationListener?.invoke()
    }

    init {
        migrateIfNeeded()
        activeDb = UploadDatabase(context, activeDbFile)
        loadManifest()
        populateIdMapFromLoadedShards()
    }

    fun activeShard(): SQLiteOpenHelper = activeDb.helper

    fun loadedArchives(): List<SQLiteOpenHelper> = archiveDbs.values.map { it.helper }

    fun allLoadedShards(): List<SQLiteOpenHelper> {
        val out = ArrayList<SQLiteOpenHelper>()
        out += activeDb.helper
        out += loadedArchives()
        return out
    }

    fun manifest(): IndexShardManifest {
        return prefsStore.getIndexShardManifestJson()?.let {
            try {
                IndexShardManifest.fromJson(it)
            } catch (t: Throwable) {
                FileLogger.getInstance(context).e(TAG, "Failed to parse manifest, reconstructing", t)
                buildManifestFromActiveShard()
            }
        } ?: buildManifestFromActiveShard()
    }

    fun saveManifest(manifest: IndexShardManifest) {
        prefsStore.setIndexShardManifestJson(manifest.toJson())
        manifestFile.writeText(manifest.toJson())
    }

    fun refreshManifestFromDisk() {
        val current = manifest()
        val updatedArchives = ArrayList<IndexShardManifest.ShardEntry>()
        for (entry in current.archives) {
            val file = File(shardsDir, entry.localFile)
            if (file.exists()) {
                updatedArchives += entry
            }
        }
        val updated = current.copy(archives = updatedArchives)
        saveManifest(updated)
    }

    suspend fun rotateIfNeeded() {
        if (!prefsStore.isInitialBacklogCompleted()) return

        val activeCount = countActiveShardRecords()
        val threshold = prefsStore.getIndexShardRotationThreshold()
        if (activeCount <= threshold) return

        rotationMutex.withLock {
            val recheck = countActiveShardRecords()
            if (recheck <= threshold) return@withLock

            val activeTarget = prefsStore.getIndexShardActiveTarget()
            val archiveLimit = prefsStore.getIndexShardArchiveLimit()

            val allRecords = getAllActiveShardRecords().sortedByDescending { it.dateTaken }
            val newActive = allRecords.take(activeTarget)
            val toArchive = allRecords.drop(activeTarget)

            writeActiveShard(newActive)

            val existingArchives = manifest().archives.toMutableList()
            val chunks = toArchive.chunked(archiveLimit)
            for (chunk in chunks) {
                val entry = createNewArchiveShard(chunk)
                existingArchives += entry
            }

            deleteLegacyUploadsDbIfExists()

            val updatedManifest = buildManifestFromActiveShard().copy(
                archives = existingArchives.sortedByDescending { it.maxDateTaken }
            )
            saveManifest(updatedManifest)
            populateIdMapFromLoadedShards()
            ArchiveShardSyncScheduler.scheduleNow(context)
        }
    }

    suspend fun uploadActiveShard(): Boolean = withContext(Dispatchers.IO) {
        val uploader = s3Uploader() ?: return@withContext false
        try {
            activeDb.writableDatabase.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
            if (!activeDbFile.exists()) return@withContext false

            val temp = File(context.cacheDir, "active-index-${System.currentTimeMillis()}.sqlite")
            var success = false
            try {
                activeDbFile.copyTo(temp, overwrite = true)
                val hash = HashUtils.sha256Hex(temp)

                val manifest = manifest()
                if (hash == manifest.activeShard.lastSyncedHash) {
                    FileLogger.getInstance(context).i(TAG, "uploadActiveShard | unchanged")
                    return@withContext true
                }

                val bytes = temp.readBytes()
                val result = uploader.upload(
                    key = ACTIVE_REMOTE_PATH,
                    contentType = "application/octet-stream",
                    contentLength = bytes.size.toLong(),
                    body = ByteStream.fromBytes(bytes)
                )
                if (result.isFailure) {
                    FileLogger.getInstance(context).w(TAG, "uploadActiveShard | upload failed: ${result.exceptionOrNull()?.message}")
                    return@withContext false
                }

                manifest.activeShard.lastSyncedHash = hash
                saveManifest(manifest)
                success = true
            } finally {
                temp.delete()
            }
            success
        } finally {
            uploader.close()
        }
    }

    suspend fun uploadDirtyArchives(): List<String> = withContext(Dispatchers.IO) {
        val uploader = s3Uploader() ?: return@withContext emptyList<String>()
        try {
            val manifest = manifest()
            val dirty = mutableListOf<String>()
            for (archive in manifest.archives) {
                val file = File(shardsDir, archive.localFile)
                if (!file.exists()) continue
                val hash = HashUtils.sha256Hex(file)
                if (hash == archive.lastSyncedHash) continue

                val bytes = file.readBytes()
                val result = uploader.upload(
                    key = archive.remotePath,
                    contentType = "application/octet-stream",
                    contentLength = bytes.size.toLong(),
                    body = ByteStream.fromBytes(bytes)
                )
                if (result.isFailure) {
                    FileLogger.getInstance(context).w(TAG, "uploadDirtyArchives | failed ${archive.remotePath}: ${result.exceptionOrNull()?.message}")
                    throw RuntimeException("Archive upload failed: ${archive.remotePath}")
                }
                archive.lastSyncedHash = hash
                dirty += archive.localFile
            }
            if (dirty.isNotEmpty()) {
                uploadManifest(uploader, manifest)
            }
            dirty
        } finally {
            uploader.close()
        }
    }

    private suspend fun uploadManifest(uploader: S3Uploader, manifest: IndexShardManifest): Boolean {
        val bytes = manifest.toJson().toByteArray()
        val result = uploader.upload(
            key = MANIFEST_REMOTE_PATH,
            contentType = "application/json",
            contentLength = bytes.size.toLong(),
            body = ByteStream.fromBytes(bytes)
        )
        return if (result.isFailure) {
            FileLogger.getInstance(context).w(TAG, "uploadManifest | failed: ${result.exceptionOrNull()?.message}")
            false
        } else {
            FileLogger.getInstance(context).i(TAG, "uploadManifest | uploaded")
            true
        }
    }

    private fun s3Uploader(): S3Uploader? {
        val creds = prefsStore.getCredentials() ?: return null
        val config = S3Config.forBucket(creds.bucketName)
        val client = S3ClientFactory.create(creds, config)
        return S3Uploader(client, creds.bucketName)
    }

    suspend fun ensureArchiveLoaded(dateTaken: Long): Boolean = withContext(Dispatchers.IO) {
        val currentManifest = manifest()
        val archive = currentManifest.archives.find { it.minDateTaken <= dateTaken && it.maxDateTaken >= dateTaken }
            ?: currentManifest.archives.minByOrNull { kotlin.math.abs(it.maxDateTaken - dateTaken) }
            ?: return@withContext false

        if (archiveDbs.containsKey(archive.localFile)) return@withContext true

        val file = File(shardsDir, archive.localFile)
        if (!file.exists()) {
            val creds = prefsStore.getCredentials() ?: return@withContext false
            val app = context.applicationContext as com.hriyaan.photostorage.PhotoBackupApp
            val uploader = app.s3Uploader ?: return@withContext false
            val result = uploader.downloadObject(archive.remotePath, file)
            if (result.isFailure) {
                val ex = result.exceptionOrNull() ?: RuntimeException("Download failed")
                FileLogger.getInstance(context).e(TAG, "Failed to download archive ${archive.remotePath}", ex)
                return@withContext false
            }
        }

        val db = UploadDatabase(context, file)
        archiveDbs[archive.localFile] = db
        populateIdMapForShard(db, archive.localFile)
        notifyInvalidation()
        true
    }

    fun loadResidentArchives() {
        val currentManifest = manifest()
        val mostRecent = currentManifest.archives.maxByOrNull { it.maxDateTaken }
        if (mostRecent != null) {
            val file = File(shardsDir, mostRecent.localFile)
            if (file.exists() && !archiveDbs.containsKey(mostRecent.localFile)) {
                val db = UploadDatabase(context, file)
                archiveDbs[mostRecent.localFile] = db
                populateIdMapForShard(db, mostRecent.localFile)
            }
        }
    }

    fun nextOlderArchive(oldestLoadedDateTaken: Long): IndexShardManifest.ShardEntry? {
        val currentManifest = manifest()
        return currentManifest.archives
            .filter { it.maxDateTaken < oldestLoadedDateTaken && !archiveDbs.containsKey(it.localFile) }
            .maxByOrNull { it.maxDateTaken }
    }

    fun loadedArchiveCount(): Int = archiveDbs.size

    fun loadAllArchives() {
        val currentManifest = manifest()
        for (archive in currentManifest.archives) {
            val file = File(shardsDir, archive.localFile)
            if (!file.exists()) continue
            if (archiveDbs.containsKey(archive.localFile)) continue
            val db = UploadDatabase(context, file)
            archiveDbs[archive.localFile] = db
            populateIdMapForShard(db, archive.localFile)
        }
    }

    fun insert(record: UploadRecord): Long {
        val id = activeDb.dao.insert(record)
        if (id > 0) {
            idToShardName[id] = ACTIVE_FILE
        }
        return id
    }

    fun updateStatus(id: Long, status: String, uploadedAt: Long?): Int {
        return daoForId(id).updateStatus(id, status, uploadedAt)
    }

    fun setUploadedPaths(id: Long, photoPath: String, thumbnailPath: String, uploadedAt: Long): Int {
        return daoForId(id).setUploadedPaths(id, photoPath, thumbnailPath, uploadedAt)
    }

    fun setUploadedVideoPaths(
        id: Long,
        videoPath: String,
        thumbnailPath: String,
        uploadedAt: Long,
        compressed: Boolean,
        originalPathB2: String?
    ): Int {
        return daoForId(id).setUploadedVideoPaths(id, videoPath, thumbnailPath, uploadedAt, compressed, originalPathB2)
    }

    fun updateRetry(id: Long, retryCount: Int, nextRetryAt: Long?): Int {
        return daoForId(id).updateRetry(id, retryCount, nextRetryAt)
    }

    fun updateSha256(id: Long, sha256: String): Int {
        return daoForId(id).updateSha256(id, sha256)
    }

    fun setLocalPresent(id: Long, present: Boolean): Int {
        return daoForId(id).setLocalPresent(id, present)
    }

    fun setLocalPresentAndUri(id: Long, present: Boolean, uri: String): Int {
        return daoForId(id).setLocalPresentAndUri(id, present, uri)
    }

    fun softDeleteCloud(id: Long, now: Long): Int {
        return daoForId(id).softDeleteCloud(id, now)
    }

    fun hardDelete(id: Long): Int {
        val count = daoForId(id).hardDelete(id)
        if (count > 0) {
            idToShardName.remove(id)
        }
        return count
    }

    fun markPendingLocalDelete(ids: List<Long>): Int {
        return ids.groupBy { idToShardName[it] ?: ACTIVE_FILE }
            .map { (shardName, shardIds) ->
                daoForShard(shardName).markPendingLocalDelete(shardIds)
            }
            .sum()
    }

    fun clearPendingLocalDelete(id: Long): Int {
        return daoForId(id).clearPendingLocalDelete(id)
    }

    fun replaceAllActive(records: List<UploadRecord>) {
        activeDb.dao.replaceAll(records)
        populateIdMapForShard(activeDb, ACTIVE_FILE)
    }

    fun clearPendingQueue(): Int {
        val affected = activeDb.dao.clearPendingQueue()
        populateIdMapForShard(activeDb, ACTIVE_FILE)
        return affected
    }

    fun getActiveDao(): UploadDao = activeDb.dao

    private fun daoForId(id: Long): UploadDao {
        val shardName = idToShardName[id] ?: ACTIVE_FILE
        return daoForShard(shardName)
    }

    private fun daoForShard(shardName: String): UploadDao {
        return when (shardName) {
            ACTIVE_FILE -> activeDb.dao
            else -> {
                val file = File(shardsDir, shardName)
                val db = archiveDbs.getOrPut(shardName) {
                    UploadDatabase(context, file)
                }
                db.dao
            }
        }
    }

    private fun migrateIfNeeded() {
        if (!legacyDbFile.exists()) return

        if (!metadataDatabaseFileExists()) {
            FileLogger.getInstance(context).i(TAG, "Migrating metadata tables from legacy uploads.db")
            migrateMetadataTables()
        }

        if (!activeDbFile.exists()) {
            FileLogger.getInstance(context).i(TAG, "Copying legacy uploads.db to active shard")
            legacyDbFile.copyTo(activeDbFile, overwrite = true)
        }
    }

    private fun metadataDatabaseFileExists(): Boolean {
        return context.getDatabasePath(MetadataDatabase.DB_NAME).exists()
    }

    private fun migrateMetadataTables() {
        val legacyPath = legacyDbFile.absolutePath
        metadataDatabase.writableDatabase.use { db ->
            db.beginTransaction()
            try {
                db.execSQL("ATTACH DATABASE ? AS legacy", arrayOf(legacyPath))
                db.execSQL("INSERT INTO ${UploadDatabase.TABLE_DELETED_PHOTOS} SELECT * FROM legacy.${UploadDatabase.TABLE_DELETED_PHOTOS}")
                db.execSQL("INSERT INTO ${UploadDatabase.TABLE_SHARE_LINKS} SELECT * FROM legacy.${UploadDatabase.TABLE_SHARE_LINKS}")
                db.execSQL("INSERT INTO ${UploadDatabase.TABLE_SHARE_GALLERIES} SELECT * FROM legacy.${UploadDatabase.TABLE_SHARE_GALLERIES}")
                db.execSQL("INSERT INTO ${UploadDatabase.TABLE_CLOUD_ASSET_CACHE} SELECT * FROM legacy.${UploadDatabase.TABLE_CLOUD_ASSET_CACHE}")
                db.execSQL("DETACH DATABASE legacy")
                db.setTransactionSuccessful()
            } catch (t: Throwable) {
                FileLogger.getInstance(context).e(TAG, "Metadata migration failed", t)
            } finally {
                db.endTransaction()
            }
        }
    }

    private fun loadManifest() {
        if (manifestFile.exists()) {
            try {
                val manifest = IndexShardManifest.fromJson(manifestFile.readText())
                prefsStore.setIndexShardManifestJson(manifest.toJson())
                return
            } catch (t: Throwable) {
                FileLogger.getInstance(context).e(TAG, "Failed to load manifest file", t)
            }
        }
        val json = prefsStore.getIndexShardManifestJson()
        if (json == null) {
            val manifest = buildManifestFromActiveShard()
            saveManifest(manifest)
        }
    }

    private fun buildManifestFromActiveShard(): IndexShardManifest {
        val records = getAllActiveShardRecords().sortedByDescending { it.dateTaken }
        val count = records.size
        val minDate = records.minByOrNull { it.dateTaken }?.dateTaken ?: 0L
        val maxDate = records.maxByOrNull { it.dateTaken }?.dateTaken ?: 0L
        return IndexShardManifest(
            activeShard = IndexShardManifest.ShardEntry(
                generation = 0,
                minDateTaken = minDate,
                maxDateTaken = maxDate,
                recordCount = count,
                localFile = ACTIVE_FILE,
                remotePath = ACTIVE_REMOTE_PATH,
                lastSyncedHash = null
            ),
            metadata = IndexShardManifest.MetadataEntry(
                localFile = MetadataDatabase.DB_NAME,
                remotePath = METADATA_REMOTE_PATH,
                lastSyncedHash = null
            ),
            archives = emptyList()
        )
    }

    private fun countActiveShardRecords(): Int {
        return activeDb.dao.getAll().size
    }

    private fun getAllActiveShardRecords(): List<UploadRecord> {
        return activeDb.dao.getAll()
    }

    private fun writeActiveShard(records: List<UploadRecord>) {
        activeDb.dao.replaceAll(records)
        populateIdMapForShard(activeDb, ACTIVE_FILE)
    }

    private fun createNewArchiveShard(records: List<UploadRecord>): IndexShardManifest.ShardEntry {
        val sorted = records.sortedByDescending { it.dateTaken }
        val maxDate = sorted.first().dateTaken
        val minDate = sorted.last().dateTaken
        val baseName = "archive_${maxDate}.sqlite"
        val fileName = disambiguatedArchiveName(baseName)
        val file = File(shardsDir, fileName)
        val db = UploadDatabase(context, file)
        db.dao.replaceAll(records)
        archiveDbs[fileName] = db
        populateIdMapForShard(db, fileName)
        return IndexShardManifest.ShardEntry(
            generation = 1,
            minDateTaken = minDate,
            maxDateTaken = maxDate,
            recordCount = records.size,
            localFile = fileName,
            remotePath = "index/$fileName",
            lastSyncedHash = null
        )
    }

    private fun disambiguatedArchiveName(baseName: String): String {
        if (!File(shardsDir, baseName).exists()) return baseName
        var suffix = 1
        while (true) {
            val candidate = baseName.replace(".sqlite", "_${suffix}.sqlite")
            if (!File(shardsDir, candidate).exists()) return candidate
            suffix++
        }
    }

    private fun deleteLegacyUploadsDbIfExists() {
        if (legacyDbFile.exists()) {
            SQLiteDatabase.deleteDatabase(legacyDbFile)
            FileLogger.getInstance(context).i(TAG, "Deleted legacy uploads.db after rotation")
        }
    }

    private fun populateIdMapFromLoadedShards() {
        idToShardName.clear()
        populateIdMapForShard(activeDb, ACTIVE_FILE)
        for ((fileName, db) in archiveDbs) {
            populateIdMapForShard(db, fileName)
        }
    }

    private fun populateIdMapForShard(db: UploadDatabase, shardName: String) {
        val cursor = db.writableDatabase.query(
            UploadDatabase.TABLE_UPLOADS,
            arrayOf(UploadDatabase.COL_ID),
            null,
            null,
            null,
            null,
            null
        )
        cursor.use { c ->
            val idCol = c.getColumnIndexOrThrow(UploadDatabase.COL_ID)
            while (c.moveToNext()) {
                idToShardName[c.getLong(idCol)] = shardName
            }
        }
    }

    companion object {
        private const val TAG = "IndexShardManager"
        private const val ACTIVE_FILE = "active.sqlite"
        private const val MANIFEST_FILE = "manifest.json"
        private const val ACTIVE_REMOTE_PATH = "index/active.sqlite"
        private const val METADATA_REMOTE_PATH = "index/metadata.sqlite"
        private const val MANIFEST_REMOTE_PATH = "index/manifest.json"
    }
}
