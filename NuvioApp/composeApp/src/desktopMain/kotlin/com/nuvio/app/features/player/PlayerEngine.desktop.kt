package com.nuvio.app.features.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.AppPresenceState
import com.nuvio.app.core.ui.LocalNuvioPlatformDensity
import com.nuvio.app.core.ui.PresenceSnapshot
import com.nuvio.app.features.player.desktop.DesktopHostOs
import com.nuvio.app.features.player.desktop.DesktopPlayerPictureInPicture
import com.nuvio.app.features.player.desktop.NativePlayerController
import com.nuvio.app.features.player.desktop.NativePlayerHost
import com.nuvio.app.features.player.desktop.desktopFullscreenChanges
import com.nuvio.app.features.audiosync.DesktopAudioSyncRecognizers
import com.nuvio.app.features.audiosync.LibmpvSpotReader
import com.nuvio.app.features.audiosync.SubtitleSyncStatus
import com.nuvio.app.features.audiosync.createDesktopAudioSyncFallback
import com.nuvio.app.features.autosync.AutoSyncMpvCoordinator
import com.nuvio.app.features.autosync.AutomaticSubtitleSync
import com.nuvio.app.features.autosync.DesktopAutoSyncMpvPlatform
import com.nuvio.app.features.sift.CleanCue
import com.nuvio.app.features.sift.SiftAudioListener
import com.nuvio.app.features.sift.SiftContentClassifier
import com.nuvio.app.features.sift.SiftDiagnostics
import com.nuvio.app.features.sift.SiftEngine
import com.nuvio.app.features.sift.SiftPreferencesRepository
import com.nuvio.app.features.sift.SiftSceneSkip
import com.nuvio.app.features.sift.SiftSubtitleCensor
import com.nuvio.app.features.sift.dubtitle.AutoDubtitle
import com.nuvio.app.features.sift.dubtitle.DubtitleStatus
import com.nuvio.app.features.sift.dubtitle.SiftDubtitleCacheUploader
import com.nuvio.app.features.sift.dubtitle.SiftDubtitleCoordinator
import com.nuvio.app.features.sift.dubtitle.SiftShowKnowledge
import com.nuvio.app.core.storage.DesktopStorage
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * How early to send a mute or unmute. Windows has about 50 ms of audio queued in the sound device that
 * a volume change can't reach any more. The extra 50 ms on the mute covers the loop's own step and
 * word timings that are slightly late; unmuting keeps none, so the next word isn't cut.
 */
private const val SIFT_MUTE_LEAD_US = 100_000L
private const val SIFT_UNMUTE_LEAD_US = 40_000L

/** Large enough to also cover 2x playback, where an edge arrives twice as fast. */
private const val SIFT_MUTE_EDGE_MARGIN_MS = 150L

@Composable
actual fun PlatformPlayerSurface(
    sourceUrl: String,
    sourceAudioUrl: String?,
    sourceHeaders: Map<String, String>,
    sourceResponseHeaders: Map<String, String>,
    stalkerMediaPolicy: com.nuvio.app.features.livetv.stalker.StalkerMediaPolicy?,
    clearKeys: String?,
    externalSubtitles: List<com.nuvio.app.features.streams.StreamSubtitle>,
    streamType: String?,
    continuousLive: Boolean,
    singleConnection: Boolean,
    movieOrEpisode: Boolean,
    correctIptvPixelAspect: Boolean,
    useYoutubeChunkedPlayback: Boolean,
    modifier: Modifier,
    playWhenReady: Boolean,
    initialPositionMs: Long?,
    initialProgressFraction: Float?,
    initialPositionRequestKey: String?,
    resizeMode: PlayerResizeMode,
    playbackEngine: com.nuvio.app.features.player.AndroidPlaybackEngine?,
    useNativeController: Boolean,
    playerControlsState: PlayerControlsState,
    onPlayerControlsAction: (PlayerControlsAction) -> Boolean,
    onPlayerControlsEvent: (String, Double) -> Boolean,
    onPlayerControlsScrubChange: (Long) -> Boolean,
    onPlayerControlsScrubFinished: (Long) -> Boolean,
    onInitialPositionHandled: (key: String, handled: Boolean) -> Unit,
    onControllerReady: (PlayerEngineController) -> Unit,
    onSnapshot: (PlayerPlaybackSnapshot) -> Unit,
    onError: (String?) -> Unit,
    sourceAvailable: Boolean,
) {
    if (DesktopHostOs.current == DesktopHostOs.MACOS ||
        DesktopHostOs.current == DesktopHostOs.WINDOWS ||
        DesktopHostOs.current == DesktopHostOs.LINUX
    ) {
        NativePlayerSurface(
            sourceUrl = sourceUrl,
            sourceAudioUrl = sourceAudioUrl,
            sourceAvailable = sourceAvailable,
            sourceHeaders = sourceHeaders,
            clearKeys = clearKeys,
            externalSubtitles = externalSubtitles,
            singleConnection = singleConnection,
            modifier = modifier,
            playWhenReady = playWhenReady,
            resizeMode = resizeMode,
            initialPositionMs = initialPositionMs ?: 0L,
            initialProgressFraction = initialProgressFraction.resumeStartFraction(initialPositionMs ?: 0L),
            initialPositionRequestKey = initialPositionRequestKey,
            playerControlsState = playerControlsState,
            onPlayerControlsAction = onPlayerControlsAction,
            onPlayerControlsEvent = onPlayerControlsEvent,
            onPlayerControlsScrubChange = onPlayerControlsScrubChange,
            onPlayerControlsScrubFinished = onPlayerControlsScrubFinished,
            onInitialPositionHandled = onInitialPositionHandled,
            onControllerReady = onControllerReady,
            onSnapshot = onSnapshot,
            onError = onError,
        )
        return
    }

    DesktopStubPlayerSurface(
        modifier = modifier,
        initialPositionRequestKey = initialPositionRequestKey,
        onInitialPositionHandled = onInitialPositionHandled,
        onControllerReady = onControllerReady,
        onSnapshot = onSnapshot,
    )
}

