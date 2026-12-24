package com.nuvio.app.features.profiles

import com.nuvio.app.core.storage.DesktopStorage

internal actual object ProfileStorage {
    private val store = DesktopStorage.store("nuvio_profiles")

    actual fun onActiveProfileChanged(id: Int) = Unit

    actual fun onProfileRemoved(id: Int) {
        com.nuvio.app.features.sharing.SharingPlatform.forgetProfile(id)
    }

    actual fun loadPayload(): String? = store.getString("profiles")

    actual fun savePayload(payload: String) {
        store.putString("profiles", payload)
    }
}
