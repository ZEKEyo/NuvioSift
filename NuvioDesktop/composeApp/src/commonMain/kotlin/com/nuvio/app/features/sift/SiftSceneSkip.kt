package com.nuvio.app.features.sift

import com.nuvio.app.core.network.createApiHttpClient
import com.nuvio.app.features.sift.dubtitle.SiftAiProofreader
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class SceneSkipCategory(val id: String, val label: String) {
    NUDITY("nudity", "Nudity"),
    SEX("sex", "Adult scene"),
    INTIMATE("intimate", "Intimate scene");

    companion object {
        fun fromId(raw: String?): SceneSkipCategory = when (raw?.trim()?.lowercase()) {
            "nudity", "nude", "bare", "buttocks", "breasts", "frontal" -> NUDITY
            "intimate", "suggestive", "sensual", "kissing" -> INTIMATE
            else -> SEX
        }
    }
}

enum class SceneSkipSource(val id: String, val label: String, val priority: Int) {
    USER("user", "Your Skip Cache", 5),
    COMMUNITY("community", "Nuvio Community", 4),
    ONLINE_DB("online_db", "Online Scene DB", 3),
    SUBTITLE_CLUE("subtitle", "Subtitle Clues", 2),
    VISUAL("visual", "PC AI Visual", 1);

    companion object {
        fun fromId(raw: String?): SceneSkipSource = when (raw?.trim()?.lowercase()) {
            "user" -> USER
            "community" -> COMMUNITY
            "online_db", "online", "mcf", "videoskip", "imported" -> ONLINE_DB
            "visual", "ai", "nudenet" -> VISUAL
            else -> SUBTITLE_CLUE
        }
    }
}

@Serializable
data class SceneSkipSourceBreakdown(
    val userCount: Int = 0,
    val communityCount: Int = 0,
    val onlineDbCount: Int = 0,
    val subtitleCount: Int = 0,
    val visualCount: Int = 0,
) {
    val total: Int get() = userCount + communityCount + onlineDbCount + subtitleCount + visualCount
    fun summaryText(): String = buildList {
        if (userCount > 0) add("$userCount Yours")
        if (communityCount > 0) add("$communityCount Community")
        if (onlineDbCount > 0) add("$onlineDbCount Online DB")
        if (subtitleCount > 0) add("$subtitleCount Sub Clues")
        if (visualCount > 0) add("$visualCount AI Visual")
    }.joinToString(" · ")
}

enum class SceneSkipAction(val id: String, val label: String) {
    PROMPT("prompt", "Ask to skip"),
    AUTO_SKIP("auto_skip", "Auto-skip"),
    HIDE_MUTE("hide_mute", "Hide screen & mute");

    companion object {
        fun fromId(raw: String?): SceneSkipAction = entries.firstOrNull { it.id == raw } ?: PROMPT
    }
}

@Serializable
data class SceneSkipSegment(
    val id: String,
    val startMs: Long,
    val endMs: Long,
    val category: String = SceneSkipCategory.SEX.id,
    val source: String = SceneSkipSource.SUBTITLE_CLUE.id,
    val confidence: Float = 1f,
    val note: String? = null,
    val votes: Int = 1,
) {
    val categoryEnum: SceneSkipCategory get() = SceneSkipCategory.fromId(category)
    val sourceEnum: SceneSkipSource get() = SceneSkipSource.fromId(source)
    val durationSec: Int get() = ((endMs - startMs).coerceAtLeast(0L) / 1_000L).toInt()
}

data class SkippedSceneSummary(
    val segment: SceneSkipSegment,
    val missedDialogue: List<String>,
    val aiSummary: String? = null,
    val shownAtPositionMs: Long = 0L,
)

data class SceneSkipUiState(
    val enabled: Boolean = false,
    val upcomingPrompt: SceneSkipSegment? = null,
    val hiddenScene: SceneSkipSegment? = null,
    val activeMissedDialogue: List<String> = emptyList(),
    val activeAiSummary: String? = null,
    val activeAiSummaryPending: Boolean = false,
    val skippedSummaryCard: SkippedSceneSummary? = null,
    val pendingAutoSeekMs: Long? = null,
    val muteAudio: Boolean = false,
    val flaggingStartMs: Long? = null,
    val segmentCount: Int = 0,
    val sourceBreakdown: SceneSkipSourceBreakdown = SceneSkipSourceBreakdown(),
    val positionMs: Long = 0L,
)

/**
 * Nuvio Sift Flagship #3 — Adult Content Filter / Scene Skipping Engine.
 *
 * Layered, zero-cost-at-scale detection:
 * 1. Community & user skip lists (MovieContentFilter / VideoSkip parser + `sift-nuvio.vercel.app/scenes` hub)
 * 2. Subtitle & SDH clue clustering with combat/injury false-positive filtering
 * 3. In-player "Flag this scene" / "Flag last 30s" saved locally & shared to hub
 * 4. Optional experimental on-device visual nudity look-ahead detections (iPhone)
 */
object SiftSceneSkip {
    private const val HUB_ENDPOINT = "https://sift-nuvio.vercel.app/scenes"
    private const val STORE_KEY = "sift_scene_skip_user_v1"
    private const val MAX_STORED_TITLES = 60
    private const val LEAD_IN_PROMPT_MS = 12_000L
    private const val PRE_TRIGGER_AUTO_SKIP_MS = 2_500L
    private const val PRE_TRIGGER_HIDE_MS = 2_000L
    private const val POST_HIDE_PAD_MS = 1_500L
    private const val AUTO_SKIP_PAD_MS = 500L
    // Scenes closer than this are joined into one skip. Kept short so two separate scenes never
    // become one long skip (it used to be 90 s, which hid whole stretches of story).
    private const val SCENE_COALESCE_GAP_MS = 20_000L
    // The visual detector checks sampled frames, so one scene shows up as separate hits with gaps.
    // Its own hits join across a wider gap (two Wolf of Wall Street hits of one scene sit 22 s apart).
    private const val VISUAL_HIT_GAP_MS = 60_000L
    private const val REARM_MARGIN_MS = 1_000L
    private const val SUMMARY_SHOW_WINDOW_MS = 12_000L

