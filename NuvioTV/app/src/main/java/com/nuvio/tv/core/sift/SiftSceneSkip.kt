package com.nuvio.tv.core.sift

import android.content.Context
import com.nuvio.tv.ui.screens.player.sift.CleanCue
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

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
    USER("user", "Flagged by you", 4),
    COMMUNITY("community", "Community", 3),
    SUBTITLE_CLUE("subtitle", "Subtitle clues", 2),
    VISUAL("visual", "Visual scan", 1);

    companion object {
        fun fromId(raw: String?): SceneSkipSource = when (raw?.trim()?.lowercase()) {
            "user" -> USER
            "community" -> COMMUNITY
            "visual" -> VISUAL
            else -> SUBTITLE_CLUE
        }
    }
}

enum class SceneSkipAction(val id: String, val label: String) {
    PROMPT("prompt", "Ask to skip"),
    AUTO_SKIP("auto_skip", "Auto-skip"),
    HIDE_MUTE("hide_mute", "Hide screen & mute");

    companion object {
        fun fromId(raw: String?): SceneSkipAction = entries.firstOrNull { it.id == raw } ?: PROMPT
    }
}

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
}

data class SkippedSceneSummary(
    val segment: SceneSkipSegment,
    val missedDialogue: List<String>,
    val shownAtPositionMs: Long = 0L,
)

data class SceneSkipUiState(
    val enabled: Boolean = false,
    val upcomingPrompt: SceneSkipSegment? = null,
    val hiddenScene: SceneSkipSegment? = null,
    val activeMissedDialogue: List<String> = emptyList(),
    val skippedSummaryCard: SkippedSceneSummary? = null,
    val pendingAutoSeekMs: Long? = null,
    val muteAudio: Boolean = false,
    val flaggingStartMs: Long? = null,
    val segmentCount: Int = 0,
    val positionMs: Long = 0L,
)

/**
 * Nuvio Sift Flagship #3 — Adult Content Filter / Scene Skipping Engine (Android TV).
 * 100% parity with Mobile: community hub timestamps (`sift-nuvio.vercel.app/scenes`),
 * MovieContentFilter / VideoSkip parser, SDH subtitle clue clustering with combat/injury guard,
 * and live in-player flagging.
 */
object SiftSceneSkip {
    private const val HUB_ENDPOINT = "https://sift-nuvio.vercel.app/scenes"
    private const val PREFS_NAME = "sift_scene_skip_v1"
    private const val KEY_BLOB = "titles_json"
    private const val MAX_STORED_TITLES = 60
    private const val LEAD_IN_PROMPT_MS = 12_000L
    private const val PRE_TRIGGER_AUTO_SKIP_MS = 2_500L
    private const val PRE_TRIGGER_HIDE_MS = 2_000L
    private const val POST_HIDE_PAD_MS = 1_500L
    private const val AUTO_SKIP_PAD_MS = 500L
    // Scenes closer than this are joined into one skip. Kept short so two separate scenes never
    // become one long skip (it used to be 90 s, which hid whole stretches of story).
    private const val SCENE_COALESCE_GAP_MS = 20_000L
    private const val REARM_MARGIN_MS = 1_000L
    private const val SUMMARY_SHOW_WINDOW_MS = 12_000L

    private val lock = Any()
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var storeLoaded = false
    private val userStore = LinkedHashMap<String, List<SceneSkipSegment>>()
    private val communityCache = HashMap<String, List<SceneSkipSegment>>()
    // Scenes pushed from the PC over the LAN (POST /scenes). Kept apart from communityCache so a
    // community-hub fetch that finishes later can't overwrite them.
    private val lanCache = HashMap<String, List<SceneSkipSegment>>()
    private val fetchedKeys = HashSet<String>()

    private var activeContentKey: String? = null
    private var subtitleCues: List<CleanCue> = emptyList()
    private var subtitleSegments: List<SceneSkipSegment> = emptyList()
    private var communitySegments: List<SceneSkipSegment> = emptyList()
    private var lanSegments: List<SceneSkipSegment> = emptyList()
    private var userSegments: List<SceneSkipSegment> = emptyList()
    private var mergedSegments: List<SceneSkipSegment> = emptyList()

