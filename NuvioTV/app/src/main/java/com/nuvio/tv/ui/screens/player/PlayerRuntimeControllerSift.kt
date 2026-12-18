package com.nuvio.tv.ui.screens.player

import android.net.Uri
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.util.Log
import androidx.media3.common.text.Cue
import androidx.media3.extractor.text.CuesWithTiming
import com.nuvio.tv.ui.screens.player.sift.siftAnalysisFormat
import com.nuvio.tv.ui.screens.player.sift.CleanCue
import com.nuvio.tv.ui.screens.player.sift.SiftAudio
import com.nuvio.tv.ui.screens.player.sift.SiftListener
import com.nuvio.tv.ui.screens.player.sift.SiftMpvReader
import com.nuvio.tv.ui.screens.player.sift.ProfanityMatcher
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.update

/**
 * Sift profanity filter, wired into the player.
 *
 * With "Remove Profanity" on (subtitle settings), every subtitle, built-in or from an addon, is
 * censored on screen, and swears are muted:
 *  - Listening on: audio is heard ahead of playback and transcribed on-device, and each swear is
 *    placed on the exact word ([com.nuvio.tv.ui.screens.player.sift.SiftEngine]).
 *    ExoPlayer is silenced sample-accurately in its audio output; libmpv via its mute property.
 *  - Listening off, or a swear that can't be placed: the subtitle line is muted.
 * Subtitles from the Sift addon also carry an invisible U+2060 marker on each swear's span.
 */
internal const val SIFT_MUTE_MARK = '⁠'

private const val SIFT_TICK_MS = 30L
private const val SIFT_LOG_TAG = "Sift"
private const val SIFT_PAD_MS = 120L
private const val SIFT_SEEK_US = 2_500_000L
private const val SIFT_HEAD_START_JUMP_US = 20_000_000L
private const val SIFT_HEAD_START_US = 5_000_000L
private const val SIFT_HEAD_START_MAX_MS = 8_000L
private val siftMatcher: ProfanityMatcher = ProfanityMatcher.standard()

/** Read by the subtitle renderers, which run outside the controller. */
internal object SiftDisplay {
    @Volatile var censor: Boolean = false

    fun censorText(text: String): String = if (censor) siftMatcher.censor(text) else text

    fun censorCues(cues: List<Cue>): List<Cue> {
        if (!censor || cues.isEmpty()) return cues
        var changed = false
        val out = cues.map { cue ->
            val text = cue.text ?: return@map cue
            val hits = siftMatcher.find(text)
            if (hits.isEmpty()) return@map cue
            changed = true
            val censored = SpannableStringBuilder(text)
            for (hit in hits) {
                for (i in hit[0] until hit[1]) if (!censored[i].isWhitespace()) censored.replace(i, i + 1, "*")
            }
            cue.buildUpon().setText(censored).build()
        }
        return if (changed) out else cues
    }
}

internal fun PlayerRuntimeController.startSift() {
    siftJob?.cancel()
    siftJob = scope.launch {
        launch { subtitleCueTracker.state.collect { onSiftVisibleText(it) } }
        while (isActive) {
            runCatching { siftTick() }
                .onFailure { Log.w(PlayerRuntimeController.TAG, "Sift: ${it.message}") }
            delay(SIFT_TICK_MS)
        }
    }
}