    @Serializable
    private data class LocalStoreBlob(
        val titles: Map<String, List<SceneSkipSegment>> = emptyMap(),
    )

    @Serializable
    private data class CommunityGetResponse(
        val contentKey: String = "",
        val segments: List<SceneSkipSegment> = emptyList(),
    )

    @Serializable
    private data class CommunityPostPayload(
        val contentKey: String,
        val startMs: Long,
        val endMs: Long,
        val category: String,
        val note: String? = null,
    )

    private val lock = SynchronizedObject()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val http by lazy { createApiHttpClient() }
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var storeLoaded = false
    private val userStore = LinkedHashMap<String, List<SceneSkipSegment>>()
    private val communityCache = HashMap<String, List<SceneSkipSegment>>()
    private val fetchedKeys = HashSet<String>()

    private var activeContentKey: String? = null
    private var subtitleCues: List<CleanCue> = emptyList()
    private var subtitleSegments: List<SceneSkipSegment> = emptyList()
    private var communitySegments: List<SceneSkipSegment> = emptyList()
    private var userSegments: List<SceneSkipSegment> = emptyList()
    private var visualSegments: List<SceneSkipSegment> = emptyList()
    private var mergedSegments: List<SceneSkipSegment> = emptyList()

    private val dismissedIds = HashSet<String>()
    private val forcedHideIds = HashSet<String>()
    private val autoSkippedEndMs = HashMap<String, Long>()
    private val aiSummaryCache = HashMap<String, String>()
    private val aiSummaryInFlight = HashSet<String>()
    private val aiSummaryAttempted = HashSet<String>()
    private var flaggingStartMs: Long? = null
    private var activeSkippedCard: SkippedSceneSummary? = null
    private var pendingAutoSeek: Long? = null

    private val _state = MutableStateFlow(SceneSkipUiState())
    val state: StateFlow<SceneSkipUiState> = _state.asStateFlow()

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private val _visualScanStatus = MutableStateFlow("")
    val visualScanStatus: StateFlow<String> = _visualScanStatus.asStateFlow()

    private val _visualScanActive = MutableStateFlow(false)
    val visualScanActive: StateFlow<Boolean> = _visualScanActive.asStateFlow()

    fun updateVisualScanStatus(status: String, active: Boolean) {
        _visualScanStatus.value = status
        _visualScanActive.value = active
    }

    fun sourceBreakdownSnapshot(): SceneSkipSourceBreakdown = synchronized(lock) {
        computeBreakdownLocked()
    }

    private fun computeBreakdownLocked(): SceneSkipSourceBreakdown {
        var u = 0; var c = 0; var o = 0; var s = 0; var v = 0
        for (seg in mergedSegments) {
            when (seg.sourceEnum) {
                SceneSkipSource.USER -> u++
                SceneSkipSource.COMMUNITY -> c++
                SceneSkipSource.ONLINE_DB -> o++
                SceneSkipSource.SUBTITLE_CLUE -> s++
                SceneSkipSource.VISUAL -> v++
            }
        }
        return SceneSkipSourceBreakdown(u, c, o, s, v)
    }

    /** Starts or switches to a new movie/episode session. */
    fun prepareForContent(contentKey: String?, fetchCommunity: Boolean) {
        val normalized = contentKey?.trim()?.takeIf { it.isNotBlank() }
        var shouldFetch = false
        synchronized(lock) {
            if (activeContentKey == normalized && normalized != null) {
                if (fetchCommunity && normalized !in fetchedKeys) {
                    fetchedKeys.add(normalized)
                    shouldFetch = true
                }
            } else {
                activeContentKey = normalized
                subtitleCues = emptyList()
                subtitleSegments = emptyList()
                visualSegments = emptyList()
                dismissedIds.clear()
                forcedHideIds.clear()
                autoSkippedEndMs.clear()
                aiSummaryCache.clear()
                aiSummaryInFlight.clear()
                aiSummaryAttempted.clear()
                flaggingStartMs = null
                activeSkippedCard = null
                pendingAutoSeek = null
                ensureStoreLoadedLocked()
                userSegments = normalized?.let { userStore[it] }.orEmpty()
                communitySegments = normalized?.let { communityCache[it] }.orEmpty()
                rebuildMergedLocked()
                if (fetchCommunity && normalized != null && normalized !in fetchedKeys) {
                    fetchedKeys.add(normalized)
                    shouldFetch = true
                }
            }
        }
        _state.value = SceneSkipUiState(
            enabled = SiftPreferencesRepository.settings.value.sceneSkipEnabled,
            segmentCount = synchronized(lock) { mergedSegments.size },
        )
        if (shouldFetch && normalized != null) {
            fetchCommunityScenesAsync(normalized)
        }
    }

    /** Feeds loaded subtitles for Layer 2 SDH/clue detection + Missed Dialogue / AI summaries. */
    fun setSubtitleCues(cues: List<CleanCue>, detectClues: Boolean) {
        val detected = if (detectClues) detectFromSubtitles(cues) else emptyList()
        synchronized(lock) {
            subtitleCues = cues
            subtitleSegments = detected
            rebuildMergedLocked()
        }
        if (detected.isNotEmpty()) {
            SiftDiagnostics.record("SceneSkip", "subtitle clues flagged ${detected.size} scene(s)")
        }
    }

    /** Adds an on-device visual detection (PC NudeNet ONNX or iOS Visual Scanner). */
    fun addVisualDetection(
        startMs: Long,
        endMs: Long,
        confidence: Float,
        category: SceneSkipCategory = SceneSkipCategory.NUDITY,
        note: String = "AI visual detector",
    ) {
        if (endMs - startMs < 1_000L || confidence < 0.40f) return
        val seg = SceneSkipSegment(
            id = "vis_${startMs / 1000}_${endMs / 1000}",
            startMs = (startMs - 6_000L).coerceAtLeast(0L),
            endMs = endMs + 5_000L,
            category = category.id,
            source = SceneSkipSource.VISUAL.id,
            confidence = confidence.coerceIn(0f, 1f),
            note = note,
        )
        synchronized(lock) {
            visualSegments = mergeSegments(visualSegments + seg, VISUAL_HIT_GAP_MS)
            rebuildMergedLocked()
        }
        _revision.value = _revision.value + 1
        _state.value = _state.value.copy(
            segmentCount = synchronized(lock) { mergedSegments.size },
            sourceBreakdown = sourceBreakdownSnapshot(),
        )
        SiftDiagnostics.record("SceneSkip", "AI visual detector flagged ${formatClock(seg.startMs)}–${formatClock(seg.endMs)} (conf=${(confidence * 100).toInt()}%)")
    }

