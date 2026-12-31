package com.nuvio.app.features.sift

import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.profiles.MAX_PROFILES
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.sift.core.SiftSyncedSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Snapshot of all Sift settings for reactive UI and engine configuration. */
data class SiftSettingsSnapshot(
    val removeProfanity: Boolean = true,
    val muteSwears: Boolean = true,
    val listenToAudio: Boolean = true,
    val listenToEverything: Boolean = true,
    val expectSwears: Boolean = true,
    val noisySceneWholeLine: Boolean = false,
    val headStart: Boolean = true,
    val disableProfanityForAnime: Boolean = true,
    val dubtitles: Boolean = true,
    val dubtitlesAnimeOnly: Boolean = true,
    val dubtitleAutoSwitch: Boolean = true,
    val aiLiveCaptionsEnabled: Boolean = true,
    val shareAiDubtitles: Boolean = true,
    val aiProofreader: Boolean = true,
    val preferDubSources: Boolean = false,
    val sinkForeignAudioSources: Boolean = true,
    val floatSiftSubtitlesToTop: Boolean = true,
    val animeArcSeasons: Boolean = true,
    val smartSearchEnabled: Boolean = true,
    val lastUsed: Boolean = true,
    val subtitlesPerAddon: Int = 0,
    val showPresumedIncorrectSubtitles: Boolean = false,
    val parallelConnectionsEnabled: Boolean = true,
    val parallelConnectionCount: Int = 4,
    val parallelChunkSizeKb: Int = 16384,
    val mpvCacheEnabled: Boolean = true,
    val mpvDemuxerMaxBytesMb: Int = 160,
    val mpvDemuxerMaxBackBytesMb: Int = 80,
    val mpvReadaheadSecs: Int = 80,
    val sceneSkipEnabled: Boolean = true,
    val sceneSkipDisableOnAnime: Boolean = true,
    val sceneSkipAction: String = "prompt",
    val sceneSkipSubtitleClues: Boolean = false,
    val sceneSkipCommunity: Boolean = true,
    val sceneSkipAiSummary: Boolean = true,
    val sceneSkipVisualExperimental: Boolean = false,
    val showFinishTime: Boolean = true,
    val deadLinkSkip: Boolean = true,
    val seekThumbnails: Boolean = true,
) {
    /** True when profanity censoring should be active for the current item. */
    fun effectiveRemoveProfanity(isAnime: Boolean): Boolean =
        removeProfanity && !(disableProfanityForAnime && isAnime)

    /** True when profanity muting should be active for the current item. */
    fun effectiveMuteProfanity(isAnime: Boolean): Boolean =
        effectiveRemoveProfanity(isAnime) && muteSwears

    /** True when Dubtitle matching should run for the current item. */
    fun effectiveDubtitles(isAnime: Boolean): Boolean =
        dubtitles && (!dubtitlesAnimeOnly || isAnime)

    /** True when adult Scene Skipping & AI nudity scanning should be active for the current item. */
    fun effectiveSceneSkip(isAnime: Boolean): Boolean =
        sceneSkipEnabled && !(sceneSkipDisableOnAnime && isAnime)

    fun applyTo(engine: SiftEngine, modelReady: Boolean, isAnime: Boolean = false) {
        val activeListen = effectiveMuteProfanity(isAnime) && listenToAudio && modelReady
        engine.setOptions(
            matcher = SiftPreferencesRepository.matcher(),
            listening = activeListen,
            listenAll = activeListen && listenToEverything,
            padMs = 120L,
        )
        engine.setNoisySafe(noisySceneWholeLine)
    }
}

/**
 * Sift-owned preference state.
 *
 * Persistence is installed by the platform (NSUserDefaults on iOS, a settings file on Windows)
 * so Sift settings stay decoupled from upstream Nuvio's PlayerSettingsStorage schema. Every profile
 * has its own values: the platform gets keys that already name the profile.
 */