private fun PlayerRuntimeController.siftTick() {
    val style = currentPlayerSettingsForReport.subtitleStyle
    val uiSnapshot = _uiState.value
    val audioLangs = uiSnapshot.audioTracks.mapNotNull { it.language?.takeIf { l -> l.isNotBlank() } }
    val streamText = listOfNotNull(currentFilename, uiSnapshot.currentStreamName).joinToString(" ")
    val isAnime = com.nuvio.tv.core.sift.SiftContentClassifier.isAnime(
        contentType = contentType,
        videoId = videoId,
        parentMetaId = contentId,
        streamText = streamText,
        audioLanguages = audioLangs,
    )
    if (com.nuvio.tv.ui.screens.player.dubtitle.DubtitleStatus.isAnimeContent != isAnime) {
        com.nuvio.tv.core.sift.SiftDiagnostics.record(
            "Session",
            "isAnime=$isAnime (type=${contentType ?: "-"}, id=${videoId ?: contentId ?: "-"}, tracks=${audioLangs.joinToString(",")})",
        )
    }
    com.nuvio.tv.ui.screens.player.dubtitle.DubtitleStatus.isAnimeContent = isAnime
    com.nuvio.tv.ui.screens.player.dubtitle.DubtitleStatus.showTitle = contentName?.takeIf { it.isNotBlank() }
    com.nuvio.tv.ui.screens.player.dubtitle.DubtitleStatus.season = currentSeason
    com.nuvio.tv.ui.screens.player.dubtitle.DubtitleStatus.episode = currentEpisode
    val dubtitlesAllowed = style.effectiveDubtitles(isAnime)
    com.nuvio.tv.ui.screens.player.dubtitle.DubtitleStatus.enabled = dubtitlesAllowed
    if (!dubtitlesAllowed) {
        com.nuvio.tv.ui.screens.player.dubtitle.DubtitleStatus.hunting = false
        com.nuvio.tv.ui.screens.player.dubtitle.DubtitleStatus.publishMeter(null)
        com.nuvio.tv.ui.screens.player.dubtitle.DubtitleStatus.publishProgress(null)
    }
    com.nuvio.tv.core.sift.SiftLastUsed.enabled = style.siftLastUsed
    val currentShowKey = contentId?.takeIf { it.isNotBlank() } ?: com.nuvio.tv.core.sift.LastUsedMatcher.showKey(videoId)
    com.nuvio.tv.core.sift.SiftLastUsed.currentShowKey = currentShowKey
    com.nuvio.tv.ui.screens.player.dubtitle.DubtitleStatus.autoSwitch = style.siftDubtitleAutoSwitch
    val knowledgeTag = "$currentShowKey|$isAnime|${contentName.orEmpty()}"
    if (currentShowKey != null && siftLastKnowledgeTag != knowledgeTag) {
        siftLastKnowledgeTag = knowledgeTag
        com.nuvio.tv.core.sift.SiftShowKnowledge.prepareForShow(
            context = context,
            scope = scope,
            showKey = currentShowKey,
            showTitle = contentName,
            isAnime = isAnime,
        )
    }
    if (siftDubtitleSource !== siftEngine) {
        val engine = siftEngine
        siftDubtitleSource = engine
        com.nuvio.tv.ui.screens.player.dubtitle.DubtitleStatus.extraHeard = {
            engine.heardBetween(0L, Long.MAX_VALUE).map { it.startUs / 1_000L to it.text }
        }
    }
    val cleanProfanityActive = style.effectiveCleanProfanity(isAnime)
    val autoDubActive = com.nuvio.tv.ui.screens.player.dubtitle.AutoDubtitle.active
    val sceneSkipActive = style.siftSceneSkipEnabled
    val episodeKeyForScene = videoId?.takeIf { it.isNotBlank() } ?: contentId
    if (sceneSkipActive) {
        com.nuvio.tv.core.sift.SiftSceneSkip.prepareForContent(
            context = context,
            contentKey = episodeKeyForScene,
            fetchCommunity = style.siftSceneSkipCommunity,
        )
    }
    if (!cleanProfanityActive && !autoDubActive && !sceneSkipActive) {
        com.nuvio.tv.ui.screens.player.dubtitle.DubtitleStatus.siftListening = false
        if (SiftDisplay.censor || siftListener != null || siftCueKey != null) stopSift()
        return
    }
    SiftDisplay.censor = cleanProfanityActive
    siftEngine.setLogger { Log.i(SIFT_LOG_TAG, it) }
    // While the dubtitle search runs, "Listen to everything" waits; profanity lines are still heard.
    // The auto-generated dubtitle needs everything transcribed, search or not.
    val listenAll = autoDubActive ||
        (cleanProfanityActive && style.cleanSwearsListenAll && !com.nuvio.tv.ui.screens.player.dubtitle.DubtitleStatus.hunting)
    val shouldListen = autoDubActive || (cleanProfanityActive && style.cleanSwearsListen)
    siftEngine.setOptions(siftMatcher, shouldListen, listenAll, SIFT_PAD_MS)
    siftEngine.setNoisySafe(style.siftNoisyWholeLine)
    SiftAudio.schedule = if (cleanProfanityActive) siftEngine.schedule else null

    if (siftStreamUrl != currentStreamUrl) {
        // Another film or episode: start over.
        stopSiftListening()
        siftEngine.reset()
        siftCueKey = null
        siftStreamUrl = currentStreamUrl
        com.nuvio.tv.ui.screens.player.dubtitle.AutoDubtitle.active = false
        com.nuvio.tv.ui.screens.player.dubtitle.AutoDubtitle.clearReference()
        com.nuvio.tv.ui.screens.player.dubtitle.AutoDubtitle.clearTranscript()
        siftHeadStartPending = cleanProfanityActive
        siftHeadStartDeadlineMs = SystemClock.elapsedRealtime() + SIFT_HEAD_START_MAX_MS
        Log.i(
            SIFT_LOG_TAG,
            "Nuvio ${com.nuvio.tv.BuildConfig.VERSION_NAME} (${com.nuvio.tv.BuildConfig.VERSION_CODE}), " +
                "Sift build ${com.nuvio.tv.BuildConfig.SIFT_BUILD} (${com.nuvio.tv.BuildConfig.SIFT_COMMIT.take(7)})"
        )
    }

    val posMs = currentPlaybackPositionMs() ?: return
    val posUs = posMs * 1_000L
    SiftAudio.audioDelayUs = audioDelayUs.get()
    val jumpUs = abs(posUs - siftLastPosUs)
    if (jumpUs > SIFT_SEEK_US) {
        siftEngine.onSeek(posUs)
        // Only trigger Head Start hold on large jumps (> 20 s); never pause on ±10 s skips.
        if (cleanProfanityActive && jumpUs > SIFT_HEAD_START_JUMP_US) {
            siftHeadStartPending = true
            siftHeadStartDeadlineMs = SystemClock.elapsedRealtime() + SIFT_HEAD_START_MAX_MS
        }
    }
    siftLastPosUs = posUs

    if (shouldListen) ensureSiftListening(style.siftExpectSwears, style.siftVerifyMutes) else stopSiftListening()
    // Sift only covers all speech with "Listen to everything" on; otherwise just the profanity lines.
    com.nuvio.tv.ui.screens.player.dubtitle.DubtitleStatus.siftListening = siftListener != null && listenAll
    siftListener?.let { listener ->
        listener.playheadUs = posUs
        // Back off only while the player is actually short of data (buffering, or under 3 s buffered).
        // The stalls we saw were the network, not the processor, so a stricter back-off just made
        // the speech model fall behind after every start and seek.
        listener.playerStarved = _exoPlayer?.let { exo ->
            exo.playbackState == androidx.media3.common.Player.STATE_BUFFERING ||
                exo.bufferedPosition - exo.currentPosition < 3_000L
        } ?: false
    }
    siftHeadStart(posUs, cleanProfanityActive && style.siftHeadStart && style.cleanSwearsListen)
    if (siftHolding) siftListener?.playerStarved = false
    refreshSiftCues()
    val sceneSkipState = com.nuvio.tv.core.sift.SiftSceneSkip.tick(
        posMs = posMs,
        enabled = sceneSkipActive,
        actionId = style.siftSceneSkipAction,
        censorFn = if (cleanProfanityActive) siftMatcher::censor else null,
    )
    if (sceneSkipState.pendingAutoSeekMs != null) {
        val targetMs = com.nuvio.tv.core.sift.SiftSceneSkip.consumePendingAutoSeek()
        if (targetMs != null) {
            onEvent(PlayerEvent.OnSeekTo(targetMs))
        }
    }
    if (cleanProfanityActive) {
        siftEngine.tick(posUs)
        applySiftMute(posUs)
    } else {
        if (autoDubActive) {
            siftEngine.pruneHeardBefore(posUs - 25_000_000L)
        }
        val sceneMute = sceneSkipState.muteAudio
        if (isUsingMpvEngine()) {
            if (sceneMute != siftMpvMuted) {
                siftMpvMuted = sceneMute
                runCatching { mpvView?.setProfanityMute(sceneMute) }
            }
        } else {
            if (sceneMute != siftExoMuted) {
                siftExoMuted = sceneMute
                runCatching { _exoPlayer?.volume = if (sceneMute) 0f else 1f }
            }
        }
        siftLineMuted = false
    }
    if (com.nuvio.tv.ui.screens.player.dubtitle.AutoDubtitle.active) {
        // Pass full look-ahead heard words + listener coverage so lines render whole (never word-by-word).
        val words = siftEngine.heardBetween((posUs - 20_000_000L).coerceAtLeast(0L), Long.MAX_VALUE)
            .map { Triple(it.startUs, it.endUs, it.text) }
        val censorFn: ((String) -> String)? = if (cleanProfanityActive) siftMatcher::censor else null
        val coveredUs = siftListener?.coveredUntilUs?.takeIf { it > 0L } ?: Long.MAX_VALUE
        com.nuvio.tv.ui.screens.player.dubtitle.AutoDubtitle.update(words, posUs, censorFn, coveredUs)
        val episodeKey = videoId?.takeIf { it.isNotBlank() } ?: contentId
        val durMs = _exoPlayer?.duration?.takeIf { it > 0L } ?: 0L
        com.nuvio.tv.core.sift.SiftDubtitleCacheUploader.maybeUpload(
            scope = scope,
            enabled = style.siftShareAiDubtitles,
            contentKey = episodeKey,
            durationMs = durMs,
            forceFinal = false,
        )
    }
    logSiftSummary(posUs)
}

