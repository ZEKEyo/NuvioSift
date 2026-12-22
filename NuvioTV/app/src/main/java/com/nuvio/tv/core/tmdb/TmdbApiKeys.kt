package com.nuvio.tv.core.tmdb

import com.nuvio.tv.BuildConfig

/**
 * Which TMDB key requests use: the user's own one if they added it, else the key built into the app.
 * [com.nuvio.tv.data.local.TmdbSettingsDataStore] keeps it up to date for the active profile.
 */
object TmdbApiKeys {
    private data class UserKey(val value: String = "", val useForSearch: Boolean = true)

    @Volatile
    private var user = UserKey()

    /** For metadata, collections and everything else outside search. */
    val effective: String
        get() = user.value.ifBlank { BuildConfig.TMDB_API_KEY }

    /** For Sift's smart search and discover. */
    val search: String
        get() = searchKey(user.value, user.useForSearch, BuildConfig.TMDB_API_KEY)

    fun update(userKey: String, useForSearch: Boolean) {
        user = UserKey(userKey, useForSearch)
    }

    internal fun searchKey(userKey: String, useForSearch: Boolean, builtInKey: String): String =
        if (useForSearch) userKey.ifBlank { builtInKey } else builtInKey.ifBlank { userKey }
}
