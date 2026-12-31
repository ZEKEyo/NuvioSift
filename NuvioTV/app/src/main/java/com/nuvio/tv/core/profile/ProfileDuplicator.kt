package com.nuvio.tv.core.profile

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import com.nuvio.tv.core.auth.AuthManager
import com.nuvio.tv.core.sync.AddonSyncService
import com.nuvio.tv.core.sync.CollectionSyncService
import com.nuvio.tv.core.sync.HomeCatalogSettingsSyncService
import com.nuvio.tv.core.sync.MediaServerSyncService
import com.nuvio.tv.core.sync.PluginSyncService
import com.nuvio.tv.core.sync.ProfileSettingsSyncService
import com.nuvio.tv.core.sync.ProfileSyncService
import com.nuvio.tv.core.sync.ProviderCredentialSyncService
import com.nuvio.tv.core.sync.SyncClientIdentity
import com.nuvio.tv.core.sync.putSyncOriginClientId
import com.nuvio.tv.core.usenet.UsenetSourceSettings
import com.nuvio.tv.data.local.ProfileDataStoreFactory
import com.nuvio.tv.data.remote.supabase.SupabaseAddon
import com.nuvio.tv.data.remote.supabase.SupabaseCollectionBlob
import com.nuvio.tv.data.remote.supabase.SupabaseHomeCatalogSettingsBlob
import com.nuvio.tv.data.remote.supabase.SupabasePlugin
import com.nuvio.tv.livetv.data.LiveTvPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.rpc
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** What [ProfileDuplicator] copies. */
enum class ProfileDuplicatePart { SETTINGS, KEYS, ADDONS, PLUGINS, COLLECTIONS, HOME, SERVERS, USENET }

/**
 * "Duplicate Everything": makes one profile the same as another, so two people can start from one
 * setup and each keep their own tracking.
 *
 * Never copied, because it is or feeds someone's watch history: progress, watched marks,
 * Continue Watching, the library, search history, reminders, remembered streams and tracks,
 * tracking sign-ins (Trakt, Simkl, MDBList), and media servers that bring in their own watch
 * history. The PIN stays too. Stores are therefore named here one by one; a new one stays out
 * until someone decides it belongs.
 */
