package com.nuvio.app.features.livetv.data

import com.nuvio.app.features.livetv.model.PlaylistSource
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray

/** Backup hosts belong to Setup Sync. Other backup formats retain the ordinary playlist fields. */
internal fun projectXtreamBackupHosts(
    data: JsonObject,
    localPlaylists: List<PlaylistSource> = emptyList(),
): JsonObject {
    val entry = data.optJSONObject(LiveTvKeys.playlists) ?: return data
    val raw = entry.optString("v")
    if (raw.isBlank()) return data
    val records = liveTvJson.parseToJsonElement(raw).jsonArray
    val local = localPlaylists.filter { it.xtreamBackupHosts.isNotEmpty() }.associateBy { it.id }
    val projected = JsonArray(records.map { value ->
        val record = value as? JsonObject ?: return@map value
        val retained = local[record.optString("id")]?.takeIf {
            it.xtreamServer == record.optString("xtreamServer") &&
                it.xtreamUsername == record.optString("xtreamUsername") &&
                it.xtreamPassword == record.optString("xtreamPassword")
        }
        val fields = record - "xtreamBackupHosts"
        JsonObject(if (retained == null) fields else fields +
            ("xtreamBackupHosts" to JsonArray(retained.xtreamBackupHosts.map(::JsonPrimitive))))
    })
    if (projected == records) return data
    return JsonObject(data + (LiveTvKeys.playlists to JsonObject(entry + ("v" to JsonPrimitive(projected.toString())))))
}
