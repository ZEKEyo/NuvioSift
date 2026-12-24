package com.nuvio.app.features.sift

import platform.Foundation.NSUserDefaults

/** Sift settings on iOS, stored in NSUserDefaults (the keys already name the profile). */
internal object SiftPreferencesIos {
    private var installed = false

    fun initialize() {
        if (installed) return
        installed = true
        SiftPreferencesRepository.installPersistence(
            load = { key ->
                val defaults = NSUserDefaults.standardUserDefaults
                if (defaults.objectForKey(key) != null) defaults.boolForKey(key) else null
            },
            save = { key, enabled ->
                NSUserDefaults.standardUserDefaults.setBool(enabled, forKey = key)
            },
            loadString = { key ->
                NSUserDefaults.standardUserDefaults.stringForKey(key)
            },
            saveString = { key, value ->
                NSUserDefaults.standardUserDefaults.setObject(value, forKey = key)
            },
        )
    }
}