    private val dismissedIds = HashSet<String>()
    private val forcedHideIds = HashSet<String>()
    private val autoSkippedIds = HashSet<String>()
    private var flaggingStartMs: Long? = null
    private var activeSkippedCard: SkippedSceneSummary? = null
    private var pendingAutoSeek: Long? = null

    private val _state = MutableStateFlow(SceneSkipUiState())
    val state: StateFlow<SceneSkipUiState> = _state.asStateFlow()

    fun prepareForContent(context: Context, contentKey: String?, fetchCommunity: Boolean) {
        val normalized = contentKey?.trim()?.takeIf { it.isNotBlank() }
        val appCtx = context.applicationContext
        var shouldFetch = false
        var contentChanged = false
        synchronized(lock) {
            if (activeContentKey == normalized && normalized != null) {
                // Same title again (e.g. a source switch): keep the on-screen state, but fetch the
                // community hub if that hasn't happened yet for this title.
                if (fetchCommunity && normalized !in fetchedKeys) {
                    fetchedKeys.add(normalized)
                    shouldFetch = true
                }
            } else {
                contentChanged = true
                activeContentKey = normalized
                subtitleCues = emptyList()
                subtitleSegments = emptyList()
                dismissedIds.clear()
                forcedHideIds.clear()
                autoSkippedIds.clear()
                flaggingStartMs = null
                activeSkippedCard = null
                pendingAutoSeek = null
                ensureStoreLoadedLocked(appCtx)
                userSegments = normalized?.let { userStore[it] }.orEmpty()
                communitySegments = normalized?.let { communityCache[it] }.orEmpty()
                lanSegments = normalized?.let { lanCache[it] }.orEmpty()
                rebuildMergedLocked()
                if (fetchCommunity && normalized != null && normalized !in fetchedKeys) {
                    fetchedKeys.add(normalized)
                    shouldFetch = true
                }
            }
        }
        if (contentChanged) {
            _state.value = SceneSkipUiState(segmentCount = synchronized(lock) { mergedSegments.size })
        }
        if (shouldFetch && normalized != null) {
            fetchCommunityScenesAsync(normalized)
        }
    }