object SiftPreferencesRepository {
    const val REMOVE_PROFANITY_KEY = "sift_clean_swears"
    const val MUTE_SWEARS_KEY = "sift_mute_swears"
    const val LISTEN_TO_AUDIO_KEY = "sift_clean_swears_listen"
    const val LISTEN_TO_EVERYTHING_KEY = "sift_clean_swears_listen_all"
    const val EXPECT_SWEARS_KEY = "sift_expect_swears"
    const val NOISY_WHOLE_LINE_KEY = "sift_noisy_whole_line"
    const val HEAD_START_KEY = "sift_head_start"
    const val DISABLE_PROFANITY_FOR_ANIME_KEY = "sift_disable_profanity_anime"
    const val DUBTITLES_KEY = "sift_dubtitles"
    const val DUBTITLES_ANIME_ONLY_KEY = "sift_dubtitles_anime_only"
    const val DUBTITLE_AUTO_SWITCH_KEY = "sift_dubtitle_auto_switch"
    const val AI_LIVE_CAPTIONS_KEY = "sift_ai_live_captions"
    const val SHARE_AI_DUBTITLES_KEY = "sift_share_ai_dubtitles"
    const val AI_PROOFREADER_KEY = "sift_ai_proofreader"
    const val PREFER_DUB_SOURCES_KEY = "sift_prefer_dub_sources_v2"
    const val SINK_FOREIGN_AUDIO_SOURCES_KEY = "sift_sink_foreign_audio_sources"
    const val FLOAT_SIFT_SUBTITLES_KEY = "sift_float_sift_subtitles_top"
    const val ANIME_ARC_SEASONS_KEY = "sift_anime_arc_seasons"
    const val SMART_SEARCH_ENABLED_KEY = "sift_smart_search_enabled"
    const val LAST_USED_KEY = "sift_last_used"
    const val SUBTITLES_PER_ADDON_KEY = "sift_subtitles_per_addon"
    const val SHOW_PRESUMED_INCORRECT_SUBS_KEY = "sift_show_presumed_incorrect_subs"
    const val PARALLEL_CONNECTIONS_ENABLED_KEY = "sift_parallel_connections_enabled"
    const val PARALLEL_CONNECTION_COUNT_KEY = "sift_parallel_connection_count"
    const val PARALLEL_CHUNK_SIZE_KB_KEY = "sift_parallel_chunk_size_kb"
    const val MPV_CACHE_ENABLED_KEY = "sift_mpv_cache_enabled"
    const val MPV_DEMUXER_MAX_BYTES_MB_KEY = "sift_mpv_demuxer_max_bytes_mb"
    const val MPV_DEMUXER_MAX_BACK_BYTES_MB_KEY = "sift_mpv_demuxer_max_back_bytes_mb"
    const val MPV_READAHEAD_SECS_KEY = "sift_mpv_readahead_secs"
    const val SCENE_SKIP_ENABLED_KEY = "sift_scene_skip_enabled"
    const val SCENE_SKIP_DISABLE_ON_ANIME_KEY = "sift_scene_skip_disable_anime"
    const val SCENE_SKIP_ACTION_KEY = "sift_scene_skip_action"
    const val SCENE_SKIP_SUBTITLE_CLUES_KEY = "sift_scene_skip_subtitle_clues_v2"
    const val SCENE_SKIP_COMMUNITY_KEY = "sift_scene_skip_community"
    const val SCENE_SKIP_AI_SUMMARY_KEY = "sift_scene_skip_ai_summary"
    // New key (build 31): the old one was on by default; everyone starts with the unreliable
    // visual scanner off and can turn it back on (Windows only).
    const val SCENE_SKIP_VISUAL_EXPERIMENTAL_KEY = "sift_scene_skip_visual_v2"
    const val SHOW_FINISH_TIME_KEY = "sift_show_finish_time"
    const val DEAD_LINK_SKIP_KEY = "sift_dead_link_skip"
    const val SEEK_THUMBNAILS_KEY = "sift_seek_thumbnails"

    val SUBTITLES_PER_ADDON_OPTIONS = listOf(1, 2, 3, 5, 10, 0)
    val PARALLEL_CHUNK_SIZE_KB_OPTIONS = listOf(512, 1024, 2048, 4096, 8192, 16384)

    private val _removeProfanity = MutableStateFlow(true)
    val removeProfanity: StateFlow<Boolean> = _removeProfanity.asStateFlow()

    // On by default: muting only happens while Remove Profanity is on.
    private val _muteSwears = MutableStateFlow(true)
    val muteSwears: StateFlow<Boolean> = _muteSwears.asStateFlow()

    private val _listenToAudio = MutableStateFlow(true)
    val listenToAudio: StateFlow<Boolean> = _listenToAudio.asStateFlow()

    private val _listenToEverything = MutableStateFlow(true)
    val listenToEverything: StateFlow<Boolean> = _listenToEverything.asStateFlow()

    private val _expectSwears = MutableStateFlow(true)
    val expectSwears: StateFlow<Boolean> = _expectSwears.asStateFlow()

    private val _noisySceneWholeLine = MutableStateFlow(false)
    val noisySceneWholeLine: StateFlow<Boolean> = _noisySceneWholeLine.asStateFlow()

    private val _headStart = MutableStateFlow(true)
    val headStart: StateFlow<Boolean> = _headStart.asStateFlow()

    private val _disableProfanityForAnime = MutableStateFlow(true)
    val disableProfanityForAnime: StateFlow<Boolean> = _disableProfanityForAnime.asStateFlow()

    private val _dubtitles = MutableStateFlow(true)
    val dubtitles: StateFlow<Boolean> = _dubtitles.asStateFlow()

    private val _dubtitlesAnimeOnly = MutableStateFlow(true)
    val dubtitlesAnimeOnly: StateFlow<Boolean> = _dubtitlesAnimeOnly.asStateFlow()

    private val _dubtitleAutoSwitch = MutableStateFlow(true)
    val dubtitleAutoSwitch: StateFlow<Boolean> = _dubtitleAutoSwitch.asStateFlow()

    private val _aiLiveCaptionsEnabled = MutableStateFlow(true)
    val aiLiveCaptionsEnabled: StateFlow<Boolean> = _aiLiveCaptionsEnabled.asStateFlow()

    private val _shareAiDubtitles = MutableStateFlow(true)
    val shareAiDubtitles: StateFlow<Boolean> = _shareAiDubtitles.asStateFlow()

    private val _aiProofreader = MutableStateFlow(true)
    val aiProofreader: StateFlow<Boolean> = _aiProofreader.asStateFlow()

    private val _preferDubSources = MutableStateFlow(false)
    val preferDubSources: StateFlow<Boolean> = _preferDubSources.asStateFlow()