/**
 * Nuvio Sift: shows subtitles written from the heard speech instead of a subtitle file.
 * Runs completely independently of Profanity Filter (only requires the English speech model).
 */
internal fun PlayerRuntimeController.selectAutoDubtitle(subtitle: com.nuvio.tv.domain.model.Subtitle) {
    // Capture currently loaded sidecar cues into AutoDubtitle BEFORE disabling subtitles
    // so character names, punctuation, and signs/SFX are preserved even with Profanity Filter off.
    if (sidecarTimedCues.isNotEmpty()) {
        val offsetUs = subtitleDelayUs.get() - audioDelayUs.get()
        val clean = sidecarTimedCues.toCleanCues().map { it.shifted(offsetUs) }
        com.nuvio.tv.ui.screens.player.dubtitle.AutoDubtitle.setReferenceCues(clean)
    }
    cancelAutomaticSubtitleSync()
    disableSubtitles()
    com.nuvio.tv.ui.screens.player.dubtitle.AutoDubtitle.active = true
    Log.i(
        SIFT_LOG_TAG,
        if (com.nuvio.tv.ui.screens.player.dubtitle.DubtitleStatus.isAnimeContent) {
            "auto-generated dubtitle on"
        } else {
            "AI live captions on"
        },
    )
    _uiState.update {
        it.copy(
            selectedAddonSubtitle = subtitle,
            selectedSubtitleTrackIndex = -1,
            showSubtitleOverlay = true,
            showControls = true
        )
    }
}