    fun importLanScenes(contentKey: String, jsonBody: String): Int {
        val key = contentKey.trim().takeIf { it.isNotBlank() } ?: return 0
        val parsed = runCatching {
            val root = org.json.JSONObject(jsonBody)
            val arr = root.optJSONArray("segments") ?: return 0
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val s = o.optLong("startMs", -1L)
                    val e = o.optLong("endMs", -1L)
                    if (s >= 0L && e > s + 1_500L) {
                        add(
                            SceneSkipSegment(
                                id = o.optString("id").ifBlank { "lan_${s / 1000}_${e / 1000}" },
                                startMs = s,
                                endMs = e,
                                category = o.optString("category", SceneSkipCategory.NUDITY.id),
                                source = SceneSkipSource.COMMUNITY.id,
                                confidence = o.optDouble("confidence", 0.9).toFloat(),
                                note = o.optString("note").takeIf { it.isNotBlank() } ?: "Synced from PC",
                            ),
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
        if (parsed.isEmpty()) return 0
        synchronized(lock) {
            val existing = lanCache[key].orEmpty()
            val merged = mergeSegments(existing + parsed)
            lanCache[key] = merged
            if (activeContentKey == key) {
                lanSegments = merged
                rebuildMergedLocked()
            }
        }
        _state.value = _state.value.copy(segmentCount = synchronized(lock) { mergedSegments.size })
        SiftDiagnostics.record("SceneSkip", "imported ${parsed.size} scene(s) from PC LAN sync for $key")
        return parsed.size
    }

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

    fun beginFlagging(posMs: Long) {
        synchronized(lock) { flaggingStartMs = posMs.coerceAtLeast(0L) }
        _state.value = _state.value.copy(flaggingStartMs = posMs.coerceAtLeast(0L))
    }

    fun finishFlagging(
        context: Context,
        endMs: Long,
        category: SceneSkipCategory = SceneSkipCategory.SEX,
        shareToCommunity: Boolean = true,
    ): SceneSkipSegment? {
        val start = synchronized(lock) {
            val s = flaggingStartMs
            flaggingStartMs = null
            s
        } ?: return null
        val sMs = min(start, endMs).coerceAtLeast(0L)
        val eMs = max(start, endMs).coerceAtLeast(sMs + 5_000L)
        return saveUserSegment(context.applicationContext, sMs, eMs, category, shareToCommunity)
    }

    fun flagLast30Seconds(
        context: Context,
        posMs: Long,
        category: SceneSkipCategory = SceneSkipCategory.SEX,
        shareToCommunity: Boolean = true,
    ): SceneSkipSegment {
        val endMs = posMs.coerceAtLeast(5_000L)
        val startMs = (endMs - 30_000L).coerceAtLeast(0L)
        return saveUserSegment(context.applicationContext, startMs, endMs, category, shareToCommunity)
    }

    fun cancelFlagging() {
        synchronized(lock) { flaggingStartMs = null }
        _state.value = _state.value.copy(flaggingStartMs = null)
    }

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

    fun hideSegment(segmentId: String) {
        synchronized(lock) {
            dismissedIds.remove(segmentId)
            forcedHideIds.add(segmentId)
        }
    }

    fun recordManualSkip(segment: SceneSkipSegment, censorFn: ((String) -> String)?) {
        val dialogue = synchronized(lock) { extractMissedDialogueLocked(segment, censorFn) }
        synchronized(lock) {
            autoSkippedIds.add(segment.id)
            forcedHideIds.remove(segment.id)
            activeSkippedCard = SkippedSceneSummary(
                segment = segment,
                missedDialogue = dialogue,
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

    fun tick(
        posMs: Long,
        enabled: Boolean,
        actionId: String,
        censorFn: ((String) -> String)? = null,
    ): SceneSkipUiState {
        if (!enabled) {
            val off = SceneSkipUiState(enabled = false, positionMs = posMs)
            _state.value = off
            return off
        }
        val action = SceneSkipAction.fromId(actionId)
        var upcoming: SceneSkipSegment? = null
        var hidden: SceneSkipSegment? = null
        var summaryCard: SkippedSceneSummary? = null
        var autoSeekTarget: Long? = null
        var dialogue: List<String> = emptyList()
        var flagStart: Long? = null
        var count = 0

        synchronized(lock) {
            flagStart = flaggingStartMs
            count = mergedSegments.size

            activeSkippedCard?.let { card ->
                val elapsed = posMs - card.shownAtPositionMs
                if (elapsed > SUMMARY_SHOW_WINDOW_MS || posMs < card.segment.startMs) {
                    activeSkippedCard = null
                }
            }

            // Re-arm auto-skip once the playhead is back before a skipped scene (rewind or replay),
            // so it skips again instead of staying hidden for its whole length.
            if (autoSkippedIds.isNotEmpty()) {
                mergedSegments.forEach { seg ->
                    if (seg.id in autoSkippedIds && posMs < seg.startMs - PRE_TRIGGER_AUTO_SKIP_MS - REARM_MARGIN_MS) {
                        autoSkippedIds.remove(seg.id)
                    }
                }
            }

            val activeSeg = mergedSegments.firstOrNull { seg ->
                if (seg.id in dismissedIds) return@firstOrNull false
                val preMs = when {
                    seg.id in forcedHideIds || action == SceneSkipAction.HIDE_MUTE -> PRE_TRIGGER_HIDE_MS
                    action == SceneSkipAction.AUTO_SKIP -> PRE_TRIGGER_AUTO_SKIP_MS
                    else -> 0L
                }
                val postMs = if (seg.id in forcedHideIds || action == SceneSkipAction.HIDE_MUTE) POST_HIDE_PAD_MS else 0L
                posMs >= (seg.startMs - preMs).coerceAtLeast(0L) && posMs < (seg.endMs + postMs)
            }
            val leadSeg = activeSeg ?: mergedSegments.firstOrNull { seg ->
                seg.id !in dismissedIds && posMs >= (seg.startMs - LEAD_IN_PROMPT_MS) && posMs < seg.startMs
            }

            if (activeSeg != null) {
                val forceHide = activeSeg.id in forcedHideIds
                when {
                    forceHide || action == SceneSkipAction.HIDE_MUTE -> {
                        hidden = activeSeg
                        dialogue = extractMissedDialogueLocked(activeSeg, censorFn)
                    }
                    action == SceneSkipAction.AUTO_SKIP -> {
                        hidden = activeSeg
                        dialogue = extractMissedDialogueLocked(activeSeg, censorFn)
                        if (activeSeg.id !in autoSkippedIds) {
                            autoSkippedIds.add(activeSeg.id)
                            val jumpTo = activeSeg.endMs + AUTO_SKIP_PAD_MS
                            pendingAutoSeek = jumpTo
                            autoSeekTarget = jumpTo
                            activeSkippedCard = SkippedSceneSummary(
                                segment = activeSeg,
                                missedDialogue = dialogue,
                                shownAtPositionMs = jumpTo,
                            )
                        }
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
            skippedSummaryCard = summaryCard,
            pendingAutoSeekMs = autoSeekTarget,
            muteAudio = hidden != null,
            flaggingStartMs = flagStart,
            segmentCount = count,
            positionMs = posMs,
        )
        _state.value = next
        return next
    }

    private fun saveUserSegment(
        appCtx: Context,
        startMs: Long,
        endMs: Long,
        category: SceneSkipCategory,
        shareToCommunity: Boolean,
    ): SceneSkipSegment {
        val seg = SceneSkipSegment(
            id = "usr_${startMs / 1000}_${endMs / 1000}",
            startMs = startMs,
            endMs = endMs,
            category = category.id,
            source = SceneSkipSource.USER.id,
            confidence = 1f,
            note = "Flagged by user",
        )
        val key = synchronized(lock) {
            val k = activeContentKey
            userSegments = mergeSegments(userSegments + seg)
            if (k != null) {
                ensureStoreLoadedLocked(appCtx)
                userStore[k] = userSegments
                saveStoreLocked(appCtx)
            }
            rebuildMergedLocked()
            k
        }
        SiftDiagnostics.record("SceneSkip", "flagged ${formatClock(startMs)}–${formatClock(endMs)} (${category.label})")
        if (shareToCommunity && key != null) {
            uploadFlaggedSceneAsync(key, seg)
        }
        return seg
    }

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

    private fun fetchCommunityScenesAsync(contentKey: String) {
        bgScope.launch {
            runCatching {
                val url = "$HUB_ENDPOINT?id=${URLEncoder.encode(contentKey, "UTF-8")}"
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 5_000
                    readTimeout = 8_000
                }
                val body = try {
                    if (conn.responseCode !in 200..299) return@runCatching
                    conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                } finally {
                    conn.disconnect()
                }
                val arr = JSONObject(body).optJSONArray("segments") ?: return@runCatching
                val valid = ArrayList<SceneSkipSegment>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val startMs = o.optLong("startMs", -1L)
                    val endMs = o.optLong("endMs", -1L)
                    if (startMs < 0L || endMs <= startMs + 2_000L) continue
                    valid.add(
                        SceneSkipSegment(
                            id = o.optString("id", "com_${startMs / 1000}_${endMs / 1000}"),
                            startMs = startMs,
                            endMs = endMs,
                            category = o.optString("category", SceneSkipCategory.SEX.id),
                            source = SceneSkipSource.COMMUNITY.id,
                            confidence = o.optDouble("confidence", 0.95).toFloat(),
                            note = o.optString("note", "").takeIf { it.isNotBlank() },
                            votes = o.optInt("votes", 1),
                        ),
                    )
                }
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

    private fun uploadFlaggedSceneAsync(contentKey: String, seg: SceneSkipSegment) {
        bgScope.launch {
            runCatching {
                val payload = JSONObject().apply {
                    put("contentKey", contentKey)
                    put("startMs", seg.startMs)
                    put("endMs", seg.endMs)
                    put("category", seg.category)
                    seg.note?.let { put("note", it) }
                }.toString()
                val conn = (URL(HUB_ENDPOINT).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 5_000
                    readTimeout = 8_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
                try {
                    conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                    conn.responseCode
                } finally {
                    conn.disconnect()
                }
                SiftDiagnostics.record("SceneSkip", "shared scene timestamp for $contentKey")
            }
        }
    }

    private fun rebuildMergedLocked() {
        mergedSegments = mergeSegments(userSegments + communitySegments + lanSegments + subtitleSegments)
    }

    private fun ensureStoreLoadedLocked(appCtx: Context) {
        if (storeLoaded) return
        storeLoaded = true
        val raw = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_BLOB, null) ?: return
        runCatching {
            val root = JSONObject(raw)
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val arr = root.optJSONArray(k) ?: continue
                val list = ArrayList<SceneSkipSegment>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    list.add(
                        SceneSkipSegment(
                            id = o.optString("id"),
                            startMs = o.optLong("startMs"),
                            endMs = o.optLong("endMs"),
                            category = o.optString("category", SceneSkipCategory.SEX.id),
                            source = SceneSkipSource.USER.id,
                            note = o.optString("note", "").takeIf { it.isNotBlank() },
                        ),
                    )
                }
                if (list.isNotEmpty()) userStore[k] = list
            }
        }
    }

    private fun saveStoreLocked(appCtx: Context) {
        while (userStore.size > MAX_STORED_TITLES) {
            val oldest = userStore.keys.firstOrNull() ?: break
            userStore.remove(oldest)
        }
        val root = JSONObject()
        for ((k, list) in userStore) {
            val arr = JSONArray()
            for (seg in list) {
                arr.put(
                    JSONObject().apply {
                        put("id", seg.id)
                        put("startMs", seg.startMs)
                        put("endMs", seg.endMs)
                        put("category", seg.category)
                        seg.note?.let { put("note", it) }
                    },
                )
            }
            root.put(k, arr)
        }
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_BLOB, root.toString())
            .apply()
    }

    internal fun detectFromSubtitles(cues: List<CleanCue>): List<SceneSkipSegment> {
        if (cues.isEmpty()) return emptyList()
        data class ClueHit(val startMs: Long, val endMs: Long, val strong: Boolean)
        val hits = ArrayList<ClueHit>()

        for (i in cues.indices) {
            val text = cues[i].text.trim()
            if (text.isEmpty()) continue
            val lower = text.lowercase()
            if (STRONG_SEXUAL_SDH.any { lower.contains(it) }) {
                hits.add(ClueHit(cues[i].startUs / 1_000L, cues[i].endUs / 1_000L, strong = true))
                continue
            }
            if (SOFT_INTIMATE_SDH.any { lower.contains(it) }) {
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
                    hits.add(ClueHit(cues[i].startUs / 1_000L, cues[i].endUs / 1_000L, strong = false))
                }
            }
        }
        if (hits.isEmpty()) return emptyList()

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

    internal fun parseSkipFile(raw: String): List<SceneSkipSegment> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        val out = ArrayList<SceneSkipSegment>()
        for (line in trimmed.lines()) {
            val l = line.trim()
            if (l.isEmpty() || l.startsWith("#") || l.startsWith("//")) continue
            val m = SKIP_LINE_TIMESTAMP_REGEX.find(l) ?: continue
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
                    source = SceneSkipSource.COMMUNITY.id,
                    confidence = 0.95f,
                    note = note,
                ),
            )
        }
        return mergeSegments(out)
    }

    internal fun mergeSegments(input: List<SceneSkipSegment>): List<SceneSkipSegment> {
        if (input.size <= 1) return input.sortedBy { it.startMs }
        val sorted = input
            .filter { it.endMs > it.startMs + 1_000L }
            .sortedWith(compareBy<SceneSkipSegment> { it.startMs }.thenByDescending { it.sourceEnum.priority })
        if (sorted.isEmpty()) return emptyList()
        val merged = ArrayList<SceneSkipSegment>()
        var cur = sorted[0]
        for (i in 1 until sorted.size) {
            val nxt = sorted[i]
            if (nxt.startMs <= cur.endMs + SCENE_COALESCE_GAP_MS) {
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

    fun formatClock(ms: Long): String {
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
        "train", "training", "workout", "race", "finish line", "cpr", "breathe", "inhaler",
    )
}
