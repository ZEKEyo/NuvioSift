package com.nuvio.app.features.sharing

import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.userId
import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.features.livetv.data.LiveTvBackup
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.data.PrefValue
import com.nuvio.app.features.livetv.model.LiveTvLoadReport
import com.nuvio.app.features.livetv.sync.SyncParts
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.settings.ThemeSettingsStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The PC keeps its settings in one small file per settings group, with the same group names the phone
 * apps use and "<key>_<profile>" for per-profile settings. The files hold plain text, so the kind of each
 * value comes from the tables below.
 *
 * As on iPhone, every profile that shares a setting keeps a copy of "<key>_all": a change made on one
 * profile's settings screen is copied to "<key>_all" and to the other sharing profiles, and a change to
 * "<key>_all" (sync, restore, Copy Settings) is copied to every sharing profile.
 */
@OptIn(FlowPreview::class)
internal actual object SharingPlatform {
    private const val POLICY = "settings_sharing_policy_"
    private const val NATIVE = "native:"

    /** Settings the PC app doesn't have (or keeps elsewhere); left out of the page, sync and backups here. */
    private val missingOwners = setOf(
        "native:livetv_dns",
        "native:nuvio_updater",
        "native:seek_thumbnails",
        "native:app_icon_settings",
        "native:nuvio_episode_release_notifications",
    )
    private val missingKeys = setOf(
        "native:nuvio_player_settings/external_player_enabled",
        "native:nuvio_player_settings/external_player_id",
    )

    /** Where the PC app stores a setting under a different name than the phone apps. */
    private val renamed = mapOf(
        "native:nuvio_collection_mobile_settings/collection_mobile_settings_payload" to "collection_mobile_settings",
        "native:nuvio_continue_watching_preferences/continue_watching_preferences_payload" to "continue_watching_preferences",
        "native:nuvio_home_catalog_settings/catalog_settings_payload" to "home_catalog_settings",
        "native:nuvio_meta_screen_settings/meta_screen_settings_payload" to "meta_screen_settings",
        "native:nuvio_poster_card_style/poster_card_style_payload" to "poster_card_style",
        "native:nuvio_trakt_comments/comments_enabled" to "trakt_comments_enabled",
        "native:nuvio_trakt_settings/trakt_settings_payload" to "trakt_settings",
    )

    private val switches = setOf(
        "comments_enabled",
        "debrid_cloud_library_enabled", "debrid_enabled", "mdblist_enabled", "mdblist_show_on_hero",
        "mdblist_use_audience", "mdblist_use_imdb", "mdblist_use_letterboxd", "mdblist_use_mal",
        "mdblist_use_metacritic", "mdblist_use_tmdb", "mdblist_use_tomatoes", "mdblist_use_trakt",
        "android_exo_chapters_enabled", "android_libmpv_hardware_decoding_enabled", "android_libmpv_yuv420p_enabled",
        "animeskip_enabled", "auto_skip_movie_credits", "auto_skip_post_credits",
        "auto_switch_playback_engine_on_error", "buffer_engine_enabled", "chapter_title_enabled", "downmix_enabled",
        "exo_native_memory_enabled", "external_player_forward_subtitles", "external_player_send_skip_segments",
        "hold_to_speed_enabled", "intro_submit_enabled", "maintain_original_audio_on_downmix", "map_dv7_to_hevc",
        "pause_overlay_enabled", "persist_audio_amplification", "preload_next_episode_sources",
        "remember_audio_delay_per_device", "show_loading_overlay", "show_parental_guide",
        "show_player_loading_status", "skip_intro_enabled", "still_watching_enabled",
        "stream_auto_play_fallback_on_failure", "stream_auto_play_next_episode_enabled",
        "stream_auto_play_next_episode_fallback_enabled", "stream_auto_play_prefer_binge_group",
        "stream_auto_play_reuse_binge_group", "stream_reuse_last_link_enabled", "subtitle_bold",
        "subtitle_outline_enabled", "subtitle_show_only_preferred_languages", "subtitle_strip_sdh",
        "subtitle_use_forced_subtitles", "touch_gestures_enabled", "tunneling_enabled", "use_legacy_player_layout",
        "use_libass", "vod_cache_enabled", "show_addon_logo", "show_badges_in_player", "show_file_size_badges",
        "amoled_enabled", "liquid_glass_native_tab_bar_enabled", "nav_bar_glow_enabled", "tmdb_enabled",
        "tmdb_use_artwork", "tmdb_use_basic_info", "tmdb_use_collections", "tmdb_use_credits", "tmdb_use_details",
        "tmdb_use_episodes", "tmdb_use_more_like_this", "tmdb_use_networks", "tmdb_use_productions",
        "tmdb_use_season_posters", "tmdb_use_trailers", "enable_upload", "hide_torrent_stats", "p2p_enabled",
    )
    private val wholeNumbers = setOf(
        "debrid_instant_playback_preparation_limit", "debrid_stream_max_results", "audio_amplification_db",
        "back_buffer_duration_ms", "buffer_for_playback_after_rebuffer_ms", "buffer_for_playback_ms",
        "center_mix_level_db", "decoder_priority", "max_buffer_ms", "min_buffer_ms",
        "still_watching_episode_threshold", "stream_auto_play_fallback_max_sources",
        "stream_auto_play_fallback_startup_timeout_seconds", "stream_auto_play_timeout_seconds",
        "stream_reuse_last_link_cache_hours", "subtitle_bottom_offset", "subtitle_font_size_sp",
        "subtitle_outline_width", "target_buffer_size_mb", "vod_cache_size_mb",
    )
    private val fractions = setOf(
        "hold_to_speed_value", "next_episode_threshold_minutes_before_end_v2", "next_episode_threshold_percent_v2",
    )
    private val lists = setOf(
        "auto_skip_segment_types", "stream_auto_play_selected_addons", "stream_auto_play_selected_plugins",
    )

    /** "b", "i", "f", "s" or "str": what the phone apps call this setting's kind of value. */
    internal fun typeOf(field: SharingField): String = field.valueType ?: when (field.key) {
        in switches -> "b"
        in wholeNumbers -> "i"
        in fractions -> "f"
        in lists -> "s"
        else -> "str"
    }

    actual fun supports(field: SharingField): Boolean = field.owner !in missingOwners &&
        "${field.owner}/${field.key}" !in missingKeys && !field.key.startsWith("android_")

    @Volatile
    private var started = false
    actual val available: Boolean get() = started
    private val revision = MutableStateFlow(0L)
    actual val changes: StateFlow<Long> = revision
    private val poke = MutableStateFlow(0L)
    private val lock = Any()

    /** One stored value: the settings file it is in, and its name there. */
    private data class Slot(val store: String, val key: String, val type: String)

    /** Last value of each profile's own copy that this file wrote or already copied, to tell a user change from a copy. */
    private val mirrored = HashMap<Slot, JsonElement?>()
    private var lastSnapshot: Map<Slot, JsonElement?> = emptyMap()

    fun initialize() {
        if (started) return
        started = true
        val policy = DesktopStorage.store("settings_sharing_policy")
        SharingPolicy.install(policy.getString(POLICY)) { policy.putString(POLICY, it); true }
        SharingPolicy.bindAccount(
            { AuthRepository.state.value.userId.orEmpty() },
            { account -> DesktopStorage.store("settings_sharing_policy").getString(POLICY + "_" + account) },
            { account, value -> DesktopStorage.store("settings_sharing_policy").putString(POLICY + "_" + account, value); true },
        )
        SharingTransfer.profileSlot = { uuid -> ProfileRepository.state.value.profiles.firstOrNull { it.id == uuid }?.profileIndex }
        SharingPolicy.legacyChoice = { field -> SharingTransfer.legacyWire(field)?.let(SyncParts::explicitChoice) }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope.launch { AuthRepository.state.collect { SharingPolicy.ensureAccount() } }
        scope.launch {
            var lastAttempt: Pair<Int, Int>? = null
            combine(
                ProfileRepository.state.map { it.profiles.map { p -> p.profileIndex to p.id } }.distinctUntilChanged(),
                SharingTransactions.changes,
            ) { roster, epoch -> roster to epoch }.collect { (roster, epoch) ->
                if (epoch % 2L != 0L) return@collect
                val pending = LiveTvPreferences.rawData.value.filterKeys { it.startsWith(SharingTransfer.PREFIX + "mobile_") }
                val attempt = pending.hashCode() to roster.hashCode()
                if (pending.isEmpty() || attempt == lastAttempt) return@collect
                val token = runCatching { SharingTransactions.begin() }.getOrNull() ?: return@collect
                lastAttempt = attempt
                try {
                    restore(LiveTvBackup.exportForSync(pending))
                } catch (_: Exception) {
                    LiveTvLoadReport.add("Settings sharing: deferred restore could not be completed; retry setup sync.")
                } finally {
                    SharingTransactions.finish(token)
                }
            }
        }
        // Keep shared copies in step, and tell the page when a setting changes anywhere in the app.
        val stores = SharingCatalog.fields.mapNotNull(::storeName).toSet()
        DesktopStorage.onStoreChanged = { name -> if (name in stores) poke.update { it + 1 } }
        scope.launch { SharingPolicy.state.collect { poke.update { it + 1 } } }
        scope.launch {
            ProfileRepository.state.map { s -> s.profiles.map { it.profileIndex } }.distinctUntilChanged()
                .collect { poke.update { it + 1 } }
        }
        scope.launch { poke.debounce(150).collect { runCatching { settle() } } }
    }

    fun forgetProfile(profile: Int) {
        if (!started) return
        for (field in SharingCatalog.fields.filter { it.owner.startsWith(NATIVE) && it.profiled && !it.ownerManaged }) {
            store(slot(field, profile), null)
        }
        if (SharingPolicy.initialized) {
            val rules = SharingPolicy.current
            val next = rules.withoutProfile(profile)
            if (next.encode() != rules.encode()) SharingPolicy.saveNow(next, rules.revision)
        }
    }

    private fun storeName(field: SharingField): String? =
        field.owner.takeIf { it.startsWith(NATIVE) }?.removePrefix(NATIVE)

    private fun name(field: SharingField) = renamed["${field.owner}/${field.key}"] ?: field.key

    private fun slot(field: SharingField, profile: Int, shared: Boolean = false) = Slot(
        store = requireNotNull(storeName(field)),
        key = if (field.profiled) "${name(field)}_${if (shared) "all" else profile.toString()}" else name(field),
        type = if (field.path.isEmpty()) typeOf(field) else "str",
    )

    private fun profiles(): List<Int> = ProfileRepository.state.value.profiles.map { it.profileIndex }.ifEmpty { listOf(1) }

    actual fun read(profile: Int, fields: List<SharingField>): Map<String, JsonElement> = buildMap {
        val usable = fields.filter { supports(it) && storeName(it) != null }
        for ((slot, leaves) in usable.groupBy {
            slot(it, profile, it.profiled && SharingPolicy.current.scope(it, profile) == SharingScope.ALL_PROFILES)
        }) {
            putAll(SharingSnapshot.readMany(load(slot), leaves))
        }
    }

    actual fun write(profile: Int, fields: List<SharingField>, values: Map<String, JsonElement>, guard: () -> Unit, shared: Boolean) {
        val usable = fields.filter { supports(it) }
        if (usable.isEmpty()) return
        require(usable.all { it.owner.startsWith(NATIVE) && !it.ownerManaged && SharingCatalog.byId[it.id] == it })
        var changed = false
        var language: String? = null
        synchronized(lock) {
            for ((slot, leaves) in usable.groupBy { slot(it, profile, shared) }) {
                guard()
                val old = load(slot)
                val value = SharingSnapshot.patch(old, leaves, values)
                if (old != value) {
                    store(slot, value)
                    changed = true
                    if (leaves.any { it.key == "selected_app_language" }) language = value?.jsonObject?.get("v")?.jsonPrimitive?.content
                }
                // A copy written for this profile on purpose is not a change made on its settings screen.
                if (!shared && usable.any { it.profiled }) mirrored[slot] = load(slot)
            }
            if (shared) mirrorShared()
        }
        if (!changed) return
        language?.let { runCatching { ThemeSettingsStorage.saveSelectedAppLanguage(it) } }
        if (shared || profile == ProfileRepository.activeProfileId || usable.any { !it.profiled }) SharingController.reloadActive()
        revision.update { it + 1 }
        LiveTvPreferences.platformSettingsChanged()
    }

    actual fun export(backup: Boolean): JsonObject = buildJsonObject {
        if (!available) return@buildJsonObject
        for (profile in profiles()) {
            val fields = SharingCatalog.fields.filter {
                (it.profiled || profile == 1) &&
                    (if (backup) !it.ownerManaged && (it.owner != "live" || it.profiled) else it.canBridge) &&
                    (backup || SharingPolicy.current.canSync(it, profile)) &&
                    (
                        backup || SharingPolicy.current.isManaged(it, profile) ||
                            (
                                it.owner.startsWith(NATIVE) && it.coreFeature in setOf(
                                    "home_catalog_settings", "library_display_settings", "torrent_settings", "discover_selection",
                                    "sentry", "profile_preferences",
                                )
                            )
                    )
            }
            val values = read(profile, fields.filter { it.owner != "live" }) +
                LiveTvPreferences.sharingRead(profile, fields.filter { it.owner == "live" })
            for (field in fields) {
                val own = field.profiled && SharingPolicy.current.scope(field, profile) != SharingScope.ALL_PROFILES
                put(
                    SharingTransfer.wire(field, profile),
                    SharingTransfer.entry(field, profile, values[field.id], if (own) identity(profile) else null),
                )
            }
        }
    }

    private fun identity(profile: Int): String? =
        ProfileRepository.state.value.profiles.firstOrNull { it.profileIndex == profile }?.id

    actual fun restore(data: JsonObject, backup: Boolean) {
        val entries = data.mapNotNull { (key, value) -> SharingTransfer.incoming(key, value, backup) }
        val profiles = profiles().toSet()
        val existing = entries.filter { e ->
            e.profile in profiles && (!e.field.profiled || e.shared || e.identity != null && identity(e.profile) == e.identity)
        }
        if (existing.isEmpty()) return
        var rules = SharingPolicy.current
        val prior = rules
        val pinned = if (backup) emptyList() else existing.filter { it.field.profiled && it.scope == SharingScope.ALL_PROFILES }
            .flatMap { e -> prior.privateSyncOverrides(e.field, profiles).map { e.field to it } }.distinct()
        for ((field, profile) in pinned) {
            if (field.owner == "live") {
                LiveTvPreferences.sharingWrite(profile, listOf(field), LiveTvPreferences.sharingRead(profile, listOf(field)))
            } else {
                write(profile, listOf(field), read(profile, listOf(field)))
            }
            rules = rules.withScope(field, profile, SharingScope.THIS_PROFILE).manage(field, profile)
        }
        for (e in existing) if (e.field.profiled) {
            rules = when {
                e.shared -> rules.copy(allProfiles = rules.allProfiles + e.field.id, revision = rules.revision + 1)
                e.scope == SharingScope.ALL_PROFILES -> rules.join(e.field, e.profile)
                else -> rules.withScope(e.field, e.profile, SharingScope.THIS_PROFILE).manage(e.field, e.profile)
            }
        }
        var refresh = false
        for ((target, group) in existing.groupBy { it.profile to (it.scope == SharingScope.ALL_PROFILES) }) {
            if (target.first == ProfileRepository.activeProfileId || target.second) refresh = true
            val values = group.mapNotNull { e -> e.value?.let { e.field.id to it } }.toMap()
            val live = group.filter { it.field.owner == "live" }.map { it.field }
            val native = group.filter { it.field.owner != "live" }.map { it.field }
            LiveTvPreferences.sharingWrite(target.first, live, values, shared = target.second)
            write(target.first, native, values, shared = target.second)
        }
        if (rules.encode() != SharingPolicy.current.encode()) SharingPolicy.saveNow(rules)
        LiveTvPreferences.edit { p ->
            for (e in existing) {
                val wire = SharingTransfer.wire(e.field, e.profile, e.scope)
                val expected = data[wire]?.jsonObject?.get("v")?.jsonPrimitive?.content
                if ((p[wire] as? PrefValue.Str)?.value == expected) p.remove(wire)
            }
        }
        synchronized(lock) { mirrorShared() }
        if (refresh) SharingController.reloadActive()
    }

    /** After any change: copy shared settings between profiles, and tell the page if a setting changed. */
    private fun settle() {
        if (!SharingPolicy.initialized) return
        val copied = synchronized(lock) { mirrorShared() }
        if (copied) SharingController.reloadActive()
        val snapshot = HashMap<Slot, JsonElement?>()
        val ids = profiles()
        for (field in SharingCatalog.fields) {
            if (!field.owner.startsWith(NATIVE) || !supports(field)) continue
            val slots = if (field.profiled) ids.map { slot(field, it) } + slot(field, 0, true) else listOf(slot(field, 0))
            for (slot in slots) if (slot !in snapshot) snapshot[slot] = load(slot)
        }
        val first = lastSnapshot.isEmpty()
        if (snapshot != lastSnapshot) {
            lastSnapshot = snapshot
            if (!first) {
                revision.update { it + 1 }
                LiveTvPreferences.platformSettingsChanged()
            }
        }
    }

    /** Returns true when it changed any profile's copy. Call with [lock] held. */
    private fun mirrorShared(): Boolean {
        if (!SharingPolicy.initialized) return false
        val rules = SharingPolicy.current
        val ids = profiles()
        var copied = false
        val sharedFields = SharingCatalog.fields.filter { it.owner.startsWith(NATIVE) && it.canCopy && supports(it) }
        for ((all, fields) in sharedFields.groupBy { slot(it, 0, true) }) {
            val own = ids.associateWith { slot(fields.first(), it) }
            // Each profile's copy as it was before this pass, to see which settings someone changed.
            val before = own.mapValues { load(it.value) }
            for (field in fields) {
                val sharing = ids.filter { rules.isExplicit(field, it) && rules.scope(field, it) == SharingScope.ALL_PROFILES }
                if (sharing.isEmpty()) continue
                // A change made on one sharing profile's own settings screen becomes the shared value.
                val edited = sharing.firstOrNull { p ->
                    val slot = own.getValue(p)
                    slot in mirrored && SharingSnapshot.read(mirrored[slot], field) != SharingSnapshot.read(before[p], field)
                }
                if (edited != null) {
                    val mine = SharingSnapshot.read(before[edited], field)
                    val common = load(all)
                    if (SharingSnapshot.read(common, field) != mine) {
                        store(all, SharingSnapshot.patch(common, listOf(field), mine?.let { mapOf(field.id to it) } ?: emptyMap()))
                    }
                }
                val value = SharingSnapshot.read(load(all), field)
                for (p in sharing) {
                    val slot = own.getValue(p)
                    val current = load(slot)
                    if (SharingSnapshot.read(current, field) != value) {
                        store(slot, SharingSnapshot.patch(current, listOf(field), value?.let { mapOf(field.id to it) } ?: emptyMap()))
                        copied = true
                    }
                }
            }
            for (slot in own.values) mirrored[slot] = load(slot)
        }
        return copied
    }

    /** Reads a stored setting as a typed entry ({"t":…,"v":…}), the form the phone apps use. */
    private fun load(slot: Slot): JsonElement? {
        val store = DesktopStorage.store(slot.store)
        return when (slot.type) {
            "b" -> store.getBoolean(slot.key)?.let(SharingValue::encode)
            "i" -> store.getInt(slot.key)?.let(SharingValue::encode)
            "l" -> store.getString(slot.key)?.toLongOrNull()?.let(SharingValue::encode)
            "f", "d" -> store.getFloat(slot.key)?.let(SharingValue::encode)
            "s" -> store.getStringSet(slot.key)?.let(SharingValue::encode)
            else -> store.getString(slot.key)?.let(SharingValue::encode)
        }
    }

    private fun store(slot: Slot, value: JsonElement?) {
        val store = DesktopStorage.store(slot.store)
        if (value == null) {
            store.remove(slot.key)
            return
        }
        require(SharingSnapshot.valid(value))
        val entry = value.jsonObject.getValue("v")
        when (value.jsonObject.getValue("t").jsonPrimitive.content) {
            "s" -> store.putStringSet(slot.key, entry.jsonArray.map { it.jsonPrimitive.content }.sorted().toSet())
            "b", "i", "l", "f", "d", "str" -> store.putString(slot.key, entry.jsonPrimitive.content)
            else -> error("Unsupported setting")
        }
    }
}