/** Updates SiftLastUsed whenever the user switches streams inside the player. */
internal fun PlayerRuntimeController.rememberSiftLastUsedStream(stream: com.nuvio.tv.domain.model.Stream) {
    val showKey = contentId?.takeIf { it.isNotBlank() }
        ?: com.nuvio.tv.core.sift.LastUsedMatcher.showKey(videoId)
    val text = listOfNotNull(
        stream.behaviorHints?.filename,
        stream.title,
        stream.name,
        stream.description,
    ).joinToString(" ")
    com.nuvio.tv.core.sift.SiftLastUsed.rememberSource(context, showKey, stream.addonName, text)
    com.nuvio.tv.ui.screens.player.dubtitle.DubtitleStatus.sourceName =
        stream.behaviorHints?.filename ?: stream.title ?: stream.name
}

/**
 * Head start (setting, off by default): after a start or seek, holds playback (up to
 * [SIFT_HEAD_START_MAX_MS]) until speech is transcribed [SIFT_HEAD_START_US] ahead, so swears right
 * after a jump are heard rather than guessed. ExoPlayer only. Pressing play during the wait plays.
 */
private fun PlayerRuntimeController.siftHeadStart(posUs: Long, wanted: Boolean) {
    val exo = _exoPlayer
    if (!siftHeadStartPending) return
    if (!wanted || exo == null || isUsingMpvEngine()) {
        siftHeadStartPending = false
        if (siftHolding) {
            siftHolding = false
            exo?.playWhenReady = true
        }
        return
    }
    val ahead = siftEngine.transcribedAheadUs(posUs)
    val ready = ahead != Long.MIN_VALUE && ahead >= SIFT_HEAD_START_US
    val timedOut = SystemClock.elapsedRealtime() > siftHeadStartDeadlineMs
    if (ready || timedOut) {
        siftHeadStartPending = false
        if (siftHolding) {
            siftHolding = false
            exo.playWhenReady = true
            Log.i(SIFT_LOG_TAG, "head start: playing (${if (ready) "heard ${ahead / 100_000L / 10.0}s ahead" else "waited the maximum"})")
        }
        return
    }
    if (!siftHolding) {
        if (!exo.playWhenReady) return // paused by the user: nothing to hold
        siftHolding = true
        exo.playWhenReady = false
        Log.i(SIFT_LOG_TAG, "head start: waiting for Sift to listen ahead")
    } else if (exo.playWhenReady) {
        // The user pressed play during the wait.
        siftHolding = false
        siftHeadStartPending = false
    }
}

