package com.nuvio.tv.core.sift

import android.content.Context
import com.nuvio.sift.core.SiftRecent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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
        put(context, SiftRecent.SOURCE, showKey, Entry(addon, text))

    fun source(context: Context, showKey: String?): Entry? = get(context, SiftRecent.SOURCE, showKey)

    fun rememberSubtitle(context: Context, showKey: String?, addon: String, text: String, language: String?) =
        put(context, SiftRecent.SUBTITLE, showKey, Entry(addon, text, language))

    fun subtitle(context: Context, showKey: String?): Entry? = get(context, SiftRecent.SUBTITLE, showKey)

    /** Where this TV keeps an entry itself. The first profile has the entries from before they were kept per profile. */
    private fun storeKey(kind: String, showKey: String, profile: Int) = if (profile == 1) "$kind:$showKey" else "$kind@$profile:$showKey"

    /** An entry as every device of the account reads it (the phone and PC app's own names for the fields). */
    private fun synced(entry: Entry): String = JSONObject().put("addon", entry.addon).put("text", entry.text)
        .apply { entry.language?.takeIf { it.isNotBlank() }?.let { put("language", it) } }.toString()

    /** Another device's choice arrived: badges and order follow it. */
    internal fun changedElsewhere() = _revision.update { it + 1 }

    /** What this TV kept for [profile] (kind, show, entry). */
    internal fun history(context: Context, profile: Int): List<Triple<String, String, String>> = runCatching {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all.mapNotNull { (key, raw) ->
            val kind = listOf(SiftRecent.SOURCE, SiftRecent.SUBTITLE).firstOrNull { key.startsWith(storeKey(it, "", profile)) }
                ?: return@mapNotNull null
            val entry = (raw as? String)?.let(::read) ?: return@mapNotNull null
            Triple(kind, key.substringAfter(':'), synced(entry))
        }
    }.getOrDefault(emptyList())

    private fun read(raw: String): Entry? = runCatching {
        val json = JSONObject(raw)
        Entry(json.getString("addon"), json.getString("text"), json.optString("lang").takeIf { it.isNotBlank() })
    }.getOrNull()

    private fun put(context: Context, kind: String, showKey: String?, entry: Entry) {
        if (!enabled || showKey.isNullOrBlank()) return
        val key = storeKey(kind, showKey, SiftRecentActivity.profile())
        SiftRecentActivity.remember(kind, showKey, synced(entry))
        runCatching {
            val json = JSONObject().put("addon", entry.addon).put("text", entry.text).put("lang", entry.language ?: "")
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(key, json.toString()).apply()
            _revision.value = _revision.value + 1
        }
    }

    /** The account's list has it when another device used something later; else what this TV kept itself. */
    private fun get(context: Context, kind: String, showKey: String?): Entry? {
        if (!enabled || showKey.isNullOrBlank()) return null
        SiftRecentActivity.value(kind, showKey)?.let { value ->
            runCatching {
                val json = JSONObject(value)
                Entry(json.getString("addon"), json.getString("text"), json.optString("language").takeIf { it.isNotBlank() && it != "null" })
            }.getOrNull()?.let { return it }
        }
        if (SiftRecentActivity.removed(kind, showKey)) return null
        val key = storeKey(kind, showKey, SiftRecentActivity.profile())
        return runCatching {
            val raw = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key, null)
                ?: return null
            read(raw)
        }.getOrNull()
    }

    fun storageStats(context: Context): Pair<Int, Long> = runCatching {
        val all = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all
        val bytes = all.entries.sumOf { (k, v) -> k.length.toLong() + (v?.toString()?.length?.toLong() ?: 0L) }
        all.size to bytes
    }.getOrDefault(0 to 0L)

    fun clearAll(context: Context) {
        SiftRecentActivity.forgetAll(SiftRecent.SOURCE, SiftRecent.SUBTITLE)
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
            _revision.value = _revision.value + 1
        }
    }
}
