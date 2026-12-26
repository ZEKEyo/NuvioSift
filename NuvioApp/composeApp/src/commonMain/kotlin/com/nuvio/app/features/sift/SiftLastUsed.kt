package com.nuvio.app.features.sift

import com.nuvio.sift.core.SiftRecent
import kotlin.concurrent.Volatile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Nuvio Sift: remembers the source and subtitle last used for each show (or film), so the next
 * episode offers the same release and subtitle first, marked "Last used" (see [LastUsedMatcher]).
 */
object SiftLastUsed {
    @Serializable
    data class Entry(
        val addon: String,
        val text: String,
        val language: String? = null,
        val bingeGroup: String? = null,
    )

    private const val INDEX_KEY = "sift_last_used_index_v1"
    private const val SOURCE_PREFIX = "sift_last_source_"
    private const val SUBTITLE_PREFIX = "sift_last_subtitle_"
    private const val MAX_TRACKED_KEYS = 200
    private val json = Json { ignoreUnknownKeys = true }

    private val _revision = MutableStateFlow(0)
    /** Increments whenever any last-used source or subtitle is saved so UI re-sorts immediately. */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    /** The show currently playing (set by the player), for the subtitle list. */
    @Volatile
    var currentShowKey: String? = null

    fun rememberSource(showKey: String?, addon: String, text: String, bingeGroup: String? = null) {
        SiftPreferencesRepository.ensureLoaded()
        if (!SiftPreferencesRepository.lastUsed.value || showKey.isNullOrBlank()) return
        val entry = Entry(addon, text, bingeGroup = bingeGroup?.takeIf { it.isNotBlank() })
        put(SOURCE_PREFIX + showKey, entry)
        SiftRecentActivity.remember(SiftRecent.SOURCE, showKey, json.encodeToString(entry))
    }

    fun source(showKey: String?): Entry? {
        SiftPreferencesRepository.ensureLoaded()
        if (!SiftPreferencesRepository.lastUsed.value || showKey.isNullOrBlank()) return null
        return find(SiftRecent.SOURCE, SOURCE_PREFIX, showKey)
    }

    fun rememberSubtitle(showKey: String?, addon: String, text: String, language: String?) {
        SiftPreferencesRepository.ensureLoaded()
        if (!SiftPreferencesRepository.lastUsed.value || showKey.isNullOrBlank()) return
        val entry = Entry(addon, text, language)
        put(SUBTITLE_PREFIX + showKey, entry)
        SiftRecentActivity.remember(SiftRecent.SUBTITLE, showKey, json.encodeToString(entry))
    }

    fun subtitle(showKey: String?): Entry? {
        SiftPreferencesRepository.ensureLoaded()
        if (!SiftPreferencesRepository.lastUsed.value || showKey.isNullOrBlank()) return null
        return find(SiftRecent.SUBTITLE, SUBTITLE_PREFIX, showKey)
    }

    /** Returns `(entryCount, approxBytes)` for the Sift Storage & Cache screen. */
    fun storageStats(): Pair<Int, Long> {
        val index = loadIndex()
        var bytes = (SiftPreferencesRepository.readString(INDEX_KEY)?.length ?: 0).toLong()
        var count = 0
        for (key in index) {
            val raw = SiftPreferencesRepository.readString(key)
            if (!raw.isNullOrBlank()) {
                count++
                bytes += raw.length.toLong()
            }
        }
        return count to bytes
    }

    /** The account's list has it when another device used something later; else what this device kept itself. */
    private fun find(kind: String, prefix: String, showKey: String): Entry? {
        SiftRecentActivity.value(kind, showKey)?.let { synced ->
            runCatching { json.decodeFromString<Entry>(synced) }.getOrNull()?.let { return it }
        }
        return if (SiftRecentActivity.removed(kind, showKey)) null else get(prefix + showKey)
    }

    /** Another device's choice arrived: badges and order follow it. */
    internal fun changedElsewhere() = _revision.update { it + 1 }

    /** What this device kept (kind, show, entry), oldest first. */
    internal fun history(): List<Triple<String, String, String>> = loadIndex().mapNotNull { key ->
        val raw = SiftPreferencesRepository.readString(key)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        when {
            key.startsWith(SOURCE_PREFIX) -> Triple(SiftRecent.SOURCE, key.removePrefix(SOURCE_PREFIX), raw)
            key.startsWith(SUBTITLE_PREFIX) -> Triple(SiftRecent.SUBTITLE, key.removePrefix(SUBTITLE_PREFIX), raw)
            else -> null
        }
    }

    /** Clears all saved last-used source & subtitle memories. */
    fun clearAll() {
        SiftRecentActivity.forgetAll(SiftRecent.SOURCE, SiftRecent.SUBTITLE)
        val index = loadIndex()
        for (key in index) {
            SiftPreferencesRepository.writeString(key, "")
        }
        SiftPreferencesRepository.writeString(INDEX_KEY, "")
        _revision.value = _revision.value + 1
    }

    private fun put(key: String, entry: Entry) {
        runCatching {
            SiftPreferencesRepository.writeString(key, json.encodeToString(entry))
            val index = loadIndex().toMutableList()
            index.remove(key)
            index.add(key)
            while (index.size > MAX_TRACKED_KEYS) {
                val dropped = index.removeAt(0)
                SiftPreferencesRepository.writeString(dropped, "")
            }
            SiftPreferencesRepository.writeString(INDEX_KEY, json.encodeToString(index))
            _revision.value = _revision.value + 1
        }
    }

    private fun loadIndex(): List<String> {
        val raw = SiftPreferencesRepository.readString(INDEX_KEY) ?: return emptyList()
        return runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
    }

    private fun get(key: String): Entry? = runCatching {
        val raw = SiftPreferencesRepository.readString(key)
        if (raw.isNullOrBlank()) return null
        json.decodeFromString<Entry>(raw)
    }.getOrNull()
}