@Composable
private fun NativePlayerSurface(
    sourceUrl: String,
    sourceAudioUrl: String?,
    sourceAvailable: Boolean,
    sourceHeaders: Map<String, String>,
    clearKeys: String?,
    externalSubtitles: List<com.nuvio.app.features.streams.StreamSubtitle>,
    singleConnection: Boolean,
    modifier: Modifier,
    playWhenReady: Boolean,
    resizeMode: PlayerResizeMode,
    initialPositionMs: Long,
    initialProgressFraction: Float?,
    initialPositionRequestKey: String?,
    playerControlsState: PlayerControlsState,
    onPlayerControlsAction: (PlayerControlsAction) -> Boolean,
    onPlayerControlsEvent: (String, Double) -> Boolean,
    onPlayerControlsScrubChange: (Long) -> Boolean,
    onPlayerControlsScrubFinished: (Long) -> Boolean,
    onInitialPositionHandled: (key: String, handled: Boolean) -> Unit,
    onControllerReady: (PlayerEngineController) -> Unit,
    onSnapshot: (PlayerPlaybackSnapshot) -> Unit,
    onError: (String?) -> Unit,
) {
    val platformDensity = LocalNuvioPlatformDensity.current
    val host = remember { NativePlayerHost() }
    val controller = remember(host) { NativePlayerController(host) }
    val hostFirstPaintComplete = remember { mutableStateOf(false) }
    val hostFirstFullSizePaintComplete = remember { mutableStateOf(false) }
    val playbackHeaders = remember(sourceHeaders) { sanitizePlaybackHeaders(sourceHeaders) }
    val latestExternalSubtitles = rememberUpdatedState(externalSubtitles)
    val autoSyncScope = rememberCoroutineScope()
    val siftSettings by SiftPreferencesRepository.settings.collectAsState()
    val latestSiftSettings = rememberUpdatedState(siftSettings)
    val speechModel by SubtitleSyncStatus.speechModel.collectAsState()
    val latestSpeechModel = rememberUpdatedState(speechModel)
    val siftEngine = remember(sourceUrl) { SiftEngine() }
    val siftIsAnime = remember(sourceUrl) { mutableStateOf(DubtitleStatus.isAnimeContent) }
    val latestIsAnime = rememberUpdatedState(siftIsAnime.value)
    val siftSubtitleJobHolder = remember(sourceUrl) { arrayOfNulls<Job>(1) }
    // Loads the external subtitle that is on again; null when none is.
    val siftSubtitleReload = remember(sourceUrl) { arrayOfNulls<() -> Unit>(1) }
    val lastSnapshotHolder = remember(sourceUrl) { arrayOf(PlayerPlaybackSnapshot()) }

    val dubtitleCoordinator = remember(sourceUrl, autoSyncScope) {
        val contentKey = DubtitleStatus.currentContentKey
        com.nuvio.app.features.sift.dubtitle.EmbeddedMkvSubtitleStore.clearForSource(sourceUrl)
        SiftDubtitleCoordinator(
            scope = autoSyncScope,
            initialContentKey = contentKey,
            sourceUrl = sourceUrl,
            onAutoSwitch = { bestUrl, score ->
                autoSyncScope.launch(Dispatchers.Main) {
                    val delayMs = score.offsetMs.toInt().coerceIn(SUBTITLE_DELAY_MIN_MS, SUBTITLE_DELAY_MAX_MS)
                    val uiHandler = DubtitleStatus.onAutoSwitchRequested
                    if (uiHandler != null) {
                        uiHandler(bestUrl, delayMs, score.percent)
                    } else if (bestUrl.startsWith(DubtitleStatus.EMBEDDED_PREFIX)) {
                        val sid = bestUrl.removePrefix(DubtitleStatus.EMBEDDED_PREFIX).toIntOrNull()
                        if (sid != null) {
                            controller.clearExternalSubtitleAndSelect(sid)
                            controller.setSubtitleDelayMs(delayMs)
                        }
                    } else {
                        controller.setSubtitleUri(bestUrl)
                        controller.setSubtitleDelayMs(delayMs)
                    }
                }
            },
            log = { msg -> SiftDiagnostics.record("Dubtitle", msg) },
        )
    }

    DisposableEffect(dubtitleCoordinator) {
        DubtitleStatus.onUserManualPick = { dubtitleCoordinator.userManuallyPicked = true }
        onDispose {
            DubtitleStatus.onUserManualPick = null
            dubtitleCoordinator.release()
        }
    }

    LaunchedEffect(siftEngine, siftSettings, speechModel.downloaded, siftIsAnime.value) {
        siftSettings.applyTo(siftEngine, modelReady = speechModel.downloaded, isAnime = siftIsAnime.value)
        DubtitleStatus.enabled = siftSettings.effectiveDubtitles(siftIsAnime.value)
        DubtitleStatus.autoSwitch = siftSettings.dubtitleAutoSwitch
        DubtitleStatus.siftListening = siftEngine.isListening()
        dubtitleCoordinator.setAnimeContent(siftIsAnime.value)
        if (!siftSettings.effectiveMuteProfanity(siftIsAnime.value) && !SiftSceneSkip.state.value.muteAudio) {
            controller.setSiftMuted(false)
        }
    }

    LaunchedEffect(sourceUrl, siftIsAnime.value, DubtitleStatus.showTitle, DubtitleStatus.currentContentKey) {
        SiftShowKnowledge.prepareForShow(
            scope = autoSyncScope,
            showKey = com.nuvio.app.features.sift.SiftLastUsed.currentShowKey ?: DubtitleStatus.currentContentKey,
            showTitle = DubtitleStatus.showTitle,
            isAnime = siftIsAnime.value,
        )
    }

    LaunchedEffect(dubtitleCoordinator, externalSubtitles, siftSettings.showPresumedIncorrectSubtitles) {
        val headersByUrl = externalSubtitles.associate { it.url to it.headers.orEmpty() }
        SubtitleRepository.addonSubtitles.collect { addonSubs ->
            val merged = mergeStreamAndAddonSubtitles(addonSubs, externalSubtitles)
                .filter { sub ->
                    siftSettings.showPresumedIncorrectSubtitles ||
                        !sub.isPresumedIncorrectEpisode(
                            showTitle = DubtitleStatus.showTitle,
                            season = DubtitleStatus.season,
                            episode = DubtitleStatus.episode,
                        )
                }
            dubtitleCoordinator.updateCandidates(
                merged.map { sub ->
                    SiftDubtitleCoordinator.Candidate(
                        url = sub.url,
                        label = sub.addonName?.takeIf { it.isNotBlank() }?.let { "$it - ${sub.display}" } ?: sub.display,
                        language = sub.language,
                        headers = headersByUrl[sub.url].orEmpty(),
                    )
                },
            )
        }
    }

    val siftAudioListener = remember(sourceUrl, singleConnection, playbackHeaders, siftEngine, dubtitleCoordinator) {
        // Reading ahead opens the video a second time, which an IPTV provider may answer by cutting
        // off the picture. Swears are then muted from the subtitles alone.
        if (singleConnection || !(sourceUrl.startsWith("http://", ignoreCase = true) || sourceUrl.startsWith("https://", ignoreCase = true))) {
            null
        } else {
            SiftAudioListener(
                engine = siftEngine,
                reader = LibmpvSpotReader,
                recognizers = DesktopAudioSyncRecognizers,
                sourceUrl = sourceUrl,
                sourceHeaders = playbackHeaders,
                selectedAudioLanguage = {
                    runCatching { controller.getAudioTracks().firstOrNull { it.isSelected }?.language }.getOrNull()
                },
                isPlaying = { lastSnapshotHolder[0].isPlaying },
                isOpening = { lastSnapshotHolder[0].isLoading },
                durationMs = { lastSnapshotHolder[0].durationMs },
                wantsDubtitleAudio = { dubtitleCoordinator.wantsAudio() },
                isAutoDubtitleActive = { AutoDubtitle.active },
                onHeardWords = { words -> dubtitleCoordinator.onHeardWords(words) },
                onAudioUnavailable = { reason -> dubtitleCoordinator.onAudioUnavailable(reason) },
                log = { msg -> SiftDiagnostics.record("Listener", msg) },
            )
        }
    }

    DisposableEffect(siftAudioListener) {
        siftAudioListener?.start()
        onDispose {
            siftSubtitleJobHolder[0]?.cancel()
            siftSubtitleJobHolder[0] = null
            siftAudioListener?.release()
            controller.setSiftMuted(false)
            AutoDubtitle.active = false
            SiftDubtitleCacheUploader.onFinished()
            AutoDubtitle.clearReference()
            AutoDubtitle.clearTranscript()
        }
    }

    // Pre-warm persistent Desktop thumbnail grabber & run PC NudeNet AI visual look-ahead scanner
    DisposableEffect(sourceUrl, playbackHeaders, singleConnection) {
        if (singleConnection) return@DisposableEffect onDispose {}
        DesktopSiftSeekPreviewChannel.onFullTitlePcScanRequested = {
            com.nuvio.app.features.sift.DesktopNudeNetScanner.toggleFullTitleScan(
                sourceUrl = sourceUrl,
                sourceHeaders = playbackHeaders,
                durationMs = lastSnapshotHolder[0].durationMs,
            )
        }
        if (latestSiftSettings.value.seekThumbnails) {
            autoSyncScope.launch(Dispatchers.IO) {
                com.nuvio.app.features.sift.DesktopFastFrameGrabber.prewarm(sourceUrl, playbackHeaders)
            }
            com.nuvio.app.features.sift.DesktopFastFrameGrabber.startStoryboardPreload(
                url = sourceUrl,
                headers = playbackHeaders,
                durationMsProvider = { lastSnapshotHolder[0].durationMs },
            )
        }
        onDispose {
            DesktopSiftSeekPreviewChannel.onFullTitlePcScanRequested = null
            com.nuvio.app.features.sift.DesktopNudeNetScanner.stopAll()
            autoSyncScope.launch(Dispatchers.IO) {
                com.nuvio.app.features.sift.DesktopFastFrameGrabber.release()
            }
        }
    }

    LaunchedEffect(
        sourceUrl,
        playbackHeaders,
        siftIsAnime.value,
        siftSettings.sceneSkipEnabled,
        siftSettings.sceneSkipDisableOnAnime,
        siftSettings.sceneSkipVisualExperimental,
        singleConnection,
    ) {
        if (
            !singleConnection &&
            siftSettings.effectiveSceneSkip(siftIsAnime.value) &&
            siftSettings.sceneSkipVisualExperimental &&
            sourceUrl.isNotBlank()
        ) {
            com.nuvio.app.features.sift.DesktopNudeNetScanner.startLookAhead(
                sourceUrl = sourceUrl,
                sourceHeaders = playbackHeaders,
                positionMsProvider = { lastSnapshotHolder[0].positionMs },
                durationMsProvider = { lastSnapshotHolder[0].durationMs },
            )
        } else {
            com.nuvio.app.features.sift.DesktopNudeNetScanner.stopLookAhead()
        }
    }

    val siftWrappedController = remember(controller, siftEngine, dubtitleCoordinator, siftAudioListener) {
        object : PlayerEngineController by controller {
            override fun setSubtitleUri(url: String) {
                siftSubtitleJobHolder[0]?.cancel()
                siftSubtitleJobHolder[0] = null
                siftSubtitleReload[0] = { setSubtitleUri(url) }
                dubtitleCoordinator.activeSubtitleUrl = url
                controller.setSubtitleUri(url)
                val settingsNow = latestSiftSettings.value
                val animeNow = latestIsAnime.value
                val wantCensor = settingsNow.effectiveRemoveProfanity(animeNow)
                val wantReference = wantCensor || settingsNow.effectiveDubtitles(animeNow) || AutoDubtitle.active || settingsNow.sceneSkipEnabled
                if (wantReference && (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true))) {
                    val subtitleMeta = latestExternalSubtitles.value.firstOrNull { it.url == url }
                    val headers = subtitleMeta?.headers.orEmpty()
                    val languageHint = subtitleMeta?.language?.takeIf { it.isNotBlank() }
                        ?: PlayerSettingsRepository.uiState.value.preferredSubtitleLanguage
                    siftSubtitleJobHolder[0] = autoSyncScope.launch {
                        runCatching {
                            val body = AutomaticSubtitleSync.downloadSubtitleBody(url, headers, languageHint)
                            val parsedCues = withContext(Dispatchers.Default) { CleanCue.parse(body) }
                            if (isActive && parsedCues.isNotEmpty()) {
                                AutoDubtitle.setReferenceCues(parsedCues)
                                SiftSceneSkip.setSubtitleCues(
                                    parsedCues,
                                    latestSiftSettings.value.effectiveSceneSkip(latestIsAnime.value) &&
                                        latestSiftSettings.value.sceneSkipSubtitleClues,
                                )
                                if (wantCensor) {
                                    siftEngine.setCues(parsedCues)
                                    siftAudioListener?.onSeek(lastSnapshotHolder[0].positionMs.coerceAtLeast(0L) * 1_000L)
                                }
                            }
                            if (isActive && wantCensor) {
                                val censored = SiftSubtitleCensor.censorFile(body, SiftPreferencesRepository.matcher())
                                val ext = when {
                                    censored.trimStart().startsWith("WEBVTT") -> "vtt"
                                    censored.contains("[Events]", ignoreCase = true) -> "ass"
                                    else -> "srt"
                                }
                                val subDir = DesktopStorage.cacheDir.resolve("subtitles").toFile().also { it.mkdirs() }
                                val outFile = File(subDir, "sift-censored-${url.hashCode()}.$ext")
                                outFile.writeText(censored)
                                controller.setSubtitleUri(outFile.absolutePath)
                            }
                        }
                    }
                }
            }

            override fun selectSubtitleTrack(index: Int) {
                siftSubtitleJobHolder[0]?.cancel()
                siftSubtitleJobHolder[0] = null
                siftEngine.setCues(null)
                dubtitleCoordinator.activeSubtitleUrl = null
                siftSubtitleReload[0] = null
                controller.selectSubtitleTrack(index)
            }

            override fun clearExternalSubtitle() {
                siftSubtitleJobHolder[0]?.cancel()
                siftSubtitleJobHolder[0] = null
                siftEngine.setCues(null)
                dubtitleCoordinator.activeSubtitleUrl = null
                siftSubtitleReload[0] = null
                controller.clearExternalSubtitle()
            }

            override fun clearExternalSubtitleAndSelect(trackIndex: Int) {
                siftSubtitleJobHolder[0]?.cancel()
                siftSubtitleJobHolder[0] = null
                siftEngine.setCues(null)
                dubtitleCoordinator.activeSubtitleUrl = null
                siftSubtitleReload[0] = null
                controller.clearExternalSubtitleAndSelect(trackIndex)
            }

            override fun setSubtitleDelayMs(delayMs: Int) {
                siftEngine.setSubtitleDelayMs(delayMs)
                controller.setSubtitleDelayMs(delayMs)
            }
        }
    }

    // Shows a retimed copy of the subtitle. The copy on disk is censored or not to match the filter,
    // so its original text is kept here for when the filter changes.
    val showRetimedSubtitle: (String) -> Unit = remember(siftWrappedController) {
        { path ->
            siftSubtitleJobHolder[0]?.cancel()
            siftSubtitleJobHolder[0] = null
            val body = runCatching { File(path).takeIf { it.isFile }?.readText() }.getOrNull().orEmpty()
            val show = {
                runCatching {
                    val settingsNow = latestSiftSettings.value
                    val animeNow = latestIsAnime.value
                    val wantCensor = settingsNow.effectiveRemoveProfanity(animeNow)
                    if (body.isNotEmpty()) {
                        val cues = CleanCue.parse(body)
                        if (cues.isNotEmpty()) {
                            AutoDubtitle.setReferenceCues(cues)
                            SiftSceneSkip.setSubtitleCues(
                                cues,
                                settingsNow.effectiveSceneSkip(animeNow) && settingsNow.sceneSkipSubtitleClues,
                            )
                            if (wantCensor) {
                                siftEngine.setCues(cues)
                                siftAudioListener?.onSeek(lastSnapshotHolder[0].positionMs.coerceAtLeast(0L) * 1_000L)
                            }
                        }
                        File(path).writeText(
                            if (wantCensor) SiftSubtitleCensor.censorFile(body, SiftPreferencesRepository.matcher()) else body,
                        )
                    }
                }
                controller.setSubtitleUri(path)
            }
            siftSubtitleReload[0] = show
            show()
        }
    }
    val latestShowRetimedSubtitle = rememberUpdatedState(showRetimedSubtitle)
    val latestSiftController = rememberUpdatedState(siftWrappedController)

    val autoSyncCoordinator = remember(sourceUrl, playbackHeaders, autoSyncScope) {
        val subtitleHeaders: (String) -> Map<String, String> = { subtitleUrl ->
            latestExternalSubtitles.value
                .firstOrNull { it.url == subtitleUrl }
                ?.headers
                .orEmpty()
        }
        AutoSyncMpvCoordinator(
            scope = autoSyncScope,
            sourceUrl = sourceUrl,
            sourceHeaders = playbackHeaders,
            getSubtitleHeaders = subtitleHeaders,
            getPreferredLanguage = { PlayerSettingsRepository.uiState.value.preferredSubtitleLanguage },
            platform = DesktopAutoSyncMpvPlatform,
            audioFallbackFactory = {
                createDesktopAudioSyncFallback(
                    scope = autoSyncScope,
                    controller = controller,
                    sourceUrl = sourceUrl,
                    sourceHeaders = playbackHeaders,
                    getSubtitleHeaders = subtitleHeaders,
                    showSubtitle = { path -> latestShowRetimedSubtitle.value(path) },
                    setDelayMs = { delayMs -> latestSiftController.value.setSubtitleDelayMs(delayMs) },
                )
            },
        )
    }
    DisposableEffect(autoSyncCoordinator) {
        onDispose { autoSyncCoordinator.dispose() }
    }
    val readyController = remember(siftWrappedController, autoSyncCoordinator, singleConnection) {
        // Subtitle timing is measured from a second read of the video, so not on a one-connection source.
        if (singleConnection) return@remember siftWrappedController
        // setSubtitleUri replaces the external subtitles, so the retimed copy takes the original's place.
        autoSyncCoordinator.wrap(siftWrappedController) { _, path -> latestShowRetimedSubtitle.value(path) }
    }
    // A subtitle is censored as it loads, so turning the filter on or off mid-video loads it again.
    LaunchedEffect(sourceUrl) {
        snapshotFlow { latestSiftSettings.value.effectiveRemoveProfanity(latestIsAnime.value) }
            .drop(1)
            .collect { siftSubtitleReload[0]?.invoke() }
    }
    val latestControlsState = rememberUpdatedState(playerControlsState)
    val latestOnPlayerControlsAction = rememberUpdatedState(onPlayerControlsAction)
    val latestOnPlayerControlsEvent = rememberUpdatedState(onPlayerControlsEvent)
    val latestOnPlayerControlsScrubChange = rememberUpdatedState(onPlayerControlsScrubChange)
    val latestOnPlayerControlsScrubFinished = rememberUpdatedState(onPlayerControlsScrubFinished)
    val latestOnInitialPositionHandled = rememberUpdatedState(onInitialPositionHandled)
    val latestOnError = rememberUpdatedState(onError)
    val latestOnSnapshot = rememberUpdatedState(onSnapshot)
    val playerSettings by PlayerSettingsRepository.uiState.collectAsState()
    val decoderPriority = playerSettings.decoderPriority
    val nvidiaRtxSuperResolutionEnabled = playerSettings.nvidiaRtxSuperResolutionEnabled
    val nvidiaRtxHdrEnabled = playerSettings.nvidiaRtxHdrEnabled

    SideEffect {
        onControllerReady(readyController)
    }

    DisposableEffect(host) {
        DesktopPlayerPictureInPicture.setHost(host)
        DesktopPlayerPictureInPicture.setController(controller)
        host.onDisplayableChanged = { displayable ->
            if (!displayable) {
                hostFirstPaintComplete.value = false
                hostFirstFullSizePaintComplete.value = false
            }
        }
        host.onFirstPaint = {
            hostFirstPaintComplete.value = true
        }
        host.onFirstFullSizePaint = {
            hostFirstFullSizePaintComplete.value = true
        }
        onDispose {
            DesktopPlayerPictureInPicture.release()
            host.onDisplayableChanged = null
            host.onFirstPaint = null
            host.onFirstFullSizePaint = null
        }
    }

    LaunchedEffect(controller) {
        controller.setControlCallbacks(
            onAction = { action -> latestOnPlayerControlsAction.value(action) },
            onEvent = { type, value -> latestOnPlayerControlsEvent.value(type, value) },
            onScrubChange = { positionMs -> latestOnPlayerControlsScrubChange.value(positionMs) },
            onScrubFinished = { positionMs -> latestOnPlayerControlsScrubFinished.value(positionMs) },
        )
    }

    DisposableEffect(controller, sourceAvailable, sourceUrl, sourceAudioUrl, playbackHeaders, clearKeys) {
        onDispose { controller.dispose() }
    }

    // The controls overlay owns the player shortcuts. After alt-tab, desktop
    // window focus can return to the AWT/Compose host instead of the embedded
    // WebView, so explicitly hand keyboard focus back to the native controls
    // whenever the player window becomes active again.
    DisposableEffect(controller, hostFirstFullSizePaintComplete.value) {
        val uninstall = if (hostFirstFullSizePaintComplete.value) {
            controller.installWindowFocusForwarding()
        } else {
            null
        }
        onDispose { uninstall?.invoke() }
    }

    LaunchedEffect(
        controller,
        sourceAvailable,
        sourceUrl,
        sourceAudioUrl,
        playbackHeaders,
        clearKeys,
        decoderPriority,
        nvidiaRtxSuperResolutionEnabled,
        nvidiaRtxHdrEnabled,
        hostFirstFullSizePaintComplete.value,
        initialPositionMs,
        initialProgressFraction,
        initialPositionRequestKey,
    ) {
        if (!sourceAvailable || !hostFirstFullSizePaintComplete.value) {
            return@LaunchedEffect
        }
        delay(16L)
        controller.attach(
            sourceUrl = sourceUrl,
            sourceAudioUrl = sourceAudioUrl,
            sourceHeaders = playbackHeaders,
            lavfOptions = clearKeys?.let(::clearKeyLavfOptions).orEmpty(),
            playWhenReady = playWhenReady,
            initialPositionMs = initialPositionMs,
            initialProgressFraction = initialProgressFraction,
            decoderPriority = decoderPriority,
            nvidiaRtxSuperResolutionEnabled = nvidiaRtxSuperResolutionEnabled,
            nvidiaRtxHdrEnabled = nvidiaRtxHdrEnabled,
            onError = { message -> latestOnError.value(message) },
        )
        initialPositionRequestKey?.let { key ->
            latestOnInitialPositionHandled.value(key, initialPositionMs > 0L || initialProgressFraction != null)
        }
        onControllerReady(readyController)
    }

    LaunchedEffect(controller, sourceAvailable, playWhenReady) {
        if (!sourceAvailable) return@LaunchedEffect
        if (playWhenReady) {
            controller.play()
        } else {
            controller.pause()
        }
    }

    LaunchedEffect(controller, resizeMode) {
        controller.setResizeMode(resizeMode)
    }

    LaunchedEffect(controller, playerControlsState) {
        controller.updateControls(playerControlsState)
        DesktopPlayerPictureInPicture.setWindowTitle(playerControlsState.pipWindowTitle)
    }

    LaunchedEffect(controller) {
        DesktopPlayerPictureInPicture.changes.drop(1).collect {
            controller.updateControls(latestControlsState.value)
        }
    }

    val mprisPlayer = remember(controller) {
        if (DesktopHostOs.current == DesktopHostOs.LINUX) {
            LinuxMprisPlayer(onCommand = { command ->
                controller.dispatchMediaPlayback(
                    when (command) {
                        LinuxMediaCommand.Play -> true
                        LinuxMediaCommand.Pause, LinuxMediaCommand.Stop -> false
                        LinuxMediaCommand.PlayPause -> null
                    },
                )
            })
        } else {
            null
        }
    }

    DisposableEffect(mprisPlayer) {
        mprisPlayer?.start()
        onDispose { mprisPlayer?.close() }
    }

    LaunchedEffect(controller) {
        AppPresenceState.current.collect { snapshot ->
            val player = snapshot as? PresenceSnapshot.Player
            controller.setNowPlayingMetadata(player?.title, player?.episodeLabel, player?.posterUrl)
            mprisPlayer?.setMetadata(player?.title, player?.episodeLabel, player?.posterUrl)
        }
    }

    LaunchedEffect(controller) {
        desktopFullscreenChanges.drop(1).collect {
            controller.onDesktopFullscreenChanged()
        }
    }

    LaunchedEffect(controller, siftEngine, siftAudioListener, dubtitleCoordinator) {
        var lastPosMs = -1L
        var wasAutoDubActive = false
        var trackPollCounter = 0
        var cachedAudioTracks: List<AudioTrack> = emptyList()
        while (true) {
            if (!controller.isReleasing) {
                val (snapshot, paused) = withContext(Dispatchers.IO) {
                    controller.snapshot() to controller.isPausedForMediaControls()
                }
                lastSnapshotHolder[0] = snapshot
                latestOnSnapshot.value(snapshot)
                mprisPlayer?.setPlaying(!paused)

                val posMs = snapshot.positionMs.coerceAtLeast(0L)
                val posUs = posMs * 1_000L
                if (lastPosMs >= 0L && abs(posMs - lastPosMs) > 2_500L) {
                    siftEngine.onSeek(posUs)
                    siftAudioListener?.onSeek(posUs)
                }
                lastPosMs = posMs
                siftAudioListener?.playheadUs = posUs

                DubtitleStatus.currentContentKey?.let { key -> dubtitleCoordinator.setContentKey(key) }
                if (trackPollCounter == 0 || cachedAudioTracks.isEmpty()) {
                    cachedAudioTracks = runCatching { withContext(Dispatchers.IO) { controller.getAudioTracks() } }.getOrDefault(cachedAudioTracks)
                }
                trackPollCounter = (trackPollCounter + 1) % 15
                val audioTracks = cachedAudioTracks
                val selectedAudioLang = audioTracks.firstOrNull { it.isSelected }?.language
                val allAudioLangs = audioTracks.mapNotNull { it.language?.takeIf { l -> l.isNotBlank() } }
                val nextIsAnime = DubtitleStatus.isAnimeContent || SiftContentClassifier.isAnime(
                    contentType = DubtitleStatus.contentType,
                    videoId = DubtitleStatus.currentContentKey,
                    parentMetaId = DubtitleStatus.parentMetaId,
                    streamText = DubtitleStatus.sourceName,
                    audioLanguages = allAudioLangs,
                )
                if (nextIsAnime != siftIsAnime.value) {
                    siftIsAnime.value = nextIsAnime
                    dubtitleCoordinator.setAnimeContent(nextIsAnime)
                }
                dubtitleCoordinator.isEnglishAudio = SiftDubtitleCoordinator.isEnglishOrUnknownAudio(selectedAudioLang)

                val sNow = latestSiftSettings.value
                val autoDubNow = AutoDubtitle.active
                if (autoDubNow && !wasAutoDubActive) {
                    dubtitleCoordinator.pauseForAutoDubtitle()
                    siftAudioListener?.onAutoDubtitleActivated(posUs)
                }
                wasAutoDubActive = autoDubNow
                if (autoDubNow) {
                    val recentWords = siftEngine.heardBetween(
                        (posUs - 20_000_000L).coerceAtLeast(0L),
                        Long.MAX_VALUE,
                    )
                    val censorFn = if (sNow.effectiveRemoveProfanity(nextIsAnime)) {
                        SiftPreferencesRepository.matcher()::censor
                    } else {
                        null
                    }
                    AutoDubtitle.update(
                        words = recentWords,
                        playheadUs = posUs,
                        censor = censorFn,
                        coveredUntilUs = siftAudioListener?.coveredUntilUs ?: Long.MAX_VALUE,
                    )
                    SiftDubtitleCacheUploader.onProgress(DubtitleStatus.currentContentKey, snapshot.durationMs)
                }

                if (sNow.effectiveMuteProfanity(nextIsAnime)) {
                    siftEngine.tick(posUs)
                } else if (autoDubNow) {
                    siftEngine.pruneHeardBefore(posUs - 25_000_000L)
                }
            }
            delay(100L)
        }
    }

    // The muting itself runs on its own, off the UI thread. It used to be a step of the loop above,
    // which only came round every 100 ms plus however long the UI was busy, so swears muted late.
    LaunchedEffect(controller, siftEngine) {
        withContext(Dispatchers.IO) {
            while (true) {
                val wordMute = latestSiftSettings.value.effectiveMuteProfanity(siftIsAnime.value) &&
                    !siftEngine.schedule.isEmpty
                val positionUs = if (wordMute && !controller.isReleasing) controller.audioPositionUs() else null
                val decision = positionUs?.let { siftEngine.schedule.decide(it, SIFT_MUTE_LEAD_US, SIFT_UNMUTE_LEAD_US) }
                controller.setSiftMuted(decision?.muted == true || SiftSceneSkip.state.value.muteAudio)
                // Often near an edge, rarely otherwise. 100 ms at most, so a seek into a swear is caught.
                val untilEdgeMs = (decision?.untilChangeUs ?: Long.MAX_VALUE) / 1_000L
                delay((untilEdgeMs - SIFT_MUTE_EDGE_MARGIN_MS).coerceIn(10L, 100L))
            }
        }
    }

    val pipChanges by DesktopPlayerPictureInPicture.changes.collectAsState()
    val isInPip = pipChanges >= 0 && DesktopPlayerPictureInPicture.isEnabled

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        // SwingPanel keeps the stable AWT host. PiP moves only the native player
        // surface to the independent window, so Compose never loses its host peer.
        CompositionLocalProvider(LocalDensity provides platformDensity) {
            SwingPanel(
                factory = { host },
                modifier = if (isInPip) {
                    Modifier
                        .align(Alignment.BottomEnd)
                        .requiredSize(1.dp)
                } else if (hostFirstPaintComplete.value) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier
                        .align(Alignment.BottomEnd)
                        .requiredSize(1.dp)
                },
                background = Color.Black,
            )
        }

        // Placeholder overlay shown when video has moved to PiP window
        if (isInPip) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(24.dp),
                ) {
                    Text(
                        text = playerControlsState.pipPlaceholderTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = { DesktopPlayerPictureInPicture.clear() },
                    ) {
                        Text(playerControlsState.pipRestoreLabel)
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopStubPlayerSurface(
    modifier: Modifier,
    initialPositionRequestKey: String?,
    onInitialPositionHandled: (key: String, handled: Boolean) -> Unit,
    onControllerReady: (PlayerEngineController) -> Unit,
    onSnapshot: (PlayerPlaybackSnapshot) -> Unit,
) {
    val controller = remember { DesktopStubPlayerController() }

    LaunchedEffect(controller) {
        onControllerReady(controller)
        onSnapshot(PlayerPlaybackSnapshot(isLoading = false))
    }

    LaunchedEffect(initialPositionRequestKey) {
        initialPositionRequestKey?.let { key -> onInitialPositionHandled(key, false) }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "Desktop in-app playback is not available yet.",
            color = Color.White,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

private class DesktopStubPlayerController : PlayerEngineController {
    override fun play() = Unit
    override fun pause() = Unit
    override fun seekTo(positionMs: Long) = Unit
    override fun seekBy(offsetMs: Long) = Unit
    override fun retry() = Unit
    override fun setPlaybackSpeed(speed: Float) = Unit
    override fun getAudioTracks(): List<AudioTrack> = emptyList()
    override fun getSubtitleTracks(): List<SubtitleTrack> = emptyList()
    override fun applyAudioLanguagePreferences(languages: List<String>) = Unit
    override fun selectAudioTrack(index: Int) = Unit
    override fun selectSubtitleTrack(index: Int) = Unit
    override fun setSubtitleUri(url: String) = Unit
    override fun clearExternalSubtitle() = Unit
    override fun clearExternalSubtitleAndSelect(trackIndex: Int) = Unit
}
