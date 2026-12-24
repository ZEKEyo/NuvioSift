package com.nuvio.app.features.player

import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.model.LiveTvLoadReport
import com.nuvio.app.features.livetv.player.LiveTvPlayback
import com.nuvio.app.isDesktop
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import kotlin.time.TimeSource

/** A clean EOF is a dropped connection for a continuous channel, not the end of a movie. */
internal class LiveTvEndRecovery {
    private val started = TimeSource.Monotonic.markNow()
    private var playingSinceMs: Long? = null
    private var lastPlayingSampleMs: Long? = null
    private var lastPlayingPositionMs: Long? = null
    private var playingProgressMs = 0L
    private var handledGeneration: Int? = null
    private var attempts = 0

    internal data class Retry(val attempt: Int, val delayMs: Long)

    fun observe(generation: Int, snapshot: PlayerPlaybackSnapshot, nowMs: Long = started.elapsedNow().inWholeMilliseconds): Retry? {
        if (snapshot.isPlaying) {
            val since = playingSinceMs ?: nowMs.also { playingSinceMs = it }
            val previousSample = lastPlayingSampleMs
            val previousPosition = lastPlayingPositionMs
            if (previousSample != null && previousPosition != null) {
                // Sliding live windows can move backwards. Count forward playback rather
                // than position from the first sample; timestamp jumps cannot buy health.
                val elapsed = (nowMs - previousSample).coerceAtLeast(0L)
                val advanced = (snapshot.positionMs - previousPosition).coerceIn(0L, elapsed)
                playingProgressMs = (playingProgressMs + advanced).coerceAtMost(HEALTHY_PLAYBACK_MS)
            }
            lastPlayingSampleMs = nowMs
            lastPlayingPositionMs = snapshot.positionMs
            if (nowMs - since >= HEALTHY_PLAYBACK_MS && playingProgressMs >= HEALTHY_PLAYBACK_MS) attempts = 0
        } else clearPlayingProgress()
        if (!snapshot.isEnded || handledGeneration == generation || attempts >= 6) return null
        handledGeneration = generation
        return Retry(++attempts, (attempts * 2_000L).coerceAtMost(10_000L))
    }

    fun handled(generation: Int): Boolean = handledGeneration == generation

    fun cancel(resetAttempts: Boolean) {
        handledGeneration = null
        clearPlayingProgress()
        if (resetAttempts) attempts = 0
    }

    private fun clearPlayingProgress() {
        playingSinceMs = null
        lastPlayingSampleMs = null
        lastPlayingPositionMs = null
        playingProgressMs = 0L
    }

    private companion object {
        const val HEALTHY_PLAYBACK_MS = 10_000L
    }
}

internal fun PlayerScreenRuntime.cancelLiveEndReconnect(resetAttempts: Boolean = false) {
    liveEndReconnectJob?.cancel()
    liveEndReconnectJob = null
    liveEndRecovery.cancel(resetAttempts)
}

internal fun PlayerScreenRuntime.reopenLiveSource() {
    activeInitialPositionMs = 0L
    activeInitialProgressFraction = null
    initialSeekApplied = true
    initialLoadCompleted = false
    errorMessage = null
    // A new native owner has no track selections, even when it exposes an identical list.
    trackPreferenceRestoreApplied = false
    preferredAudioSelectionApplied = false
    appliedAudioPreferences = null
    preferredSubtitleSelectionApplied = false
    isUserExplicitAudioSelection = false
    isUserExplicitSubtitleSelection = false
    hasScannedTextTracksOnce = false
    playerController = null
    playerControllerSourceUrl = null
    playbackSnapshot = PlayerPlaybackSnapshot()
    playbackSnapshotKey = null
    livePlaybackGeneration++
    // Windows keeps its native window and player surface, and loads the channel in it again.
    if (isDesktop) playerLifecycleController?.retry()
}

/** Called by both native engines' snapshot callback, including EOFs with no onError callback. */
internal fun PlayerScreenRuntime.handleLivePlaybackEnd(
    snapshot: PlayerPlaybackSnapshot,
    playbackKey: PlaybackKey,
    generation: Int,
    autoReconnect: () -> Boolean = { LiveTvPreferences.settings.value.autoReconnect },
    nowMs: Long? = null,
) {
    if (playbackKey != activePlaybackKey || generation != livePlaybackGeneration) return
    if (isContinuousLivePlayback && credentialRefreshJob?.isActive == true) return
    if (!isContinuousLivePlayback || !shouldPlay || !autoReconnect()) {
        cancelLiveEndReconnect()
        // A replay of a show still on air ends where the provider's copy ended: carry on.
        if (snapshot.isEnded && shouldPlay && carryOnCatchup(snapshot, playbackKey, generation)) return
        if (snapshot.isEnded) {
            shouldPlay = false
            controlsVisible = !playerControlsLocked
        }
        return
    }
    val retry = if (nowMs == null) liveEndRecovery.observe(generation, snapshot)
        else liveEndRecovery.observe(generation, snapshot, nowMs)
    if (!snapshot.isEnded) return
    if (retry != null) {
        LiveTvLoadReport.add("Live TV: connection ended; reconnecting (try ${retry.attempt})")
        liveEndReconnectJob = scope.launch {
            delay(retry.delayMs)
            if (playbackKey != activePlaybackKey || generation != livePlaybackGeneration ||
                !shouldPlay || !isContinuousLivePlayback || !autoReconnect()) return@launch
            // Recreate the owner instead of preparing its completed source again. That also
            // discards its finite buffered file and prevents a Range/resume at the old EOF.
            reopenLiveSource()
            liveEndReconnectJob = null
        }
    } else if (!liveEndRecovery.handled(generation)) {
        shouldPlay = false
        controlsVisible = !playerControlsLocked
        // Shown at once, then in the phone's language as soon as the text is read.
        val lost = "Lost the connection to this live channel. Select play or choose another channel."
        errorMessage = lost
        scope.launch {
            runCatching { getString(Res.string.livetv_error_connection_lost) }.getOrNull()?.let {
                if (errorMessage == lost) errorMessage = it
            }
        }
        LiveTvLoadReport.add("Live TV: stopped after six reconnects without sustained playback")
    }
}