    private val _sinkForeignAudioSources = MutableStateFlow(true)
    val sinkForeignAudioSources: StateFlow<Boolean> = _sinkForeignAudioSources.asStateFlow()

    private val _floatSiftSubtitlesToTop = MutableStateFlow(true)
    val floatSiftSubtitlesToTop: StateFlow<Boolean> = _floatSiftSubtitlesToTop.asStateFlow()

    private val _animeArcSeasons = MutableStateFlow(true)
    val animeArcSeasons: StateFlow<Boolean> = _animeArcSeasons.asStateFlow()

    private val _smartSearchEnabled = MutableStateFlow(true)
    val smartSearchEnabled: StateFlow<Boolean> = _smartSearchEnabled.asStateFlow()

    private val _lastUsed = MutableStateFlow(true)
    val lastUsed: StateFlow<Boolean> = _lastUsed.asStateFlow()

    private val _subtitlesPerAddon = MutableStateFlow(0)
    val subtitlesPerAddon: StateFlow<Int> = _subtitlesPerAddon.asStateFlow()

    private val _showPresumedIncorrectSubtitles = MutableStateFlow(false)
    val showPresumedIncorrectSubtitles: StateFlow<Boolean> = _showPresumedIncorrectSubtitles.asStateFlow()

    private val _parallelConnectionsEnabled = MutableStateFlow(true)
    val parallelConnectionsEnabled: StateFlow<Boolean> = _parallelConnectionsEnabled.asStateFlow()

    private val _parallelConnectionCount = MutableStateFlow(4)
    val parallelConnectionCount: StateFlow<Int> = _parallelConnectionCount.asStateFlow()

    private val _parallelChunkSizeKb = MutableStateFlow(16384)
    val parallelChunkSizeKb: StateFlow<Int> = _parallelChunkSizeKb.asStateFlow()

    private val _mpvCacheEnabled = MutableStateFlow(true)
    val mpvCacheEnabled: StateFlow<Boolean> = _mpvCacheEnabled.asStateFlow()

    private val _mpvDemuxerMaxBytesMb = MutableStateFlow(160)
    val mpvDemuxerMaxBytesMb: StateFlow<Int> = _mpvDemuxerMaxBytesMb.asStateFlow()

    private val _mpvDemuxerMaxBackBytesMb = MutableStateFlow(80)
    val mpvDemuxerMaxBackBytesMb: StateFlow<Int> = _mpvDemuxerMaxBackBytesMb.asStateFlow()

    private val _mpvReadaheadSecs = MutableStateFlow(80)
    val mpvReadaheadSecs: StateFlow<Int> = _mpvReadaheadSecs.asStateFlow()

    private val _sceneSkipEnabled = MutableStateFlow(true)
    val sceneSkipEnabled: StateFlow<Boolean> = _sceneSkipEnabled.asStateFlow()

    private val _sceneSkipDisableOnAnime = MutableStateFlow(true)
    val sceneSkipDisableOnAnime: StateFlow<Boolean> = _sceneSkipDisableOnAnime.asStateFlow()

    private val _sceneSkipAction = MutableStateFlow("prompt")
    val sceneSkipAction: StateFlow<String> = _sceneSkipAction.asStateFlow()

    private val _sceneSkipSubtitleClues = MutableStateFlow(false)
    val sceneSkipSubtitleClues: StateFlow<Boolean> = _sceneSkipSubtitleClues.asStateFlow()

    private val _sceneSkipCommunity = MutableStateFlow(true)
    val sceneSkipCommunity: StateFlow<Boolean> = _sceneSkipCommunity.asStateFlow()

    private val _sceneSkipAiSummary = MutableStateFlow(true)
    val sceneSkipAiSummary: StateFlow<Boolean> = _sceneSkipAiSummary.asStateFlow()

    private val _sceneSkipVisualExperimental = MutableStateFlow(false)
    val sceneSkipVisualExperimental: StateFlow<Boolean> = _sceneSkipVisualExperimental.asStateFlow()

    private val _showFinishTime = MutableStateFlow(true)
    val showFinishTime: StateFlow<Boolean> = _showFinishTime.asStateFlow()

    private val _deadLinkSkip = MutableStateFlow(true)
    val deadLinkSkip: StateFlow<Boolean> = _deadLinkSkip.asStateFlow()

    private val _seekThumbnails = MutableStateFlow(true)
    val seekThumbnails: StateFlow<Boolean> = _seekThumbnails.asStateFlow()

    private val _settings = MutableStateFlow(SiftSettingsSnapshot())
    val settings: StateFlow<SiftSettingsSnapshot> = _settings.asStateFlow()

    private var loadedProfileId: Int? = null
    private var load: ((key: String) -> Boolean?)? = null
    private var save: ((key: String, value: Boolean) -> Unit)? = null
    private var loadString: ((key: String) -> String?)? = null
    private var saveString: ((key: String, value: String) -> Unit)? = null

    fun installPersistence(
        load: (key: String) -> Boolean?,
        save: (key: String, value: Boolean) -> Unit,
        loadString: ((key: String) -> String?)? = null,
        saveString: ((key: String, value: String) -> Unit)? = null,
    ) {
        this.load = load
        this.save = save
        this.loadString = loadString
        this.saveString = saveString
        loadedProfileId = null
    }

