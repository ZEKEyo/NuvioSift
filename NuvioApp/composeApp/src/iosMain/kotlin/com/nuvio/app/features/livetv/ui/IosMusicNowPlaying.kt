/*
 * Copyright (C) 2026 ghbarker
 * Adapted from Nuvio One M touch media screens (4039fe24) through Mobile PR #139.
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile/pull/139
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.nuvio.app.features.trailer.TrailerPlaybackResolver
import com.nuvio.app.features.trailer.TrailerPlaybackSource
import com.nuvio.app.features.trailer.TrailerPlaybackState
import com.nuvio.app.features.trailer.TrailerPlayer
import com.nuvio.app.features.player.PlayerMediaInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_done
import nuvio.composeapp.generated.resources.ios_music_refresh_stream_info
import nuvio.composeapp.generated.resources.ios_music_sleep_timer
import nuvio.composeapp.generated.resources.ios_music_sleep_timer_cancel
import nuvio.composeapp.generated.resources.ios_music_sleep_timer_running
import nuvio.composeapp.generated.resources.ios_music_stream_info_limit
import nuvio.composeapp.generated.resources.touch_action_close
import nuvio.composeapp.generated.resources.touch_action_play
import nuvio.composeapp.generated.resources.touch_compose_action_pause
import nuvio.composeapp.generated.resources.touch_music_signal_path_channels
import nuvio.composeapp.generated.resources.touch_music_signal_path_channels_mono
import nuvio.composeapp.generated.resources.touch_music_signal_path_channels_stereo
import nuvio.composeapp.generated.resources.touch_music_ui_add_to_playlist
import nuvio.composeapp.generated.resources.touch_music_ui_back_to_now_playing
import nuvio.composeapp.generated.resources.touch_music_ui_create_a_playlist
import nuvio.composeapp.generated.resources.touch_music_ui_create_a_playlist_then_add_songs_from_now_playing
import nuvio.composeapp.generated.resources.touch_music_ui_info
import nuvio.composeapp.generated.resources.touch_music_ui_like
import nuvio.composeapp.generated.resources.touch_music_ui_lyrics
import nuvio.composeapp.generated.resources.touch_music_ui_music_video
import nuvio.composeapp.generated.resources.touch_music_ui_new_playlist
import nuvio.composeapp.generated.resources.touch_music_ui_next_track
import nuvio.composeapp.generated.resources.touch_music_ui_now_playing_nuvio_one_music
import nuvio.composeapp.generated.resources.touch_music_ui_previous_track
import nuvio.composeapp.generated.resources.touch_music_ui_repeat_all
import nuvio.composeapp.generated.resources.touch_music_ui_repeat_one
import nuvio.composeapp.generated.resources.touch_music_ui_shuffle
import nuvio.composeapp.generated.resources.touch_music_ui_shuffle_on
import nuvio.composeapp.generated.resources.touch_music_ui_switch_to_audio
import nuvio.composeapp.generated.resources.touch_music_ui_up_next
import nuvio.composeapp.generated.resources.touch_youtube_ui_liked
import nuvio.composeapp.generated.resources.touch_youtube_ui_loading
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun IosMusicNowPlayingDialog(
    profile: Int,
    track: IosMusicTrack,
    sources: IosMusicSources,
    youtubeMusic: IosYouTubeMusicApi,
    collections: Map<String, List<IosMusicTrack>>,
    navidromePlaylists: List<IosMusicPlaylist>,
    youtubePlaylists: List<IosYouTubeMusicPlaylist>,
    isFavorite: Boolean,
    canStartRadio: Boolean,
    onToggleFavorite: () -> Unit,
    onStartRadio: () -> Unit,
    onOpenAlbum: (browseId: String, title: String, thumbnailUrl: String?) -> Unit,
    onOpenArtist: (browseId: String, name: String, thumbnailUrl: String?) -> Unit,
    onAddToCollection: (String) -> Unit,
    onCreateCollection: (String) -> Unit,
    onAddToNavidromePlaylist: (IosMusicPlaylist) -> Unit,
    onAddToYouTubePlaylist: (IosYouTubeMusicPlaylist) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val playback = IosMusicPlayback.state
    val youtubeMusicAudioBitrateKbps = remember(profile) {
        IosMediaStorage.readIntPreference(profile, "music", "stream_quality_kbps", 320).coerceIn(96, 320)
    }
    val sourceLabel = IosMusicPlayback.activeSourceName ?: track.sourceName ?: when {
        track.uri.startsWith("youtube:") -> "YouTube Music"
        track.uri.startsWith("navidrome:") -> "Navidrome"
        track.uri.startsWith("webdav:") -> "WebDAV"
        track.uri.startsWith("addon:") -> "Music add-on"
        track.uri.startsWith("file:") -> "On this device"
        track.uri.startsWith("download:") -> "Downloads"
        else -> "Music source"
    }
    var tab by remember(track.id) { mutableStateOf("Lyrics") }
    var lyrics by remember(track.id) { mutableStateOf<IosLyrics?>(null) }
    var lyricsLoading by remember(track.id) { mutableStateOf(false) }
    var lyricsError by remember(track.id) { mutableStateOf<String?>(null) }
    var lyricsRetry by remember(track.id) { mutableStateOf(0) }
    var showCollections by remember(track.id) { mutableStateOf(false) }
    var showVideoQueue by remember(track.id) { mutableStateOf(false) }
    var newCollection by remember(track.id) { mutableStateOf("") }
    var videoMode by remember(track.id) { mutableStateOf(false) }
    var videoLyricsVisible by remember(track.id) { mutableStateOf(false) }
    var showSleepTimer by remember(track.id) { mutableStateOf(false) }
    var videoLoading by remember(track.id) { mutableStateOf(false) }
    var videoSource by remember(track.id) { mutableStateOf<TrailerPlaybackSource?>(null) }
    var resumePositionMs by remember(track.id) { mutableStateOf(0L) }
    var videoRecoveryUsed by remember(track.id) { mutableStateOf(false) }
    var mediaInfo by remember(track.id) { mutableStateOf<PlayerMediaInfo?>(null) }
    var mediaInfoLoading by remember(track.id) { mutableStateOf(false) }
    val videoState = remember(track.id) { TrailerPlaybackState() }
    val listenSession = IosMusicPlayback.listenSession

    suspend fun closeVideo() {
        videoState.controller?.pause()
        videoState.controller = null
        videoMode = false
        videoSource = null
        val videoPosition = videoState.snapshot.positionMs.takeIf { it > 0L } ?: resumePositionMs
        val matchedPosition = if (playback.snapshot.durationMs > 0L) videoPosition.coerceAtMost(playback.snapshot.durationMs) else videoPosition
        if (matchedPosition > 0L) playback.seekTo(matchedPosition)
        playback.play()
    }

    LaunchedEffect(tab, track.id, lyricsRetry, videoLyricsVisible) {
        if (tab != "Lyrics" && !videoLyricsVisible) return@LaunchedEffect
        lyricsLoading = true
        lyricsError = null
        try {
            lyrics = IosMusicLyricsRepository.lyrics(track, youtubeMusic)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            lyricsError = failure.message ?: "Could not load lyrics."
        } finally {
            lyricsLoading = false
        }
    }

    LaunchedEffect(tab, track.id, playback.presentationId) {
        if (tab != "Info") return@LaunchedEffect
        mediaInfoLoading = true
        try {
            mediaInfo = playback.controller?.getMediaInfo()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            mediaInfo = null
        } finally {
            mediaInfoLoading = false
        }
    }

    LaunchedEffect(videoMode, track.id, listenSession) {
        if (!videoMode || IosMusicPlayback.profile != profile) return@LaunchedEffect
        val trackDurationMs = parseMusicDurationMs(track.duration)
        var listenedMs = 0L
        var lastTick = kotlin.time.TimeSource.Monotonic.markNow()
        while (videoMode && IosMusicPlayback.listenSession == listenSession && !IosMusicPlayback.hasRecordedListen(listenSession)) {
            kotlinx.coroutines.delay(1_000L)
            if (videoState.snapshot.isPlaying) {
                listenedMs += lastTick.elapsedNow().inWholeMilliseconds.coerceIn(0L, 2_000L)
                val durationMs = videoState.snapshot.durationMs.takeIf { it > 0L } ?: trackDurationMs
                val thresholdMs = if (durationMs > 0L) minOf(30_000L, durationMs / 2) else 30_000L
                if (listenedMs >= thresholdMs) {
                    IosMusicPlayback.recordQualifiedListen(profile, track, listenSession)
                }
            }
            lastTick = kotlin.time.TimeSource.Monotonic.markNow()
        }
    }

    LaunchedEffect(videoState.error, track.id, videoMode) {
        val status = Regex("\\b(403|410|416)\\b").find(videoState.error.orEmpty())?.groupValues?.getOrNull(1)?.toIntOrNull()
        val resume = videoState.snapshot.positionMs
        if (!videoMode || !track.uri.startsWith("youtube:") || status !in setOf(403, 410, 416) || resume <= 0L || videoRecoveryUsed) return@LaunchedEffect
        videoRecoveryUsed = true
        videoState.error = null
        videoState.changePresentation()
        videoState.snapshot = videoState.snapshot.copy(positionMs = resume, isEnded = false)
        videoSource = null
        videoLoading = true
        try {
            videoSource = requireNotNull(TrailerPlaybackResolver.resolveFromYouTubeUrl(
                "https://www.youtube.com/watch?v=${track.uri.removePrefix("youtube:")}",
                youtubeMusicAudioBitrateKbps,
            )) { "YouTube did not provide a replacement music video." }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            videoState.error = "The YouTube music video expired. Try Retry to look up a fresh stream."
        } finally {
            videoLoading = false
        }
    }

    Dialog(
        onDismissRequest = {
            if (videoMode) scope.launch { closeVideo() } else onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            if (videoMode) {
                Column(Modifier.fillMaxSize().background(Color.Black)) {
                    Row(Modifier.fillMaxWidth().padding(WindowInsets.safeDrawing.asPaddingValues()), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { scope.launch { closeVideo() } }) { Text(stringResource(Res.string.touch_music_ui_back_to_now_playing)) }
                        Text(track.title, Modifier.weight(1f), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        TextButton(onClick = { scope.launch { closeVideo() } }) { Text(stringResource(Res.string.touch_music_ui_switch_to_audio)) }
                        TextButton(onClick = { scope.launch { runCatching { IosMusicPlayback.previous(sources) } } }) { Text(stringResource(Res.string.touch_music_ui_previous_track)) }
                        TextButton(onClick = { scope.launch { runCatching { IosMusicPlayback.next(sources) } } }) { Text(stringResource(Res.string.touch_music_ui_next_track)) }
                        TextButton(onClick = { showVideoQueue = true }) { Text(stringResource(Res.string.touch_music_ui_up_next)) }
                        TextButton(onClick = { videoLyricsVisible = !videoLyricsVisible }) {
                            Text(if (videoLyricsVisible) "Hide lyrics" else stringResource(Res.string.touch_music_ui_lyrics))
                        }
                    }
                    if (videoLyricsVisible) {
                        Surface(Modifier.fillMaxWidth().height(190.dp), color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(18.dp)) {
                            IosMusicLyricsPanel(
                                lyrics = lyrics,
                                loading = lyricsLoading,
                                error = lyricsError,
                                positionMs = videoState.snapshot.positionMs,
                                onRetry = { lyrics = null; lyricsError = null; lyricsRetry++ },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    TrailerPlayer(
                        source = videoSource,
                        state = videoState,
                        isLoading = videoLoading,
                        errorMessage = null,
                        onRetry = {
                            scope.launch {
                                videoLoading = true
                                videoState.error = null
                                try {
                                    videoSource = requireNotNull(TrailerPlaybackResolver.resolveFromYouTubeUrl(
                                        "https://www.youtube.com/watch?v=${track.uri.removePrefix("youtube:")}",
                                        youtubeMusicAudioBitrateKbps,
                                    )) { "Could not find a playable music video." }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    videoState.error = failure.message ?: "Could not find a playable music video."
                                } finally {
                                    videoLoading = false
                                }
                            }
                        },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        title = track.title,
                        onExitFullscreen = { scope.launch { closeVideo() } },
                    )
                }
            } else {
                Column(
                    Modifier.fillMaxSize().padding(WindowInsets.safeDrawing.asPaddingValues()).padding(horizontal = 22.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = onDismiss) { Text("⌄") }
                        Text(stringResource(Res.string.touch_music_ui_now_playing_nuvio_one_music), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                        if (track.uri.startsWith("youtube:")) TextButton(onClick = {
                            resumePositionMs = playback.snapshot.positionMs
                            IosMusicPlayback.pause()
                            videoLoading = true
                            videoMode = true
                            scope.launch {
                                try {
                                    videoSource = requireNotNull(TrailerPlaybackResolver.resolveFromYouTubeUrl(
                                        "https://www.youtube.com/watch?v=${track.uri.removePrefix("youtube:")}",
                                        youtubeMusicAudioBitrateKbps,
                                    )) { "Could not find a playable music video." }
                                    videoState.snapshot = videoState.snapshot.copy(positionMs = resumePositionMs)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    videoSource = null
                                    lyricsError = failure.message ?: "Could not open the music video."
                                    videoMode = false
                                    playback.play()
                                } finally {
                                    videoLoading = false
                                }
                            }
                        }) { Text(stringResource(Res.string.touch_music_ui_music_video)) }
                    }

                    Text(track.title, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(listOf(track.artist, track.albumName).filterNotNull().filter(String::isNotBlank).joinToString(" · "), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Playing from $sourceLabel", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    playback.error?.let { Text(it, color = MaterialTheme.colorScheme.error, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    if (track.thumbnailUrl.isNotBlank()) AsyncImage(
                        model = track.thumbnailUrl,
                        contentDescription = "${track.title} album artwork",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().height(210.dp).clip(RoundedCornerShape(18.dp))
                            .clickable(enabled = !track.albumBrowseId.isNullOrBlank() || !track.artistBrowseId.isNullOrBlank()) {
                                val albumId = track.albumBrowseId?.takeIf(String::isNotBlank)
                                val artistId = track.artistBrowseId?.takeIf(String::isNotBlank)
                                when {
                                    albumId != null -> onOpenAlbum(albumId, track.albumName?.ifBlank { track.title } ?: track.title, track.thumbnailUrl)
                                    artistId != null -> onOpenArtist(artistId, track.artist, track.thumbnailUrl)
                                }
                            },
                    )

                    if (playback.snapshot.durationMs > 0L) {
                        Slider(
                            value = ((playback.scrubPositionMs ?: playback.snapshot.positionMs).toFloat() / playback.snapshot.durationMs).coerceIn(0f, 1f),
                            onValueChange = { playback.scrubPositionMs = (playback.snapshot.durationMs * it).toLong() },
                            onValueChangeFinished = {
                                playback.scrubPositionMs?.let(playback::seekTo)
                            },
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(nowPlayingClock(playback.scrubPositionMs ?: playback.snapshot.positionMs), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                            Text(nowPlayingClock(playback.snapshot.durationMs), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { IosMusicPlayback.shuffle = !IosMusicPlayback.shuffle }) { Text(stringResource(if (IosMusicPlayback.shuffle) Res.string.touch_music_ui_shuffle_on else Res.string.touch_music_ui_shuffle)) }
                        TextButton(onClick = {
                            scope.launch { runCatching { IosMusicPlayback.previous(sources) } }
                        }) { Text(stringResource(Res.string.touch_music_ui_previous_track)) }
                        TextButton(onClick = IosMusicPlayback::toggle) { Text(stringResource(if (playback.snapshot.isPlaying) Res.string.touch_compose_action_pause else Res.string.touch_action_play)) }
                        TextButton(onClick = {
                            scope.launch { runCatching { IosMusicPlayback.next(sources) } }
                        }) { Text(stringResource(Res.string.touch_music_ui_next_track)) }
                        TextButton(onClick = { IosMusicPlayback.repeatMode = (IosMusicPlayback.repeatMode + 1) % 3 }) {
                            Text(listOf("Repeat off", stringResource(Res.string.touch_music_ui_repeat_all), stringResource(Res.string.touch_music_ui_repeat_one))[IosMusicPlayback.repeatMode])
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onToggleFavorite) { Text(if (isFavorite) "♥ ${stringResource(Res.string.touch_youtube_ui_liked)}" else "♡ ${stringResource(Res.string.touch_music_ui_like)}") }
                        if (canStartRadio && track.uri.startsWith("youtube:")) TextButton(onClick = onStartRadio) { Text("Start radio") }
                        TextButton(onClick = { showCollections = true }) { Text(stringResource(Res.string.touch_music_ui_add_to_playlist)) }
                        TextButton(onClick = { showSleepTimer = true }) {
                            val remaining = IosMusicPlayback.sleepTimerRemainingMs
                            Text(if (remaining == null) stringResource(Res.string.ios_music_sleep_timer) else stringResource(Res.string.ios_music_sleep_timer_running, ((remaining + 59_999L) / 60_000L).toInt()))
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "Lyrics" to stringResource(Res.string.touch_music_ui_lyrics),
                            "Up Next" to stringResource(Res.string.touch_music_ui_up_next),
                            "Info" to stringResource(Res.string.touch_music_ui_info),
                        ).forEach { (name, label) ->
                            TextButton(onClick = { tab = name }) {
                                Text(label, color = if (tab == name) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    Surface(Modifier.weight(1f).fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(18.dp)) {
                        when (tab) {
                            "Lyrics" -> {
                                IosMusicLyricsPanel(
                                    lyrics = lyrics,
                                    loading = lyricsLoading,
                                    error = lyricsError,
                                    positionMs = playback.snapshot.positionMs,
                                    onRetry = { lyrics = null; lyricsError = null; lyricsRetry++ },
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            "Info" -> {
                                Column(
                                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    TextButton(enabled = !mediaInfoLoading, onClick = {
                                        scope.launch {
                                            mediaInfoLoading = true
                                            try {
                                                mediaInfo = playback.controller?.getMediaInfo()
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (_: Exception) {
                                                mediaInfo = null
                                            } finally {
                                                mediaInfoLoading = false
                                            }
                                        }
                                    }) {
                                        Text(stringResource(if (mediaInfoLoading) Res.string.touch_youtube_ui_loading else Res.string.ios_music_refresh_stream_info))
                                    }
                                    MusicInfoRow("Track", track.title)
                                    MusicInfoRow("Artist", track.artist)
                                    track.albumName?.takeIf(String::isNotBlank)?.let { MusicInfoRow("Album", it) }
                                    MusicInfoRow("Duration", track.duration.ifBlank { "Unknown" })
                                    MusicInfoRow("Source", sourceLabel)
                                    if (mediaInfoLoading) CircularProgressIndicator(Modifier.padding(8.dp))
                                    mediaInfo?.audioCodec?.let { MusicInfoRow("Audio codec", it) }
                                    mediaInfo?.audioSampleRate?.let { MusicInfoRow("Sample rate", "${it / 1_000} kHz") }
                                    mediaInfo?.audioChannels?.let { channels ->
                                        MusicInfoRow("Channels", when (channels) {
                                            1 -> stringResource(Res.string.touch_music_signal_path_channels_mono)
                                            2 -> stringResource(Res.string.touch_music_signal_path_channels_stereo)
                                            else -> stringResource(Res.string.touch_music_signal_path_channels, channels)
                                        })
                                    }
                                    mediaInfo?.audioProfiles?.firstOrNull()?.let { MusicInfoRow("Codec profile", it) }
                                    Text(stringResource(Res.string.ios_music_stream_info_limit), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            else -> {
                                val queue = IosMusicPlayback.queue
                                LazyColumn(Modifier.fillMaxSize()) {
                                    itemsIndexed(queue, key = { index, item -> "${item.id}:$index" }) { index, item ->
                                        Row(
                                            Modifier.fillMaxWidth().clickable {
                                                scope.launch { runCatching { IosMusicPlayback.play(profile, queue, index, sources) } }
                                            }.padding(horizontal = 16.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(if (index == IosMusicPlayback.index) "▶" else "", Modifier.padding(end = 10.dp), color = MaterialTheme.colorScheme.primary)
                                            Column(Modifier.weight(1f)) {
                                                Text(item.title, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(item.artist, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            if (index > IosMusicPlayback.index) TextButton(onClick = { IosMusicPlayback.removeQueued(index) }) { Text("Remove") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCollections) AlertDialog(
        onDismissRequest = { showCollections = false },
        title = { Text(stringResource(Res.string.touch_music_ui_add_to_playlist)) },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                collections.keys.sorted().forEach { name ->
                    TextButton(onClick = { onAddToCollection(name); showCollections = false }) { Text(name) }
                }
                if (track.uri.startsWith("navidrome:") && navidromePlaylists.isNotEmpty()) {
                    Text("Navidrome", style = MaterialTheme.typography.titleSmall)
                    navidromePlaylists.forEach { playlist ->
                        TextButton(onClick = { onAddToNavidromePlaylist(playlist); showCollections = false }) { Text(playlist.title) }
                    }
                }
                if (track.uri.startsWith("youtube:") && youtubePlaylists.isNotEmpty()) {
                    Text("YouTube Music", style = MaterialTheme.typography.titleSmall)
                    youtubePlaylists.forEach { playlist ->
                        TextButton(onClick = { onAddToYouTubePlaylist(playlist); showCollections = false }) { Text(playlist.title) }
                    }
                }
                if (collections.isEmpty()) Text(stringResource(Res.string.touch_music_ui_create_a_playlist_then_add_songs_from_now_playing))
                OutlinedTextField(newCollection, { newCollection = it }, singleLine = true, label = { Text(stringResource(Res.string.touch_music_ui_new_playlist)) })
            }
        },
        confirmButton = {
            TextButton(enabled = newCollection.isNotBlank(), onClick = {
                onCreateCollection(newCollection.trim())
                newCollection = ""
                showCollections = false
            }) { Text(stringResource(Res.string.touch_music_ui_create_a_playlist)) }
        },
        dismissButton = { TextButton(onClick = { showCollections = false }) { Text(stringResource(Res.string.touch_action_close)) } },
    )

    if (showVideoQueue) AlertDialog(
        onDismissRequest = { showVideoQueue = false },
        title = { Text(stringResource(Res.string.touch_music_ui_up_next)) },
        text = {
            LazyColumn {
                itemsIndexed(IosMusicPlayback.queue, key = { index, item -> "${item.id}:video:$index" }) { index, item ->
                    TextButton(modifier = Modifier.fillMaxWidth(), onClick = {
                        scope.launch {
                            runCatching { IosMusicPlayback.play(profile, IosMusicPlayback.queue, index, sources) }
                            showVideoQueue = false
                            videoMode = false
                            videoSource = null
                        }
                    }) {
                        Text((if (index == IosMusicPlayback.index) "▶ " else "") + item.title, modifier = Modifier.fillMaxWidth(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { showVideoQueue = false }) { Text(stringResource(Res.string.action_done)) } },
    )

    if (showSleepTimer) AlertDialog(
        onDismissRequest = { showSleepTimer = false },
        title = { Text(stringResource(Res.string.ios_music_sleep_timer)) },
        text = {
            Column {
                listOf(15, 30, 45, 60, 90).forEach { minutes ->
                    TextButton(modifier = Modifier.fillMaxWidth(), onClick = {
                        IosMusicPlayback.setSleepTimer(minutes)
                        showSleepTimer = false
                    }) { Text("$minutes min") }
                }
                if (IosMusicPlayback.sleepTimerRemainingMs != null) TextButton(modifier = Modifier.fillMaxWidth(), onClick = {
                    IosMusicPlayback.setSleepTimer(null)
                    showSleepTimer = false
                }) { Text(stringResource(Res.string.ios_music_sleep_timer_cancel)) }
            }
        },
        confirmButton = { TextButton(onClick = { showSleepTimer = false }) { Text(stringResource(Res.string.touch_action_close)) } },
    )
}

@Composable
private fun MusicInfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, modifier = Modifier.padding(start = 12.dp), color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

internal fun musicDurationMs(value: String): Long {
    val parts = value.split(':').mapNotNull(String::toLongOrNull)
    if (parts.isEmpty()) return 0L
    return parts.fold(0L) { total, part -> total * 60L + part } * 1_000L
}

private fun nowPlayingClock(milliseconds: Long): String {
    val seconds = milliseconds.coerceAtLeast(0L) / 1_000L
    return "${seconds / 60L}:${(seconds % 60L).toString().padStart(2, '0')}"
}
