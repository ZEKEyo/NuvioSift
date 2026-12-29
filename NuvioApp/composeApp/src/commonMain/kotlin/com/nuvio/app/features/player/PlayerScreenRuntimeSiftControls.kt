package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.features.sift.SceneSkipCategory
import com.nuvio.app.features.sift.SiftPreferencesRepository
import com.nuvio.app.features.sift.SiftSceneSkip
import com.nuvio.app.features.sift.isSiftSpeechModelReady
import com.nuvio.app.features.sift.siftFormatEndsAt
import com.nuvio.app.features.sift.siftGrabSeekThumbnailJpeg
import com.nuvio.app.features.sift.dubtitle.AutoDubtitle
import com.nuvio.app.features.sift.dubtitle.DubtitleStatus
import com.nuvio.app.features.watchprogress.WatchProgressClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.math.abs

internal object DesktopSiftSeekPreviewChannel {
    val targetMs = MutableStateFlow(-1L)
    val fullScanRunning = MutableStateFlow(false)
    var onFullTitlePcScanRequested: (() -> String)? = null

    fun reset() {
        targetMs.value = -1L
    }
}

internal object DesktopSiftSourceFilterChannel {
    val sortMode = MutableStateFlow(com.nuvio.app.features.sift.SiftStreamSort.DEFAULT)
    val selectedBadges = MutableStateFlow<Set<String>>(emptySet())

    fun reset() {
        sortMode.value = com.nuvio.app.features.sift.SiftStreamSort.DEFAULT
        selectedBadges.value = emptySet()
    }
}

@Serializable
private data class DesktopSiftFlagSavePayload(
    val startMs: Long,
    val endMs: Long,
    val category: String = "nudity",
    val share: Boolean = true,
    val replaceId: String? = null,
    val note: String? = null,
)

private val desktopSiftJson = Json { ignoreUnknownKeys = true }
private val desktopSiftBgScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
private const val LAN_TV_IP_PREF_KEY = "sift_lan_tv_ip_v1"