/**
 * A live channel that stops moving without an error or an end (as on the TV): after 15 s it's
 * reloaded; a second freeze within 3 minutes (or a channel that never started twice) asks for a
 * backup feed of the same station instead.
 */
internal class LiveTvFreezeWatch {
    enum class Action { RELOAD, BACKUP }

    private var generation = Int.MIN_VALUE
    private var lastPositionMs = Long.MIN_VALUE
    private var lastProgressAtMs = Long.MIN_VALUE
    private var started = false
    private var neverStarted = 0
    private val recentStalls = ArrayDeque<Long>()

    fun observe(generation: Int, snapshot: PlayerPlaybackSnapshot, watching: Boolean, nowMs: Long): Action? {
        if (generation != this.generation) {
            this.generation = generation
            lastPositionMs = Long.MIN_VALUE
            lastProgressAtMs = nowMs
            started = false
        }
        val moved = snapshot.isPlaying && snapshot.positionMs != lastPositionMs
        lastPositionMs = snapshot.positionMs
        if (!watching) { lastProgressAtMs = nowMs; return null }
        if (moved && lastProgressAtMs != Long.MIN_VALUE) {
            lastProgressAtMs = nowMs
            if (!started && snapshot.videoHeight > 0) { started = true; neverStarted = 0 }
            return null
        }
        if (nowMs - lastProgressAtMs < STALL_MS) return null
        lastProgressAtMs = nowMs
        if (started) {
            recentStalls.addLast(nowMs)
            while (recentStalls.isNotEmpty() && nowMs - recentStalls.first() > FREEZE_WINDOW_MS) recentStalls.removeFirst()
            return if (recentStalls.size >= 2) Action.BACKUP else Action.RELOAD
        }
        neverStarted++
        return if (neverStarted >= 2) Action.BACKUP else Action.RELOAD
    }

    /** After a switch to a backup: the next freeze reloads first again. */
    fun switched() { recentStalls.clear(); neverStarted = 0 }

    val wasStarted: Boolean get() = started

    companion object {
        const val STALL_MS = 15_000L
        const val FREEZE_WINDOW_MS = 3 * 60_000L
    }
}

/**
 * A catch-up replay reached its end (as on the TV): when it had caught up with what's on now, the
 * channel plays live; when the provider sent less than the show, the rest of the show is asked for
 * from where it ended. False: it just ends.
 */
private fun PlayerScreenRuntime.carryOnCatchup(snapshot: PlayerPlaybackSnapshot, playbackKey: PlaybackKey, generation: Int): Boolean {
    val url = activeSourceUrl ?: return false
    if (!LiveTvPlayback.owns(activeProviderAddonId) || !LiveTvPlayback.isCatchup(url)) return false
    // Already on its way to the next part (the ended snapshot can be reported more than once).
    if (credentialRefreshJob?.isActive == true) return true
    val next = LiveTvPlayback.catchupEnded(url, snapshot.positionMs) ?: return false
    when (next) {
        is LiveTvPlayback.CatchupEnd.Live -> {
            LiveTvLoadReport.add("Catch-up: caught up with ${next.channel.name}; playing it live")
            switchLiveChannel(next.channel, null)
        }
        is LiveTvPlayback.CatchupEnd.More -> {
            LiveTvLoadReport.add("Catch-up \"${next.program.title}\": the provider's copy ended ${next.offsetMs / 60_000} min in; asking for the rest")
            cancelLiveEndReconnect(resetAttempts = true)
            credentialRefreshJob?.cancel()
            credentialRefreshJob = scope.launch {
                val launchId = runCatching {
                    LiveTvPlayback.prepareCatchup(next.channel, next.program, profileId, next.offsetMs, next.carried)
                }.getOrNull()
                val launch = launchId?.let { PlayerLaunchStore.get(it) }
                launchId?.let { PlayerLaunchStore.remove(it) }
                if (launch == null || playbackKey != activePlaybackKey || generation != livePlaybackGeneration) {
                    if (launch == null) { shouldPlay = false; controlsVisible = !playerControlsLocked }
                    return@launch
                }
                flushWatchProgress()
                errorMessage = null
                activeSourceUrl = launch.sourceUrl
                activeSourceAudioUrl = null
                activeSourceHeaders = sanitizePlaybackHeaders(launch.sourceHeaders)
                activeStalkerMediaPolicy = launch.stalkerMediaPolicy
                activeSourceResponseHeaders = sanitizePlaybackResponseHeaders(null)
                activeStreamType = launch.streamType
                activeSourceIdentityKey = "url:${launch.sourceUrl}"
                activeSourceFilename = null
                activeStreamFilename = sourceFilenameFromUrl(launch.sourceUrl)
                activeInitialPositionMs = launch.initialPositionMs
                activeInitialProgressFraction = null
            }
        }
    }
    return true
}
