package com.nuvio.app.features.sift

import android.content.Context

internal object SiftPreferencesAndroid {
    private const val preferencesName = "nuvio_sift_settings"

    fun initialize(context: Context) {
        val preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
        SiftPreferencesRepository.installPersistence(
            load = { key ->
                if (preferences.contains(key)) preferences.getBoolean(key, false) else null
            },
            save = { key, enabled ->
                preferences.edit().putBoolean(key, enabled).apply()
            },
            loadString = { key ->
                preferences.getString(key, null)
            },
            saveString = { key, value ->
                preferences.edit().putString(key, value).apply()
            },
        )
    }
}