    /**
     * Syncs all active user + AI-detected scene skips for the current title to:
     * 1. Nuvio Sift Community Hub (`sift-nuvio.vercel.app/scenes`) so Phone & TV auto-fetch them.
     * 2. Optional LAN Android TV Companion Server (`http://<lanTvIp>:8787/scenes`) for instant local push.
     */
    suspend fun syncActiveScenesToHubAndLan(
        lanTvIp: String? = null,
        uploadToHub: Boolean = true,
    ): Pair<Int, Boolean> {
        val (key, toSync) = synchronized(lock) {
            val k = activeContentKey ?: return 0 to false
            val segs = mergedSegments.filter {
                it.sourceEnum == SceneSkipSource.USER ||
                    it.sourceEnum == SceneSkipSource.VISUAL ||
                    it.sourceEnum == SceneSkipSource.ONLINE_DB
            }
            k to segs
        }
        if (toSync.isEmpty()) return 0 to false
        var hubUploaded = 0
        if (uploadToHub) {
            for (seg in toSync) {
                val ok = runCatching {
                    val payload = CommunityPostPayload(
                        contentKey = key,
                        startMs = seg.startMs,
                        endMs = seg.endMs,
                        category = seg.category,
                        note = seg.note,
                    )
                    val resp = http.post(HUB_ENDPOINT) {
                        contentType(ContentType.Application.Json)
                        setBody(json.encodeToString(payload))
                    }
                    resp.status.value in 200..299
                }.getOrDefault(false)
                if (ok) hubUploaded++
            }
        }
        val cleanIp = lanTvIp?.trim()?.removePrefix("http://")?.removePrefix("https://")?.substringBefore('/')?.takeIf { it.isNotBlank() }
        var lanOk = false
        if (cleanIp != null) {
            val hostPort = if (':' in cleanIp) cleanIp else "$cleanIp:8787"
            lanOk = runCatching {
                val body = json.encodeToString(CommunityGetResponse(contentKey = key, segments = toSync))
                val resp = http.post("http://$hostPort/scenes") {
                    contentType(ContentType.Application.Json)
                    setBody(body)
                }
                resp.status.value in 200..299
            }.getOrDefault(false)
        }
        SiftDiagnostics.record("SceneSkip", "synced $hubUploaded/${toSync.size} scene(s) to hub, lanTv=$lanOk ($key)")
        return hubUploaded to lanOk
    }

    /** Imports MovieContentFilter / VideoSkip / JSON skip text into the current title's segments. */
    fun importSkipText(raw: String): Int {
        val parsed = parseSkipFile(raw)
        if (parsed.isEmpty()) return 0
        synchronized(lock) {
            val key = activeContentKey
            userSegments = mergeSegments(userSegments + parsed)
            if (key != null) {
                ensureStoreLoadedLocked()
                userStore[key] = userSegments
                saveStoreLocked()
            }
            rebuildMergedLocked()
        }
        return parsed.size
    }

    /** Begins live in-player scene flagging at [posMs]. */
    fun beginFlagging(posMs: Long) {
        synchronized(lock) {
            flaggingStartMs = posMs.coerceAtLeast(0L)
        }
        _state.value = _state.value.copy(flaggingStartMs = posMs.coerceAtLeast(0L))
    }

    /** Saves a confirmed manual, scrubber, or live-flagged segment (also supports editing an existing [replaceId]). */
    fun flagRange(
        startMs: Long,
        endMs: Long,
        category: SceneSkipCategory = SceneSkipCategory.NUDITY,
        note: String? = null,
        shareToCommunity: Boolean = SiftPreferencesRepository.settings.value.sceneSkipCommunity,
        replaceId: String? = null,
    ): SceneSkipSegment {
        val sMs = min(startMs, endMs).coerceAtLeast(0L)
        val eMs = max(startMs, endMs).coerceAtLeast(sMs + 3_000L)
        synchronized(lock) {
            flaggingStartMs = null
            if (replaceId != null) {
                userSegments = userSegments.filterNot { it.id == replaceId }
                dismissedIds.remove(replaceId)
                autoSkippedEndMs.remove(replaceId)
                forcedHideIds.remove(replaceId)
            }
        }
        _state.value = _state.value.copy(flaggingStartMs = null)
        return saveUserSegment(sMs, eMs, category, shareToCommunity, note = note?.takeIf { it.isNotBlank() })
    }

    /** Returns the currently loaded title's active content key. */
    fun currentContentKey(): String? = synchronized(lock) { activeContentKey }

    /** Returns all segments flagged for the currently playing title (user + community + clues). */
    fun activeSegmentsSnapshot(): List<SceneSkipSegment> = synchronized(lock) { mergedSegments.toList() }

    /** Returns all locally saved user-flagged scenes grouped by contentKey (for Settings & Player manager). */
    fun allSavedUserSegments(): Map<String, List<SceneSkipSegment>> = synchronized(lock) {
        ensureStoreLoadedLocked()
        userStore.mapValues { (_, list) -> list.sortedBy { it.startMs } }
    }

    /** Deletes a locally flagged scene by [contentKey] and [segmentId]. */
    fun deleteUserSegment(contentKey: String, segmentId: String): Boolean {
        val removed = synchronized(lock) {
            ensureStoreLoadedLocked()
            val list = userStore[contentKey] ?: return@synchronized false
            val next = list.filterNot { it.id == segmentId }
            if (next.size == list.size) return@synchronized false
            if (next.isEmpty()) userStore.remove(contentKey) else userStore[contentKey] = next
            saveStoreLocked()
            if (activeContentKey == contentKey) {
                userSegments = next
                rebuildMergedLocked()
            }
            true
        }
        if (removed) {
            _revision.value = _revision.value + 1
            _state.value = _state.value.copy(segmentCount = synchronized(lock) { mergedSegments.size })
        }
        return removed
    }

