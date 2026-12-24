package com.nuvio.app.features.livetv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.player.PlatformPlayerSurface
import com.nuvio.app.core.ui.LocalVerticalBarPadding
import com.nuvio.app.features.player.PlayerNowPlayingInfo
import com.nuvio.app.features.player.PlayerResizeMode
import com.nuvio.app.features.trailer.TrailerPlaybackSource
import com.nuvio.app.features.trailer.TrailerPlaybackState
import com.nuvio.app.features.trailer.TrailerPlaybackResolver
import platform.Foundation.NSNotificationCenter
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

private suspend fun resolveYouTubeMusicStream(videoId: String, profileId: Int): String? {
    val watchUrl = "https://www.youtube.com/watch?v=$videoId"
    val maxKbps = IosMediaStorage.readIntPreference(profileId, "music", "stream_quality_kbps", 320)
        .coerceIn(96, 320)
    val resolved = TrailerPlaybackResolver.resolveFromYouTubeUrl(watchUrl, maxKbps)
    return resolved?.audioUrl?.takeIf(String::isNotBlank)
        ?: resolved?.videoUrl?.takeIf(String::isNotBlank)
        ?: TrailerPlaybackResolver.resolveSingleUrlFromYouTubeUrl(watchUrl)
}

/** The iOS engine belongs to the app host so Music keeps playing across page navigation. */
internal object IosMusicPlayback {
    val state = TrailerPlaybackState()
    var source by mutableStateOf<TrailerPlaybackSource?>(null)
        private set
    var queue by mutableStateOf<List<IosMusicTrack>>(emptyList())
        private set
    var index by mutableStateOf(-1)
        private set
    var profile by mutableStateOf<Int?>(null)
        private set
    var listenSession by mutableIntStateOf(0)
        private set
    var activeSourceName by mutableStateOf<String?>(null)
        private set
    var shuffle by mutableStateOf(false)
    var repeatMode by mutableIntStateOf(0) // 0 off, 1 all, 2 one
    var fadeSeconds by mutableIntStateOf(0)
    var nowPlayingRequested by mutableStateOf(false)
        private set
    private var sleepTimerEndMark: TimeMark? = null
    private var playbackGeneration = 0
    private var recordedListenSession = -1
    private var streamRecoveryTriedFor: String? = null
    private var pendingRecoverySeek: Pair<String, Long>? = null
    var sleepTimerRemainingMs by mutableStateOf<Long?>(null)
        private set
    val current get() = if (source == null) null else queue.getOrNull(index)

    fun hasRecordedListen(session: Int): Boolean = recordedListenSession == session

    fun recordQualifiedListen(profileId: Int, track: IosMusicTrack, session: Int) {
        if (profile != profileId || current?.id != track.id || listenSession != session || recordedListenSession == session) return
        recordedListenSession = session
        IosMediaStorage.recordMusicListen(profileId, track)
    }

    fun requestNowPlaying() {
        if (!MediaPages.available) return
        nowPlayingRequested = true
        MediaPages.open(MediaPages.MUSIC)
    }

    fun consumeNowPlayingRequest() {
        nowPlayingRequested = false
    }

    fun restoreQueue(profileId: Int, tracks: List<IosMusicTrack>) {
        if (!MediaPages.available) return
        if (profile != null || tracks.isEmpty()) return
        profile = profileId
        queue = tracks
        index = -1
    }

    fun updateAudioEffects(profileId: Int) {
        if (profile != profileId) return
        state.controller?.configureMusicAudioEffects(
            skipSilence = IosMediaStorage.readBoolPreference(profileId, "music", "skip_silence", false),
            equalizerPreset = IosMediaStorage.readStringPreference(profileId, "music", "equalizer_preset", "OFF"),
        )
    }

    fun updateFadeSeconds(profileId: Int, seconds: Int) {
        val selected = seconds.coerceIn(0, 10)
        IosMediaStorage.writeIntPreference(profileId, "music", "fade_seconds", selected)
        if (profile == profileId) {
            fadeSeconds = selected
            applyMusicFade(state.snapshot)
        }
    }