@OptIn(ExperimentalEncodingApi::class)
@Composable
internal fun PlayerScreenRuntime.rememberSiftControlsState(
    displayedPositionMs: Long,
): PlayerControlSiftState {
    val siftSettings by SiftPreferencesRepository.settings.collectAsStateWithLifecycle()
    val aiActive by AutoDubtitle.isActiveFlow.collectAsStateWithLifecycle()
    val aiLine by AutoDubtitle.line.collectAsStateWithLifecycle()
    val dubMeter by DubtitleStatus.meter.collectAsStateWithLifecycle()
    val sceneSkip by SiftSceneSkip.state.collectAsStateWithLifecycle()
    val sceneRevision by SiftSceneSkip.revision.collectAsStateWithLifecycle()
    val visualScanStatus by SiftSceneSkip.visualScanStatus.collectAsStateWithLifecycle()
    val visualScanActive by SiftSceneSkip.visualScanActive.collectAsStateWithLifecycle()
    val fullScanRunning by DesktopSiftSeekPreviewChannel.fullScanRunning.collectAsState()
    val hoverTargetMs by DesktopSiftSeekPreviewChannel.targetMs.collectAsState()
    val dubProgress by DubtitleStatus.progress.collectAsStateWithLifecycle()
    val dubScores by DubtitleStatus.scores.collectAsStateWithLifecycle()
    val sourceSortMode by DesktopSiftSourceFilterChannel.sortMode.collectAsState()
    val sourceSelectedBadges by DesktopSiftSourceFilterChannel.selectedBadges.collectAsState()

    val sourceUrl = activeSourceUrl.orEmpty()
    val sourceHeaders = activeSourceHeaders
    val durationMs = playbackSnapshot.durationMs
    val seekPictures = siftSettings.seekThumbnails && !usesSingleConnection

    DisposableEffect(sourceUrl) {
        DesktopSiftSeekPreviewChannel.reset()
        onDispose { DesktopSiftSeekPreviewChannel.reset() }
    }
    DisposableEffect(activeVideoId, parentMetaId) {
        DesktopSiftSourceFilterChannel.reset()
        onDispose { }
    }

    // Expire the floating DubtitleMeter pill cleanly after it finishes, while keeping a persistent
    // summary banner inside the Subtitles panel ("X/X subtitles checked for dubtitles").
    var meterExpired by remember { mutableStateOf(false) }
    LaunchedEffect(dubMeter?.done, dubMeter?.text, aiActive) {
        meterExpired = false
        if (aiActive) {
            meterExpired = true
        } else if (dubMeter?.done == true) {
            delay(10_000L)
            meterExpired = true
        } else if (dubMeter != null) {
            delay(18_000L)
            meterExpired = true
        }
    }

    // Desktop hover/scrub seek thumbnail preview cache:
    // 1. 0 ms instant hit from background storyboard (SiftStoryboardCache) or session cache!
    // 2. If cursor holds on a timestamp >10 s away from the nearest storyboard frame, refine live via warm libmpv.
    val storyboardRev by com.nuvio.app.features.sift.SiftStoryboardCache.revision.collectAsState()
    val thumbCache = remember(sourceUrl) { LinkedHashMap<Long, String>() }
    var activeThumbDataUrl by remember(sourceUrl) { mutableStateOf("") }
    val previewTargetMs = when {
        scrubbingPositionMs != null -> scrubbingPositionMs!!
        hoverTargetMs >= 0L -> hoverTargetMs
        else -> -1L
    }
    val previewBucketSec = if (previewTargetMs >= 0L) (previewTargetMs / 4_000L) * 4L else -1L

    LaunchedEffect(sourceUrl, seekPictures, previewBucketSec, storyboardRev) {
        if (!seekPictures || previewBucketSec < 0L || sourceUrl.isBlank()) {
            if (previewBucketSec < 0L) activeThumbDataUrl = ""
            return@LaunchedEffect
        }
        thumbCache[previewBucketSec]?.let { cached ->
            activeThumbDataUrl = cached
            return@LaunchedEffect
        }
        // Instant 0 ms lookup: prefer exact/nearest local session frame, else nearest pre-generated storyboard frame!
        val nearestLocal = thumbCache.entries
            .minByOrNull { abs(it.key - previewBucketSec) }
            ?.let { it.key to it.value }
        val nearestStoryboard = com.nuvio.app.features.sift.SiftStoryboardCache.nearest(
            url = sourceUrl,
            targetSec = previewBucketSec,
            maxDeltaSec = 360L,
        )
        val bestInstant = listOfNotNull(nearestLocal, nearestStoryboard)
            .minByOrNull { abs(it.first - previewBucketSec) }
        if (bestInstant != null) {
            activeThumbDataUrl = bestInstant.second
            // If storyboard/cache already has a frame within 8 s, no network seek needed!
            if (abs(bestInstant.first - previewBucketSec) <= 8L) return@LaunchedEffect
        } else {
            activeThumbDataUrl = ""
        }
        delay(if (bestInstant != null) 140L else 50L)
        val dataUrl = withContext(Dispatchers.Default) {
            runCatching {
                val jpeg = siftGrabSeekThumbnailJpeg(sourceUrl, sourceHeaders, previewBucketSec * 1_000L)
                if (jpeg != null && jpeg.size > 120) {
                    "data:image/jpeg;base64," + Base64.encode(jpeg)
                } else {
                    null
                }
            }.getOrNull()
        }
        if (dataUrl != null) {
            if (thumbCache.size >= 80) {
                thumbCache.keys.firstOrNull()?.let { thumbCache.remove(it) }
            }
            thumbCache[previewBucketSec] = dataUrl
            com.nuvio.app.features.sift.SiftStoryboardCache.put(sourceUrl, previewBucketSec, dataUrl)
            activeThumbDataUrl = dataUrl
        }
    }

    // Never show "listening..." during silence — show ONLY actual spoken lines!
    val captionText = if (aiActive) aiLine.orEmpty().trim() else ""

    // Recompute finish time only once per ~30 s bucket so WebView2 never gets spammed.
    val minuteBucket = displayedPositionMs / 30_000L
    val finishTimeLabel = remember(minuteBucket, durationMs, playbackSnapshot.playbackSpeed, siftSettings.showFinishTime) {
        val remaining = (durationMs - displayedPositionMs).coerceAtLeast(0L)
        if (siftSettings.showFinishTime && durationMs > 0L && remaining > 60_000L) {
            siftFormatEndsAt(
                positionMs = displayedPositionMs,
                durationMs = durationMs,
                playbackSpeed = playbackSnapshot.playbackSpeed,
                nowEpochMs = WatchProgressClock.nowEpochMs(),
            ).orEmpty()
        } else {
            ""
        }
    }

    val activeSegments = remember(sceneRevision, sceneSkip.segmentCount, DubtitleStatus.currentContentKey) {
        SiftSceneSkip.activeSegmentsSnapshot().map { seg ->
            PlayerControlSiftSegmentItem(
                id = seg.id,
                startMs = seg.startMs,
                endMs = seg.endMs,
                startClock = SiftSceneSkip.formatClock(seg.startMs),
                endClock = SiftSceneSkip.formatClock(seg.endMs),
                category = seg.category,
                categoryLabel = seg.categoryEnum.label,
                sourceLabel = seg.sourceEnum.label,
                note = seg.note.orEmpty(),
                isUser = seg.source == com.nuvio.app.features.sift.SceneSkipSource.USER.id,
            )
        }
    }
    val breakdown = remember(sceneRevision, sceneSkip.segmentCount, DubtitleStatus.currentContentKey) {
        SiftSceneSkip.sourceBreakdownSnapshot()
    }
    val savedLanTvIp = remember(sceneRevision) {
        SiftPreferencesRepository.readString(LAN_TV_IP_PREF_KEY).orEmpty()
    }

    val upcoming = sceneSkip.upcomingPrompt?.let { seg ->
        PlayerControlSiftScenePrompt(
            id = seg.id,
            categoryLabel = seg.categoryEnum.label,
            sourceLabel = seg.sourceEnum.label,
            durationSec = seg.durationSec,
            startMs = seg.startMs,
            endMs = seg.endMs,
            startClock = SiftSceneSkip.formatClock(seg.startMs),
            endClock = SiftSceneSkip.formatClock(seg.endMs),
        )
    }

    val hidden = sceneSkip.hiddenScene?.let { seg ->
        PlayerControlSiftHiddenScene(
            id = seg.id,
            categoryLabel = seg.categoryEnum.label,
            sourceLabel = seg.sourceEnum.label,
            remainingSec = ((seg.endMs - sceneSkip.positionMs).coerceAtLeast(0L) / 1_000L).toInt(),
            endMs = seg.endMs,
            missedDialogue = sceneSkip.activeMissedDialogue.take(6),
            aiSummary = sceneSkip.activeAiSummary.orEmpty(),
            aiSummaryPending = sceneSkip.activeAiSummaryPending,
        )
    }

    val skipped = sceneSkip.skippedSummaryCard?.let { card ->
        PlayerControlSiftSkippedSummary(
            id = card.segment.id,
            categoryLabel = card.segment.categoryEnum.label,
            startMs = card.segment.startMs,
            missedDialogue = card.missedDialogue.take(5),
            aiSummary = card.aiSummary.orEmpty(),
        )
    }

    val flagStartMs = sceneSkip.flaggingStartMs ?: -1L
    val previewClock = if (previewTargetMs >= 0L) SiftSceneSkip.formatClock(previewTargetMs) else ""
    val previewDelta = if (previewTargetMs >= 0L) {
        val deltaMs = previewTargetMs - playbackSnapshot.positionMs
        val prefix = if (deltaMs >= 0L) "+" else "-"
        "$prefix${SiftSceneSkip.formatClock(if (deltaMs >= 0L) deltaMs else -deltaMs)}"
    } else {
        ""
    }

    val dubCheckSummary = remember(dubProgress, dubScores, dubMeter) {
        val isAnime = DubtitleStatus.isAnimeContent
        if (!isAnime) {
            ""
        } else {
            val bestPct = dubScores.values.maxOfOrNull { it.percent }
            val prog = dubProgress?.trim().orEmpty()
            when {
                prog.isNotBlank() && bestPct != null && !prog.contains("%") -> "$prog · Best: $bestPct%"
                prog.isNotBlank() -> prog
                dubMeter != null -> dubMeter!!.text
                else -> ""
            }
        }
    }

    val sourceBadgeOptions = remember(sourceStreamsState, sourceSelectedBadges) {
        com.nuvio.app.features.sift.SiftStreamOrdering.availableBadgeOptions(sourceStreamsState, sourceSelectedBadges)
            .take(14)
            .map { opt ->
                PlayerControlSiftSourceBadgeOption(
                    key = opt.key,
                    label = opt.label,
                    count = opt.count,
                )
            }
    }
    val sourceTotalCount = remember(sourceStreamsState) {
        sourceStreamsState.groups.sumOf { it.streams.size }
    }
    val sourceMatchedCount = remember(sourceStreamsState, sourceSortMode, sourceSelectedBadges) {
        com.nuvio.app.features.sift.SiftStreamOrdering.applyToUiState(
            uiState = sourceStreamsState,
            showKey = com.nuvio.app.features.sift.LastUsedMatcher.showKey(activeVideoId ?: parentMetaId),
            wantedTitle = title,
            wantedSeason = activeSeasonNumber,
            wantedEpisode = activeEpisodeNumber,
            preferDubSources = siftSettings.preferDubSources,
            rememberLastUsed = siftSettings.lastUsed,
            sortMode = sourceSortMode,
            selectedBadges = sourceSelectedBadges,
        ).groups.sumOf { it.streams.size }
    }

    val isAnime = DubtitleStatus.isAnimeContent
    return PlayerControlSiftState(
        removeProfanity = siftSettings.removeProfanity,
        muteProfanity = siftSettings.muteSwears,
        listenToAudio = siftSettings.listenToAudio,
        aiCaption = captionText,
        aiCaptionActive = aiActive && captionText.isNotEmpty(),
        dubtitleMeterLabel = if (isAnime && !meterExpired && !aiActive) dubMeter?.text.orEmpty() else "",
        dubtitleMeterActive = isAnime && !meterExpired && !aiActive && dubMeter != null,
        finishTimeLabel = finishTimeLabel,
        sceneSkipEnabled = siftSettings.effectiveSceneSkip(isAnime),
        sceneSkipCommunityShare = siftSettings.sceneSkipCommunity,
        upcomingPrompt = upcoming,
        hiddenScene = hidden,
        skippedSummary = skipped,
        flaggingStartMs = flagStartMs,
        flaggingStartClock = if (flagStartMs >= 0L) SiftSceneSkip.formatClock(flagStartMs) else "",
        segmentCount = activeSegments.size,
        userCount = breakdown.userCount,
        communityCount = breakdown.communityCount,
        onlineDbCount = breakdown.onlineDbCount,
        subtitleCount = breakdown.subtitleCount,
        visualCount = breakdown.visualCount,
        sourceSummary = breakdown.summaryText(),
        pcAiScanStatus = visualScanStatus,
        pcAiScanActive = visualScanActive,
        pcFullScanRunning = fullScanRunning,
        lanTvIp = savedLanTvIp,
        segments = activeSegments,
        seekPreviewEnabled = seekPictures && durationMs > 0L,
        seekPreviewTimeMs = previewTargetMs,
        seekPreviewClock = previewClock,
        seekPreviewDelta = previewDelta,
        seekPreviewDataUrl = if (previewTargetMs >= 0L) activeThumbDataUrl else "",
        dubtitleCheckSummary = dubCheckSummary,
        sourceSortMode = sourceSortMode.name,
        sourceSelectedBadges = sourceSelectedBadges.toList(),
        sourceBadgeOptions = sourceBadgeOptions,
        sourceMatchedCount = sourceMatchedCount,
        sourceTotalCount = sourceTotalCount,
    )
}