    private val memoryStrings = mutableMapOf<String, String>()

    private fun stored(key: String): Boolean? = load?.invoke(ProfileScopedKey.of(key))
    private fun storedText(key: String): String? = loadString?.invoke(ProfileScopedKey.of(key))

    fun readString(key: String): String? = ProfileScopedKey.of(key).let { loadString?.invoke(it) ?: memoryStrings[it] }

    fun writeString(key: String, value: String) {
        val scoped = ProfileScopedKey.of(key)
        memoryStrings[scoped] = value
        saveString?.invoke(scoped, value)
    }

    // ------------------------------------------------------------------ settings that follow the account

    /** Where this app keeps the settings of [SiftSyncedSettings]. */
    private val syncedKeys = mapOf(
        "remove_profanity" to REMOVE_PROFANITY_KEY,
        "mute_swears" to MUTE_SWEARS_KEY,
        "expect_swears" to EXPECT_SWEARS_KEY,
        "noisy_whole_line" to NOISY_WHOLE_LINE_KEY,
        "no_profanity_filter_for_anime" to DISABLE_PROFANITY_FOR_ANIME_KEY,
        "dubtitles" to DUBTITLES_KEY,
        "dubtitles_anime_only" to DUBTITLES_ANIME_ONLY_KEY,
        "dubtitle_auto_switch" to DUBTITLE_AUTO_SWITCH_KEY,
        "ai_live_captions" to AI_LIVE_CAPTIONS_KEY,
        "share_ai_captions" to SHARE_AI_DUBTITLES_KEY,
        "ai_proofreader" to AI_PROOFREADER_KEY,
        "prefer_dub_sources" to PREFER_DUB_SOURCES_KEY,
        "foreign_audio_last" to SINK_FOREIGN_AUDIO_SOURCES_KEY,
        "sift_subtitles_first" to FLOAT_SIFT_SUBTITLES_KEY,
        "anime_arc_seasons" to ANIME_ARC_SEASONS_KEY,
        "smart_search" to SMART_SEARCH_ENABLED_KEY,
        "last_used" to LAST_USED_KEY,
        "dead_link_skip" to DEAD_LINK_SKIP_KEY,
        "show_finish_time" to SHOW_FINISH_TIME_KEY,
        "show_rejected_subtitles" to SHOW_PRESUMED_INCORRECT_SUBS_KEY,
        "subtitles_per_addon" to SUBTITLES_PER_ADDON_KEY,
        "scene_skip" to SCENE_SKIP_ENABLED_KEY,
        "scene_skip_action" to SCENE_SKIP_ACTION_KEY,
        "scene_skip_subtitle_clues" to SCENE_SKIP_SUBTITLE_CLUES_KEY,
        "scene_skip_community" to SCENE_SKIP_COMMUNITY_KEY,
        "scene_skip_off_for_anime" to SCENE_SKIP_DISABLE_ON_ANIME_KEY,
        "scene_skip_ai_summary" to SCENE_SKIP_AI_SUMMARY_KEY,
    )

    /** True for a saved setting this version has. Others are only passed on (a newer version may have them). */
    fun ownsSynced(sharedKey: String): Boolean = SiftSyncedSettings.parse(sharedKey)?.first?.name in syncedKeys

    /** What was chosen on this device, for every profile, under the names all apps share. Defaults aren't in it. */
    fun exportSynced(): Map<String, Any> = buildMap {
        for (profile in 1..MAX_PROFILES) for ((name, key) in syncedKeys) {
            val setting = SiftSyncedSettings.named(name) ?: continue
            val value = storedValue(setting, ProfileScopedKey.of(key, profile))
            if (value != null && setting.accepts(value)) put(SiftSyncedSettings.key(name, profile), value)
        }
    }

    /** Takes over choices made on another device. Anything this version doesn't know is skipped. */
    fun importSynced(values: Map<String, Any>) {
        var changed = false
        for ((sharedKey, value) in values) {
            val (setting, profile) = SiftSyncedSettings.parse(sharedKey) ?: continue
            val key = ProfileScopedKey.of(syncedKeys[setting.name] ?: continue, profile)
            if (!setting.accepts(value) || storedValue(setting, key) == value) continue
            if (value is Boolean) save?.invoke(key, value) else saveString?.invoke(key, value.toString())
            changed = true
        }
        if (!changed) return
        loadedProfileId = null
        ensureLoaded()
    }

