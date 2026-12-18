package com.nuvio.tv.core.sift

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/**
 * Nuvio Sift: the source and the subtitle last used for each show (or film), so the next episode
 * offers the same release and the same subtitle first, marked "Last used" (see LastUsedMatcher).
 */
object SiftLastUsed {
    data class Entry(val addon: String, val text: String, val language: String? = null)

    private const val PREFS = "sift_last_used"

    private val _revision = MutableStateFlow(0)
    /** Increments whenever any last-used source or subtitle is saved so UI re-sorts immediately. */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    @Volatile var enabled: Boolean = true

    /** The show playing now (set by the player), for the subtitle list. */
    @Volatile var currentShowKey: String? = null

    fun rememberSource(context: Context, showKey: String?, addon: String, text: String) =
        put(context, "source:$showKey", showKey, Entry(addon, text))

    fun source(context: Context, showKey: String?): Entry? = get(context, "source:$showKey", showKey)

    fun rememberSubtitle(context: Context, showKey: String?, addon: String, text: String, language: String?) =
        put(context, "subtitle:$showKey", showKey, Entry(addon, text, language))

    fun subtitle(context: Context, showKey: String?): Entry? = get(context, "subtitle:$showKey", showKey)

    private fun put(context: Context, key: String, showKey: String?, entry: Entry) {
        if (!enabled || showKey.isNullOrBlank()) return
        runCatching {
            val json = JSONObject().put("addon", entry.addon).put("text", entry.text).put("lang", entry.language ?: "")
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(key, json.toString()).apply()
            _revision.value = _revision.value + 1
        }
    }

    private fun get(context: Context, key: String, showKey: String?): Entry? {
        if (!enabled || showKey.isNullOrBlank()) return null
        return runCatching {
            val raw = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key, null)
                ?: return null
            val json = JSONObject(raw)
            Entry(json.getString("addon"), json.getString("text"), json.optString("lang").takeIf { it.isNotBlank() })
        }.getOrNull()
    }

    fun storageStats(context: Context): Pair<Int, Long> = runCatching {
        val all = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all
        val bytes = all.entries.sumOf { (k, v) -> k.length.toLong() + (v?.toString()?.length?.toLong() ?: 0L) }
        all.size to bytes
    }.getOrDefault(0 to 0L)

    fun clearAll(context: Context) {
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
            _revision.value = _revision.value + 1
        }
    }
}
