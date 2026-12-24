package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.data.LiveTvDirs
import com.nuvio.app.features.livetv.data.LiveTvFiles
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.data.LiveTvPreferencesSnapshot
import com.nuvio.app.features.livetv.data.PrefValue

/** Persists Live TV's shared and per-device settings on the PC. */
internal object LiveTvPreferencesDesktop {
    private const val PREFERENCES_FILE = "live_tv_preferences_v1.json"
    private const val DEVICE_PREFERENCES_FILE = "live_tv_device_preferences_v1.json"
    private const val MAX_PREFERENCES_BYTES = 16 * 1024 * 1024

    private var installed = false

    fun initialize() {
        if (installed) return
        installed = true
        LiveTvPreferences.installPersistence(
            load = { load(PREFERENCES_FILE) },
            save = { check(save(PREFERENCES_FILE, it)) { "Couldn't save Live TV settings" } },
            loadDevice = { load(DEVICE_PREFERENCES_FILE) },
            saveDevice = { check(save(DEVICE_PREFERENCES_FILE, it)) { "Couldn't save Live TV device settings" } },
            saveAcknowledged = { data, current -> save(PREFERENCES_FILE, data, current) },
        )
    }

    private fun load(file: String): Map<String, PrefValue>? =
        LiveTvFiles.readSmallAtomic(LiveTvDirs.STATE, file, MAX_PREFERENCES_BYTES)?.let(LiveTvPreferencesSnapshot::decode)

    private fun save(file: String, data: Map<String, PrefValue>, current: () -> Boolean = { true }): Boolean =
        LiveTvFiles.writeSmallAtomic(LiveTvDirs.STATE, file, LiveTvPreferencesSnapshot.encode(data), current)
}