    /** Every setting with its default, by key. */
    private fun defaults(): Map<String, Any> = with(SiftSettingsSnapshot()) {
        mapOf(
            REMOVE_PROFANITY_KEY to removeProfanity,
            MUTE_SWEARS_KEY to muteSwears,
            LISTEN_TO_AUDIO_KEY to listenToAudio,
            LISTEN_TO_EVERYTHING_KEY to listenToEverything,
            EXPECT_SWEARS_KEY to expectSwears,
            NOISY_WHOLE_LINE_KEY to noisySceneWholeLine,
            HEAD_START_KEY to headStart,
            DISABLE_PROFANITY_FOR_ANIME_KEY to disableProfanityForAnime,
            DUBTITLES_KEY to dubtitles,
            DUBTITLES_ANIME_ONLY_KEY to dubtitlesAnimeOnly,
            DUBTITLE_AUTO_SWITCH_KEY to dubtitleAutoSwitch,
            AI_LIVE_CAPTIONS_KEY to aiLiveCaptionsEnabled,
            SHARE_AI_DUBTITLES_KEY to shareAiDubtitles,
            AI_PROOFREADER_KEY to aiProofreader,
            PREFER_DUB_SOURCES_KEY to preferDubSources,
            SINK_FOREIGN_AUDIO_SOURCES_KEY to sinkForeignAudioSources,
            FLOAT_SIFT_SUBTITLES_KEY to floatSiftSubtitlesToTop,
            ANIME_ARC_SEASONS_KEY to animeArcSeasons,
            SMART_SEARCH_ENABLED_KEY to smartSearchEnabled,
            LAST_USED_KEY to lastUsed,
            SUBTITLES_PER_ADDON_KEY to subtitlesPerAddon,
            SHOW_PRESUMED_INCORRECT_SUBS_KEY to showPresumedIncorrectSubtitles,
            PARALLEL_CONNECTIONS_ENABLED_KEY to parallelConnectionsEnabled,
            PARALLEL_CONNECTION_COUNT_KEY to parallelConnectionCount,
            PARALLEL_CHUNK_SIZE_KB_KEY to parallelChunkSizeKb,
            MPV_CACHE_ENABLED_KEY to mpvCacheEnabled,
            MPV_DEMUXER_MAX_BYTES_MB_KEY to mpvDemuxerMaxBytesMb,
            MPV_DEMUXER_MAX_BACK_BYTES_MB_KEY to mpvDemuxerMaxBackBytesMb,
            MPV_READAHEAD_SECS_KEY to mpvReadaheadSecs,
            SCENE_SKIP_ENABLED_KEY to sceneSkipEnabled,
            SCENE_SKIP_DISABLE_ON_ANIME_KEY to sceneSkipDisableOnAnime,
            SCENE_SKIP_ACTION_KEY to sceneSkipAction,
            SCENE_SKIP_SUBTITLE_CLUES_KEY to sceneSkipSubtitleClues,
            SCENE_SKIP_COMMUNITY_KEY to sceneSkipCommunity,
            SCENE_SKIP_AI_SUMMARY_KEY to sceneSkipAiSummary,
            SCENE_SKIP_VISUAL_EXPERIMENTAL_KEY to sceneSkipVisualExperimental,
            SHOW_FINISH_TIME_KEY to showFinishTime,
            DEAD_LINK_SKIP_KEY to deadLinkSkip,
            SEEK_THUMBNAILS_KEY to seekThumbnails,
        )
    }

    /** Lists that are part of a setup, not of what someone watched: saved searches and paired TVs. */
    private val copiedTexts = listOf(
        "sift_saved_discoveries_v1",
        "sift_tv_companion_devices_v1",
        "sift_tv_companion_active_v1",
        "sift_lan_tv_ip_v1",
    )

    /** Gives [target] every Sift setting of [source], unset ones included. What Sift remembers per show stays. */
    internal fun copyProfile(source: Int, target: Int) {
        for ((key, default) in defaults()) {
            val from = ProfileScopedKey.of(key, source)
            val to = ProfileScopedKey.of(key, target)
            if (default is Boolean) {
                save?.invoke(to, load?.invoke(from) ?: default)
            } else {
                saveString?.invoke(to, loadString?.invoke(from) ?: default.toString())
            }
        }
        for (key in copiedTexts) {
            val value = ProfileScopedKey.withProfile(source) { readString(key) }.orEmpty()
            ProfileScopedKey.withProfile(target) { writeString(key, value) }
        }
        if (loadedProfileId == target) {
            loadedProfileId = null
            ensureLoaded()
        }
    }

    private fun storedValue(setting: SiftSyncedSettings.Setting, scopedKey: String): Any? = when (setting.kind) {
        SiftSyncedSettings.Kind.SWITCH -> load?.invoke(scopedKey)
        SiftSyncedSettings.Kind.NUMBER -> loadString?.invoke(scopedKey)?.toIntOrNull()
        SiftSyncedSettings.Kind.CHOICE -> loadString?.invoke(scopedKey)
    }

    private fun keep(key: String, value: Boolean) {
        save?.invoke(ProfileScopedKey.of(key), value)
        if (key in syncedKeys.values) LiveTvPreferences.platformSettingsChanged()
    }

    private fun keep(key: String, value: String) {
        saveString?.invoke(ProfileScopedKey.of(key), value)
        if (key in syncedKeys.values) LiveTvPreferences.platformSettingsChanged()
    }

