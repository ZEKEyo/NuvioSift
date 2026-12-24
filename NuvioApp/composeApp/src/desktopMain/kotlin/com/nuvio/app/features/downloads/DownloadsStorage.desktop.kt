package com.nuvio.app.features.downloads

import com.nuvio.app.core.storage.DesktopStorage

/** Downloads belong to the PC, not a profile (like recordings): one list for every profile. */
internal actual object DownloadsStorage {
    private const val SHARED_KEY = "downloads_shared"
    private const val LEGACY_PREFIX = "downloads_"
    private val store = DesktopStorage.store("nuvio_downloads")

    actual fun loadPayload(): String? = store.getString(SHARED_KEY)

    actual fun savePayload(payload: String) {
        store.putString(SHARED_KEY, payload)
    }

    /** Lists saved per profile up to build 33 ("downloads_1"). */
    actual fun legacyProfilePayloads(): Map<String, String> =
        store.keys()
            .filter { it.startsWith(LEGACY_PREFIX) && it.removePrefix(LEGACY_PREFIX).toIntOrNull() != null }
            .mapNotNull { key -> store.getString(key)?.let { key to it } }
            .toMap()

    actual fun removeLegacyPayloads(keys: Collection<String>) {
        store.removeAll(keys)
    }
}
