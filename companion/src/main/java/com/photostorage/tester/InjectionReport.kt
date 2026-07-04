package com.photostorage.tester

import java.io.File
import org.json.JSONArray
import org.json.JSONObject

data class InjectionReport(
    val tag: String,
    val injectedAt: String,
    val appVersion: String,
    val unique: Boolean,
    val refBucket: String,
    val prefix: String?,
    val items: List<Item>
) {
    data class Item(
        val sequence: Int,
        val sourceBucket: String,
        val sourceKey: String,
        val sourceSha256: String,
        val displayName: String,
        val mimeType: String,
        val sizeBytes: Long,
        val sha256: String,
        val mediaStoreUri: String,
        val kind: String
    )

    fun toJson(): String {
        val root = JSONObject()
        root.put("tag", tag)
        root.put("injectedAt", injectedAt)
        root.put("appVersion", appVersion)
        root.put("unique", unique)
        root.put("refBucket", refBucket)
        root.put("prefix", prefix ?: JSONObject.NULL)
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("sequence", item.sequence)
                    put("sourceBucket", item.sourceBucket)
                    put("sourceKey", item.sourceKey)
                    put("sourceSha256", item.sourceSha256)
                    put("displayName", item.displayName)
                    put("mimeType", item.mimeType)
                    put("sizeBytes", item.sizeBytes)
                    put("sha256", item.sha256)
                    put("mediaStoreUri", item.mediaStoreUri)
                    put("kind", item.kind)
                }
            )
        }
        root.put("items", arr)
        return root.toString(2)
    }

    fun writeTo(file: File) {
        file.parentFile?.mkdirs()
        file.writeText(toJson())
    }

    companion object {
        const val APP_VERSION = "1.0"
    }
}