/** Every 10 s: how far ahead speech is transcribed and what was decided (adb logcat -s Sift). */
private fun PlayerRuntimeController.logSiftSummary(posUs: Long) {
    val now = SystemClock.elapsedRealtime()
    if (now - siftSummaryAtMs < 10_000L) return
    siftSummaryAtMs = now
    val ahead = siftEngine.transcribedAheadUs(posUs)
    val aheadText = if (ahead == Long.MIN_VALUE) "-" else "${ahead / 100_000L / 10.0}s"
    val listener = siftListener
    Log.i(
        SIFT_LOG_TAG,
        "summary at ${posUs / 1_000_000L}s: ${listener?.status ?: "not listening"}, transcribed ahead=$aheadText, " +
            "queued=${listener?.pendingSegments ?: 0}, segments=${listener?.segmentsHeard ?: 0}, " +
            "cues=${if (siftEngine.cuesKnown()) "known ahead" else "built-in/unknown"}, ${siftEngine.stats()}, " +
            "player=${if (isUsingMpvEngine()) "mpv" else if (SiftAudio.outputIsPcm) "exo pcm" else "exo passthrough"}, " +
            "audioDelay=${audioDelayUs.get() / 1000}ms"
    )
}

private fun PlayerRuntimeController.ensureSiftListening(expectSwears: Boolean, verifyMutes: Boolean) {
    val listener = siftListener ?: SiftListener(context, siftEngine, expectSwears, verifyMutes).also {
        siftListener = it
        SiftAudio.listener = it
    }
    val now = SystemClock.elapsedRealtime()
    if (now - siftTrackCheckAtMs > 1_000L) {
        siftTrackCheckAtMs = now
        _exoPlayer?.let {
            val analysis = it.currentTracks.siftAnalysisFormat()
            if (analysis?.id != listener.selectedAudioFormat?.id) {
                Log.i(SIFT_LOG_TAG, "listening to audio track ${analysis?.id} ${analysis?.sampleMimeType} " +
                    "${analysis?.channelCount}ch ${analysis?.language ?: ""} ${analysis?.label ?: ""}")
            }
            listener.selectedAudioFormat = analysis
        }
    }
    val mpv = isUsingMpvEngine()
    if (mpv && siftMpvReader == null && currentStreamUrl.isNotBlank()) {
        siftMpvReader = SiftMpvReader(
            uri = Uri.parse(currentStreamUrl),
            dataSourceFactory = PlayerPlaybackNetworking.createDataSourceFactory(context, currentHeaders),
            sink = listener,
            playheadMs = { siftLastPosUs / 1_000L },
        ).also { it.start() }
    } else if (!mpv && siftMpvReader != null) {
        siftMpvReader?.stop()
        siftMpvReader = null
    }
}

