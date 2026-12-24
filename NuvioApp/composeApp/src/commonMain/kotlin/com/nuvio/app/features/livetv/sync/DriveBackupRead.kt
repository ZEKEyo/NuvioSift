/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv.sync

import com.nuvio.app.features.livetv.data.optJSONArray
import com.nuvio.app.features.livetv.data.optJSONObject
import com.nuvio.app.features.livetv.data.parseObject
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Only an empty file listing means that a new backup should be created. */
internal object DriveBackupRead {
    fun fileId(response: String): String? {
        val files = parse(response).optJSONArray("files") ?: error("Invalid Drive file list")
        if (files.isEmpty()) return null
        val id = ((files.first() as? JsonObject)?.get("id") as? JsonPrimitive)?.takeIf { it.isString }?.content
        return id?.takeIf { it.isNotBlank() } ?: error("Missing Drive file ID")
    }

    suspend fun read(id: String?, download: suspend (String) -> String): JsonObject? {
        if (id == null) return null
        val envelope = parse(download(id))
        check(envelope.optJSONObject("data") != null) { "Invalid Drive backup" }
        return envelope
    }

    // Never include the contents of a malformed backup in an error message.
    private fun parse(response: String): JsonObject =
        runCatching { parseObject(response) }.getOrNull() ?: error("Invalid Drive response")
}
