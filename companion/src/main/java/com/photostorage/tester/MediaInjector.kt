package com.photostorage.tester

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class InjectionConfig(
    val tag: String,
    val count: Int,
    val type: Type,
    val unique: Boolean,
    val refBucket: String,
    val prefix: String?,
    val seed: Int?,
    val b2KeyId: String,
    val b2AppKey: String,
    val b2Region: String
) {
    enum class Type { PHOTO, VIDEO, BOTH }
}

data class InjectionResult(
    val success: Boolean,
    val report: InjectionReport?,
    val error: String?
)

class MediaInjector(private val context: Context) {

    private val cache = RefAssetCache(File(context.filesDir, "refAssetCache"))

    suspend fun inject(config: InjectionConfig): InjectionResult = withContext(Dispatchers.IO) {
        val credentials = B2Credentials(config.b2KeyId, config.b2AppKey, config.refBucket)
        val s3Config = S3Config.forBucket(config.refBucket, config.b2Region)
        val client = S3ClientFactory.create(credentials, s3Config)
        val bucketClient = RefBucketClient(client, config.refBucket)

        try {
            val allAssets = cache.load(config.refBucket, config.prefix)
                ?: run {
                    val listResult = bucketClient.listAssets(config.prefix)
                    if (listResult.isFailure) {
                        return@withContext InjectionResult(
                            success = false,
                            report = null,
                            error = "Failed to list bucket: ${listResult.exceptionOrNull()?.message}"
                        )
                    }
                    listResult.getOrThrow().also {
                        cache.save(config.refBucket, config.prefix, it)
                    }
                }

            val filtered = when (config.type) {
                InjectionConfig.Type.PHOTO -> allAssets.filter { it.kind == RefAsset.Kind.PHOTO }
                InjectionConfig.Type.VIDEO -> allAssets.filter { it.kind == RefAsset.Kind.VIDEO }
                InjectionConfig.Type.BOTH -> allAssets.filter {
                    it.kind == RefAsset.Kind.PHOTO || it.kind == RefAsset.Kind.VIDEO
                }
            }

            if (filtered.isEmpty()) {
                return@withContext InjectionResult(
                    success = false,
                    report = null,
                    error = "No reference assets match the requested type/prefix"
                )
            }

            if (config.count > filtered.size) {
                return@withContext InjectionResult(
                    success = false,
                    report = null,
                    error = "Requested ${config.count} items but only ${filtered.size} available"
                )
            }

            val random = config.seed?.let { Random(it) } ?: Random
            val selected = filtered.shuffled(random).take(config.count)

            val items = mutableListOf<InjectionReport.Item>()
            val cacheRoot = File(context.cacheDir, "refImages0307")

            selected.forEachIndexed { index, asset ->
                val sequence = index + 1
                try {
                    val cacheFile = File(cacheRoot, asset.key)
                    val downloadResult = bucketClient.download(asset.key, cacheFile)
                    if (downloadResult.isFailure) {
                        throw IOException(
                            "Download failed for ${asset.key}: ${downloadResult.exceptionOrNull()?.message}"
                        )
                    }

                    val sourceSha256 = sha256Hex(cacheFile)
                    val workingFile = File(context.cacheDir, "working_${config.tag}_$sequence")
                    cacheFile.copyTo(workingFile, overwrite = true)

                    if (config.unique) {
                        when (asset.kind) {
                            RefAsset.Kind.PHOTO -> saltPhoto(workingFile, config.tag, sequence)
                            RefAsset.Kind.VIDEO -> saltVideo(workingFile, config.tag, sequence)
                            else -> Unit
                        }
                    }

                    val saltedSha256 = sha256Hex(workingFile)
                    val displayName = "ps_test_${config.tag}_${String.format(Locale.US, "%03d", sequence)}_${asset.filename}"

                    val uri = insertMediaStore(
                        displayName = displayName,
                        mimeType = asset.contentType,
                        file = workingFile,
                        kind = asset.kind
                    ) ?: throw IOException("MediaStore insert failed for $displayName")

                    items.add(
                        InjectionReport.Item(
                            sequence = sequence,
                            sourceBucket = asset.bucket,
                            sourceKey = asset.key,
                            sourceSha256 = sourceSha256,
                            displayName = displayName,
                            mimeType = asset.contentType,
                            sizeBytes = workingFile.length(),
                            sha256 = saltedSha256,
                            mediaStoreUri = uri.toString(),
                            kind = asset.kind.name.lowercase()
                        )
                    )

                    workingFile.delete()
                } catch (e: Throwable) {
                    android.util.Log.w(TAG, "Failed to inject item $sequence", e)
                }
            }

            if (items.isEmpty()) {
                return@withContext InjectionResult(
                    success = false,
                    report = null,
                    error = "All injection attempts failed"
                )
            }

            val report = InjectionReport(
                tag = config.tag,
                injectedAt = formatUtcIso(Date()),
                appVersion = InjectionReport.APP_VERSION,
                unique = config.unique,
                refBucket = config.refBucket,
                prefix = config.prefix,
                items = items
            )

            writeReport(report, config.tag)

            InjectionResult(success = true, report = report, error = null)
        } finally {
            bucketClient.close()
        }
    }