private fun PlayerRuntimeController.stopSiftListening() {
    siftMpvReader?.stop()
    siftMpvReader = null
    siftListener?.let {
        if (SiftAudio.listener === it) SiftAudio.listener = null
        it.release()
    }
    siftListener = null
}

/** Addon subtitles are known ahead: load all their lines so swears are decided before they play. */
private fun PlayerRuntimeController.refreshSiftCues() {
    val subtitle = _uiState.value.selectedAddonSubtitle
    val offsetUs = subtitleDelayUs.get() - audioDelayUs.get()
    // ExoPlayer's sidecar lines are what is actually shown (AutoSync may have retimed them): prefer
    // them, and reload whenever they are replaced. libmpv loads the file itself, so fetch it.
    val sidecar = sidecarTimedCues.takeIf { activeSidecarSubtitleKey != null && it.isNotEmpty() && !isUsingMpvEngine() }
    val key = subtitle?.let { "${it.url}|$offsetUs|${sidecar?.let(System::identityHashCode) ?: 0}" }
    if (key == siftCueKey) return
    siftCueKey = key
    siftCueJob?.cancel()
    if (subtitle == null || subtitle.url == com.nuvio.tv.ui.screens.player.dubtitle.AutoDubtitle.URL) {
        siftEngine.setCues(null)
        return
    }
    if (sidecar != null) {
        val clean = sidecar.toCleanCues().map { it.shifted(offsetUs) }
        com.nuvio.tv.ui.screens.player.dubtitle.AutoDubtitle.setReferenceCues(clean)
        com.nuvio.tv.core.sift.SiftSceneSkip.setSubtitleCues(
            cues = clean,
            detectClues = currentPlayerSettingsForReport.subtitleStyle.siftSceneSkipSubtitleClues,
        )
        siftEngine.setCues(clean)
        return
    }
    siftEngine.setCues(null) // until loaded, behave as for built-in subtitles
    siftCueJob = scope.launch {
        val fetched = withContext(Dispatchers.IO) {
            runCatching { CleanCue.parse(fetchSubtitleText(subtitle.url, subtitle.headers.orEmpty())) }
                .onFailure { Log.w(PlayerRuntimeController.TAG, "Sift: subtitle download failed: ${it.message}") }
                .getOrNull()
        }
        if (siftCueKey == key && !fetched.isNullOrEmpty()) {
            val shifted = fetched.map { it.shifted(offsetUs) }
            com.nuvio.tv.ui.screens.player.dubtitle.AutoDubtitle.setReferenceCues(shifted)
            com.nuvio.tv.core.sift.SiftSceneSkip.setSubtitleCues(
                cues = shifted,
                detectClues = currentPlayerSettingsForReport.subtitleStyle.siftSceneSkipSubtitleClues,
            )
            siftEngine.setCues(shifted)
        }
    }
}

// The addon splits each swear line into pieces (before / the swear / after). Join them back into
// one line, as when the file is parsed directly, so one line isn't treated as three lines.
private fun List<CuesWithTiming>.toCleanCues(): List<CleanCue> =
    CleanCue.joinMarkerSplits(
        mapNotNull { timed ->
            val text = timed.cues.mapNotNull { it.text?.toString() }.joinToString("\n")
            if (text.isBlank() || timed.startTimeUs == androidx.media3.common.C.TIME_UNSET) null
            else CleanCue(timed.startTimeUs, timed.endTimeUs, text)
        }.sortedBy { it.startUs }
    )

private fun CleanCue.shifted(offsetUs: Long): CleanCue =
    if (offsetUs == 0L) this
    else CleanCue(startUs + offsetUs, endUs + offsetUs, text, markerSpans.map { longArrayOf(it[0] + offsetUs, it[1] + offsetUs) })

private fun fetchSubtitleText(url: String, headers: Map<String, String>): String {
    val connection = URL(url).openConnection()
    connection.connectTimeout = 10_000
    connection.readTimeout = 15_000
    headers.forEach { (k, v) -> connection.setRequestProperty(k, v) }
    try {
        val bytes = connection.getInputStream().use { it.readBytes() }
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            String(bytes, charset("windows-1252"))
        }
    } finally {
        (connection as? HttpURLConnection)?.disconnect()
    }
}