    fun ensureLoaded() {
        val profileId = ProfileRepository.activeProfileId
        if (loadedProfileId == profileId) return
        _removeProfanity.value = stored(REMOVE_PROFANITY_KEY) ?: true
        _muteSwears.value = stored(MUTE_SWEARS_KEY) ?: true
        _listenToAudio.value = stored(LISTEN_TO_AUDIO_KEY) ?: true
        _listenToEverything.value = stored(LISTEN_TO_EVERYTHING_KEY) ?: true
        _expectSwears.value = stored(EXPECT_SWEARS_KEY) ?: true
        _noisySceneWholeLine.value = stored(NOISY_WHOLE_LINE_KEY) ?: false
        _headStart.value = stored(HEAD_START_KEY) ?: true
        _disableProfanityForAnime.value = stored(DISABLE_PROFANITY_FOR_ANIME_KEY) ?: true
        _dubtitles.value = stored(DUBTITLES_KEY) ?: true
        _dubtitlesAnimeOnly.value = stored(DUBTITLES_ANIME_ONLY_KEY) ?: true
        _dubtitleAutoSwitch.value = stored(DUBTITLE_AUTO_SWITCH_KEY) ?: true
        _aiLiveCaptionsEnabled.value = stored(AI_LIVE_CAPTIONS_KEY) ?: true
        _shareAiDubtitles.value = stored(SHARE_AI_DUBTITLES_KEY) ?: true
        _aiProofreader.value = stored(AI_PROOFREADER_KEY) ?: true
        _preferDubSources.value = stored(PREFER_DUB_SOURCES_KEY) ?: false
        _sinkForeignAudioSources.value = stored(SINK_FOREIGN_AUDIO_SOURCES_KEY) ?: true
        _floatSiftSubtitlesToTop.value = stored(FLOAT_SIFT_SUBTITLES_KEY) ?: true
        _animeArcSeasons.value = stored(ANIME_ARC_SEASONS_KEY) ?: true
        _smartSearchEnabled.value = stored(SMART_SEARCH_ENABLED_KEY) ?: true
        _lastUsed.value = stored(LAST_USED_KEY) ?: true
        _subtitlesPerAddon.value = storedText(SUBTITLES_PER_ADDON_KEY)?.toIntOrNull()?.coerceIn(0, 50) ?: 0
        _showPresumedIncorrectSubtitles.value = stored(SHOW_PRESUMED_INCORRECT_SUBS_KEY) ?: false
        _parallelConnectionsEnabled.value = stored(PARALLEL_CONNECTIONS_ENABLED_KEY) ?: true
        _parallelConnectionCount.value = storedText(PARALLEL_CONNECTION_COUNT_KEY)?.toIntOrNull()?.coerceIn(2, 12) ?: 4
        _parallelChunkSizeKb.value = storedText(PARALLEL_CHUNK_SIZE_KB_KEY)?.toIntOrNull()?.coerceIn(512, 16384) ?: 16384
        _mpvCacheEnabled.value = stored(MPV_CACHE_ENABLED_KEY) ?: true
        _mpvDemuxerMaxBytesMb.value = storedText(MPV_DEMUXER_MAX_BYTES_MB_KEY)?.toIntOrNull()?.coerceIn(32, 512) ?: 160
        _mpvDemuxerMaxBackBytesMb.value = storedText(MPV_DEMUXER_MAX_BACK_BYTES_MB_KEY)?.toIntOrNull()?.coerceIn(16, 256) ?: 80
        _mpvReadaheadSecs.value = storedText(MPV_READAHEAD_SECS_KEY)?.toIntOrNull()?.coerceIn(10, 300) ?: 80
        _sceneSkipEnabled.value = stored(SCENE_SKIP_ENABLED_KEY) ?: true
        _sceneSkipDisableOnAnime.value = stored(SCENE_SKIP_DISABLE_ON_ANIME_KEY) ?: true
        _sceneSkipAction.value = storedText(SCENE_SKIP_ACTION_KEY)
            ?.takeIf { it in setOf("prompt", "auto_skip", "hide_mute") } ?: "prompt"
        _sceneSkipSubtitleClues.value = stored(SCENE_SKIP_SUBTITLE_CLUES_KEY) ?: false
        _sceneSkipCommunity.value = stored(SCENE_SKIP_COMMUNITY_KEY) ?: true
        _sceneSkipAiSummary.value = stored(SCENE_SKIP_AI_SUMMARY_KEY) ?: true
        _sceneSkipVisualExperimental.value = stored(SCENE_SKIP_VISUAL_EXPERIMENTAL_KEY) ?: false
        _showFinishTime.value = stored(SHOW_FINISH_TIME_KEY) ?: true
        _deadLinkSkip.value = stored(DEAD_LINK_SKIP_KEY) ?: true
        _seekThumbnails.value = stored(SEEK_THUMBNAILS_KEY) ?: true
        loadedProfileId = profileId
        publishSnapshot()
    }

