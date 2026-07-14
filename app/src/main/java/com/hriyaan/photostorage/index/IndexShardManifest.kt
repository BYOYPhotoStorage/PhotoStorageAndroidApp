package com.hriyaan.photostorage.index

import org.json.JSONArray
import org.json.JSONObject

 data class IndexShardManifest(
    val version: Int = CURRENT_VERSION,
    val activeShard: ShardEntry,
    val metadata: MetadataEntry,
    val archives: List<ShardEntry> = emptyList()
) {
    data class ShardEntry(
        var generation: Int,
        var minDateTaken: Long,
        var maxDateTaken: Long,
        var recordCount: Int,
        val localFile: String,
        val remotePath: String,
        var lastSyncedHash: String? = null
    )

    data class MetadataEntry(
        val localFile: String,
        val remotePath: String,
        var lastSyncedHash: String? = null
    )

    fun toJson(): String {
        val root = JSONObject()
        root.put("version", version)
        root.put("activeShard", shardToJson(activeShard))
        root.put("metadata", metadataToJson(metadata))
        root.put("archives", JSONArray().apply {
            for (archive in archives) {
                put(shardToJson(archive))
            }
        })
        return root.toString()
    }

    private fun shardToJson(entry: ShardEntry): JSONObject {
        return JSONObject().apply {
            put("generation", entry.generation)
            put("minDateTaken", entry.minDateTaken)
            put("maxDateTaken", entry.maxDateTaken)
            put("recordCount", entry.recordCount)
            put("localFile", entry.localFile)
            put("remotePath", entry.remotePath)
            entry.lastSyncedHash?.let { put("lastSyncedHash", it) }
        }
    }

    private fun metadataToJson(entry: MetadataEntry): JSONObject {
        return JSONObject().apply {
            put("localFile", entry.localFile)
            put("remotePath", entry.remotePath)
            entry.lastSyncedHash?.let { put("lastSyncedHash", it) }
        }
    }

    companion object {
        const val CURRENT_VERSION = 1

        fun fromJson(json: String): IndexShardManifest {
            val root = JSONObject(json)
            val version = root.getInt("version")
            if (version != CURRENT_VERSION) {
                throw IllegalArgumentException("Unsupported manifest version: $version")
            }
            return IndexShardManifest(
                version = version,
                activeShard = parseShardEntry(root.getJSONObject("activeShard")),
                metadata = parseMetadataEntry(root.getJSONObject("metadata")),
                archives = parseArchives(root.optJSONArray("archives"))
            )
        }

        private fun parseShardEntry(obj: JSONObject): ShardEntry {
            return ShardEntry(
                generation = obj.getInt("generation"),
                minDateTaken = obj.getLong("minDateTaken"),
                maxDateTaken = obj.getLong("maxDateTaken"),
                recordCount = obj.getInt("recordCount"),
                localFile = obj.getString("localFile"),
                remotePath = obj.getString("remotePath"),
                lastSyncedHash = obj.optString("lastSyncedHash").takeIf { it.isNotEmpty() }
            )
        }

        private fun parseMetadataEntry(obj: JSONObject): MetadataEntry {
            return MetadataEntry(
                localFile = obj.getString("localFile"),
                remotePath = obj.getString("remotePath"),
                lastSyncedHash = obj.optString("lastSyncedHash").takeIf { it.isNotEmpty() }
            )
        }

        private fun parseArchives(array: JSONArray?): List<ShardEntry> {
            if (array == null) return emptyList()
            val out = ArrayList<ShardEntry>(array.length())
            for (i in 0 until array.length()) {
                out += parseShardEntry(array.getJSONObject(i))
            }
            return out
        }
    }
}
