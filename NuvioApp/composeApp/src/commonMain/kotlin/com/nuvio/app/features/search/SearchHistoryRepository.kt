package com.nuvio.app.features.search

import com.nuvio.app.features.sift.SiftRecentActivity
import com.nuvio.sift.core.SiftRecent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object SearchHistoryRepository {
    private const val MAX_RECENT_SEARCHES = 10

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _uiState = MutableStateFlow<List<String>>(emptyList())
    val uiState: StateFlow<List<String>> = _uiState.asStateFlow()

    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private var hasLoaded = false
    private var recentSearches: List<String> = emptyList()

    fun ensureLoaded() {
        if (hasLoaded) return
        loadFromDisk()
    }

    fun onProfileChanged() {
        loadFromDisk()
    }

    fun setEnabled(enabled: Boolean) {
        ensureLoaded()
        if (_enabled.value == enabled) return
        _enabled.value = enabled
        SearchHistoryStorage.saveEnabled(enabled)
        publish()
    }

    fun recordSearch(query: String) {
        ensureLoaded()
        if (!_enabled.value) return
        val normalizedQuery = query.trim()
        if (normalizedQuery.length < 2) return

        val updatedSearches = applySearchHistoryEntry(
            current = shown(),
            query = normalizedQuery,
            limit = MAX_RECENT_SEARCHES,
        )
        if (updatedSearches != recentSearches) {
            recentSearches = updatedSearches
            persist()
        }
        SiftRecentActivity.remember(SiftRecent.SEARCH, normalizedQuery.lowercase(), normalizedQuery)
        publish()
    }

    fun removeSearch(query: String) {
        ensureLoaded()
        val updatedSearches = recentSearches.filterNot { it.equals(query, ignoreCase = true) }
        if (updatedSearches != recentSearches) {
            recentSearches = updatedSearches
            persist()
        }
        SiftRecentActivity.remember(SiftRecent.SEARCH, query.trim().lowercase(), null)
        publish()
    }

    /** Another device's searches arrived. */
    internal fun changedElsewhere() {
        if (hasLoaded) publish()
    }

    /** This device's own searches, oldest first. */
    internal fun history(): List<String> {
        ensureLoaded()
        return recentSearches.reversed()
    }

    /** The account's searches, then this device's older ones that no other device removed. */
    private fun shown(): List<String> {
        val synced = SiftRecentActivity.newest(SiftRecent.SEARCH)
        val known = synced.mapTo(HashSet()) { it.lowercase() }
        return (synced + recentSearches.filter {
            it.lowercase() !in known && !SiftRecentActivity.removed(SiftRecent.SEARCH, it.lowercase())
        }).take(MAX_RECENT_SEARCHES)
    }

    private fun loadFromDisk() {
        hasLoaded = true
        _enabled.value = SearchHistoryStorage.loadEnabled() ?: true
        val payload = SearchHistoryStorage.loadPayload().orEmpty().trim()
        recentSearches = if (payload.isEmpty()) {
            emptyList()
        } else {
            runCatching {
                json.decodeFromString<List<String>>(payload)
            }.getOrDefault(emptyList())
                .map { it.trim() }
                .filter { it.length >= 2 }
                .distinct()
                .take(MAX_RECENT_SEARCHES)
        }
        publish()
    }

    private fun publish() {
        _uiState.value = if (_enabled.value) shown() else emptyList()
    }

    private fun persist() {
        SearchHistoryStorage.savePayload(json.encodeToString(recentSearches))
    }
}

internal fun applySearchHistoryEntry(
    current: List<String>,
    query: String,
    limit: Int,
): List<String> =
    buildList {
        add(query)
        current.forEach { existing ->
            if (!existing.equals(query, ignoreCase = true) && size < limit) {
                add(existing)
            }
        }
    }
