package com.nuvio.tv.livetv.sync

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nuvio.sift.core.SiftSyncedSettings
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.local.ProfileDataStore
import com.nuvio.tv.data.local.ProfileDataStoreFactory
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import org.json.JSONObject

/**
 * Nuvio Sift's own settings in a saved setup, under the names all three apps share ([SiftSyncedSettings]).
 * A TV keeps them with each profile's player settings. Only what somebody chose travels, never defaults.
 *
 * A setting this TV doesn't have stays with the Live TV settings, which pass it on to the next device.
 */
@Singleton
class SiftSettingsSync @Inject constructor(
    private val profiles: ProfileDataStore,
    private val factory: ProfileDataStoreFactory,
) {
    private val profileIds = profiles.profilesList.map { list ->
        list.map { it.id }.filter { it in 1..ProfileManager.MAX_PROFILES && !factory.isProfileDeleted(it) }.distinct().sorted()
    }.distinctUntilChanged()

    private fun store(profile: Int) = factory.get(profile, STORE)

    private fun chosen(preferences: androidx.datastore.preferences.core.Preferences): Map<String, Any> {
        val stored = preferences.asMap().entries.associate { (key, value) -> key.name to value }
        return KEYS.entries.mapNotNull { (name, key) ->
            stored[key]?.takeIf { SiftSyncedSettings.named(name)?.accepts(it) == true }?.let { name to it }
        }.toMap()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val changes: Flow<Unit> = profileIds.flatMapLatest { ids ->
        combine(ids.ifEmpty { listOf(1) }.map { id -> store(id).data.map(::chosen).distinctUntilChanged() }) { Unit }
    }

    suspend fun exportInto(data: JSONObject) {
        for (id in profileIds.first()) {
            for ((name, value) in chosen(store(id).data.first())) {
                val type = SiftSyncedSettings.named(name)?.kind?.wire ?: continue
                data.put(SiftSyncedSettings.key(name, id), JSONObject().put("t", type).put("v", value))
            }
        }
    }

    /** Takes over the settings in [data]. A missing or unreadable one leaves this TV's choice alone. */
    suspend fun restoreFrom(data: JSONObject) {
        for (id in profileIds.first()) {
            val incoming = KEYS.keys.mapNotNull { name ->
                val value = data.optJSONObject(SiftSyncedSettings.key(name, id))?.opt("v").let { if (it is Long) it.toInt() else it }
                value?.takeIf { SiftSyncedSettings.named(name)?.accepts(it) == true }?.let { name to it }
            }.toMap()
            if (incoming.isEmpty() || factory.isProfileDeleted(id)) continue
            val current = chosen(store(id).data.first())
            val changed = incoming.filter { (name, value) -> current[name] != value }
            if (changed.isEmpty()) continue
            store(id).edit { prefs ->
                for ((name, value) in changed) {
                    val key = KEYS.getValue(name)
                    when (value) {
                        is Boolean -> prefs[booleanPreferencesKey(key)] = value
                        is Int -> prefs[intPreferencesKey(key)] = value
                        is String -> prefs[stringPreferencesKey(key)] = value
                    }
                }
            }
        }
    }

    companion object {
        private const val STORE = "player_settings"

        /** Shared name -> where [com.nuvio.tv.data.local.PlayerSettingsDataStore] keeps it. */
        internal val KEYS = mapOf(
            "remove_profanity" to "sift_clean_swears",
            "expect_swears" to "sift_expect_swears",
            "noisy_whole_line" to "sift_noisy_whole_line",
            "no_profanity_filter_for_anime" to "sift_disable_profanity_anime",
            "dubtitles" to "sift_dubtitles",
            "dubtitles_anime_only" to "sift_dubtitles_anime_only",
            "dubtitle_auto_switch" to "sift_dubtitle_auto_switch",
            "share_ai_captions" to "sift_share_ai_dubtitles",
            "prefer_dub_sources" to "sift_prefer_dub_sources",
            "last_used" to "sift_last_used",
            "show_rejected_subtitles" to "sift_show_presumed_incorrect_subs",
            "subtitles_per_addon" to "sift_subtitles_per_addon",
            "scene_skip" to "sift_scene_skip_enabled",
            "scene_skip_action" to "sift_scene_skip_action",
            "scene_skip_subtitle_clues" to "sift_scene_skip_subtitle_clues",
            "scene_skip_community" to "sift_scene_skip_community",
        )

        /** True when this TV keeps the setting [key] stands for itself. */
        fun owns(key: String): Boolean = SiftSyncedSettings.parse(key)?.first?.name in KEYS
    }
}