    fun setRemoveProfanity(enabled: Boolean) = update(_removeProfanity, REMOVE_PROFANITY_KEY, enabled)
    fun setMuteSwears(enabled: Boolean) = update(_muteSwears, MUTE_SWEARS_KEY, enabled)
    fun setListenToAudio(enabled: Boolean) = update(_listenToAudio, LISTEN_TO_AUDIO_KEY, enabled)
    fun setListenToEverything(enabled: Boolean) = update(_listenToEverything, LISTEN_TO_EVERYTHING_KEY, enabled)
    fun setExpectSwears(enabled: Boolean) = update(_expectSwears, EXPECT_SWEARS_KEY, enabled)
    fun setNoisySceneWholeLine(enabled: Boolean) = update(_noisySceneWholeLine, NOISY_WHOLE_LINE_KEY, enabled)
    fun setHeadStart(enabled: Boolean) = update(_headStart, HEAD_START_KEY, enabled)
    fun setDisableProfanityForAnime(enabled: Boolean) = update(_disableProfanityForAnime, DISABLE_PROFANITY_FOR_ANIME_KEY, enabled)
    fun setDubtitles(enabled: Boolean) = update(_dubtitles, DUBTITLES_KEY, enabled)
    fun setDubtitlesAnimeOnly(enabled: Boolean) = update(_dubtitlesAnimeOnly, DUBTITLES_ANIME_ONLY_KEY, enabled)
    fun setDubtitleAutoSwitch(enabled: Boolean) = update(_dubtitleAutoSwitch, DUBTITLE_AUTO_SWITCH_KEY, enabled)
    fun setAiLiveCaptionsEnabled(enabled: Boolean) = update(_aiLiveCaptionsEnabled, AI_LIVE_CAPTIONS_KEY, enabled)
    fun setShareAiDubtitles(enabled: Boolean) = update(_shareAiDubtitles, SHARE_AI_DUBTITLES_KEY, enabled)
    fun setAiProofreader(enabled: Boolean) = update(_aiProofreader, AI_PROOFREADER_KEY, enabled)
    fun setPreferDubSources(enabled: Boolean) = update(_preferDubSources, PREFER_DUB_SOURCES_KEY, enabled)
    fun setSinkForeignAudioSources(enabled: Boolean) = update(_sinkForeignAudioSources, SINK_FOREIGN_AUDIO_SOURCES_KEY, enabled)
    fun setFloatSiftSubtitlesToTop(enabled: Boolean) = update(_floatSiftSubtitlesToTop, FLOAT_SIFT_SUBTITLES_KEY, enabled)
    fun setAnimeArcSeasons(enabled: Boolean) = update(_animeArcSeasons, ANIME_ARC_SEASONS_KEY, enabled)
    fun setSmartSearchEnabled(enabled: Boolean) = update(_smartSearchEnabled, SMART_SEARCH_ENABLED_KEY, enabled)
    fun setLastUsed(enabled: Boolean) = update(_lastUsed, LAST_USED_KEY, enabled)
    fun setShowPresumedIncorrectSubtitles(enabled: Boolean) = update(_showPresumedIncorrectSubtitles, SHOW_PRESUMED_INCORRECT_SUBS_KEY, enabled)
    fun setParallelConnectionsEnabled(enabled: Boolean) = update(_parallelConnectionsEnabled, PARALLEL_CONNECTIONS_ENABLED_KEY, enabled)
    fun setMpvCacheEnabled(enabled: Boolean) = update(_mpvCacheEnabled, MPV_CACHE_ENABLED_KEY, enabled)

    fun setParallelConnectionCount(count: Int) = updateInt(_parallelConnectionCount, PARALLEL_CONNECTION_COUNT_KEY, count.coerceIn(2, 12))
    fun setParallelChunkSizeKb(kb: Int) = updateInt(_parallelChunkSizeKb, PARALLEL_CHUNK_SIZE_KB_KEY, kb.coerceIn(512, 16384))
    fun setMpvDemuxerMaxBytesMb(mb: Int) = updateInt(_mpvDemuxerMaxBytesMb, MPV_DEMUXER_MAX_BYTES_MB_KEY, mb.coerceIn(32, 512))
    fun setMpvDemuxerMaxBackBytesMb(mb: Int) = updateInt(_mpvDemuxerMaxBackBytesMb, MPV_DEMUXER_MAX_BACK_BYTES_MB_KEY, mb.coerceIn(16, 256))
    fun setMpvReadaheadSecs(secs: Int) = updateInt(_mpvReadaheadSecs, MPV_READAHEAD_SECS_KEY, secs.coerceIn(10, 300))
    fun setSceneSkipEnabled(enabled: Boolean) = update(_sceneSkipEnabled, SCENE_SKIP_ENABLED_KEY, enabled)
    fun setSceneSkipDisableOnAnime(enabled: Boolean) = update(_sceneSkipDisableOnAnime, SCENE_SKIP_DISABLE_ON_ANIME_KEY, enabled)
    fun setSceneSkipSubtitleClues(enabled: Boolean) = update(_sceneSkipSubtitleClues, SCENE_SKIP_SUBTITLE_CLUES_KEY, enabled)
    fun setSceneSkipCommunity(enabled: Boolean) = update(_sceneSkipCommunity, SCENE_SKIP_COMMUNITY_KEY, enabled)
    fun setSceneSkipAiSummary(enabled: Boolean) = update(_sceneSkipAiSummary, SCENE_SKIP_AI_SUMMARY_KEY, enabled)
    fun setSceneSkipVisualExperimental(enabled: Boolean) = update(_sceneSkipVisualExperimental, SCENE_SKIP_VISUAL_EXPERIMENTAL_KEY, enabled)
    fun setShowFinishTime(enabled: Boolean) = update(_showFinishTime, SHOW_FINISH_TIME_KEY, enabled)
    fun setDeadLinkSkip(enabled: Boolean) = update(_deadLinkSkip, DEAD_LINK_SKIP_KEY, enabled)
    fun setSeekThumbnails(enabled: Boolean) = update(_seekThumbnails, SEEK_THUMBNAILS_KEY, enabled)
    fun setSceneSkipAction(action: String) {
        val valid = action.takeIf { it in setOf("prompt", "auto_skip", "hide_mute") } ?: "prompt"
        ensureLoaded()
        if (_sceneSkipAction.value == valid) return
        _sceneSkipAction.value = valid
        keep(SCENE_SKIP_ACTION_KEY, valid)
        publishSnapshot()
    }