    /** Updates an existing locally flagged scene's timestamps, category, or note. */
    fun updateUserSegment(
        contentKey: String,
        segmentId: String,
        startMs: Long,
        endMs: Long,
        category: SceneSkipCategory,
        note: String? = null,
    ): Boolean {
        val sMs = min(startMs, endMs).coerceAtLeast(0L)
        val eMs = max(startMs, endMs).coerceAtLeast(sMs + 3_000L)
        val updated = synchronized(lock) {
            ensureStoreLoadedLocked()
            val list = userStore[contentKey] ?: return@synchronized false
            val idx = list.indexOfFirst { it.id == segmentId }
            if (idx < 0) return@synchronized false
            val replacement = list[idx].copy(
                startMs = sMs,
                endMs = eMs,
                category = category.id,
                note = note?.takeIf { it.isNotBlank() } ?: list[idx].note,
            )
            val next = mergeSegments(list.filterIndexed { i, _ -> i != idx } + replacement)
            userStore[contentKey] = next
            saveStoreLocked()
            if (activeContentKey == contentKey) {
                userSegments = next
                rebuildMergedLocked()
            }
            true
        }
        if (updated) {
            _revision.value = _revision.value + 1
            _state.value = _state.value.copy(segmentCount = synchronized(lock) { mergedSegments.size })
        }
        return updated
    }