@Singleton
class ProfileDuplicator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val postgrest: Postgrest,
    private val authManager: AuthManager,
    private val profileManager: ProfileManager,
    private val factory: ProfileDataStoreFactory,
    private val liveTvPreferences: LiveTvPreferences,
    private val profileSyncService: ProfileSyncService,
    private val settingsSyncService: ProfileSettingsSyncService,
    private val credentialSyncService: ProviderCredentialSyncService,
    private val addonSyncService: AddonSyncService,
    private val pluginSyncService: PluginSyncService,
    private val collectionSyncService: CollectionSyncService,
    private val homeSyncService: HomeCatalogSettingsSyncService,
    private val mediaServerSyncService: MediaServerSyncService,
    private val usenetSettings: UsenetSourceSettings,
    private val syncClientIdentity: SyncClientIdentity
) {
    /** Returns the parts that failed (empty when all of it was copied); one failing doesn't stop the others. */
    suspend fun duplicate(sourceId: Int, targetId: Int): Set<ProfileDuplicatePart> = withContext(Dispatchers.IO) {
        require(sourceId != targetId)
        val failed = mutableSetOf<ProfileDuplicatePart>()
        suspend fun part(part: ProfileDuplicatePart, copy: suspend () -> Unit) {
            try {
                copy()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e(TAG, "Could not copy $part from $sourceId to $targetId", error)
                failed += part
            }
        }

        part(ProfileDuplicatePart.SETTINGS) {
            // A target kept matched with someone else would hand this copy to them too, or lose it to them.
            val group = liveTvPreferences.profileMatchGroups.first().firstOrNull { targetId in it }
            if (group != null && sourceId !in group) liveTvPreferences.stopMatching(targetId, keepCopy = true)
            liveTvPreferences.copyProfileChoices(sourceId, targetId)
            settingsSyncService.copyProfileSetup(sourceId, targetId, everyApp = true).getOrThrow()
            SETTINGS_STORES.forEach { copyStore(it, sourceId, targetId) }
        }
        part(ProfileDuplicatePart.KEYS) {
            if (authManager.isAuthenticated) credentialSyncService.copyProfile(sourceId, targetId)
        }

        // A profile can use the main profile's addons and plugins; the copy does whatever its source does.
        val source = profileManager.profiles.value.firstOrNull { it.id == sourceId }
        val target = profileManager.profiles.value.firstOrNull { it.id == targetId }
        val sharesAddons = sourceId != 1 && source?.usesPrimaryAddons == true
        val sharesPlugins = sourceId != 1 && source?.usesPrimaryPlugins == true
        var flagsSaved = true
        if (target != null && targetId != 1 &&
            (target.usesPrimaryAddons != sharesAddons || target.usesPrimaryPlugins != sharesPlugins)
        ) {
            flagsSaved = profileManager.updateProfile(
                target.copy(usesPrimaryAddons = sharesAddons, usesPrimaryPlugins = sharesPlugins)
            ) && (!authManager.isAuthenticated || profileSyncService.pushToRemote().isSuccess)
        }
        part(ProfileDuplicatePart.ADDONS) {
            check(flagsSaved) { "The profile could not be updated" }
            if (!sharesAddons) copyAddons(sourceId, targetId)
        }
        part(ProfileDuplicatePart.PLUGINS) {
            check(flagsSaved) { "The profile could not be updated" }
            if (!sharesPlugins) copyPlugins(sourceId, targetId)
        }
        part(ProfileDuplicatePart.COLLECTIONS) { copyCollections(sourceId, targetId) }
        // Before Home, whose rows can come from a server.
        part(ProfileDuplicatePart.SERVERS) { mediaServerSyncService.copyProfile(sourceId, targetId) }
        part(ProfileDuplicatePart.HOME) { copyHome(sourceId, targetId) }
        part(ProfileDuplicatePart.USENET) {
            if (usenetSettings.hasSavedConfiguration(sourceId)) {
                usenetSettings.update(usenetSettings.read(sourceId), targetId)
            }
        }
        failed
    }

    /** What the account has for [sourceId]. When that is nothing but this TV has some ([store]), it's sent there first. */
    private suspend fun <T> accountRows(
        sourceId: Int,
        store: String,
        send: suspend () -> Result<*>,
        pull: suspend () -> List<T>
    ): List<T> {
        val rows = withJwtRefreshRetry(pull)
        val inUse = profileManager.activeProfileId.value == sourceId
        if (rows.isNotEmpty() || !inUse || factory.getRaw(sourceId, store).data.first().asMap().isEmpty()) return rows
        send().getOrThrow()
        return withJwtRefreshRetry(pull)
    }

    private suspend fun copyAddons(sourceId: Int, targetId: Int) {
        if (authManager.isAuthenticated) {
            val owner = owner()
            val rows = accountRows(sourceId, "addon_preferences", { addonSyncService.pushToRemote() }) {
                postgrest.from("addons")
                    .select { filter { eq("user_id", owner); eq("profile_id", sourceId) } }
                    .decodeList<SupabaseAddon>()
            }.sortedBy { it.sortOrder }
            push("sync_push_addons", buildJsonObject {
                put("p_addons", buildJsonArray {
                    rows.forEachIndexed { index, row ->
                        addJsonObject {
                            put("url", row.url)
                            put("sort_order", index)
                            put("enabled", row.enabled)
                            if (!row.name.isNullOrBlank()) put("name", row.name)
                        }
                    }
                })
                put("p_profile_id", targetId)
                putSyncOriginClientId(syncClientIdentity)
            })
        }
        copyStore("addon_preferences", sourceId, targetId)
    }

    private suspend fun copyPlugins(sourceId: Int, targetId: Int) {
        if (authManager.isAuthenticated) {
            val owner = owner()
            val rows = accountRows(sourceId, "plugin_settings", { pluginSyncService.pushToRemote() }) {
                postgrest.from("plugins")
                    .select { filter { eq("user_id", owner); eq("profile_id", sourceId) } }
                    .decodeList<SupabasePlugin>()
            }.sortedBy { it.sortOrder }
            push("sync_push_plugins", buildJsonObject {
                put("p_plugins", buildJsonArray {
                    rows.forEachIndexed { index, row ->
                        addJsonObject {
                            put("url", row.url)
                            put("name", row.name.orEmpty())
                            put("enabled", row.enabled)
                            put("sort_order", index)
                            row.repoType?.let { put("repo_type", it) }
                        }
                    }
                })
                put("p_profile_id", targetId)
                putSyncOriginClientId(syncClientIdentity)
            })
        }
        // The code first: a listed plugin without its file can't run.
        val from = pluginCode(sourceId)
        if (from.isDirectory) from.copyRecursively(pluginCode(targetId), overwrite = true)
        copyStore("plugin_settings", sourceId, targetId, keepTargets = setOf("plugin_provider_plays"))
    }

    private fun pluginCode(profileId: Int) =
        File(context.filesDir, if (profileId == 1) "plugin_code" else "plugin_code_p$profileId")

    private suspend fun copyCollections(sourceId: Int, targetId: Int) {
        if (authManager.isAuthenticated) {
            val rows = accountRows(sourceId, "collections", { collectionSyncService.pushToRemote() }) {
                postgrest.rpc("sync_pull_collections", buildJsonObject { put("p_profile_id", sourceId) })
                    .decodeList<SupabaseCollectionBlob>()
            }
            push("sync_push_collections", buildJsonObject {
                put("p_profile_id", targetId)
                put("p_collections_json", rows.firstOrNull()?.collectionsJson ?: buildJsonArray { })
                putSyncOriginClientId(syncClientIdentity)
            })
        }
        copyStore("collections", sourceId, targetId)
    }

    /** The rows' order and hiding in the account; this TV's copy of them is in the layout settings. */
    private suspend fun copyHome(sourceId: Int, targetId: Int) {
        if (!authManager.isAuthenticated) return
        val rows = accountRows(sourceId, "layout_settings", { homeSyncService.pushToRemote(reason = "duplicate") }) {
            postgrest.rpc("sync_pull_home_catalog_settings", buildJsonObject {
                put("p_profile_id", sourceId)
                put("p_platform", "home_catalog_shared")
            }).decodeList<SupabaseHomeCatalogSettingsBlob>()
        }
        push("sync_push_home_catalog_settings", buildJsonObject {
            put("p_profile_id", targetId)
            // Without rows of its own in the account, the target keeps the ones this TV copied.
            put("p_settings_json", rows.firstOrNull()?.settingsJson ?: buildJsonObject { })
            put("p_platform", "home_catalog_shared")
            putSyncOriginClientId(syncClientIdentity)
        })
    }

    private suspend fun copyStore(name: String, sourceId: Int, targetId: Int, keepTargets: Set<String> = emptySet()) {
        val source = factory.getRaw(sourceId, name).data.first()
        // A source this TV never opened has nothing here; the account's copy arrives when the target is opened.
        if (source.asMap().isEmpty()) return
        factory.getRaw(targetId, name).updateData { target ->
            duplicatedPreferences(source, target, keepTargets + NEVER_COPIED_KEYS)
        }
    }

    private suspend fun owner(): String =
        authManager.getEffectiveUserId(fallbackToOwnIdOnFailure = false) ?: error("Unable to resolve sync owner")

    private suspend fun push(function: String, params: kotlinx.serialization.json.JsonObject) {
        withJwtRefreshRetry { postgrest.rpc(function, params) }
    }

    private suspend fun <T> withJwtRefreshRetry(block: suspend () -> T): T = try {
        block()
    } catch (error: Exception) {
        if (!authManager.refreshSessionIfJwtExpired(error)) throw error
        block()
    }

    internal companion object {
        const val TAG = "ProfileDuplicator"

        val SETTINGS_STORES = listOf(
            "layout_settings", "player_settings", "theme_settings", "debrid_settings", "tmdb_settings",
            "mdblist_settings", "animeskip_settings", "stream_badge_settings", "trailer_settings",
            "ambient_mode_settings", "experience_settings", "audio_delay_route_preference",
            "discover_selection", "trakt_settings"
        )

        /** Things a settings store holds about what someone watched. */
        val NEVER_COPIED_KEYS = setOf("dismissed_next_up_keys", "last_playback_diagnostics_json")
    }
}

/**
 * [source]'s values for a duplicate, except [keepTargets], which stay as [target] has them. A key
 * (API key or client id) the source doesn't have never clears the target's.
 */
internal fun duplicatedPreferences(source: Preferences, target: Preferences, keepTargets: Set<String>): Preferences {
    val result = mutablePreferencesOf()
    fun isKey(name: String) = "api_key" in name || "client_id" in name
    fun put(entries: Map<Preferences.Key<*>, Any>) = entries.forEach { (key, value) ->
        @Suppress("UNCHECKED_CAST")
        result[key as Preferences.Key<Any>] = value
    }
    put(source.asMap().filterKeys { it.name !in keepTargets })
    put(target.asMap().filter { (key, _) ->
        key.name in keepTargets || (isKey(key.name) && (source.asMap()[key] as? String).isNullOrBlank())
    })
    return result.toPreferences()
}