    fun resetBufferAndNetworkDefaults() {
        setMpvCacheEnabled(true)
        setMpvDemuxerMaxBytesMb(160)
        setMpvDemuxerMaxBackBytesMb(80)
        setMpvReadaheadSecs(80)
        setParallelConnectionsEnabled(true)
        setParallelConnectionCount(4)
        setParallelChunkSizeKb(16384)
    }

    fun setSubtitlesPerAddon(limit: Int) = updateInt(_subtitlesPerAddon, SUBTITLES_PER_ADDON_KEY, limit.coerceIn(0, 50))

    private fun updateInt(state: MutableStateFlow<Int>, key: String, value: Int) {
        ensureLoaded()
        if (state.value == value) return
        state.value = value
        keep(key, value.toString())
        publishSnapshot()
    }

    fun applyRecommendedSettings() {
        setRemoveProfanity(true)
        setMuteSwears(true)
        setListenToAudio(true)
        setListenToEverything(true)
        setExpectSwears(true)
        setNoisySceneWholeLine(false)
        setHeadStart(true)
        setDisableProfanityForAnime(true)
        setDubtitles(true)
        setDubtitlesAnimeOnly(true)
        setDubtitleAutoSwitch(true)
        setAiLiveCaptionsEnabled(true)
        setShareAiDubtitles(true)
        setAiProofreader(true)
        setSceneSkipEnabled(true)
        setSceneSkipDisableOnAnime(true)
        setSceneSkipSubtitleClues(false)
        setSceneSkipCommunity(true)
        setSceneSkipAiSummary(true)
        setSceneSkipVisualExperimental(false)
        setPreferDubSources(false)
        setSinkForeignAudioSources(true)
        setFloatSiftSubtitlesToTop(true)
        setAnimeArcSeasons(true)
        setSmartSearchEnabled(true)
        setLastUsed(true)
        setSubtitlesPerAddon(0)
        setShowPresumedIncorrectSubtitles(false)
        setParallelConnectionsEnabled(true)
        setParallelConnectionCount(4)
        setParallelChunkSizeKb(16384)
        setMpvCacheEnabled(true)
        setMpvDemuxerMaxBytesMb(160)
        setMpvDemuxerMaxBackBytesMb(80)
        setMpvReadaheadSecs(80)
    }

    private fun update(state: MutableStateFlow<Boolean>, key: String, enabled: Boolean) {
        ensureLoaded()
        if (state.value == enabled) return
        state.value = enabled
        keep(key, enabled)
        publishSnapshot()
    }

    private fun publishSnapshot() {
        _settings.value = SiftSettingsSnapshot(
            removeProfanity = _removeProfanity.value,
            muteSwears = _muteSwears.value,
            listenToAudio = _listenToAudio.value,
            listenToEverything = _listenToEverything.value,
            expectSwears = _expectSwears.value,
            noisySceneWholeLine = _noisySceneWholeLine.value,
            headStart = _headStart.value,
            disableProfanityForAnime = _disableProfanityForAnime.value,
            dubtitles = _dubtitles.value,
            dubtitlesAnimeOnly = _dubtitlesAnimeOnly.value,
            dubtitleAutoSwitch = _dubtitleAutoSwitch.value,
            aiLiveCaptionsEnabled = _aiLiveCaptionsEnabled.value,
            shareAiDubtitles = _shareAiDubtitles.value,
            aiProofreader = _aiProofreader.value,
            preferDubSources = _preferDubSources.value,
            sinkForeignAudioSources = _sinkForeignAudioSources.value,
            floatSiftSubtitlesToTop = _floatSiftSubtitlesToTop.value,
            animeArcSeasons = _animeArcSeasons.value,
            smartSearchEnabled = _smartSearchEnabled.value,
            lastUsed = _lastUsed.value,
            subtitlesPerAddon = _subtitlesPerAddon.value,
            showPresumedIncorrectSubtitles = _showPresumedIncorrectSubtitles.value,
            parallelConnectionsEnabled = _parallelConnectionsEnabled.value,
            parallelConnectionCount = _parallelConnectionCount.value,
            parallelChunkSizeKb = _parallelChunkSizeKb.value,
            mpvCacheEnabled = _mpvCacheEnabled.value,
            mpvDemuxerMaxBytesMb = _mpvDemuxerMaxBytesMb.value,
            mpvDemuxerMaxBackBytesMb = _mpvDemuxerMaxBackBytesMb.value,
            mpvReadaheadSecs = _mpvReadaheadSecs.value,
            sceneSkipEnabled = _sceneSkipEnabled.value,
            sceneSkipDisableOnAnime = _sceneSkipDisableOnAnime.value,
            sceneSkipAction = _sceneSkipAction.value,
            sceneSkipSubtitleClues = _sceneSkipSubtitleClues.value,
            sceneSkipCommunity = _sceneSkipCommunity.value,
            sceneSkipAiSummary = _sceneSkipAiSummary.value,
            sceneSkipVisualExperimental = _sceneSkipVisualExperimental.value,
            showFinishTime = _showFinishTime.value,
            deadLinkSkip = _deadLinkSkip.value,
            seekThumbnails = _seekThumbnails.value,
        )
    }

    fun matcher(): ProfanityMatcher = ProfanityMatcher.standard()
}