    fun applyMusicFade(snapshot: com.nuvio.app.features.player.PlayerPlaybackSnapshot = state.snapshot) {
        val controller = state.controller ?: return
        val fadeMs = fadeSeconds * 1_000L
        if (fadeMs <= 0L || snapshot.durationMs <= 0L) {
            controller.setMusicFadeVolume(1f)
            return
        }
        val fadeIn = (snapshot.positionMs.toFloat() / fadeMs.toFloat()).coerceIn(0f, 1f)
        val remaining = (snapshot.durationMs - snapshot.positionMs).coerceAtLeast(0L)
        val fadeOut = (remaining.toFloat() / fadeMs.toFloat()).coerceIn(0f, 1f)
        controller.setMusicFadeVolume(minOf(fadeIn, fadeOut))
    }

    suspend fun play(profileId: Int, tracks: List<IosMusicTrack>, start: Int, sources: IosMusicSources) {
        if (!MediaPages.available) return
        if (start !in tracks.indices) return
        val generation = ++playbackGeneration
        state.controller?.setMusicFadeVolume(1f)
        streamRecoveryTriedFor = current?.id
        pendingRecoverySeek = null
        state.error = null
        val wasReady = state.playWhenReady
        val track = tracks[start]
        var resolvedSourceName = track.sourceName ?: when {
            track.uri.startsWith("youtube:") -> "YouTube Music"
            track.uri.startsWith("navidrome:") -> "Navidrome"
            track.uri.startsWith("webdav:") -> "WebDAV"
            track.uri.startsWith("addon:") -> "Music add-on"
            track.uri.startsWith("file:") -> "On this device"
            track.uri.startsWith("download:") -> "Downloads"
            else -> "Music source"
        }
        val uri = try {
            when {
                track.uri.startsWith("navidrome:") -> sources.streamUrl(track)
                track.uri.startsWith("webdav:") -> track.uri.removePrefix("webdav:")
                track.uri.startsWith("addon:") -> sources.addonStream(track).let { stream ->
                    resolvedSourceName = stream.sourceName
                    stream.url
                }
                track.uri.startsWith("download:") -> {
                    val downloadId = track.uri.removePrefix("download:")
                    DownloadsRepository.findPlayableMusicDownloadByVideoId(downloadId)
                        ?.let(DownloadsRepository::playableLocalFileUri)
                        ?: error("This downloaded music file is no longer available.")
                }
                track.uri.startsWith("youtube:") -> {
                    val videoId = track.uri.removePrefix("youtube:")
                    val localFile = DownloadsRepository.findPlayableMusicDownloadByVideoId(videoId)
                        ?.let(DownloadsRepository::playableLocalFileUri)
                    if (localFile != null) {
                        resolvedSourceName = "Downloads"
                        localFile
                    } else {
                        val preferredAddon = if (IosMediaStorage.readBoolPreference(profileId, "music", "prefer_addon_sources", false)) {
                            sources.addons.matchingStream(track)
                        } else null
                        if (preferredAddon != null) {
                            resolvedSourceName = preferredAddon.sourceName
                            preferredAddon.url
                        } else {
                            requireNotNull(
                                resolveYouTubeMusicStream(videoId, profileId),
                            ) { "YouTube Music could not resolve a playable audio stream on this build." }
                        }
                    }
                }
                else -> track.uri
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (generation != playbackGeneration) return
            state.controller?.pause()
            state.error = failure.message ?: "This track could not be played."
            state.snapshot = state.snapshot.copy(isPlaying = false, isLoading = false, isEnded = false)
            return
        }
        if (generation != playbackGeneration) return
        val headers = if (track.uri.startsWith("webdav:")) sources.webDavHeaders(uri) else emptyMap()
        state.controller?.pause()
        profile = profileId
        fadeSeconds = IosMediaStorage.readIntPreference(profileId, "music", "fade_seconds", 0).coerceIn(0, 10)
        queue = tracks
        index = start
        listenSession += 1
        recordedListenSession = -1
        activeSourceName = resolvedSourceName
        IosMediaStorage.writeMusicShelf(profileId, "queue", tracks)
        state.changePresentation()
        if (!wasReady) state.togglePlayback()
        state.error = null
        source = TrailerPlaybackSource(videoUrl = uri, headers = headers)
        streamRecoveryTriedFor = null
        IosMediaStorage.addMusicHistory(profileId, track)
    }

    /** Refresh an expired YouTube Music URL once and resume at the point playback stopped. */
    suspend fun recoverExpiredYouTubeStream(
        profileId: Int,
        errorMessage: String,
    ): Boolean {
        if (!MediaPages.available) return false
        val track = current ?: return false
        if (
            profile != profileId ||
            !track.uri.startsWith("youtube:") ||
            activeSourceName != "YouTube Music" ||
            streamRecoveryTriedFor == track.id ||
            !state.playWhenReady
        ) return false
        val status = Regex("\\b(403|410|416)\\b").find(errorMessage)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (status !in setOf(403, 410, 416)) return false
        val resumePosition = state.snapshot.positionMs.coerceAtLeast(0L)
        if (resumePosition == 0L) return false

        streamRecoveryTriedFor = track.id
        val generation = ++playbackGeneration
        state.error = null
        state.snapshot = state.snapshot.copy(isPlaying = false, isLoading = true, isEnded = false)
        return try {
            val videoId = track.uri.removePrefix("youtube:")
            val freshUrl = withTimeout(15_000L) {
                resolveYouTubeMusicStream(videoId, profileId)
            } ?: error("YouTube Music did not return a replacement playback stream.")
            if (generation != playbackGeneration || profile != profileId || current?.id != track.id) return true

            state.controller?.pause()
            state.changePresentation()
            state.snapshot = state.snapshot.copy(
                positionMs = resumePosition,
                isPlaying = false,
                isLoading = true,
                isEnded = false,
            )
            pendingRecoverySeek = track.id to resumePosition
            activeSourceName = "YouTube Music"
            source = TrailerPlaybackSource(videoUrl = freshUrl)
            true
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (generation == playbackGeneration && profile == profileId && current?.id == track.id) {
                state.snapshot = state.snapshot.copy(isPlaying = false, isLoading = false, isEnded = false)
                state.error = "The YouTube Music playback URL expired. Retry to look up a fresh stream."
            }
            true
        }
    }

    fun pause() {
        if (state.snapshot.isEnded) return
        if (state.playWhenReady) state.togglePlayback()
        state.controller?.pause()
    }

    fun toggle() {
        if (!MediaPages.available) return
        state.togglePlayback()
    }

    fun setSleepTimer(minutes: Int?) {
        if (minutes == null) {
            sleepTimerEndMark = null
            sleepTimerRemainingMs = null
        } else {
            require(minutes in 1..180)
            val durationMs = minutes * 60_000L
            sleepTimerEndMark = TimeSource.Monotonic.markNow() + durationMs.milliseconds
            sleepTimerRemainingMs = durationMs
        }
    }

    fun updateSleepTimer() {
        val deadline = sleepTimerEndMark ?: return
        val remaining = (-deadline.elapsedNow()).inWholeMilliseconds.coerceAtLeast(0L)
        sleepTimerRemainingMs = remaining
        if (remaining == 0L) {
            sleepTimerEndMark = null
            sleepTimerRemainingMs = null
            pause()
        }
    }

    suspend fun enqueue(profileId: Int, track: IosMusicTrack, sources: IosMusicSources) {
        if (!MediaPages.available) return
        if (queue.isEmpty() || profile != profileId) {
            play(profileId, listOf(track), 0, sources)
        } else {
            queue = queue + track
            IosMediaStorage.writeMusicShelf(profileId, "queue", queue)
        }
    }

    suspend fun next(sources: IosMusicSources, automatic: Boolean = false) {
        val owner = profile ?: return
        if (repeatMode == 2 && automatic) {
            play(owner, queue, index, sources)
        } else if (shuffle && queue.size > 1) {
            val choices = queue.indices.filter { it != index }
            play(owner, queue, choices[Random.nextInt(choices.size)], sources)
        } else if (index + 1 in queue.indices) {
            play(owner, queue, index + 1, sources)
        } else if (repeatMode == 1 && queue.isNotEmpty()) {
            play(owner, queue, 0, sources)
        }
    }

    suspend fun previous(sources: IosMusicSources) {
        if (state.snapshot.positionMs > 3_000L) {
            state.seekTo(0L)
        } else if (index > 0) {
            play(profile ?: return, queue, index - 1, sources)
        }
    }

    fun removeQueued(position: Int) {
        if (position <= index || position !in queue.indices) return
        queue = queue.toMutableList().also { it.removeAt(position) }
        profile?.let { IosMediaStorage.writeMusicShelf(it, "queue", queue) }
    }

    fun moveQueued(from: Int, to: Int) {
        if (from <= index || to <= index || from !in queue.indices || to !in queue.indices) return
        queue = queue.toMutableList().also { rows ->
            val item = rows.removeAt(from)
            rows.add(to, item)
        }
        profile?.let { IosMediaStorage.writeMusicShelf(it, "queue", queue) }
    }

    fun seekTo(positionMs: Long) = state.seekTo(positionMs)

    fun updatePlaybackSpeed(profileId: Int, speed: Float) {
        val supported = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        val selected = supported.minByOrNull { kotlin.math.abs(it - speed) } ?: 1f
        IosMediaStorage.writeFloatPreference(profileId, "music", "playback_speed", selected)
        if (profile == profileId) state.controller?.setPlaybackSpeed(selected)
    }

    fun stop(preserveSavedQueue: Boolean = true) {
        playbackGeneration++
        streamRecoveryTriedFor = null
        pendingRecoverySeek = null
        setSleepTimer(null)
        if (!preserveSavedQueue) profile?.let { IosMediaStorage.writeMusicShelf(it, "queue", emptyList()) }
        state.controller?.setMusicFadeVolume(1f)
        state.controller?.pause()
        state.controller?.clearNowPlayingInfo()
        state.controller = null
        fadeSeconds = 0
        source = null
        activeSourceName = null
        queue = emptyList()
        index = -1
        profile = null
        state.error = null
        state.snapshot = state.snapshot.copy(isPlaying = false, isLoading = false)
    }

    fun pendingRecoveryPosition(trackId: String): Long? =
        pendingRecoverySeek?.takeIf { it.first == trackId }?.second

    fun clearPendingRecoveryPosition(trackId: String) {
        if (pendingRecoverySeek?.first == trackId) pendingRecoverySeek = null
    }
}

@Composable
internal fun IosMusicPlaybackHost() {
    val settings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    val profile by LiveTvPreferences.activeProfile.collectAsStateWithLifecycle()
    val state = IosMusicPlayback.state
    val musicEnabled = MediaPages.available && settings.musicEnabled
    LaunchedEffect(musicEnabled, profile) {
        if (musicEnabled) {
            IosMusicPartyManager.stopUnlessProfile(profile)
            IosMusicShareManager.stopUnlessProfile(profile)
            if (IosMusicPlayback.profile != null && IosMusicPlayback.profile != profile) {
                IosMusicPlayback.stop(preserveSavedQueue = true)
            }
        } else {
            IosMusicPartyManager.stop()
            IosMusicShareManager.stop()
            IosMusicPlayback.stop(preserveSavedQueue = true)
        }
    }
    if (IosMusicPlayback.profile != null && IosMusicPlayback.profile != profile) {
        return
    }
    if (!musicEnabled) {
        return
    }
    val source = IosMusicPlayback.source ?: return
    val sources = remember(profile) { IosMusicSources(profile) }
    val lastFm = remember(profile) { IosLastFmScrobbler(profile) }
    val track = IosMusicPlayback.current
    val listenSession = IosMusicPlayback.listenSession
    LaunchedEffect(profile) {
        snapshotFlow {
            val currentTrack = IosMusicPlayback.current
            val snapshot = IosMusicPlayback.state.snapshot
            listOf(currentTrack, snapshot.positionMs, snapshot.durationMs, snapshot.isPlaying)
        }.collect { values ->
            val currentTrack = values.getOrNull(0) as? IosMusicTrack ?: return@collect
            if (IosMusicPlayback.profile != profile) return@collect
            val position = values.getOrNull(1) as? Long ?: 0L
            val duration = values.getOrNull(2) as? Long ?: 0L
            val playing = values.getOrNull(3) as? Boolean ?: false
            try {
                lastFm.onPlayback(currentTrack, position, duration, playing)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Scrobbling is best-effort and must never interrupt playback.
            }
        }
    }
    LaunchedEffect(track?.id) {
        val currentTrack = track ?: return@LaunchedEffect
        if (!currentTrack.uri.startsWith("navidrome:")) return@LaunchedEffect
        var listenedMs = 0L
        var announced = false
        var submitted = false
        while (IosMusicPlayback.current?.id == currentTrack.id) {
            if (state.snapshot.isPlaying) {
                if (!announced) {
                    announced = true
                    runCatching { sources.scrobble(currentTrack, submission = false) }
                }
                kotlinx.coroutines.delay(1_000)
                listenedMs += 1_000L
                val durationMs = parseMusicDurationMs(currentTrack.duration)
                if (!submitted && durationMs >= 30_000L && listenedMs >= minOf(durationMs / 2, 240_000L)) {
                    submitted = true
                    runCatching { sources.scrobble(currentTrack, submission = true) }
                }
            } else {
                kotlinx.coroutines.delay(500)
            }
        }
    }
    LaunchedEffect(profile, track?.id, listenSession) {
        val currentTrack = track ?: return@LaunchedEffect
        if (IosMusicPlayback.profile != profile) return@LaunchedEffect
        val durationMs = parseMusicDurationMs(currentTrack.duration)
        val thresholdMs = if (durationMs > 0L) minOf(30_000L, durationMs / 2) else 30_000L
        var listenedMs = 0L
        var submitted = IosMusicPlayback.hasRecordedListen(listenSession)
        var lastTick = TimeSource.Monotonic.markNow()
        while (IosMusicPlayback.current?.id == currentTrack.id && IosMusicPlayback.listenSession == listenSession) {
            kotlinx.coroutines.delay(1_000L)
            if (state.snapshot.isPlaying) {
                listenedMs += lastTick.elapsedNow().inWholeMilliseconds.coerceIn(0L, 2_000L)
                if (!submitted && listenedMs >= thresholdMs) {
                    submitted = true
                    IosMusicPlayback.recordQualifiedListen(profile, currentTrack, listenSession)
                }
            }
            lastTick = TimeSource.Monotonic.markNow()
        }
    }
    LaunchedEffect(state.snapshot.isEnded, state.presentationId) {
        if (state.snapshot.isEnded && IosMediaStorage.readBoolPreference(profile, "music", "autoplay_next", true)) {
            try {
                IosMusicPlayback.next(sources, automatic = true)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                state.error = failure.message ?: "The next track could not be played."
            }
        }
    }
    LaunchedEffect(profile) {
        while (true) {
            kotlinx.coroutines.delay(1_000L)
            IosMusicPlayback.updateSleepTimer()
        }
    }
    LaunchedEffect(profile, track?.id) {
        snapshotFlow { state.error }.collect { message ->
            if (!message.isNullOrBlank()) IosMusicPlayback.recoverExpiredYouTubeStream(profile, message)
        }
    }
    LaunchedEffect(profile, track?.id, state.presentationId) {
        val currentTrack = track ?: return@LaunchedEffect
        val resumePosition = IosMusicPlayback.pendingRecoveryPosition(currentTrack.id) ?: return@LaunchedEffect
        val readySnapshot = withTimeoutOrNull(15_000L) {
            snapshotFlow { state.snapshot }.first { it.durationMs > 0L && !it.isLoading }
        }
        if (IosMusicPlayback.profile != profile || IosMusicPlayback.current?.id != currentTrack.id) return@LaunchedEffect
        IosMusicPlayback.clearPendingRecoveryPosition(currentTrack.id)
        if (readySnapshot == null) {
            state.error = "The YouTube Music stream refreshed, but playback could not resume at the previous position."
        } else {
            state.seekTo(resumePosition.coerceAtMost(readySnapshot.durationMs))
        }
    }
    LaunchedEffect(profile, track?.id, state.presentationId, IosMusicPlayback.fadeSeconds) {
        snapshotFlow { state.snapshot }.collect(IosMusicPlayback::applyMusicFade)
    }
    DisposableEffect(settings.musicBackgroundPlay) {
        val observer = NSNotificationCenter.defaultCenter.addObserverForName(
            name = UIApplicationDidEnterBackgroundNotification,
            `object` = null,
            queue = null,
        ) { if (!settings.musicBackgroundPlay) IosMusicPlayback.pause() }
        onDispose { NSNotificationCenter.defaultCenter.removeObserver(observer) }
    }
    key(state.presentationId) {
        PlatformPlayerSurface(
            sourceUrl = source.videoUrl,
            sourceHeaders = source.headers,
            modifier = Modifier.size(1.dp).alpha(0.01f),
            playWhenReady = state.playWhenReady,
            resizeMode = PlayerResizeMode.Fit,
            useNativeController = false,
            onControllerReady = { controller ->
                state.controller = controller
                controller.setPlaybackSpeed(IosMediaStorage.readFloatPreference(profile, "music", "playback_speed", 1f).coerceIn(0.5f, 2f))
                IosMusicPlayback.updateAudioEffects(profile)
                controller.setMusicFadeVolume(if (IosMusicPlayback.fadeSeconds > 0) 0f else 1f)
                state.currentTrackMetadata()?.let(controller::updateNowPlayingMetadata)
            },
            onSnapshot = { snapshot -> state.snapshot = snapshot },
            onError = { state.error = it },
        )
    }
}

@Composable
internal fun IosMusicMiniPlayer() {
    val profile by LiveTvPreferences.activeProfile.collectAsStateWithLifecycle()
    val track = IosMusicPlayback.current ?: return
    if (profile != IosMusicPlayback.profile) return
    val state = IosMusicPlayback.state
    val snapshot = state.snapshot
    val sources = remember(profile) { IosMusicSources(profile) }
    val scope = rememberCoroutineScope()
    val progress = if (snapshot.durationMs > 0L) {
        (snapshot.positionMs.toFloat() / snapshot.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    fun runPlaybackAction(action: suspend () -> Unit) {
        scope.launch {
            try {
                action()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                state.error = failure.message ?: "Music playback could not be updated."
            }
        }
    }

    Box(
        Modifier.fillMaxSize()
            .padding(LocalVerticalBarPadding.current)
            .padding(WindowInsets.safeDrawing.asPaddingValues()),
    ) {
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .fillMaxWidth()
                .clickable(onClick = IosMusicPlayback::requestNowPlaying),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 4.dp,
            shadowElevation = 4.dp,
        ) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 8.dp, top = 7.dp, bottom = 7.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (track.thumbnailUrl.isNotBlank()) {
                        AsyncImage(
                            model = track.thumbnailUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(42.dp).clip(RoundedCornerShape(8.dp)),
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { runPlaybackAction { IosMusicPlayback.previous(sources) } }) {
                        Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous")
                    }
                    IconButton(onClick = IosMusicPlayback::toggle) {
                        Icon(
                            if (snapshot.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (snapshot.isPlaying) "Pause" else "Play",
                        )
                    }
                    IconButton(onClick = { runPlaybackAction { IosMusicPlayback.next(sources) } }) {
                        Icon(Icons.Rounded.SkipNext, contentDescription = "Next")
                    }
                    IconButton(onClick = { IosMusicPlayback.stop(preserveSavedQueue = true) }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Stop music")
                    }
                }
                Box(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(2.dp)
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f)),
                ) {
                    Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
                }
            }
        }
    }
}

internal fun parseMusicDurationMs(value: String): Long {
    val parts = value.split(':').mapNotNull(String::toLongOrNull)
    if (parts.isEmpty()) return 0L
    val seconds = parts.fold(0L) { total, part -> total * 60L + part }
    return seconds * 1_000L
}

private fun TrailerPlaybackState.currentTrackMetadata(): PlayerNowPlayingInfo? {
    val track = IosMusicPlayback.current ?: return null
    return PlayerNowPlayingInfo(title = track.title, subtitle = track.artist)
}
