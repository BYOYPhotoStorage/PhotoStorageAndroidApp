package com.photostorage.tester

import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import org.json.JSONArray
import org.json.JSONObject

class RefAssetCache(cacheDir: File) {

    private val cacheDir = cacheDir.apply { mkdirs() }

    fun load(bucket: String, prefix: String?): List<RefAsset>? {
        val file = cacheFile(bucket, prefix)
        if (!file.exists()) return null
        return try {
            parseAssets(JSONObject(file.readText()))
        } catch (e: Throwable) {
            file.delete()
            null
        }
    }

    fun save(bucket: String, prefix: String?, assets: List<RefAsset>) {
        val file = cacheFile(bucket, prefix)
        file.parentFile?.mkdirs()
        val json = JSONObject().apply {
            put("bucket", bucket)
            put("prefix", prefix ?: JSONObject.NULL)
            put("cachedAt", formatUtcIso(Date()))
            put("assets", JSONArray().apply {
                assets.forEach { asset ->
                    put(JSONObject().apply {
                        put("key", asset.key)
                        put("bucket", asset.bucket)
                        put("contentType", asset.contentType)
                        put("sizeBytes", asset.sizeBytes)
                        put("lastModified", asset.lastModified ?: JSONObject.NULL)
                    })
                }
            })
        }
        file.writeText(json.toString())
    }

    fun clear(bucket: String, prefix: String? = null): Boolean {
        return if (prefix != null) {
            cacheFile(bucket, prefix).delete()
        } else {
            cacheDir.listFiles()?.filter { it.name.startsWith("${bucket}_") && it.name.endsWith(".json") }
                ?.all { it.delete() } ?: true
        }
    }

    private fun cacheFile(bucket: String, prefix: String?): File {
        val prefixHash = sha1Hex(prefix ?: "")
        return File(cacheDir, "${bucket}_${prefixHash}.json")
    }

    private fun parseAssets(json: JSONObject): List<RefAsset> {
        val array = json.getJSONArray("assets")
        return (0 until array.length()).map { index ->
            val obj = array.getJSONObject(index)
            val lastModified = if (obj.isNull("lastModified")) null else obj.getLong("lastModified")
            RefAsset(
                key = obj.getString("key"),
                bucket = obj.optString("bucket", json.optString("bucket", "")),
                contentType = obj.getString("contentType"),
                sizeBytes = obj.getLong("sizeBytes"),
                lastModified = lastModified
            )
        }
    }

    private fun sha1Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-1")
        return digest.digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    private fun formatUtcIso(date: Date): String {
        val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        format.timeZone = TimeZone.getTimeZone("UTC")
        return format.format(date)
    }
}
