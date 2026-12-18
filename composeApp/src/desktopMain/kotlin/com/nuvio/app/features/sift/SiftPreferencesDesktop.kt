package com.nuvio.app.features.sift

import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.core.storage.ProfileScopedKey

internal object SiftPreferencesDesktop {
    private val store by lazy { DesktopStorage.store("nuvio_sift_settings") }

    fun initialize() {
        SiftPreferencesRepository.installPersistence(
            load = { key ->
                val scoped = ProfileScopedKey.of(key)
                store.getBoolean(scoped)
            },
            save = { key, enabled ->
                store.putBoolean(ProfileScopedKey.of(key), enabled)
            },
            loadString = { key ->
                store.getString(ProfileScopedKey.of(key))
            },
            saveString = { key, value ->
                store.putString(ProfileScopedKey.of(key), value)
            },
        )
    }
}