    suspend fun deleteByTag(tag: String): Int = withContext(Dispatchers.IO) {
        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?"
        val args = arrayOf("ps_test_${tag}_%")
        deleteWhere(selection, args)
    }

    suspend fun wipeAllTestMedia(): Int = withContext(Dispatchers.IO) {
        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?"
        val args = arrayOf("ps_test_%")
        deleteWhere(selection, args)
    }

    suspend fun rebuildReport(tag: String): InjectionReport? = withContext(Dispatchers.IO) {
        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?"
        val args = arrayOf("ps_test_${tag}_%")
        val items = mutableListOf<InjectionReport.Item>()

        queryMediaStore(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, selection, args) { cursor ->
            val nameIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val mimeIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
            val sizeIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val idIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)

            while (cursor.moveToNext()) {
                val displayName = cursor.getString(nameIndex)
                val mimeType = cursor.getString(mimeIndex) ?: "image/jpeg"
                val size = cursor.getLong(sizeIndex)
                val id = cursor.getLong(idIndex)
                val uri = ContentUris.withAppendedId(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    id
                )
                items.add(
                    InjectionReport.Item(
                        sequence = extractSequence(displayName),
                        sourceBucket = "",
                        sourceKey = "",
                        sourceSha256 = "",
                        displayName = displayName,
                        mimeType = mimeType,
                        sizeBytes = size,
                        sha256 = "",
                        mediaStoreUri = uri.toString(),
                        kind = "photo"
                    )
                )
            }
        }

        queryMediaStore(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, selection, args) { cursor ->
            val nameIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val mimeIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
            val sizeIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val idIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)