/** A line appeared on screen (any engine, any subtitle). */
private fun PlayerRuntimeController.onSiftVisibleText(state: SubtitleCueState) {
    if (!SiftDisplay.censor) return
    val text = if (state.visible) state.text else ""
    if (text == siftLastText) return
    siftLastText = text
    val posUs = (currentPlaybackPositionMs() ?: 0L) * 1_000L
    siftLineMuted = text.isNotEmpty() && siftEngine.onVisibleLine(text, posUs)
    applySiftMute(posUs)
}

private fun PlayerRuntimeController.applySiftMute(posUs: Long) {
    // The mute schedule is in the film's audio time. With an audio delay, the audio heard at the
    // current position is delay away from it (both players play audio later for a positive delay).
    val delayUs = audioDelayUs.get()
    val sceneMute = com.nuvio.tv.core.sift.SiftSceneSkip.state.value.muteAudio
    if (isUsingMpvEngine()) {
        val scheduled = siftEngine.schedule.isMuted(posUs - delayUs)
        val want = scheduled || siftLineMuted || sceneMute
        if (want != siftMpvMuted) {
            siftMpvMuted = want
            mpvView?.setProfanityMute(want)
        }
        return
    }
    // ExoPlayer: scheduled words are silenced in the audio output itself; the volume is only used
    // for whole-line fallbacks, passthrough audio, and Scene Skip Hide+Mute mode.
    val scheduled = siftEngine.schedule.isMuted(posUs + delayUs)
    val want = siftLineMuted || sceneMute || (scheduled && !SiftAudio.outputIsPcm)
    if (want != siftExoMuted) {
        siftExoMuted = want
        _exoPlayer?.volume = if (want) 0f else 1f
    }
}

/** A player is being torn down or rebuilt: never carry a mute into the next one. */
internal fun PlayerRuntimeController.onSiftPlayerReleased() {
    val style = currentPlayerSettingsForReport.subtitleStyle
    val episodeKey = videoId?.takeIf { it.isNotBlank() } ?: contentId
    val durMs = _exoPlayer?.duration?.takeIf { it > 0L } ?: 0L
    com.nuvio.tv.core.sift.SiftDubtitleCacheUploader.maybeUpload(
        scope = scope,
        enabled = style.siftShareAiDubtitles,
        contentKey = episodeKey,
        durationMs = durMs,
        forceFinal = true,
    )
    if (siftExoMuted) runCatching { _exoPlayer?.volume = 1f }
    if (siftMpvMuted) runCatching { mpvView?.setProfanityMute(false) }
    siftExoMuted = false
    siftMpvMuted = false
    siftLineMuted = false
    siftLastText = null
}

internal fun PlayerRuntimeController.stopSift() {
    SiftDisplay.censor = false
    stopSiftListening()
    if (SiftAudio.schedule === siftEngine.schedule) SiftAudio.schedule = null
    siftCueJob?.cancel()
    siftCueJob = null
    siftCueKey = null
    siftEngine.reset()
    onSiftPlayerReleased()
}

/** Diagnostics line for logs / the stats overlay. */
internal fun PlayerRuntimeController.siftStatus(): String =
    "Sift ${siftListener?.status ?: "not listening"} ${siftEngine.stats()}"

/** A cue that carries only the marker (the addon's "mute only" track): keep it off the screen. */
internal fun Cue.isSiftMarkerOnly(): Boolean {
    val t = text ?: return false
    return t.isNotEmpty() && t.all { it == SIFT_MUTE_MARK || it.isWhitespace() }
}

internal fun List<Cue>.withoutSiftMarkerOnly(): List<Cue> =
    if (none { it.isSiftMarkerOnly() }) this else filterNot { it.isSiftMarkerOnly() }


/** Nuvio Sift: what identifies a subtitle across episodes (its name and file name). */
internal fun siftSubtitleText(subtitle: com.nuvio.tv.domain.model.Subtitle): String =
    listOfNotNull(subtitle.label, subtitle.id, subtitle.url.substringAfterLast('/').substringBefore('?'))
        .joinToString("\n")
