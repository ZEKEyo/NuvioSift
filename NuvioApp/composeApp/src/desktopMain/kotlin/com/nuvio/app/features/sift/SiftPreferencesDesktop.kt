package com.nuvio.app.features.sift

import com.nuvio.app.core.storage.DesktopStorage

internal object SiftPreferencesDesktop {
    private val store by lazy { DesktopStorage.store("nuvio_sift_settings") }

    fun initialize() {
        SiftPreferencesRepository.installPersistence(
            load = { key -> store.getBoolean(key) },
            save = { key, enabled -> store.putBoolean(key, enabled) },
            loadString = { key -> store.getString(key) },
            saveString = { key, value -> store.putString(key, value) },
        )
    }
}