            while (cursor.moveToNext()) {
                val displayName = cursor.getString(nameIndex)
                val mimeType = cursor.getString(mimeIndex) ?: "video/mp4"
                val size = cursor.getLong(sizeIndex)
                val id = cursor.getLong(idIndex)
                val uri = ContentUris.withAppendedId(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    id
                )
                items.add(
                    InjectionReport.Item(
                        sequence = extractSequence(displayName),
                        sourceBucket = "",
                        sourceKey = "",
                        sourceSha256 = "",
                        displayName = displayName,
                        mimeType = mimeType,
                        sizeBytes = size,
                        sha256 = "",
                        mediaStoreUri = uri.toString(),
                        kind = "video"
                    )
                )
            }
        }

        if (items.isEmpty()) return@withContext null

        val report = InjectionReport(
            tag = tag,
            injectedAt = formatUtcIso(Date()),
            appVersion = InjectionReport.APP_VERSION,
            unique = true,
            refBucket = "",
            prefix = null,
            items = items.sortedBy { it.sequence }
        )
        writeReport(report, tag)
        report
    }

    fun clearCache(): Boolean {
        val cacheRoot = File(context.cacheDir, "refImages0307")
        return cacheRoot.deleteRecursively()
    }

    private fun deleteWhere(selection: String, args: Array<String>): Int {
        var count = 0
        count += context.contentResolver.delete(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            selection,
            args
        )
        count += context.contentResolver.delete(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            selection,
            args
        )
        return count
    }

    private fun insertMediaStore(
        displayName: String,
        mimeType: String,
        file: File,
        kind: RefAsset.Kind
    ): Uri? {
        val collection = when (kind) {
            RefAsset.Kind.PHOTO -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            RefAsset.Kind.VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            else -> return null
        }

        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
            put(MediaStore.MediaColumns.DATE_ADDED, now / 1000)
            put(MediaStore.MediaColumns.DATE_TAKEN, now)
            val dir = if (kind == RefAsset.Kind.PHOTO) {
                Environment.DIRECTORY_PICTURES
            } else {
                Environment.DIRECTORY_MOVIES
            }
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$dir/PhotoStorageTester")
        }

        val uri = context.contentResolver.insert(collection, values)
            ?: return null

        return try {
            context.contentResolver.openOutputStream(uri, "w")?.use { out ->
                file.inputStream().use { it.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            context.contentResolver.update(uri, values, null, null)
            uri
        } catch (e: Throwable) {
            context.contentResolver.delete(uri, null, null)
            throw e
        }
    }

    private fun saltPhoto(file: File, tag: String, sequence: Int) {
        val exif = ExifInterface(file.absolutePath)
        val now = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(Date())
        val comment = JSONObject().apply {
            put("tag", tag)
            put("seq", sequence)
            put("saltedAt", System.currentTimeMillis())
        }.toString()
        exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, now)
        exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, now)
        exif.setAttribute(ExifInterface.TAG_USER_COMMENT, comment)
        exif.saveAttributes()
    }

    private fun saltVideo(file: File, tag: String, sequence: Int) {
        val payload = JSONObject().apply {
            put("tag", tag)
            put("seq", sequence)
            put("saltedAt", System.currentTimeMillis())
        }.toString().toByteArray(Charsets.UTF_8)

        val size = 8 + payload.size
        val header = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(size).array()
        val type = "free".toByteArray(Charsets.US_ASCII)
        file.appendBytes(header + type + payload)
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        file.inputStream().use { stream ->
            var bytesRead: Int
            while (stream.read(buffer).also { bytesRead = it } != -1) {
                digest.update(buffer, 0, bytesRead)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun writeReport(report: InjectionReport, tag: String) {
        val externalDir = context.getExternalFilesDir(null)
        if (externalDir != null) {
            report.writeTo(File(externalDir, "reports/$tag.json"))
        }
        report.writeTo(File(context.filesDir, "reports/$tag.json"))
    }

    private fun formatUtcIso(date: Date): String {
        val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        format.timeZone = TimeZone.getTimeZone("UTC")
        return format.format(date)
    }

    private fun extractSequence(displayName: String): Int {
        val regex = Regex("ps_test_[^_]+_(\\d+)_.*")
        val match = regex.matchEntire(displayName)
        return match?.groupValues?.get(1)?.toIntOrNull() ?: 0
    }

    private fun queryMediaStore(
        uri: Uri,
        selection: String,
        args: Array<String>,
        block: (android.database.Cursor) -> Unit
    ) {
        context.contentResolver.query(
            uri,
            arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.MediaColumns.SIZE
            ),
            selection,
            args,
            null
        )?.use { cursor ->
            block(cursor)
        }
    }

    companion object {
        private const val TAG = "PhotoStorageTester"
    }
}