internal fun PlayerScreenRuntime.handleSiftControlsEvent(type: String, value: Double): Boolean {
    when {
        type == "selectSiftAiSubtitle" -> {
            selectSiftAiCaptionsByUser()
            return true
        }
        type == "siftRemoveProfanity" -> {
            SiftPreferencesRepository.setRemoveProfanity(value > 0.0)
            return true
        }
        type == "siftMuteProfanity" -> {
            SiftPreferencesRepository.setMuteSwears(value > 0.0)
            return true
        }
        type == "siftListenToAudio" -> {
            SiftPreferencesRepository.setListenToAudio(value > 0.0)
            return true
        }
        type == "siftSeekPreview" -> {
            DesktopSiftSeekPreviewChannel.targetMs.value = if (value >= 0.0) value.toLong() else -1L
            return true
        }
        type == "siftSceneSkip" -> {
            val st = SiftSceneSkip.state.value
            val seg = st.hiddenScene ?: st.upcomingPrompt ?: return true
            val settings = SiftPreferencesRepository.settings.value
            val censorFn: ((String) -> String)? = if (settings.effectiveRemoveProfanity(DubtitleStatus.isAnimeContent)) {
                SiftPreferencesRepository.matcher()::censor
            } else {
                null
            }
            val targetMs = seg.endMs + 350L
            SiftSceneSkip.recordManualSkip(seg, playbackSnapshot.positionMs, settings, censorFn)
            playerController?.seekTo(targetMs)
            return true
        }
        type == "siftSceneHide" -> {
            val seg = SiftSceneSkip.state.value.upcomingPrompt ?: return true
            SiftSceneSkip.hideSegment(seg.id)
            return true
        }
        type == "siftSceneShow" -> {
            val st = SiftSceneSkip.state.value
            val seg = st.hiddenScene ?: st.upcomingPrompt ?: return true
            SiftSceneSkip.dismissSegment(seg.id)
            return true
        }
        type == "siftSceneRewind" -> {
            val card = SiftSceneSkip.state.value.skippedSummaryCard ?: return true
            SiftSceneSkip.dismissSummaryCard()
            SiftSceneSkip.dismissSegment(card.segment.id)
            playerController?.seekTo(card.segment.startMs)
            return true
        }
        type == "siftSceneDismissSummary" -> {
            SiftSceneSkip.dismissSummaryCard()
            return true
        }
        type == "siftFlagStart" -> {
            val posMs = playbackSnapshot.positionMs.coerceAtLeast(0L)
            SiftSceneSkip.beginFlagging(posMs)
            NuvioToastController.show("Flagging started at ${SiftSceneSkip.formatClock(posMs)}")
            return true
        }
        type == "siftFlagCancel" -> {
            SiftSceneSkip.cancelFlagging()
            return true
        }
        type == "siftFlagJump" -> {
            playerController?.seekTo(value.toLong().coerceAtLeast(0L))
            return true
        }
        type == "siftPcScanFull" -> {
            val trigger = DesktopSiftSeekPreviewChannel.onFullTitlePcScanRequested
            if (trigger != null) {
                NuvioToastController.show(trigger())
            } else {
                NuvioToastController.show("Scene scans need a video that allows a second connection")
            }
            return true
        }
        type.startsWith("siftSyncScenesToDevices:") -> {
            val tvIp = type.removePrefix("siftSyncScenesToDevices:").trim()
            if (tvIp.isNotBlank()) {
                SiftPreferencesRepository.writeString(LAN_TV_IP_PREF_KEY, tvIp)
            }
            desktopSiftBgScope.launch {
                val (hubCount, lanOk) = SiftSceneSkip.syncActiveScenesToHubAndLan(tvIp.takeIf { it.isNotBlank() })
                val msg = when {
                    hubCount > 0 && lanOk -> "Synced $hubCount scene(s) to Phone/TV Hub + LAN TV ($tvIp)"
                    hubCount > 0 -> "Synced $hubCount scene(s) to Hub for Phone & TV"
                    lanOk -> "Pushed scenes directly to LAN TV ($tvIp)"
                    else -> "No scenes sent. Check the connection and your saved or detected scenes."
                }
                NuvioToastController.show(msg)
            }
            return true
        }
        type.startsWith("siftFlagSave:") -> {
            val raw = type.removePrefix("siftFlagSave:")
            val payload = runCatching { desktopSiftJson.decodeFromString<DesktopSiftFlagSavePayload>(raw) }.getOrNull()
                ?: return true
            val saved = SiftSceneSkip.flagRange(
                startMs = payload.startMs,
                endMs = payload.endMs,
                category = SceneSkipCategory.fromId(payload.category),
                note = payload.note,
                shareToCommunity = payload.share,
                replaceId = payload.replaceId?.takeIf { it.isNotBlank() },
            )
            NuvioToastController.show(
                "Flagged ${SiftSceneSkip.formatClock(saved.startMs)}–${SiftSceneSkip.formatClock(saved.endMs)}",
            )
            return true
        }
        type.startsWith("siftSourceSort:") -> {
            val modeName = type.removePrefix("siftSourceSort:").trim()
            val mode = com.nuvio.app.features.sift.SiftStreamSort.entries
                .firstOrNull { it.name.equals(modeName, ignoreCase = true) }
                ?: com.nuvio.app.features.sift.SiftStreamSort.DEFAULT
            DesktopSiftSourceFilterChannel.sortMode.value = mode
            return true
        }
        type.startsWith("siftSourceBadge:") -> {
            val key = type.removePrefix("siftSourceBadge:").trim()
            if (key.isNotEmpty()) {
                val cur = DesktopSiftSourceFilterChannel.selectedBadges.value
                DesktopSiftSourceFilterChannel.selectedBadges.value = if (key in cur) cur - key else cur + key
            }
            return true
        }
        type == "siftSourceFilterClear" -> {
            DesktopSiftSourceFilterChannel.reset()
            return true
        }
        type.startsWith("siftFlagDelete:") -> {
            val segId = type.removePrefix("siftFlagDelete:").trim()
            val key = SiftSceneSkip.currentContentKey()
            if (key != null && segId.isNotEmpty() && SiftSceneSkip.deleteUserSegment(key, segId)) {
                NuvioToastController.show("Removed flagged scene")
            }
            return true
        }
        else -> return false
    }
}