    /** Parses `HH:MM:SS`, `MM:SS`, or raw seconds (`SS`) into milliseconds, or null if invalid. */
    fun parseClockMs(raw: String): Long? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val parts = trimmed.split(':').map { it.trim() }
        return when (parts.size) {
            1 -> parts[0].toLongOrNull()?.takeIf { it >= 0L }?.times(1_000L)
            2 -> {
                val m = parts[0].toLongOrNull() ?: return null
                val s = parts[1].toLongOrNull() ?: return null
                if (m < 0L || s !in 0L..59L) null else (m * 60L + s) * 1_000L
            }
            3 -> {
                val h = parts[0].toLongOrNull() ?: return null
                val m = parts[1].toLongOrNull() ?: return null
                val s = parts[2].toLongOrNull() ?: return null
                if (h < 0L || m !in 0L..59L || s !in 0L..59L) null else (h * 3600L + m * 60L + s) * 1_000L
            }
            else -> null
        }
    }

    /** Finishes live flagging at [endMs], persists locally, and optionally uploads to community hub. */
    fun finishFlagging(
        endMs: Long,
        category: SceneSkipCategory = SceneSkipCategory.SEX,
        shareToCommunity: Boolean = SiftPreferencesRepository.settings.value.sceneSkipCommunity,
    ): SceneSkipSegment? {
        val start = synchronized(lock) {
            val s = flaggingStartMs
            flaggingStartMs = null
            s
        } ?: return null
        val sMs = min(start, endMs).coerceAtLeast(0L)
        val eMs = max(start, endMs).coerceAtLeast(sMs + 5_000L)
        return saveUserSegment(sMs, eMs, category, shareToCommunity)
    }

    /** 1-tap "Flag last 30s" for when an unexpected scene just passed or is happening now. */
    fun flagLast30Seconds(
        posMs: Long,
        category: SceneSkipCategory = SceneSkipCategory.SEX,
        shareToCommunity: Boolean = SiftPreferencesRepository.settings.value.sceneSkipCommunity,
    ): SceneSkipSegment {
        val endMs = posMs.coerceAtLeast(5_000L)
        val startMs = (endMs - 30_000L).coerceAtLeast(0L)
        return saveUserSegment(startMs, endMs, category, shareToCommunity)
    }

    fun cancelFlagging() {
        synchronized(lock) { flaggingStartMs = null }
        _state.value = _state.value.copy(flaggingStartMs = null)
    }

    /** Dismisses a specific flagged segment for this playback session ("Show"). */
    fun dismissSegment(segmentId: String) {
        synchronized(lock) {
            dismissedIds.add(segmentId)
            forcedHideIds.remove(segmentId)
        }
        _state.value = _state.value.copy(
            upcomingPrompt = _state.value.upcomingPrompt?.takeUnless { it.id == segmentId },
            hiddenScene = _state.value.hiddenScene?.takeUnless { it.id == segmentId },
            muteAudio = _state.value.hiddenScene?.let { it.id != segmentId } ?: false,
        )
    }

    /** User chose "Hide" on a prompt: activates dark screen + mute for this segment. */
    fun hideSegment(segmentId: String) {
        synchronized(lock) {
            dismissedIds.remove(segmentId)
            forcedHideIds.add(segmentId)
        }
    }

    /** Records a manual skip and pops the Missed Dialogue / AI Summary card. */
    fun recordManualSkip(segment: SceneSkipSegment, posMs: Long, settings: SiftSettingsSnapshot, censorFn: ((String) -> String)?) {
        val dialogue = extractMissedDialogue(segment, censorFn)
        val aiSummary = synchronized(lock) { aiSummaryCache[segment.id] }
        if (aiSummary == null && settings.sceneSkipAiSummary && dialogue.isNotEmpty()) {
            requestAiSummaryAsync(segment.id, dialogue)
        }
        synchronized(lock) {
            autoSkippedEndMs[segment.id] = segment.endMs
            forcedHideIds.remove(segment.id)
            activeSkippedCard = SkippedSceneSummary(
                segment = segment,
                missedDialogue = dialogue,
                aiSummary = aiSummary,
                shownAtPositionMs = segment.endMs + AUTO_SKIP_PAD_MS,
            )
        }
    }

    fun dismissSummaryCard() {
        synchronized(lock) { activeSkippedCard = null }
        _state.value = _state.value.copy(skippedSummaryCard = null)
    }

    fun consumePendingAutoSeek(): Long? = synchronized(lock) {
        val target = pendingAutoSeek
        pendingAutoSeek = null
        target
    }

    /** Called on every playback tick (~250 ms) to compute active prompts, dark shield, mute, or auto-skip. */
    fun tick(
        posMs: Long,
        settings: SiftSettingsSnapshot,
        censorFn: ((String) -> String)? = null,
        isAnime: Boolean = com.nuvio.app.features.sift.dubtitle.DubtitleStatus.isAnimeContent,
    ): SceneSkipUiState {
        if (!settings.effectiveSceneSkip(isAnime)) {
            val off = SceneSkipUiState(enabled = false, positionMs = posMs)
            _state.value = off
            return off
        }
        val action = SceneSkipAction.fromId(settings.sceneSkipAction)
        var upcoming: SceneSkipSegment? = null
        var hidden: SceneSkipSegment? = null
        var summaryCard: SkippedSceneSummary? = null
        var autoSeekTarget: Long? = null
        var dialogue: List<String> = emptyList()
        var aiSum: String? = null
        var aiSumPending = false
        var flagStart: Long? = null
        var count = 0

        synchronized(lock) {
            flagStart = flaggingStartMs
            count = mergedSegments.size

            // Expire post-skip summary card after 12 s of playback past the skip point (or if user rewound before it).
            activeSkippedCard?.let { card ->
                val elapsed = posMs - card.shownAtPositionMs
                if (elapsed > SUMMARY_SHOW_WINDOW_MS || posMs < card.segment.startMs) {
                    activeSkippedCard = null
                } else {
                    val freshSummary = aiSummaryCache[card.segment.id]
                    if (freshSummary != null && card.aiSummary != freshSummary) {
                        activeSkippedCard = card.copy(aiSummary = freshSummary)
                    }
                }
            }

            // Find active (with early pre-trigger padding so slow-seeking 4K streams NEVER leak frames)
            // or upcoming (within 10 s lead-in) non-dismissed segment.
            // Re-arm auto-skip once the playhead is back before a skipped scene (rewind or replay),
            // so it skips again instead of staying hidden for its whole length.
            if (autoSkippedEndMs.isNotEmpty()) {
                mergedSegments.forEach { seg ->
                    if (seg.id in autoSkippedEndMs && posMs < seg.startMs - PRE_TRIGGER_AUTO_SKIP_MS - REARM_MARGIN_MS) {
                        autoSkippedEndMs.remove(seg.id)
                    }
                }
            }
            val activeSeg = mergedSegments.firstOrNull { seg ->
                if (seg.id in dismissedIds) return@firstOrNull false
                // A scene the viewer chose to hide from a prompt gets the same padding as Hide & mute.
                val hides = seg.id in forcedHideIds || action == SceneSkipAction.HIDE_MUTE
                val earlyPad = when {
                    hides -> PRE_TRIGGER_HIDE_MS
                    action == SceneSkipAction.AUTO_SKIP -> PRE_TRIGGER_AUTO_SKIP_MS
                    else -> 0L
                }
                val latePad = if (hides) POST_HIDE_PAD_MS else 0L
                posMs >= (seg.startMs - earlyPad).coerceAtLeast(0L) && posMs < (seg.endMs + latePad)
            }
            val leadSeg = activeSeg ?: mergedSegments.firstOrNull { seg ->
                seg.id !in dismissedIds && posMs >= (seg.startMs - LEAD_IN_PROMPT_MS) && posMs < seg.startMs
            }

            // Pre-warm AI summary 10 s ahead so it's instant when the scene skips/hides!
            if (leadSeg != null && settings.sceneSkipAiSummary && leadSeg.id !in aiSummaryCache && leadSeg.id !in aiSummaryInFlight && leadSeg.id !in aiSummaryAttempted) {
                val preLines = extractMissedDialogueLocked(leadSeg, censorFn)
                if (preLines.isNotEmpty()) {
                    aiSummaryInFlight.add(leadSeg.id)
                    requestAiSummaryAsync(leadSeg.id, preLines)
                }
            }

            if (activeSeg != null) {
                val forceHide = activeSeg.id in forcedHideIds
                when {
                    forceHide || action == SceneSkipAction.HIDE_MUTE -> {
                        hidden = activeSeg
                        dialogue = extractMissedDialogueLocked(activeSeg, censorFn)
                        aiSum = aiSummaryCache[activeSeg.id]
                        if (aiSum == null && settings.sceneSkipAiSummary && dialogue.isNotEmpty()) {
                            if (activeSeg.id !in aiSummaryInFlight && activeSeg.id !in aiSummaryAttempted) {
                                aiSummaryInFlight.add(activeSeg.id)
                                requestAiSummaryAsync(activeSeg.id, dialogue)
                            }
                            aiSumPending = activeSeg.id in aiSummaryInFlight
                        }
                    }
                    action == SceneSkipAction.AUTO_SKIP -> {
                        val prevSkippedEnd = autoSkippedEndMs[activeSeg.id] ?: -1L
                        if (prevSkippedEnd < activeSeg.endMs - 1_000L) {
                            autoSkippedEndMs[activeSeg.id] = activeSeg.endMs
                            val jumpTo = activeSeg.endMs + AUTO_SKIP_PAD_MS
                            pendingAutoSeek = jumpTo
                            autoSeekTarget = jumpTo
                            val lines = extractMissedDialogueLocked(activeSeg, censorFn)
                            activeSkippedCard = SkippedSceneSummary(
                                segment = activeSeg,
                                missedDialogue = lines,
                                aiSummary = aiSummaryCache[activeSeg.id],
                                shownAtPositionMs = jumpTo,
                            )
                        }
                        // Hold protective shield + mute while mpv finishes seeking past endMs!
                        hidden = activeSeg
                    }
                    else -> {
                        upcoming = activeSeg
                    }
                }
            } else if (leadSeg != null && action != SceneSkipAction.AUTO_SKIP) {
                upcoming = leadSeg
            }

            summaryCard = activeSkippedCard
            if (autoSeekTarget == null) autoSeekTarget = pendingAutoSeek
        }

        val next = SceneSkipUiState(
            enabled = true,
            upcomingPrompt = upcoming,
            hiddenScene = hidden,
            activeMissedDialogue = dialogue,
            activeAiSummary = aiSum,
            activeAiSummaryPending = aiSumPending,
            skippedSummaryCard = summaryCard,
            pendingAutoSeekMs = autoSeekTarget,
            muteAudio = hidden != null,
            flaggingStartMs = flagStart,
            segmentCount = count,
            sourceBreakdown = sourceBreakdownSnapshot(),
            positionMs = posMs,
        )
        _state.value = next
        return next
    }

    /** Clears all locally flagged scenes & caches (for Storage & Cache screen). */
    fun clearAll() {
        synchronized(lock) {
            userStore.clear()
            communityCache.clear()
            fetchedKeys.clear()
            userSegments = emptyList()
            communitySegments = emptyList()
            visualSegments = emptyList()
            // Also end the current session, so the next title (even the same one) starts fresh.
            activeContentKey = null
            subtitleCues = emptyList()
            subtitleSegments = emptyList()
            dismissedIds.clear()
            forcedHideIds.clear()
            autoSkippedEndMs.clear()
            aiSummaryCache.clear()
            aiSummaryInFlight.clear()
            aiSummaryAttempted.clear()
            flaggingStartMs = null
            activeSkippedCard = null
            pendingAutoSeek = null
            rebuildMergedLocked()
            storeLoaded = true
            SiftPreferencesRepository.writeString(STORE_KEY, "")
        }
        _state.value = SceneSkipUiState(enabled = SiftPreferencesRepository.settings.value.sceneSkipEnabled)
        _revision.value = _revision.value + 1
    }

    private fun saveUserSegment(
        startMs: Long,
        endMs: Long,
        category: SceneSkipCategory,
        shareToCommunity: Boolean,
        note: String? = null,
    ): SceneSkipSegment {
        val seg = SceneSkipSegment(
            id = "usr_${startMs / 1000}_${endMs / 1000}",
            startMs = startMs,
            endMs = endMs,
            category = category.id,
            source = SceneSkipSource.USER.id,
            confidence = 1f,
            note = note ?: "Flagged by user",
        )
        val key = synchronized(lock) {
            val k = activeContentKey
            userSegments = mergeSegments(userSegments + seg)
            if (k != null) {
                ensureStoreLoadedLocked()
                userStore[k] = userSegments
                saveStoreLocked()
            }
            rebuildMergedLocked()
            k
        }
        _revision.value = _revision.value + 1
        _state.value = _state.value.copy(segmentCount = synchronized(lock) { mergedSegments.size })
        SiftDiagnostics.record("SceneSkip", "flagged ${formatClock(startMs)}–${formatClock(endMs)} (${category.label})")
        if (shareToCommunity && key != null) {
            uploadFlaggedSceneAsync(key, seg)
        }
        return seg
    }

    private fun extractMissedDialogue(segment: SceneSkipSegment, censorFn: ((String) -> String)?): List<String> =
        synchronized(lock) { extractMissedDialogueLocked(segment, censorFn) }

    private fun extractMissedDialogueLocked(segment: SceneSkipSegment, censorFn: ((String) -> String)?): List<String> {
        val startUs = segment.startMs * 1_000L
        val endUs = segment.endMs * 1_000L
        val out = ArrayList<String>()
        for (cue in subtitleCues) {
            if (cue.endUs < startUs || cue.startUs > endUs) continue
            val raw = cue.text.replace('\n', ' ').trim()
            if (raw.isEmpty()) continue
            val clean = censorFn?.invoke(raw) ?: raw
            if (out.lastOrNull() != clean) out.add(clean)
            if (out.size >= 16) break
        }
        return out
    }

    private fun requestAiSummaryAsync(segmentId: String, dialogueLines: List<String>) {
        bgScope.launch {
            val ai = runCatching { SiftAiProofreader.summarizeSkippedScene(dialogueLines) }.getOrNull()
            val summary = ai?.takeIf { it.isNotBlank() } ?: buildFallbackDialogueSummary(dialogueLines)
            synchronized(lock) {
                aiSummaryInFlight.remove(segmentId)
                aiSummaryAttempted.add(segmentId)
                if (!summary.isNullOrBlank()) {
                    aiSummaryCache[segmentId] = summary
                }
            }
        }
    }

    /** Clean local summary fallback for platforms without Apple Intelligence (Windows / Android). */
    internal fun buildFallbackDialogueSummary(dialogueLines: List<String>): String? {
        val spoken = dialogueLines
            .map { it.replace(SDH_BRACKET_REGEX, "").trim() }
            .filter { it.length >= 3 && it.any(Char::isLetter) }
            .distinct()
        if (spoken.isEmpty()) return null
        val joined = spoken.take(3).joinToString(" ").replace(MULTI_SPACE_REGEX, " ").trim()
        val clipped = if (joined.length > 210) joined.take(207).trimEnd() + "…" else joined
        return if (spoken.size > 3) "$clipped (+${spoken.size - 3} more lines)" else clipped
    }

    private val SDH_BRACKET_REGEX = Regex("\\[[^\\]]*]|\\([^)]*\\)|♪[^♪]*♪")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    private fun fetchCommunityScenesAsync(contentKey: String) {
        bgScope.launch {
            runCatching {
                val resp = http.get(HUB_ENDPOINT) {
                    parameter("id", contentKey)
                }
                if (resp.status.value in 200..299) {
                    val parsed = json.decodeFromString<CommunityGetResponse>(resp.bodyAsText())
                    val valid = parsed.segments.filter { it.endMs > it.startMs + 2_000L }
                    synchronized(lock) {
                        communityCache[contentKey] = valid
                        if (activeContentKey == contentKey) {
                            communitySegments = valid
                            rebuildMergedLocked()
                        }
                    }
                    if (valid.isNotEmpty()) {
                        SiftDiagnostics.record("SceneSkip", "loaded ${valid.size} community scene(s) for $contentKey")
                    }
                }
            }
        }
    }

    private fun uploadFlaggedSceneAsync(contentKey: String, seg: SceneSkipSegment) {
        bgScope.launch {
            runCatching {
                val payload = CommunityPostPayload(
                    contentKey = contentKey,
                    startMs = seg.startMs,
                    endMs = seg.endMs,
                    category = seg.category,
                    note = seg.note,
                )
                http.post(HUB_ENDPOINT) {
                    contentType(ContentType.Application.Json)
                    setBody(json.encodeToString(payload))
                }
                SiftDiagnostics.record("SceneSkip", "shared scene timestamp for $contentKey")
            }
        }
    }

    private fun rebuildMergedLocked() {
        mergedSegments = mergeSegments(userSegments + communitySegments + subtitleSegments + visualSegments)
    }

    private fun ensureStoreLoadedLocked() {
        if (storeLoaded) return
        storeLoaded = true
        val raw = SiftPreferencesRepository.readString(STORE_KEY) ?: return
        runCatching {
            val blob = json.decodeFromString<LocalStoreBlob>(raw)
            userStore.clear()
            userStore.putAll(blob.titles)
        }
    }

    private fun saveStoreLocked() {
        while (userStore.size > MAX_STORED_TITLES) {
            val oldest = userStore.keys.firstOrNull() ?: break
            userStore.remove(oldest)
        }
        val encoded = runCatching { json.encodeToString(LocalStoreBlob(LinkedHashMap(userStore))) }.getOrNull() ?: return
        SiftPreferencesRepository.writeString(STORE_KEY, encoded)
    }

    // -----------------------------------------------------------------------
    // Pure, unit-testable detection & skip-file parsing
    // -----------------------------------------------------------------------

    /**
     * Layer 2: Detects adult/sex scenes from SDH/CC subtitle tags & clustered intimate clues
     * while aggressively guarding against combat/injury false positives (e.g. `[panting]` in a fight).
     */
    internal fun detectFromSubtitles(cues: List<CleanCue>): List<SceneSkipSegment> {
        if (cues.isEmpty()) return emptyList()
        data class ClueHit(val startMs: Long, val endMs: Long, val strong: Boolean, val category: SceneSkipCategory)
        val hits = ArrayList<ClueHit>()

        for (i in cues.indices) {
            val text = cues[i].text.trim()
            if (text.isEmpty()) continue
            val lower = text.lowercase()

            val isStrongSdh = STRONG_SEXUAL_SDH.any { lower.contains(it) }
            if (isStrongSdh) {
                hits.add(ClueHit(cues[i].startUs / 1_000L, cues[i].endUs / 1_000L, strong = true, category = SceneSkipCategory.SEX))
                continue
            }

            val isSoftSdh = SOFT_INTIMATE_SDH.any { lower.contains(it) }
            if (isSoftSdh) {
                // Check 20 s surrounding window for combat / pain / sports context -> skip if found!
                val centerUs = cues[i].startUs
                var hasCombatContext = false
                var j = (i - 6).coerceAtLeast(0)
                val maxJ = (i + 6).coerceAtMost(cues.lastIndex)
                while (j <= maxJ) {
                    if (abs(cues[j].startUs - centerUs) <= 20_000_000L) {
                        val nearbyLower = cues[j].text.lowercase()
                        if (COMBAT_OR_INJURY_WORDS.any { containsWord(nearbyLower, it) }) {
                            hasCombatContext = true
                            break
                        }
                    }
                    j++
                }
                if (!hasCombatContext) {
                    hits.add(ClueHit(cues[i].startUs / 1_000L, cues[i].endUs / 1_000L, strong = false, category = SceneSkipCategory.INTIMATE))
                }
            }
        }
        if (hits.isEmpty()) return emptyList()

        // Cluster hits within 18 s; require either >=1 strong hit OR >=2 soft hits in a cluster.
        val segments = ArrayList<SceneSkipSegment>()
        var clusterStart = hits[0].startMs
        var clusterEnd = hits[0].endMs
        var hasStrong = hits[0].strong
        var hitCount = 1

        fun flushCluster() {
            if (hasStrong || hitCount >= 2) {
                val paddedStart = (clusterStart - 2_000L).coerceAtLeast(0L)
                val paddedEnd = max(clusterEnd + 3_000L, paddedStart + 6_000L)
                segments.add(
                    SceneSkipSegment(
                        id = "sub_${paddedStart / 1000}_${paddedEnd / 1000}",
                        startMs = paddedStart,
                        endMs = paddedEnd,
                        category = if (hasStrong) SceneSkipCategory.SEX.id else SceneSkipCategory.INTIMATE.id,
                        source = SceneSkipSource.SUBTITLE_CLUE.id,
                        confidence = if (hasStrong) 0.90f else 0.72f,
                        note = "Detected from subtitle cues",
                    ),
                )
            }
        }

        for (k in 1 until hits.size) {
            val h = hits[k]
            if (h.startMs - clusterEnd <= 18_000L) {
                clusterEnd = max(clusterEnd, h.endMs)
                if (h.strong) hasStrong = true
                hitCount++
            } else {
                flushCluster()
                clusterStart = h.startMs
                clusterEnd = h.endMs
                hasStrong = h.strong
                hitCount = 1
            }
        }
        flushCluster()
        return mergeSegments(segments)
    }

    /**
     * Parses MovieContentFilter / VideoSkip style skip files OR JSON segment lists.
     * Supports lines like:
     * - `00:12:34 - 00:13:18 | Nudity | Optional note`
     * - `00:12:34.500 --> 00:13:18.000, sex`
     * - `754,798,nudity` (seconds)
     */
    internal fun parseSkipFile(raw: String): List<SceneSkipSegment> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
            runCatching {
                return if (trimmed.startsWith("[")) {
                    json.decodeFromString<List<SceneSkipSegment>>(trimmed)
                } else {
                    json.decodeFromString<CommunityGetResponse>(trimmed).segments
                }.filter { it.endMs > it.startMs }
            }
        }
        val out = ArrayList<SceneSkipSegment>()
        for (line in trimmed.lines()) {
            val l = line.trim()
            if (l.isEmpty() || l.startsWith("#") || l.startsWith("//")) continue
            val m = SKIP_LINE_TIMESTAMP_REGEX.find(l)
            if (m != null) {
                val startMs = parseTimestampMs(m.groupValues[1]) ?: continue
                val endMs = parseTimestampMs(m.groupValues[2]) ?: continue
                if (endMs <= startMs) continue
                val rest = l.substring(m.range.last + 1).trim(' ', '|', ',', '-', ':')
                val parts = rest.split('|', ',').map { it.trim() }.filter { it.isNotEmpty() }
                val cat = SceneSkipCategory.fromId(parts.firstOrNull())
                val note = parts.drop(1).joinToString(" · ").takeIf { it.isNotBlank() }
                out.add(
                    SceneSkipSegment(
                        id = "imp_${startMs / 1000}_${endMs / 1000}",
                        startMs = startMs,
                        endMs = endMs,
                        category = cat.id,
                        source = SceneSkipSource.ONLINE_DB.id,
                        confidence = 0.95f,
                        note = note,
                    ),
                )
            }
        }
        return mergeSegments(out)
    }

    internal fun mergeSegments(
        input: List<SceneSkipSegment>,
        gapMs: Long = SCENE_COALESCE_GAP_MS,
    ): List<SceneSkipSegment> {
        if (input.size <= 1) return input.sortedBy { it.startMs }
        val sorted = input
            .filter { it.endMs > it.startMs + 1_000L }
            .sortedWith(compareBy<SceneSkipSegment> { it.startMs }.thenByDescending { it.sourceEnum.priority })
        if (sorted.isEmpty()) return emptyList()
        val merged = ArrayList<SceneSkipSegment>()
        var cur = sorted[0]
        for (i in 1 until sorted.size) {
            val nxt = sorted[i]
            // Join scenes that overlap or sit less than gapMs apart into one skip.
            if (nxt.startMs <= cur.endMs + gapMs) {
                val winner = if (nxt.sourceEnum.priority > cur.sourceEnum.priority) nxt else cur
                cur = winner.copy(
                    startMs = min(cur.startMs, nxt.startMs),
                    endMs = max(cur.endMs, nxt.endMs),
                    confidence = max(cur.confidence, nxt.confidence),
                    votes = max(cur.votes, nxt.votes),
                )
            } else {
                merged.add(cur)
                cur = nxt
            }
        }
        merged.add(cur)
        return merged
    }

    internal fun formatClock(ms: Long): String {
        val totalSec = (ms / 1_000L).coerceAtLeast(0L)
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        val sPad = if (s < 10) "0$s" else "$s"
        return if (h > 0L) {
            val mPad = if (m < 10) "0$m" else "$m"
            "$h:$mPad:$sPad"
        } else {
            "$m:$sPad"
        }
    }

    private fun parseTimestampMs(raw: String): Long? {
        val parts = raw.trim().replace(',', '.').split(':')
        return when (parts.size) {
            3 -> {
                val h = parts[0].toLongOrNull() ?: return null
                val m = parts[1].toLongOrNull() ?: return null
                val s = parts[2].toDoubleOrNull() ?: return null
                ((h * 3600L + m * 60L) * 1_000L) + (s * 1_000.0).toLong()
            }
            2 -> {
                val m = parts[0].toLongOrNull() ?: return null
                val s = parts[1].toDoubleOrNull() ?: return null
                (m * 60L * 1_000L) + (s * 1_000.0).toLong()
            }
            else -> null
        }
    }

    private fun containsWord(text: String, word: String): Boolean {
        var from = 0
        while (true) {
            val i = text.indexOf(word, from)
            if (i < 0) return false
            val startOk = i == 0 || !text[i - 1].isLetterOrDigit()
            val end = i + word.length
            val endOk = end >= text.length || !text[end].isLetterOrDigit()
            if (startOk && endOk) return true
            from = i + 1
        }
    }

    private val SKIP_LINE_TIMESTAMP_REGEX = Regex(
        "(\\d{1,2}:\\d{2}(?::\\d{2})?(?:[.,]\\d{1,3})?)\\s*(?:-->|->|-|to)\\s*(\\d{1,2}:\\d{2}(?::\\d{2})?(?:[.,]\\d{1,3})?)",
        RegexOption.IGNORE_CASE,
    )

    private val STRONG_SEXUAL_SDH = listOf(
        "[moaning]", "(moaning)", "[moans]", "(moans)",
        "[sexual moaning]", "(sexual moaning)", "[sensual moaning]", "(sensual moaning)",
        "[ecstatic moaning]", "[soft moaning]", "(soft moaning)", "[heavy moaning]", "(heavy moaning)",
        "[groaning passionately]", "[panting passionately]", "[kissing passionately]", "(kissing passionately)",
        "[bed squeaking]", "(bed squeaking)", "[bedsqueaking]", "[beds creaking]", "[bed creaking]",
        "[lovemaking]", "(lovemaking)", "[making love]", "(making love)",
        "[orgasm]", "(orgasm)", "[climaxing]", "[sighs passionately]", "[moaning softly]",
        "(moaning softly)", "[moaning loudly]", "(moaning loudly)", "[rhythmic thumping]",
        "[sensual music]", "(sensual music)", "[erotic moaning]", "[sexual grunting]",
    )

    private val SOFT_INTIMATE_SDH = listOf(
        "[panting]", "(panting)", "[heavy breathing]", "(heavy breathing)",
        "[kissing]", "(kissing)", "[smooching]", "[breathless]", "[gasping softly]",
        "[whispering intimately]", "[sighing softly]", "(sighing softly)", "[clothes rustling]",
        "[zipper]", "(zipper)", "[unzipping]", "[grunting softly]",
    )

    private val COMBAT_OR_INJURY_WORDS = listOf(
        "fight", "fighting", "punch", "kick", "shoot", "shot", "gun", "bullet", "sword", "knife",
        "blood", "bleeding", "hurt", "wound", "doctor", "hospital", "ambulance", "medic",
        "run", "running", "chase", "chasing", "monster", "attack", "kill", "killing", "dying",
        "battle", "enemy", "enemies", "army", "soldier", "police", "bomb", "explosion", "fire",
        "train", "training", "workout", "race", "finish line", "CPR", "breathe", "inhaler",
    )
}
