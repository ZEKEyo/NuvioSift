package com.nuvio.app.features.livetv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.features.downloads.DownloadEnqueueResult
import com.nuvio.app.features.downloads.IosDownloadNetworkSettings
import com.nuvio.app.features.downloads.DownloadStatus
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.core.ui.LocalVerticalBarPadding
import com.nuvio.app.core.ui.LocalVerticalBarWidth
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamBehaviorHints
import com.nuvio.app.features.streams.StreamProxyHeaders
import com.nuvio.app.features.trailer.TrailerPlaybackResolver
import com.nuvio.app.features.trailer.TrailerPlaybackSource
import com.nuvio.app.features.trailer.TrailerPlaybackState
import com.nuvio.app.features.trailer.TrailerProgressiveDownloadOption
import com.nuvio.app.features.trailer.TrailerPlayer
import com.nuvio.app.features.player.FullscreenPlayerDialog
import com.nuvio.app.features.player.LockPlayerToLandscape
import com.nuvio.app.features.player.PlayerMediaInfo
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.URLBuilder
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.put
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.ios_media_double_tap_seek
import nuvio.composeapp.generated.resources.ios_media_music_player_note
import nuvio.composeapp.generated.resources.ios_media_open_fullscreen
import nuvio.composeapp.generated.resources.ios_media_stream_info_limit
import nuvio.composeapp.generated.resources.ios_media_stream_quality_note
import nuvio.composeapp.generated.resources.compose_settings_page_continue_watching
import nuvio.composeapp.generated.resources.home_continue_watching_hours_minutes_left
import nuvio.composeapp.generated.resources.home_continue_watching_minutes_left
import nuvio.composeapp.generated.resources.mobile_music_background_play
import nuvio.composeapp.generated.resources.mobile_music_while_browsing
import nuvio.composeapp.generated.resources.music_dl_all
import nuvio.composeapp.generated.resources.music_dl_collection_error
import nuvio.composeapp.generated.resources.music_dl_collection_queued
import nuvio.composeapp.generated.resources.music_dl_downloaded_songs
import nuvio.composeapp.generated.resources.mopt_autoplay
import nuvio.composeapp.generated.resources.mopt_autoplay_next
import nuvio.composeapp.generated.resources.mopt_playback
import nuvio.composeapp.generated.resources.mopt_seconds
import nuvio.composeapp.generated.resources.mopt_speed
import nuvio.composeapp.generated.resources.touch_detail_comments_title
import nuvio.composeapp.generated.resources.touch_live_tv_ui_manage
import nuvio.composeapp.generated.resources.touch_media_delete
import nuvio.composeapp.generated.resources.touch_media_download
import nuvio.composeapp.generated.resources.touch_media_more_and_quality
import nuvio.composeapp.generated.resources.touch_media_save
import nuvio.composeapp.generated.resources.touch_media_watch_later
import nuvio.composeapp.generated.resources.touch_music_settings_title
import nuvio.composeapp.generated.resources.touch_music_ui_info
import nuvio.composeapp.generated.resources.touch_music_ui_like
import nuvio.composeapp.generated.resources.touch_music_ui_preparing
import nuvio.composeapp.generated.resources.touch_player_toolbar_button_quality
import nuvio.composeapp.generated.resources.touch_youtube_search_all
import nuvio.composeapp.generated.resources.touch_youtube_search_live
import nuvio.composeapp.generated.resources.touch_youtube_search_shorts
import nuvio.composeapp.generated.resources.touch_youtube_search_videos
import nuvio.composeapp.generated.resources.touch_youtube_subs_all
import nuvio.composeapp.generated.resources.touch_youtube_subs_all_subscriptions
import nuvio.composeapp.generated.resources.touch_youtube_subs_az
import nuvio.composeapp.generated.resources.touch_youtube_subs_back
import nuvio.composeapp.generated.resources.touch_youtube_subs_done
import nuvio.composeapp.generated.resources.touch_youtube_subs_empty_channels
import nuvio.composeapp.generated.resources.touch_youtube_subs_most_relevant
import nuvio.composeapp.generated.resources.touch_youtube_subs_new_activity
import nuvio.composeapp.generated.resources.touch_youtube_subs_new_videos
import nuvio.composeapp.generated.resources.touch_youtube_subs_unwatched
import nuvio.composeapp.generated.resources.touch_youtube_ui_dislike
import nuvio.composeapp.generated.resources.touch_youtube_ui_like_comment
import nuvio.composeapp.generated.resources.touch_youtube_ui_liked
import nuvio.composeapp.generated.resources.touch_youtube_ui_no_comments_to_show
import nuvio.composeapp.generated.resources.touch_youtube_ui_open
import nuvio.composeapp.generated.resources.touch_youtube_ui_replies
import nuvio.composeapp.generated.resources.touch_youtube_ui_save_to_playlist
import nuvio.composeapp.generated.resources.touch_youtube_ui_subscribe
import nuvio.composeapp.generated.resources.touch_youtube_ui_subscribed
import nuvio.composeapp.generated.resources.touch_youtube_ui_unlike_comment
import nuvio.composeapp.generated.resources.touch_yt_tab_playlists
import org.jetbrains.compose.resources.stringResource
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.putJsonObject
import platform.Foundation.NSFileManager
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSURL
import platform.SafariServices.SFSafariViewController
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerMode
import kotlin.time.Clock
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIPasteboard
import platform.darwin.NSObject
import platform.posix.SEEK_END
import platform.posix.SEEK_SET
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fseek
import platform.posix.ftell
import platform.posix.fwrite
import kotlin.random.Random
import kotlin.math.pow

internal data class IosVideoClip(
    val id: String,
    val title: String,
    val channel: String = "",
    val duration: String = "",
    val channelId: String = "",
    val isShort: Boolean = false,
    val isLive: Boolean = false,
    val thumbnailUrl: String = "",
    val isChannel: Boolean = false,
    val channelHandle: String = "",
    val hasNew: Boolean = false,
    val percentWatched: Int = 0,
    val sourceBrowseId: String? = null,
    val sourceBrowseParams: String? = null,
    val resumePositionMs: Long = 0L,
    val isUpcoming: Boolean = false,
    val originalTitle: String? = null,
    val originalThumbnailUrl: String? = null,
) {
    val watchUrl: String get() = "https://www.youtube.com/watch?v=$id"
}

internal data class IosVideoProgress(
    val id: String,
    val title: String,
    val channel: String,
    val thumbnailUrl: String,
    val positionMs: Long,
    val durationMs: Long,
    val lastWatchedEpochMs: Long,
    val percent: Int,
) {
    fun toClip(): IosVideoClip = IosVideoClip(
        id = id,
        title = title.ifBlank { id },
        channel = channel,
        duration = formatVideoDuration(durationMs),
        thumbnailUrl = thumbnailUrl,
        percentWatched = percent,
        resumePositionMs = positionMs,
    )
}

private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.content?.toLongOrNull()
private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.content?.toIntOrNull()
private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.content

private fun formatVideoDuration(durationMs: Long): String {
    val totalSeconds = (durationMs.coerceAtLeast(0L) / 1_000L)
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds / 60L) % 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "$hours:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
    } else {
        "${totalSeconds / 60L}:${seconds.toString().padStart(2, '0')}"
    }
}

private fun parseVideoDurationMs(value: String): Long? {
    val parts = value.trim().split(':').map(String::toLongOrNull)
    if (parts.isEmpty() || parts.any { it == null }) return null
    val seconds = parts.filterNotNull().fold(0L) { total, part -> total * 60L + part }
    return (seconds * 1_000L).takeIf { it > 0L }
}

internal data class IosMusicTrack(
    val id: String,
    val title: String,
    val uri: String,
    val artist: String = "Unknown Artist",
    val albumName: String? = null,
    val duration: String = "",
    val starred: Boolean? = null,
    val playlistEntryId: String? = null,
    val thumbnailUrl: String = "",
    val sourceName: String? = null,
    val fileExtension: String? = null,
    val isVideo: Boolean = false,
    val artistBrowseId: String? = null,
    val albumBrowseId: String? = null,
)

private fun iosMusicDriveFiles(profile: Int): List<IosMusicDriveFile> {
    fun file(uri: String, suggestedName: String, extension: String?): IosMusicDriveFile? {
        if (!uri.startsWith("file:")) return null
        val path = NSURL.URLWithString(uri)?.path ?: return null
        val name = path.substringAfterLast('/').ifBlank { suggestedName }
        val ext = (extension ?: name.substringAfterLast('.', "")).lowercase()
        val mime = when (ext) {
            "m4a", "mp4" -> "audio/mp4"
            "aac" -> "audio/aac"
            "flac" -> "audio/flac"
            "ogg", "oga" -> "audio/ogg"
            "opus" -> "audio/opus"
            "wav" -> "audio/wav"
            "aiff", "aif" -> "audio/aiff"
            "wma" -> "audio/x-ms-wma"
            else -> "audio/mpeg"
        }
        return IosMusicDriveFile(key = uri, uri = uri, fileName = name, mimeType = mime)
    }

    val imported = IosMediaStorage.readMusic(profile).mapNotNull { track ->
        file(track.uri, "${track.title}.${track.fileExtension ?: "mp3"}", track.fileExtension)
    }
    val downloaded = DownloadsRepository.uiState.value.items.asSequence()
        .filter { it.contentType.equals("music", ignoreCase = true) && it.status == DownloadStatus.Completed }
        .mapNotNull { item ->
            val uri = DownloadsRepository.playableLocalFileUri(item) ?: return@mapNotNull null
            file(uri, item.fileName, item.fileName.substringAfterLast('.', ""))
        }
        .toList()
    return (imported + downloaded).distinctBy(IosMusicDriveFile::key)
}

private val invalidIosMusicDirectoryCharacters = Regex("""[\\/:*?"<>|\p{Cc}]""")

private fun safeIosMusicDirectory(title: String): String {
    val short = title.replace(invalidIosMusicDirectoryCharacters, " ")
        .trim { it.isWhitespace() || it == '.' }
        .take(72)
        .trimEnd { it.isWhitespace() || it == '.' || it.isHighSurrogate() }
    if (short.isBlank()) return "Music"
    return if (short.substringBefore('.').matches(Regex("(?i)CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9]"))) "_$short" else short
}

internal data class IosOfflineMusicCollection(
    val id: String,
    val title: String,
    val album: Boolean,
    val videoIds: List<String>,
    val directory: String = safeIosMusicDirectory(title),
)

internal data class IosCachedYouTubeMusicLibrary(
    val accountId: String,
    val likedTracks: List<IosMusicTrack>,
    val playlists: List<IosYouTubeMusicPlaylist>,
    val savedAtEpochMs: Long,
)

private val IOS_MUSIC_DOWNLOAD_EXTENSIONS = setOf("aac", "flac", "m4a", "m4b", "mp3", "ogg", "opus", "wav")

private fun IosMusicTrack.downloadIdentity(): String = when {
    uri.startsWith("youtube:") -> uri.removePrefix("youtube:")
    else -> "iosmusic-${iosMd5(uri.encodeToByteArray())}"
}

private fun String.musicFileExtension(): String? = substringBefore('?').substringBefore('#')
    .substringAfterLast('.', "").lowercase().takeIf { it in IOS_MUSIC_DOWNLOAD_EXTENSIONS }

private enum class IosSubscriptionsFilter(val label: org.jetbrains.compose.resources.StringResource) {
    ALL(Res.string.touch_youtube_search_all),
    VIDEOS(Res.string.touch_youtube_search_videos),
    SHORTS(Res.string.touch_youtube_search_shorts),
    LIVE(Res.string.touch_youtube_search_live),
    UNWATCHED(Res.string.touch_youtube_subs_unwatched),
}

private enum class IosChannelFilter(val label: org.jetbrains.compose.resources.StringResource) {
    VIDEOS(Res.string.touch_youtube_search_videos),
    SHORTS(Res.string.touch_youtube_search_shorts),
    LIVE(Res.string.touch_youtube_search_live),
}

private enum class IosSubscriptionsSort(val label: org.jetbrains.compose.resources.StringResource) {
    RELEVANT(Res.string.touch_youtube_subs_most_relevant),
    NEW_ACTIVITY(Res.string.touch_youtube_subs_new_activity),
    AZ(Res.string.touch_youtube_subs_az),
}

private val IosNuTubeTabNames = listOf(
    "Search", "Home", "Live", "Music", "Gaming", "Sports", "Subscriptions", "Playlists",
    "YouTube later", "History", "Saved", "Local later", "Downloads", "Shorts", "News",
)

private val IosNuTubeDefaultTabOrder = listOf(
    "Home", "Subscriptions", "History", "Playlists", "Live", "Music", "Gaming", "News", "Sports",
    "Shorts", "Search", "YouTube later", "Saved", "Local later", "Downloads",
)

private fun iosNuTubeVisibleTabNames(profile: Int): List<String> {
    val savedOrder = IosMediaStorage.readStringListPreference(profile, "nutube", "tab_order")
        .filter { it in IosNuTubeTabNames }.distinct()
    val ordered = savedOrder + IosNuTubeDefaultTabOrder.filterNot { it in savedOrder }
    val hidden = IosMediaStorage.readStringListPreference(profile, "nutube", "hidden_tabs").toSet()
    return ordered.filterNot { it in hidden }.ifEmpty { listOf("Home") }
}

internal object IosMediaStorage {
    private val defaults get() = NSUserDefaults.standardUserDefaults
    var musicStatsRevision by mutableIntStateOf(0)
        private set
    var videoProgressRevision by mutableIntStateOf(0)
        private set
    var mediaSettingsRevision by mutableIntStateOf(0)
        private set

    fun readVideos(profile: Int, key: String): List<IosVideoClip> = decodeVideos(defaults.stringForKey(videoKey(profile, key)))

    fun writeVideos(profile: Int, key: String, clips: List<IosVideoClip>) {
        defaults.setObject(encodeVideos(clips), forKey = videoKey(profile, key))
    }

    fun readBoolPreference(profile: Int, feature: String, name: String, default: Boolean): Boolean =
        defaults.stringForKey(preferenceKey(profile, feature, name))?.toBooleanStrictOrNull() ?: default

    fun readStringPreference(profile: Int, feature: String, name: String, default: String): String =
        defaults.stringForKey(preferenceKey(profile, feature, name)) ?: default

    fun readStringListPreference(profile: Int, feature: String, name: String): List<String> {
        val values = runCatching {
            Json.parseToJsonElement(defaults.stringForKey(preferenceKey(profile, feature, name)) ?: "[]") as? JsonArray
        }.getOrNull() ?: return emptyList()
        return values.mapNotNull { (it as? JsonPrimitive)?.takeIf { value -> value.isString }?.content }
    }

    fun writeStringListPreference(profile: Int, feature: String, name: String, values: List<String>) {
        val encoded = buildJsonArray { values.distinct().forEach { add(JsonPrimitive(it)) } }
        defaults.setObject(encoded.toString(), forKey = preferenceKey(profile, feature, name))
        mediaSettingsRevision++
    }

    fun writeStringPreference(profile: Int, feature: String, name: String, value: String) {
        defaults.setObject(value, forKey = preferenceKey(profile, feature, name))
        mediaSettingsRevision++
    }

    fun writeBoolPreference(profile: Int, feature: String, name: String, value: Boolean) {
        defaults.setObject(value.toString(), forKey = preferenceKey(profile, feature, name))
        mediaSettingsRevision++
    }

    fun readIntPreference(profile: Int, feature: String, name: String, default: Int): Int =
        defaults.stringForKey(preferenceKey(profile, feature, name))?.toIntOrNull() ?: default

    fun writeIntPreference(profile: Int, feature: String, name: String, value: Int) {
        defaults.setObject(value.toString(), forKey = preferenceKey(profile, feature, name))
        mediaSettingsRevision++
    }

    fun readFloatPreference(profile: Int, feature: String, name: String, default: Float): Float =
        defaults.stringForKey(preferenceKey(profile, feature, name))?.toFloatOrNull() ?: default

    fun writeFloatPreference(profile: Int, feature: String, name: String, value: Float) {
        defaults.setObject(value.toString(), forKey = preferenceKey(profile, feature, name))
        mediaSettingsRevision++
    }

    fun readVideoProgress(profile: Int, videoId: String): Int {
        val root = runCatching {
            Json.parseToJsonElement(defaults.stringForKey(videoProgressKey(profile)) ?: "{}") as? JsonObject
        }.getOrNull() ?: return 0
        val value = root[videoId]
        val rawPercent = when (value) {
            is JsonObject -> (value["percent"] as? JsonPrimitive)?.content?.toIntOrNull()
            is JsonPrimitive -> value.content.toIntOrNull()
            else -> null
        }
        return rawPercent?.coerceIn(0, 100) ?: 0
    }

    fun writeVideoProgress(profile: Int, videoId: String, percent: Int) {
        if (!IosVideoLibrary.isVideoId(videoId)) return
        val current = runCatching {
            Json.parseToJsonElement(defaults.stringForKey(videoProgressKey(profile)) ?: "{}") as? JsonObject
        }.getOrNull().orEmpty()
        val next = buildJsonObject {
            current.forEach { (id, value) -> if (id != videoId) put(id, value) }
            put(videoId, JsonPrimitive(percent.coerceIn(0, 100)))
        }
        defaults.setObject(next.toString(), forKey = videoProgressKey(profile))
        videoProgressRevision++
    }

    fun writeVideoProgress(profile: Int, clip: IosVideoClip, positionMs: Long, durationMs: Long) {
        if (!IosVideoLibrary.isVideoId(clip.id) || positionMs < 1_000L) return
        val current = runCatching {
            Json.parseToJsonElement(defaults.stringForKey(videoProgressKey(profile)) ?: "{}") as? JsonObject
        }.getOrNull().orEmpty()
        val previous = current[clip.id] as? JsonObject
        val savedDuration = durationMs.takeIf { it > 0L }
            ?: previous?.long("durationMs")
            ?: 0L
        val percent = if (savedDuration > 0L) {
            ((positionMs.coerceAtMost(savedDuration) * 100L) / savedDuration).toInt().coerceIn(0, 100)
        } else readVideoProgress(profile, clip.id)
        val now = Clock.System.now().toEpochMilliseconds()
        val next = buildJsonObject {
            current.forEach { (id, value) -> if (id != clip.id) put(id, value) }
            putJsonObject(clip.id) {
                put("positionMs", JsonPrimitive(positionMs.coerceAtLeast(0L)))
                put("durationMs", JsonPrimitive(savedDuration))
                put("lastWatchedEpochMs", JsonPrimitive(now))
                put("percent", JsonPrimitive(percent))
                put("title", JsonPrimitive((clip.originalTitle ?: clip.title).ifBlank { previous?.string("title").orEmpty() }))
                put("channel", JsonPrimitive(clip.channel.ifBlank { previous?.string("channel").orEmpty() }))
                put("thumbnailUrl", JsonPrimitive((clip.originalThumbnailUrl ?: clip.thumbnailUrl).ifBlank { previous?.string("thumbnailUrl").orEmpty() }))
            }
        }
        defaults.setObject(next.toString(), forKey = videoProgressKey(profile))
        videoProgressRevision++
    }

    fun notifyVideoProgressChanged() {
        videoProgressRevision++
    }

    fun readContinueVideos(profile: Int): List<IosVideoProgress> {
        val root = runCatching {
            Json.parseToJsonElement(defaults.stringForKey(videoProgressKey(profile)) ?: "{}") as? JsonObject
        }.getOrNull().orEmpty()
        val history = readVideos(profile, "history").associateBy { it.id }
        val stored = root.mapNotNull { (id, value) ->
            val entry = value as? JsonObject ?: return@mapNotNull null
            val position = entry.long("positionMs") ?: return@mapNotNull null
            val duration = entry.long("durationMs") ?: return@mapNotNull null
            val percent = entry.int("percent") ?: if (duration > 0L) ((position * 100L) / duration).toInt() else 0
            val historyClip = history[id]
            IosVideoProgress(
                id = id,
                title = entry.string("title").orEmpty().ifBlank { historyClip?.title.orEmpty() },
                channel = entry.string("channel").orEmpty().ifBlank { historyClip?.channel.orEmpty() },
                thumbnailUrl = entry.string("thumbnailUrl").orEmpty().ifBlank { historyClip?.thumbnailUrl.orEmpty() },
                positionMs = position,
                durationMs = duration,
                lastWatchedEpochMs = entry.long("lastWatchedEpochMs") ?: 0L,
                percent = percent.coerceIn(0, 100),
            )
        }
        val migrated = history.values.mapNotNull { clip ->
            if (root[clip.id] is JsonObject) return@mapNotNull null
            val percent = readVideoProgress(profile, clip.id)
            val duration = parseVideoDurationMs(clip.duration) ?: return@mapNotNull null
            if (percent <= 0) return@mapNotNull null
            IosVideoProgress(
                id = clip.id,
                title = clip.title,
                channel = clip.channel,
                thumbnailUrl = clip.thumbnailUrl,
                positionMs = duration * percent / 100L,
                durationMs = duration,
                lastWatchedEpochMs = 0L,
                percent = percent,
            )
        }
        return (stored + migrated).distinctBy { it.id }
            .filter { item ->
                IosVideoLibrary.isVideoId(item.id) && item.durationMs > 0L && item.positionMs >= 5_000L &&
                    item.percent < 95 &&
                    !(item.durationMs > 120_000L && item.positionMs >= item.durationMs - 20_000L)
            }
            .sortedByDescending(IosVideoProgress::lastWatchedEpochMs)
            .take(30)
    }

    fun readMusic(profile: Int): List<IosMusicTrack> {
        val raw = defaults.stringForKey(musicKey(profile)) ?: return emptyList()
        val rows = runCatching { Json.parseToJsonElement(raw) as? JsonArray }.getOrNull() ?: return emptyList()
        return rows.mapNotNull { element ->
            val row = element as? JsonArray ?: return@mapNotNull null
            val id = row.getOrNull(0).stringOrNull() ?: return@mapNotNull null
            val title = row.getOrNull(1).stringOrNull() ?: return@mapNotNull null
            val uri = row.getOrNull(2).stringOrNull() ?: return@mapNotNull null
            IosMusicTrack(
                id, title, uri,
                artist = row.getOrNull(3).stringOrNull().orEmpty().ifBlank { "Unknown Artist" },
                albumName = row.getOrNull(4).stringOrNull(),
                duration = row.getOrNull(5).stringOrNull().orEmpty(),
                thumbnailUrl = row.getOrNull(6).stringOrNull().orEmpty(),
                sourceName = row.getOrNull(7).stringOrNull()?.takeIf(String::isNotBlank),
                fileExtension = row.getOrNull(8).stringOrNull()?.takeIf(String::isNotBlank),
                isVideo = (row.getOrNull(9) as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: false,
                artistBrowseId = row.getOrNull(10).stringOrNull()?.takeIf(String::isNotBlank),
                albumBrowseId = row.getOrNull(11).stringOrNull()?.takeIf(String::isNotBlank),
            )
        }.distinctBy { it.id }
    }

    fun writeMusic(profile: Int, tracks: List<IosMusicTrack>) {
        writeMusicRows(musicKey(profile), tracks)
    }

    fun readMusicShelf(profile: Int, shelf: String): List<IosMusicTrack> =
        decodeMusicRows(defaults.stringForKey("ios_media_music_p" + profile + "_" + shelf), preserveDuplicates = shelf == "queue")

    fun writeMusicShelf(profile: Int, shelf: String, tracks: List<IosMusicTrack>) {
        writeMusicRows("ios_media_music_p" + profile + "_" + shelf, tracks, preserveDuplicates = shelf == "queue")
    }

    fun readYouTubeMusicAccountLibrary(profile: Int, accountId: String): IosCachedYouTubeMusicLibrary? {
        if (accountId.isBlank()) return null
        val root = runCatching {
            Json.parseToJsonElement(defaults.stringForKey(youtubeMusicLibraryKey(profile)) ?: return null) as? JsonObject
        }.getOrNull() ?: return null
        if (root["accountId"].stringOrNull() != accountId) return null
        val liked = decodeMusicRows(root["likedTracks"]?.toString())
        val playlists = (root["playlists"] as? JsonArray).orEmpty().mapNotNull { item ->
            val row = item as? JsonObject ?: return@mapNotNull null
            val id = row["id"].stringOrNull()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val title = row["title"].stringOrNull()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            IosYouTubeMusicPlaylist(
                id = id,
                title = title,
                browseId = row["browseId"].stringOrNull(),
                params = row["params"].stringOrNull(),
                reloadKey = row["reloadKey"].stringOrNull(),
            )
        }
        val savedAt = (root["savedAtEpochMs"] as? JsonPrimitive)?.content?.toLongOrNull() ?: return null
        return IosCachedYouTubeMusicLibrary(accountId, liked, playlists, savedAt)
    }

    fun writeYouTubeMusicAccountLibrary(
        profile: Int,
        accountId: String,
        likedTracks: List<IosMusicTrack>,
        playlists: List<IosYouTubeMusicPlaylist>,
        savedAtEpochMs: Long = Clock.System.now().toEpochMilliseconds(),
    ) {
        if (accountId.isBlank()) return
        val root = buildJsonObject {
            put("accountId", accountId)
            put("savedAtEpochMs", savedAtEpochMs)
            put("likedTracks", buildJsonArray {
                likedTracks.distinctBy { it.id }.forEach { track ->
                    add(JsonArray(listOf(
                        JsonPrimitive(track.id), JsonPrimitive(track.title), JsonPrimitive(track.uri),
                        JsonPrimitive(track.artist), JsonPrimitive(track.albumName.orEmpty()), JsonPrimitive(track.duration),
                        JsonPrimitive(track.thumbnailUrl), JsonPrimitive(track.sourceName.orEmpty()), JsonPrimitive(track.fileExtension.orEmpty()),
                        JsonPrimitive(track.isVideo), JsonPrimitive(track.artistBrowseId.orEmpty()), JsonPrimitive(track.albumBrowseId.orEmpty()),
                    )))
                }
            })
            put("playlists", buildJsonArray {
                playlists.distinctBy { it.id }.forEach { playlist ->
                    add(buildJsonObject {
                        put("id", playlist.id)
                        put("title", playlist.title)
                        playlist.browseId?.let { put("browseId", it) }
                        playlist.params?.let { put("params", it) }
                        playlist.reloadKey?.let { put("reloadKey", it) }
                    })
                }
            })
        }
        defaults.setObject(root.toString(), forKey = youtubeMusicLibraryKey(profile))
    }

    fun clearYouTubeMusicAccountLibrary(profile: Int) {
        defaults.removeObjectForKey(youtubeMusicLibraryKey(profile))
    }

    fun addMusicHistory(profile: Int, track: IosMusicTrack) {
        writeMusicShelf(profile, "history", (listOf(track) + readMusicShelf(profile, "history").filterNot { it.id == track.id }).take(1_000))
        val key = musicStatsKey(profile)
        val current = runCatching { Json.parseToJsonElement(defaults.stringForKey(key) ?: "{}") as? JsonObject }
            .getOrNull().orEmpty()
        val old = current[track.id] as? JsonObject
        val entries = current.toMutableMap()
        entries[track.id] = buildJsonObject {
            put("plays", ((old?.get("plays") as? JsonPrimitive)?.content?.toIntOrNull() ?: 0) + 1)
            put("lastPlayed", Clock.System.now().toEpochMilliseconds())
            put("title", track.title)
            put("artist", track.artist)
            put("uri", track.uri.takeIf { it.startsWith("youtube:") }.orEmpty())
            put("thumbnailUrl", track.thumbnailUrl)
            put("artistBrowseId", track.artistBrowseId.orEmpty())
        }
        val next = buildJsonObject {
            entries.entries.sortedWith(
                compareByDescending<Map.Entry<String, JsonElement>> {
                    ((it.value as? JsonObject)?.get("plays") as? JsonPrimitive)?.content?.toIntOrNull() ?: 0
                }.thenByDescending {
                    ((it.value as? JsonObject)?.get("lastPlayed") as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L
                },
            ).take(1_000).forEach { put(it.key, it.value) }
        }
        defaults.setObject(next.toString(), forKey = key)
        musicStatsRevision++
    }

    fun musicTrackPlayCount(profile: Int, trackId: String): Int = musicTrackStats(profile, trackId).first

    fun musicTrackLastPlayed(profile: Int, trackId: String): Long = musicTrackStats(profile, trackId).second

    fun readMusicPlayStats(profile: Int): Map<String, Pair<Int, Long>> {
        val root = runCatching {
            Json.parseToJsonElement(defaults.stringForKey(musicListeningKey(profile)) ?: "{}") as? JsonObject
        }.getOrNull() ?: return emptyMap()
        return root.mapValues { (_, value) ->
            val row = value as? JsonObject
            val plays = (row?.get("plays") as? JsonPrimitive)?.content?.toIntOrNull() ?: 0
            val lastPlayed = (row?.get("lastPlayed") as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L
            plays to lastPlayed
        }
    }

    /** Records a qualified YouTube Music listen after the player confirms enough active playback. */
    fun recordMusicListen(profile: Int, track: IosMusicTrack) {
        val videoId = when {
            track.uri.startsWith("youtube:") -> track.uri.removePrefix("youtube:")
            track.uri.startsWith("download:") -> track.uri.removePrefix("download:")
            else -> return
        }
        if (!IosVideoLibrary.isVideoId(videoId) || track.title.isBlank()) return
        val key = musicListeningKey(profile)
        val current = runCatching { Json.parseToJsonElement(defaults.stringForKey(key) ?: "{}") as? JsonObject }
            .getOrNull().orEmpty()
        val old = current[track.id] as? JsonObject
        val entries = current.toMutableMap()
        entries[track.id] = buildJsonObject {
            put("videoId", videoId)
            put("plays", ((old?.get("plays") as? JsonPrimitive)?.content?.toIntOrNull() ?: 0) + 1)
            put("lastPlayed", Clock.System.now().toEpochMilliseconds())
            put("title", track.title)
            put("artist", track.artist)
            put("uri", "youtube:$videoId")
            put("thumbnailUrl", track.thumbnailUrl)
            put("artistBrowseId", track.artistBrowseId.orEmpty())
        }
        val next = buildJsonObject {
            entries.entries.sortedWith(
                compareByDescending<Map.Entry<String, JsonElement>> {
                    ((it.value as? JsonObject)?.get("plays") as? JsonPrimitive)?.content?.toIntOrNull() ?: 0
                }.thenByDescending {
                    ((it.value as? JsonObject)?.get("lastPlayed") as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L
                },
            ).take(1_000).forEach { put(it.key, it.value) }
        }
        defaults.setObject(next.toString(), forKey = key)
        musicStatsRevision++
    }

    fun readMusicListeningTracks(profile: Int): List<IosMusicListen> {
        val root = runCatching {
            Json.parseToJsonElement(defaults.stringForKey(musicListeningKey(profile)) ?: "{}") as? JsonObject
        }.getOrNull() ?: return emptyList()
        val historyById = readMusicShelf(profile, "history").associateBy { it.id }
        return root.mapNotNull { (id, value) ->
            val row = value as? JsonObject ?: return@mapNotNull null
            val historyTrack = historyById[id]
            val uri = (row["uri"] as? JsonPrimitive)?.content?.takeIf(String::isNotBlank) ?: historyTrack?.uri.orEmpty()
            val title = (row["title"] as? JsonPrimitive)?.content?.takeIf(String::isNotBlank)
                ?: historyTrack?.title?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val artist = (row["artist"] as? JsonPrimitive)?.content?.takeIf(String::isNotBlank)
                ?: historyTrack?.artist?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            if (!uri.startsWith("youtube:") || !IosVideoLibrary.isVideoId(uri.removePrefix("youtube:"))) return@mapNotNull null
            val plays = (row["plays"] as? JsonPrimitive)?.content?.toIntOrNull()?.coerceAtLeast(0) ?: 0
            val lastPlayed = (row["lastPlayed"] as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L
            val thumbnail = (row["thumbnailUrl"] as? JsonPrimitive)?.content?.takeIf(String::isNotBlank)
                ?: historyTrack?.thumbnailUrl.orEmpty()
            val artistBrowseId = (row["artistBrowseId"] as? JsonPrimitive)?.content?.takeIf(String::isNotBlank)
                ?: historyTrack?.artistBrowseId
            IosMusicListen(
                track = IosMusicTrack(
                    id = id,
                    uri = uri,
                    title = title,
                    artist = artist,
                    albumName = historyTrack?.albumName,
                    duration = historyTrack?.duration.orEmpty(),
                    thumbnailUrl = thumbnail,
                    artistBrowseId = artistBrowseId,
                ),
                plays = plays,
                lastPlayedMs = lastPlayed,
            )
        }.sortedWith(compareByDescending<IosMusicListen> { it.plays }.thenByDescending { it.lastPlayedMs }).take(1_000)
    }

    fun toggleMusicFavorite(profile: Int, track: IosMusicTrack): Boolean {
        val current = readMusicShelf(profile, "favorites")
        val exists = current.any { it.id == track.id }
        val next = if (exists) current.filterNot { it.id == track.id } else listOf(track) + current
        writeMusicShelf(profile, "favorites", next.take(500))
        return !exists
    }

    fun readCollections(profile: Int): Map<String, List<IosMusicTrack>> {
        val raw = defaults.stringForKey(collectionsKey(profile)) ?: return emptyMap()
        val root = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return emptyMap()
        return root.mapNotNull { (name, element) ->
            val rows = element as? JsonArray ?: return@mapNotNull null
            val tracks = rows.mapNotNull { rowElement ->
                val row = rowElement as? JsonArray ?: return@mapNotNull null
                val id = row.getOrNull(0).stringOrNull() ?: return@mapNotNull null
                val title = row.getOrNull(1).stringOrNull() ?: return@mapNotNull null
                val uri = row.getOrNull(2).stringOrNull() ?: return@mapNotNull null
                IosMusicTrack(
                    id, title, uri,
                    row.getOrNull(3).stringOrNull().orEmpty().ifBlank { "Unknown Artist" },
                    row.getOrNull(4).stringOrNull(), row.getOrNull(5).stringOrNull().orEmpty(),
                    thumbnailUrl = row.getOrNull(6).stringOrNull().orEmpty(),
                    sourceName = row.getOrNull(7).stringOrNull()?.takeIf(String::isNotBlank),
                    fileExtension = row.getOrNull(8).stringOrNull()?.takeIf(String::isNotBlank),
                    isVideo = (row.getOrNull(9) as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: false,
                    artistBrowseId = row.getOrNull(10).stringOrNull()?.takeIf(String::isNotBlank),
                    albumBrowseId = row.getOrNull(11).stringOrNull()?.takeIf(String::isNotBlank),
                )
            }
            name to tracks
        }.toMap()
    }

    fun writeCollections(profile: Int, collections: Map<String, List<IosMusicTrack>>) {
        val root = buildJsonObject {
            collections.entries.sortedBy { it.key }.forEach { (name, tracks) ->
                put(name, JsonArray(tracks.distinctBy { it.id }.map { track ->
                    JsonArray(listOf(
                        JsonPrimitive(track.id), JsonPrimitive(track.title), JsonPrimitive(track.uri),
                        JsonPrimitive(track.artist), JsonPrimitive(track.albumName.orEmpty()), JsonPrimitive(track.duration),
                        JsonPrimitive(track.thumbnailUrl), JsonPrimitive(track.sourceName.orEmpty()), JsonPrimitive(track.fileExtension.orEmpty()),
                        JsonPrimitive(track.isVideo), JsonPrimitive(track.artistBrowseId.orEmpty()), JsonPrimitive(track.albumBrowseId.orEmpty()),
                    ))
                }))
            }
        }
        defaults.setObject(root.toString(), forKey = collectionsKey(profile))
    }

    fun readOfflineMusicCollections(profile: Int): List<IosOfflineMusicCollection> {
        val rows = runCatching {
            Json.parseToJsonElement(defaults.stringForKey(offlineCollectionsKey(profile)) ?: "[]") as? JsonArray
        }.getOrNull().orEmpty()
        return rows.mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            val id = row["id"].stringOrNull()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val title = row["title"].stringOrNull()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val videoIds = (row["videoIds"] as? JsonArray).orEmpty().mapNotNull { it.stringOrNull() }
            val storedDirectory = row["directory"].stringOrNull().orEmpty()
            IosOfflineMusicCollection(
                id = id,
                title = title,
                album = row["album"].stringOrNull()?.toBooleanStrictOrNull() == true,
                videoIds = videoIds,
                directory = safeIosMusicDirectory(storedDirectory.ifBlank { title }),
            )
        }
    }

    fun offlineMusicCollectionDirectory(profile: Int, id: String, title: String): String {
        val current = readOfflineMusicCollections(profile)
        current.firstOrNull { it.id == id }?.let { return it.directory }
        val base = safeIosMusicDirectory(title)
        var directory = base
        var suffix = 2
        while (current.any { it.directory.equals(directory, ignoreCase = true) }) {
            directory = base.take(60).trimEnd { it.isWhitespace() || it.isHighSurrogate() } + " ($suffix)"
            suffix++
        }
        return directory
    }

    fun addOfflineMusicCollection(profile: Int, collection: IosOfflineMusicCollection) {
        val current = readOfflineMusicCollections(profile)
        val old = current.firstOrNull { it.id == collection.id }
        val directory = old?.directory ?: offlineMusicCollectionDirectory(profile, collection.id, collection.title)
        val updated = collection.copy(directory = directory, videoIds = collection.videoIds.distinct())
        writeOfflineMusicCollections(profile, current.filterNot { it.id == collection.id } + updated)
    }

    fun removeOfflineMusicCollection(profile: Int, id: String) {
        writeOfflineMusicCollections(profile, readOfflineMusicCollections(profile).filterNot { it.id == id })
    }

    fun pruneOfflineMusicCollections(profile: Int, retainedTrackIds: Set<String>): List<IosOfflineMusicCollection> {
        val current = readOfflineMusicCollections(profile)
        val updated = current.mapNotNull { collection ->
            val retained = collection.videoIds.filter { it in retainedTrackIds }
            if (retained.isEmpty()) null else collection.copy(videoIds = retained)
        }
        if (updated != current) writeOfflineMusicCollections(profile, updated)
        return updated
    }

    private fun writeOfflineMusicCollections(profile: Int, collections: List<IosOfflineMusicCollection>) {
        val rows = buildJsonArray {
            collections.forEach { collection ->
                add(buildJsonObject {
                    put("id", collection.id)
                    put("title", collection.title)
                    put("album", collection.album)
                    put("directory", collection.directory)
                    put("videoIds", buildJsonArray { collection.videoIds.distinct().forEach { add(JsonPrimitive(it)) } })
                })
            }
        }
        defaults.setObject(rows.toString(), forKey = offlineCollectionsKey(profile))
    }

    @OptIn(ExperimentalForeignApi::class)
    fun forgetProfile(profile: Int) {
        if (IosMusicPlayback.profile == profile) IosMusicPlayback.stop(preserveSavedQueue = false)
        IosMusicPartyManager.stopForProfile(profile)
        IosMusicShareManager.stopForProfile(profile)
        listOf("saved", "later", "history").forEach { defaults.removeObjectForKey(videoKey(profile, it)) }
        defaults.removeObjectForKey(videoProgressKey(profile))
        val importedFolder = "${NSHomeDirectory()}/Documents/NuvioMusic/"
        readMusic(profile).filter { it.uri.startsWith("file:") }.forEach { track ->
            listOf(track.uri, track.thumbnailUrl).filter { it.startsWith("file:") }.forEach { fileUrl ->
                val path = NSURL(string = fileUrl)?.path
                if (path?.startsWith(importedFolder) == true) NSFileManager.defaultManager.removeItemAtPath(path, null)
            }
        }
        defaults.removeObjectForKey(musicKey(profile))
        listOf("favorites", "history", "queue", "saved-albums", "followed-artists").forEach { shelf ->
            defaults.removeObjectForKey("ios_media_music_p${profile}_$shelf")
        }
        defaults.removeObjectForKey(musicStatsKey(profile))
        defaults.removeObjectForKey(musicListeningKey(profile))
        defaults.removeObjectForKey(collectionsKey(profile))
        defaults.removeObjectForKey(offlineCollectionsKey(profile))
        defaults.removeObjectForKey(youtubeMusicLibraryKey(profile))
        val settingPrefixes = listOf("nutube", "music").map { feature ->
            "ios_media_${feature}_p${profile}_setting_"
        }
        defaults.dictionaryRepresentation().keys.forEach { rawKey ->
            val key = rawKey as? String ?: return@forEach
            if (settingPrefixes.any { prefix -> key.startsWith(prefix) }) defaults.removeObjectForKey(key)
        }
        IosMusicSources(profile).clear()
        IosLastFmScrobbler(profile).clear()
        IosMusicDriveUploaders.forgetProfile(profile)
    }

    private fun encodeVideos(clips: List<IosVideoClip>): String = buildJsonArray {
        clips.distinctBy { it.id }.forEach { clip ->
            add(JsonArray(listOf(
                JsonPrimitive(clip.id), JsonPrimitive(clip.originalTitle ?: clip.title), JsonPrimitive(clip.channel),
                JsonPrimitive(clip.duration), JsonPrimitive(clip.channelId), JsonPrimitive(clip.isShort), JsonPrimitive(clip.isLive),
                JsonPrimitive(clip.originalThumbnailUrl ?: clip.thumbnailUrl), JsonPrimitive(clip.isUpcoming),
                JsonPrimitive((clip.originalTitle ?: clip.title)), JsonPrimitive((clip.originalThumbnailUrl ?: clip.thumbnailUrl)),
            )))
        }
    }.toString()

    private fun writeMusicRows(key: String, tracks: List<IosMusicTrack>, preserveDuplicates: Boolean = false) {
        val encoded = buildJsonArray {
            (if (preserveDuplicates) tracks else tracks.distinctBy { it.id }).forEach { track ->
                add(JsonArray(listOf(
                    JsonPrimitive(track.id), JsonPrimitive(track.title), JsonPrimitive(track.uri),
                    JsonPrimitive(track.artist), JsonPrimitive(track.albumName.orEmpty()), JsonPrimitive(track.duration),
                    JsonPrimitive(track.thumbnailUrl), JsonPrimitive(track.sourceName.orEmpty()), JsonPrimitive(track.fileExtension.orEmpty()),
                    JsonPrimitive(track.isVideo), JsonPrimitive(track.artistBrowseId.orEmpty()), JsonPrimitive(track.albumBrowseId.orEmpty()),
                )))
            }
        }
        defaults.setObject(encoded.toString(), forKey = key)
    }

    private fun decodeMusicRows(raw: String?, preserveDuplicates: Boolean = false): List<IosMusicTrack> {
        val rows = runCatching { Json.parseToJsonElement(raw ?: "[]") as? JsonArray }.getOrNull() ?: return emptyList()
        return rows.mapNotNull { element ->
            val row = element as? JsonArray ?: return@mapNotNull null
            val id = row.getOrNull(0).stringOrNull() ?: return@mapNotNull null
            val title = row.getOrNull(1).stringOrNull() ?: return@mapNotNull null
            val uri = row.getOrNull(2).stringOrNull() ?: return@mapNotNull null
            IosMusicTrack(
                id, title, uri,
                artist = row.getOrNull(3).stringOrNull().orEmpty().ifBlank { "Unknown Artist" },
                albumName = row.getOrNull(4).stringOrNull(),
                duration = row.getOrNull(5).stringOrNull().orEmpty(),
                thumbnailUrl = row.getOrNull(6).stringOrNull().orEmpty(),
                sourceName = row.getOrNull(7).stringOrNull()?.takeIf(String::isNotBlank),
                fileExtension = row.getOrNull(8).stringOrNull()?.takeIf(String::isNotBlank),
                isVideo = (row.getOrNull(9) as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: false,
                artistBrowseId = row.getOrNull(10).stringOrNull()?.takeIf(String::isNotBlank),
                albumBrowseId = row.getOrNull(11).stringOrNull()?.takeIf(String::isNotBlank),
            )
        }.let { if (preserveDuplicates) it else it.distinctBy { track -> track.id } }
    }

    private fun decodeVideos(raw: String?): List<IosVideoClip> {
        val rows = runCatching { Json.parseToJsonElement(raw ?: "[]") as? JsonArray }.getOrNull() ?: return emptyList()
        return rows.mapNotNull { element ->
            val row = element as? JsonArray ?: return@mapNotNull null
            val id = row.getOrNull(0).stringOrNull()?.takeIf { IosVideoLibrary.isVideoId(it) } ?: return@mapNotNull null
            IosVideoClip(
                id = id,
                title = row.getOrNull(1).stringOrNull().orEmpty().ifBlank { id },
                channel = row.getOrNull(2).stringOrNull().orEmpty(),
                duration = row.getOrNull(3).stringOrNull().orEmpty(),
                channelId = row.getOrNull(4).stringOrNull().orEmpty(),
                isShort = (row.getOrNull(5) as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: false,
                isLive = (row.getOrNull(6) as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: false,
                thumbnailUrl = row.getOrNull(7).stringOrNull().orEmpty(),
                isUpcoming = (row.getOrNull(8) as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: false,
                originalTitle = row.getOrNull(9).stringOrNull()?.takeIf(String::isNotBlank),
                originalThumbnailUrl = row.getOrNull(10).stringOrNull()?.takeIf(String::isNotBlank),
            )
        }.distinctBy { it.id }
    }

    private fun JsonElement?.stringOrNull(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun videoKey(profile: Int, key: String) = "ios_media_nutube_p${profile}_$key"
    private fun musicKey(profile: Int) = "ios_media_music_p$profile"
    private fun musicStatsKey(profile: Int) = "ios_media_music_p${profile}_play_stats"
    private fun musicListeningKey(profile: Int) = "ios_media_music_p${profile}_listening"
    private fun collectionsKey(profile: Int) = "ios_media_music_collections_p$profile"
    private fun offlineCollectionsKey(profile: Int) = "ios_media_music_offline_collections_p$profile"
    private fun youtubeMusicLibraryKey(profile: Int) = "ios_media_music_youtube_account_library_p$profile"
    private fun preferenceKey(profile: Int, feature: String, name: String) = "ios_media_${feature}_p${profile}_setting_$name"
    private fun videoProgressKey(profile: Int) = "ios_media_nutube_p${profile}_progress"

    private fun musicTrackStats(profile: Int, trackId: String): Pair<Int, Long> {
        val root = runCatching {
            Json.parseToJsonElement(defaults.stringForKey(musicStatsKey(profile)) ?: "{}") as? JsonObject
        }.getOrNull() ?: return 0 to 0L
        val row = root[trackId] as? JsonObject ?: return 0 to 0L
        val plays = (row["plays"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0
        val lastPlayed = (row["lastPlayed"] as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L
        return plays to lastPlayed
    }
}

internal object IosVideoLibrary {
    private val idPattern = Regex("[A-Za-z0-9_-]{11}")
    private val client by lazy {
        HttpClient(Darwin) {
            expectSuccess = false
            install(HttpTimeout) {
                requestTimeoutMillis = 20_000
                connectTimeoutMillis = 20_000
                socketTimeoutMillis = 20_000
            }
        }
    }

    fun isVideoId(value: String): Boolean = idPattern.matches(value)

    suspend fun search(
        rawQuery: String,
        filter: IosYouTubeSearchFilter = IosYouTubeSearchFilter.ALL,
    ): List<IosVideoClip> = withContext(Dispatchers.Default) {
        val query = rawQuery.trim().take(250)
        require(query.isNotBlank())
        if (filter == IosYouTubeSearchFilter.ALL) {
            idFromInput(query)?.let { return@withContext listOf(IosVideoClip(it, it)) }
        }
        val url = URLBuilder("https://www.youtube.com/results").apply {
            parameters.append("search_query", query)
            filter.innerTubeParams?.let { parameters.append("sp", it.replace("%3D", "=")) }
        }.buildString()
        val response = client.get(url) {
            header("User-Agent", "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1")
            header("Accept-Language", "en-US,en;q=0.9")
        }
        check(response.status.value in 200..299) { "YouTube search returned HTTP ${response.status.value}." }
        val page = response.bodyAsText()
        require(page.length <= 8 * 1024 * 1024) { "YouTube search response is too large." }
        parseResults(parseInitialData(page), includeChannels = filter == IosYouTubeSearchFilter.CHANNELS)
    }

    private fun idFromInput(value: String): String? {
        if (isVideoId(value)) return value
        val url = runCatching { NSURL(string = if ("://" in value) value else "https://$value") }.getOrNull() ?: return null
        if (url.scheme !in setOf("http", "https") || url.user != null || url.password != null) return null
        val path = url.path.orEmpty().trim('/').split('/')
        val candidate = when (url.host?.lowercase()) {
            "youtu.be" -> path.firstOrNull()
            "youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com" -> when (path.firstOrNull()) {
                "watch" -> url.query?.split('&')?.firstOrNull { it.startsWith("v=") }?.removePrefix("v=")
                "live", "embed", "shorts" -> path.getOrNull(1)
                else -> null
            }
            else -> null
        }
        return candidate?.takeIf { isVideoId(it) }
    }

    private fun parseInitialData(page: String): JsonElement {
        val marker = Regex("""(?:var ytInitialData|window\["ytInitialData"\])\s*=\s*""").find(page)
            ?: error("YouTube did not return search results.")
        val start = page.indexOf('{', marker.range.last + 1)
        require(start >= 0) { "YouTube search data is missing." }
        var depth = 0
        var quoted = false
        var escaped = false
        for (index in start until page.length) {
            val char = page[index]
            if (quoted) {
                if (escaped) escaped = false
                else if (char == '\\') escaped = true
                else if (char == '"') quoted = false
            } else when (char) {
                '"' -> quoted = true
                '{' -> depth++
                '}' -> if (--depth == 0) return Json.parseToJsonElement(page.substring(start, index + 1))
            }
        }
        error("YouTube search data was incomplete.")
    }

    private fun parseResults(root: JsonElement, includeChannels: Boolean): List<IosVideoClip> {
        val clips = linkedMapOf<String, IosVideoClip>()
        fun label(row: JsonObject, key: String): String {
            val value = row[key] as? JsonObject ?: return ""
            (value["simpleText"] as? JsonPrimitive)?.content?.let { return it }
            val runs = value["runs"] as? JsonArray ?: return ""
            return runs.firstOrNull()?.let { (it as? JsonObject)?.get("text") as? JsonPrimitive }
                ?.content.orEmpty()
        }
        fun thumbnailUrl(root: JsonObject): String {
            fun visit(value: JsonElement, depth: Int): String? {
                if (depth > 24) return null
                return when (value) {
                    is JsonArray -> value.firstNotNullOfOrNull { visit(it, depth + 1) }
                    is JsonObject -> {
                        val thumbs = (value["thumbnails"] as? JsonArray) ?: (value["sources"] as? JsonArray)
                        thumbs?.mapNotNull { (it as? JsonObject)?.get("url")?.let { url -> (url as? JsonPrimitive)?.content } }?.lastOrNull()
                            ?: value.values.firstNotNullOfOrNull { visit(it, depth + 1) }
                    }
                    else -> null
                }
            }
            return visit(root, 0).orEmpty()
        }
        fun visit(element: JsonElement, depth: Int) {
            if (depth > 24 || clips.size >= 50) return
            when (element) {
                is JsonArray -> element.forEach { visit(it, depth + 1) }
                is JsonObject -> {
                    val video = element["videoRenderer"] as? JsonObject
                    val channel = if (includeChannels) sequenceOf("channelRenderer", "gridChannelRenderer", "compactChannelRenderer")
                        .firstNotNullOfOrNull { element[it] as? JsonObject } else null
                    val shorts = element["shortsLockupViewModel"] as? JsonObject
                    when {
                        channel != null -> {
                            val id = (channel["channelId"] as? JsonPrimitive)?.content.orEmpty()
                                .ifBlank { channel.browseChannelId() }
                            if (id.startsWith("UC") && id.length > 2) {
                                clips[id] = IosVideoClip(
                                    id = id,
                                    title = label(channel, "title").ifBlank { "YouTube channel" },
                                    channel = label(channel, "subscriberCountText"),
                                    channelId = id,
                                    thumbnailUrl = thumbnailUrl(channel),
                                    isChannel = true,
                                    channelHandle = label(channel, "channelHandleText").ifBlank { channel.findChannelHandle() },
                                )
                            }
                        }
                        shorts != null -> {
                            val id = shorts.findString("videoId")?.takeIf(::isVideoId)
                            if (id != null) {
                                val overlay = shorts["overlayMetadata"] as? JsonObject
                                clips[id] = IosVideoClip(
                                    id = id,
                                    title = overlay?.let { label(it, "primaryText") }.orEmpty().ifBlank { id },
                                    channel = overlay?.let { label(it, "secondaryText") }.orEmpty(),
                                    isShort = true,
                                    thumbnailUrl = thumbnailUrl(shorts),
                                )
                            }
                            shorts.values.forEach { visit(it, depth + 1) }
                        }
                        video != null -> {
                        val id = (video["videoId"] as? JsonPrimitive)?.content?.takeIf(::isVideoId) ?: return
                        clips[id] = IosVideoClip(
                            id,
                            label(video, "title").ifBlank { id },
                            label(video, "ownerText").ifBlank { label(video, "longBylineText") },
                            label(video, "lengthText"),
                            thumbnailUrl = thumbnailUrl(video),
                        )
                        }
                        else -> element.values.forEach { visit(it, depth + 1) }
                    }
                }
                else -> Unit
            }
        }
        visit(root, 0)
        return clips.values.toList()
    }

    private fun JsonObject.browseChannelId(): String {
        fun find(value: JsonElement, depth: Int): String? {
            if (depth > 16) return null
            return when (value) {
                is JsonArray -> value.firstNotNullOfOrNull { find(it, depth + 1) }
                is JsonObject -> {
                    val id = (value["browseId"] as? JsonPrimitive)?.content?.takeIf { it.startsWith("UC") }
                    id ?: value.values.firstNotNullOfOrNull { find(it, depth + 1) }
                }
                else -> null
            }
        }
        return find(this, 0).orEmpty()
    }

    private fun JsonObject.findString(key: String, depth: Int = 0): String? {
        if (depth > 24) return null
        (this[key] as? JsonPrimitive)?.content?.takeIf(String::isNotBlank)?.let { return it }
        return values.firstNotNullOfOrNull { value ->
            when (value) {
                is JsonArray -> value.firstNotNullOfOrNull { (it as? JsonObject)?.findString(key, depth + 1) }
                is JsonObject -> value.findString(key, depth + 1)
                else -> null
            }
        }
    }

    private fun JsonObject.findChannelHandle(): String {
        fun find(value: JsonElement, depth: Int): String? {
            if (depth > 24) return null
            return when (value) {
                is JsonArray -> value.firstNotNullOfOrNull { find(it, depth + 1) }
                is JsonObject -> value.values.firstNotNullOfOrNull { find(it, depth + 1) }
                is JsonPrimitive -> Regex("@[\\w.\\-]+").find(value.content)?.value
                else -> null
            }
        }
        return find(this, 0).orEmpty()
    }
}

private fun groupContiguousYouTubeShorts(clips: List<IosVideoClip>): List<List<IosVideoClip>> {
    val groups = mutableListOf<List<IosVideoClip>>()
    var index = 0
    while (index < clips.size) {
        if (!clips[index].isShort) {
            groups += listOf(clips[index])
            index++
        } else {
            val start = index
            while (index < clips.size && clips[index].isShort) index++
            groups += clips.subList(start, index)
        }
    }
    return groups
}

@Composable
private fun IosYouTubeClipCard(
    clip: IosVideoClip,
    profile: Int,
    resolveChannel: suspend (String, String) -> IosYouTubeFeedChannel?,
    isSaved: Boolean,
    isLater: Boolean,
    downloadStatus: String?,
    canDownload: Boolean,
    onOpen: () -> Unit,
    onChannel: () -> Unit,
    onHideChannel: () -> Unit,
    onSave: () -> Unit,
    onLater: () -> Unit,
    onDownload: () -> Unit,
    onRemoveDownload: () -> Unit,
) {
    var showMoreActions by remember(profile, clip.id) { mutableStateOf(false) }
    var feedChannel by remember(profile, clip.channelId, clip.id) { mutableStateOf<IosYouTubeFeedChannel?>(null) }
    LaunchedEffect(profile, clip.channelId, clip.id, clip.channel) {
        if (!clip.isChannel && clip.id.isNotBlank() && clip.channel.isBlank()) {
            kotlinx.coroutines.delay(300)
            feedChannel = try {
                resolveChannel(clip.channelId, clip.id)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
    }
    val channelName = feedChannel?.name?.takeIf(String::isNotBlank) ?: clip.channel
    Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp) {
        Column {
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (clip.thumbnailUrl.isNotBlank()) AsyncImage(
                    model = clip.thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(if (clip.isChannel) 64.dp else 118.dp, if (clip.isChannel) 64.dp else 66.dp)
                        .clip(RoundedCornerShape(if (clip.isChannel) 32.dp else 8.dp)),
                )
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text(clip.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (!clip.isChannel && (channelName.isNotBlank() || !feedChannel?.imageUrl.isNullOrBlank())) {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.size(24.dp).clip(RoundedCornerShape(50.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (!feedChannel?.imageUrl.isNullOrBlank()) AsyncImage(
                                    model = feedChannel?.imageUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(50.dp)),
                                ) else Text(channelName.take(1).uppercase(), style = MaterialTheme.typography.labelSmall)
                            }
                            Text(
                                channelName.ifBlank { "YouTube channel" },
                                Modifier.weight(1f).padding(start = 6.dp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    val subtitle = if (clip.isChannel) {
                        listOf(clip.channelHandle, clip.channel).filter(String::isNotBlank).joinToString(" · ")
                    } else {
                        listOf(if (feedChannel != null) "" else clip.channel, clip.duration, if (clip.isShort) "Short" else "")
                            .filter(String::isNotBlank).joinToString(" · ")
                    }
                    if (subtitle.isNotBlank() && (clip.isChannel || channelName.isBlank() || feedChannel == null)) Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onOpen) { Text(if (clip.isChannel) stringResource(Res.string.touch_youtube_ui_open) else "Play") }
            }
            if (!clip.isChannel) Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TextButton(onClick = onSave) { Text(if (isSaved) "Saved" else stringResource(Res.string.touch_media_save)) }
                TextButton(onClick = onLater) { Text(if (isLater) "Later" else stringResource(Res.string.touch_media_watch_later)) }
                Box {
                    TextButton(onClick = { showMoreActions = true }) { Text("More") }
                    DropdownMenu(expanded = showMoreActions, onDismissRequest = { showMoreActions = false }) {
                        if (clip.channelId.isNotBlank()) {
                            DropdownMenuItem(
                                text = { Text("Open channel") },
                                onClick = { showMoreActions = false; onChannel() },
                            )
                            DropdownMenuItem(
                                text = { Text("Hide channel") },
                                onClick = { showMoreActions = false; onHideChannel() },
                            )
                        }
                    }
                }
                if (downloadStatus == null) TextButton(enabled = canDownload, onClick = onDownload) {
                    Text(stringResource(Res.string.touch_media_download))
                } else {
                    Text(downloadStatus, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = onRemoveDownload) { Text(stringResource(Res.string.touch_media_delete)) }
                }
            }
        }
    }
}

@Composable
private fun IosYouTubeShortsShelf(clips: List<IosVideoClip>, onPlay: (IosVideoClip) -> Unit) {
    Column {
        Text(stringResource(Res.string.touch_youtube_search_shorts), style = MaterialTheme.typography.titleSmall)
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            clips.forEach { clip ->
                Surface(
                    modifier = Modifier.size(width = 148.dp, height = 270.dp).clickable { onPlay(clip) },
                    shape = RoundedCornerShape(12.dp),
                    tonalElevation = 1.dp,
                ) {
                    Column {
                        if (clip.thumbnailUrl.isNotBlank()) AsyncImage(
                            model = clip.thumbnailUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().height(216.dp),
                        )
                        Text(
                            clip.title,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun IosYouTubeRelevantShelf(
    title: String,
    clips: List<IosVideoClip>,
    onPlay: (IosVideoClip) -> Unit,
) {
    if (clips.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title.ifBlank { "Most relevant" }, style = MaterialTheme.typography.titleSmall)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(clips, key = { "subscription-relevant:${it.id}" }) { clip ->
                Surface(
                    modifier = Modifier.width(220.dp).clickable { onPlay(clip) },
                    shape = RoundedCornerShape(12.dp),
                    tonalElevation = 1.dp,
                ) {
                    Column {
                        if (clip.thumbnailUrl.isNotBlank()) AsyncImage(
                            model = clip.thumbnailUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().height(124.dp),
                        )
                        Text(
                            clip.title,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun IosYouTubeStoryboardPreview(
    storyboard: IosYouTubeStoryboard,
    positionMs: Long,
    durationMs: Long,
) {
    val frame = remember(storyboard, positionMs, durationMs) {
        storyboard.frameAt(positionMs, durationMs)
    } ?: return
    Column(
        Modifier.width(136.dp)
            .background(Color.Black.copy(alpha = 0.9f), RoundedCornerShape(8.dp))
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            Modifier.size(128.dp, 72.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(Color.Black),
        ) {
            AsyncImage(
                model = frame.imageUrl,
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.requiredSize(
                    width = 128.dp * frame.columns.toFloat(),
                    height = 72.dp * frame.rows.toFloat(),
                ).offset(
                    x = -(128.dp * frame.column.toFloat()),
                    y = -(72.dp * frame.row.toFloat()),
                ),
            )
        }
        val seconds = positionMs.coerceAtLeast(0L) / 1_000L
        val minutes = seconds / 60L
        val clock = if (seconds >= 3_600L) {
            "${seconds / 3_600L}:${(minutes % 60L).toString().padStart(2, '0')}:${(seconds % 60L).toString().padStart(2, '0')}"
        } else {
            "$minutes:${(seconds % 60L).toString().padStart(2, '0')}"
        }
        Text(clock, color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}

internal fun installIosMediaPages() {
    // Keep these implementations available in source for a later iOS re-enable, while
    // hiding both page entry points for this candidate. Trailer playback has its own policy.
    MediaPages.featurePagesEnabled = false
    IosMusicPlayback.stop(preserveSavedQueue = true)
    IosMusicPartyManager.stop()
    IosMusicShareManager.stop()
    MediaPages.videosAvailable = AppFeaturePolicy.youTubeTrailerPlaybackEnabled
    MediaPages.options = { videos, profile -> IosMediaOptionsContent(videos, profile) }
    MediaPages.downloadsOptions = { IosDownloadsSettingsContent() }
    MediaPages.forget = { profile ->
        IosMediaStorage.forgetProfile(profile)
        IosYouTubeAccounts.clearProfile(profile)
    }
    MediaPages.backgroundContent = null
    MediaPages.miniPlayerContent = null
    MediaPages.onClose = {
        if (!LiveTvPreferences.currentSettings().musicWhileBrowsing) {
            IosMusicPlayback.pause()
        }
    }
    MediaPages.content = content@{ videos, profile, close, inline, nativeTabDestination ->
        if (!MediaPages.featurePagesEnabled) return@content
        val hasVerticalRail = LocalVerticalBarWidth.current > 0.dp
        val externalInsets = if (inline == null) {
            Modifier.padding(LocalVerticalBarPadding.current).padding(WindowInsets.safeDrawing.asPaddingValues())
        } else Modifier
        val nativeProfileControlSpace = if (inline == null && !nativeTabDestination && !hasVerticalRail) Modifier.padding(top = 48.dp) else Modifier
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val contentModifier = inline ?: Modifier.fillMaxSize().then(externalInsets).then(nativeProfileControlSpace)
            IosMediaPage(videos, profile, close, contentModifier, showClose = !nativeTabDestination)
        }
    }
}

@Composable
private fun IosDownloadsSettingsContent() {
    var wifiOnly by remember { mutableStateOf(IosDownloadNetworkSettings.wifiOnly) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Network", style = MaterialTheme.typography.titleMedium)
        IosMediaSwitchRow("Wi-Fi only for downloads", wifiOnly) { enabled ->
            wifiOnly = enabled
            IosDownloadNetworkSettings.wifiOnly = enabled
        }
        Text(
            "Downloads use app-managed storage. iOS can continue queued file transfers in the background; playlist items still need to be resolved while the app is open.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun IosMediaOptionsContent(
    videos: Boolean,
    profile: Int,
    modifier: Modifier = Modifier,
    includeMusicSwitches: Boolean = !videos,
    autoplayNext: Boolean? = null,
    autoSubtitles: Boolean? = null,
    fullscreen: Boolean? = null,
    skipSeconds: Int? = null,
    onAutoplayNextChange: ((Boolean) -> Unit)? = null,
    onAutoSubtitlesChange: ((Boolean) -> Unit)? = null,
    onFullscreenChange: ((Boolean) -> Unit)? = null,
    onSkipSecondsChange: ((Int) -> Unit)? = null,
    onYouTubePlaybackSpeedChange: ((Float) -> Unit)? = null,
    onYouTubeVolumeOffsetChange: ((Int) -> Unit)? = null,
) {
    val communityRevision = IosYouTubeCommunitySettings.revision
    var deArrowTitles by remember(profile, communityRevision) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "nutube", "dearrow_titles", true))
    }
    var deArrowThumbnails by remember(profile, communityRevision) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "nutube", "dearrow_thumbnails", true))
    }
    var sponsorBlockEnabled by remember(profile, communityRevision) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "nutube", "sponsorblock_enabled", false))
    }
    var sponsorBlockAsk by remember(profile, communityRevision) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "nutube", "sponsorblock_ask", false))
    }
    var sponsorBlockNotice by remember(profile, communityRevision) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "nutube", "sponsorblock_notice", true))
    }
    var sponsorBlockCategories by remember(profile, communityRevision) {
        val saved = IosMediaStorage.readStringListPreference(profile, "nutube", "sponsorblock_categories").toSet()
        val configured = IosMediaStorage.readBoolPreference(profile, "nutube", "sponsorblock_categories_configured", false)
        mutableStateOf(if (configured) saved.filterNot { it == "__none__" }.toSet() else IosYouTubeCommunity.defaultSponsorCategories)
    }
    var savedAutoplay by remember(profile, videos) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, if (videos) "nutube" else "music", "autoplay_next", true))
    }
    var savedAutoSubtitles by remember(profile) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "nutube", "auto_subtitles", true))
    }
    var preferredVideoHeight by remember(profile) {
        mutableIntStateOf(IosMediaStorage.readIntPreference(profile, "nutube", "preferred_height", 0))
    }
    var preferredVideoCodec by remember(profile) {
        mutableStateOf(IosMediaStorage.readStringPreference(profile, "nutube", "codec_preference", "auto"))
    }
    var youtubeCompatibilityMode by remember(profile) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "nutube", "compatibility_mode", false))
    }
    var savedFullscreen by remember(profile) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "nutube", "fullscreen", false))
    }
    var savedSkipSeconds by remember(profile) {
        mutableIntStateOf(IosMediaStorage.readIntPreference(profile, "nutube", "skip_seconds", 10).coerceIn(5, 30))
    }
    var hideShorts by remember(profile) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "nutube", "hide_shorts", false))
    }
    var hideWatched by remember(profile) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "nutube", "hide_watched", false))
    }
    var hideUpcoming by remember(profile) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "nutube", "hide_upcoming", true))
    }
    var contentRegion by remember(profile) {
        mutableStateOf(IosMediaStorage.readStringPreference(profile, "nutube", "content_region", ""))
    }
    var hiddenKeywords by remember(profile) {
        mutableStateOf(IosMediaStorage.readStringListPreference(profile, "nutube", "hidden_keywords"))
    }
    var hiddenChannels by remember(profile) {
        mutableStateOf(IosMediaStorage.readStringListPreference(profile, "nutube", "hidden_channels"))
    }
    var hiddenNuTubeTabs by remember(profile) {
        mutableStateOf(IosMediaStorage.readStringListPreference(profile, "nutube", "hidden_tabs"))
    }
    var nuTubeTabOrder by remember(profile) {
        val saved = IosMediaStorage.readStringListPreference(profile, "nutube", "tab_order")
            .filter { it in IosNuTubeTabNames }.distinct()
        mutableStateOf(saved + IosNuTubeDefaultTabOrder.filterNot { it in saved })
    }
    var rememberNuTubeTab by remember(profile) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "nutube", "remember_last_tab", true))
    }
    var keywordInput by remember(profile) { mutableStateOf("") }
    var savedPlaybackSpeed by remember(profile) {
        mutableStateOf(IosMediaStorage.readFloatPreference(profile, "music", "playback_speed", 1f).coerceIn(0.5f, 2f))
    }
    var savedYouTubePlaybackSpeed by remember(profile) {
        mutableStateOf(IosMediaStorage.readFloatPreference(profile, "nutube", "playback_speed", 1f).coerceIn(0.25f, 2f))
    }
    var savedYouTubeVolumeOffset by remember(profile) {
        mutableIntStateOf(IosMediaStorage.readIntPreference(profile, "nutube", "volume_offset_db", 0).coerceIn(-12, 6))
    }
    var liveChatSize by remember(profile) {
        mutableStateOf(IosMediaStorage.readStringPreference(profile, "nutube", "chat_size", "medium"))
    }
    var liveChatPosition by remember(profile) {
        mutableStateOf(IosMediaStorage.readStringPreference(profile, "nutube", "chat_position", "center_end"))
    }
    var liveChatMessageColor by remember(profile) {
        mutableIntStateOf(IosMediaStorage.readIntPreference(profile, "nutube", "chat_text_color", -1))
    }
    var liveChatNameColor by remember(profile) {
        mutableIntStateOf(IosMediaStorage.readIntPreference(profile, "nutube", "chat_name_color", 0xFF9BB8FF.toInt()))
    }
    var liveChatOpacity by remember(profile) {
        mutableIntStateOf(IosMediaStorage.readIntPreference(profile, "nutube", "chat_background_opacity", 60).coerceIn(0, 100))
    }
    var liveChatMessageColorInput by remember(profile, liveChatMessageColor) {
        mutableStateOf(chatColorHex(liveChatMessageColor))
    }
    var liveChatNameColorInput by remember(profile, liveChatNameColor) {
        mutableStateOf(chatColorHex(liveChatNameColor))
    }
    var streamQualityKbps by remember(profile) {
        mutableIntStateOf(IosMediaStorage.readIntPreference(profile, "music", "stream_quality_kbps", 320).coerceIn(96, 320))
    }
    var downloadQualityKbps by remember(profile) {
        mutableIntStateOf(IosMediaStorage.readIntPreference(profile, "music", "download_quality_kbps", 320).coerceIn(96, 320))
    }
    var skipMusicSilence by remember(profile) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "music", "skip_silence", false))
    }
    var musicFadeSeconds by remember(profile) {
        mutableIntStateOf(IosMediaStorage.readIntPreference(profile, "music", "fade_seconds", 0).coerceIn(0, 10))
    }
    var musicEqualizerPreset by remember(profile) {
        mutableStateOf(IosMediaStorage.readStringPreference(profile, "music", "equalizer_preset", "OFF").uppercase())
    }
    val addonManager = remember(profile) { IosMusicAddons(profile) }
    var musicAddons by remember(profile) { mutableStateOf(addonManager.configs) }
    var addonUrl by remember(profile) { mutableStateOf("") }
    var addonMessage by remember(profile) { mutableStateOf<String?>(null) }
    var addingAddon by remember(profile) { mutableStateOf(false) }
    var testingAddon by remember(profile) { mutableStateOf<String?>(null) }
    var preferMusicAddonResults by remember(profile) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "music", "prefer_addon_sources", false))
    }
    val lastFmManager = remember(profile) { IosLastFmScrobbler(profile) }
    var lastFmAccount by remember(profile) { mutableStateOf(lastFmManager.account) }
    var lastFmApiKey by remember(profile) { mutableStateOf(lastFmManager.storedApiKey) }
    var lastFmApiSecret by remember(profile) { mutableStateOf(lastFmManager.storedApiSecret) }
    var lastFmUsername by remember(profile) { mutableStateOf("") }
    var lastFmPassword by remember(profile) { mutableStateOf("") }
    var lastFmMessage by remember(profile) { mutableStateOf<String?>(null) }
    var lastFmBusy by remember(profile) { mutableStateOf(false) }
    val driveManager = remember(profile) { IosMusicDriveUploaders.forProfile(profile) }
    val driveState by driveManager.state.collectAsStateWithLifecycle()
    var driveClientId by remember(profile) { mutableStateOf(driveManager.storedClientId) }
    var driveClientSecret by remember(profile) { mutableStateOf(driveManager.storedClientSecret) }
    var driveMessage by remember(profile) { mutableStateOf<String?>(null) }
    var driveBrowser by remember(profile) { mutableStateOf<SFSafariViewController?>(null) }
    val presenter = LocalUIViewController.current
    val scope = rememberCoroutineScope()
    var wifiOnlyDownloads by remember(profile) { mutableStateOf(IosDownloadNetworkSettings.wifiOnly) }
    val autoplayValue = autoplayNext ?: savedAutoplay
    val autoSubtitlesValue = autoSubtitles ?: savedAutoSubtitles
    val fullscreenValue = fullscreen ?: savedFullscreen
    val skipValue = skipSeconds ?: savedSkipSeconds
    val appSettings by LiveTvPreferences.settings.collectAsStateWithLifecycle()

    DisposableEffect(profile, driveBrowser) {
        onDispose { driveBrowser?.dismissViewControllerAnimated(true, null) }
    }
    LaunchedEffect(driveState.connected) {
        if (driveState.connected) {
            driveBrowser?.dismissViewControllerAnimated(true, null)
            driveBrowser = null
        }
    }

    Column(modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Downloads", style = MaterialTheme.typography.titleMedium)
        IosMediaSwitchRow("Wi-Fi only for downloads", wifiOnlyDownloads) { value ->
            wifiOnlyDownloads = value
            IosDownloadNetworkSettings.wifiOnly = value
        }
        Text(stringResource(Res.string.mopt_playback), style = MaterialTheme.typography.titleMedium)
        if (videos) {
            IosMediaSwitchRow("Hide Shorts in NuTube feeds", hideShorts) { enabled ->
                hideShorts = enabled
                IosMediaStorage.writeBoolPreference(profile, "nutube", "hide_shorts", enabled)
            }
            IosMediaSwitchRow("Hide videos watched at least 90%", hideWatched) { enabled ->
                hideWatched = enabled
                IosMediaStorage.writeBoolPreference(profile, "nutube", "hide_watched", enabled)
            }
            IosMediaSwitchRow("Hide upcoming premieres", hideUpcoming) { enabled ->
                hideUpcoming = enabled
                IosMediaStorage.writeBoolPreference(profile, "nutube", "hide_upcoming", enabled)
            }
            OutlinedTextField(
                value = contentRegion,
                onValueChange = { contentRegion = it.filter(Char::isLetter).uppercase().take(2) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("YouTube content region (2-letter country code)") },
                supportingText = { Text("Leave blank to let YouTube use its default region.") },
            )
            Button(
                enabled = contentRegion.isEmpty() || contentRegion.length == 2,
                onClick = {
                    IosMediaStorage.writeStringPreference(profile, "nutube", "content_region", contentRegion)
                },
            ) { Text("Save region") }
            Text("Hide words in video titles or channel names", style = MaterialTheme.typography.titleSmall)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = keywordInput,
                    onValueChange = { keywordInput = it.take(80) },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text("Keyword") },
                )
                Button(enabled = keywordInput.isNotBlank(), onClick = {
                    val word = keywordInput.trim().lowercase()
                    hiddenKeywords = (hiddenKeywords + word).distinct()
                    IosMediaStorage.writeStringListPreference(profile, "nutube", "hidden_keywords", hiddenKeywords)
                    keywordInput = ""
                }) { Text("Add") }
            }
            if (hiddenKeywords.isNotEmpty()) Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                hiddenKeywords.forEach { word ->
                    FilterChip(
                        selected = true,
                        onClick = {
                            hiddenKeywords = hiddenKeywords - word
                            IosMediaStorage.writeStringListPreference(profile, "nutube", "hidden_keywords", hiddenKeywords)
                        },
                        label = { Text("$word ×") },
                    )
                }
            }
            if (hiddenChannels.isNotEmpty()) {
                Text("Hidden channels", style = MaterialTheme.typography.titleSmall)
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    hiddenChannels.forEach { channel ->
                        val name = channel.substringAfter('|', channel.substringBefore('|'))
                        FilterChip(
                            selected = true,
                            onClick = {
                                hiddenChannels = hiddenChannels - channel
                                IosMediaStorage.writeStringListPreference(profile, "nutube", "hidden_channels", hiddenChannels)
                            },
                            label = { Text("$name ×") },
                        )
                    }
                }
            }
            Text("NuTube tabs", style = MaterialTheme.typography.titleSmall)
            IosMediaSwitchRow("Remember last tab", rememberNuTubeTab) { value ->
                rememberNuTubeTab = value
                IosMediaStorage.writeBoolPreference(profile, "nutube", "remember_last_tab", value)
            }
            nuTubeTabOrder.forEachIndexed { index, name ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(name, modifier = Modifier.weight(1f))
                    Switch(
                        checked = name !in hiddenNuTubeTabs,
                        onCheckedChange = { visible ->
                            val currentlyVisible = nuTubeTabOrder.count { it !in hiddenNuTubeTabs }
                            if (visible || currentlyVisible > 1) {
                                hiddenNuTubeTabs = if (visible) hiddenNuTubeTabs - name else (hiddenNuTubeTabs + name).distinct()
                                IosMediaStorage.writeStringListPreference(profile, "nutube", "hidden_tabs", hiddenNuTubeTabs)
                            }
                        },
                    )
                    TextButton(enabled = index > 0, onClick = {
                        if (index > 0) {
                            val moved = nuTubeTabOrder.toMutableList()
                            moved.add(index - 1, moved.removeAt(index))
                            nuTubeTabOrder = moved
                            IosMediaStorage.writeStringListPreference(profile, "nutube", "tab_order", moved)
                        }
                    }) { Text("↑") }
                }
            }
            Text("Community", style = MaterialTheme.typography.titleSmall)
            IosMediaSwitchRow("Use DeArrow titles", deArrowTitles) { value ->
                deArrowTitles = value
                IosMediaStorage.writeBoolPreference(profile, "nutube", "dearrow_titles", value)
                IosYouTubeCommunitySettings.changed()
            }
            IosMediaSwitchRow("Use DeArrow thumbnails", deArrowThumbnails) { value ->
                deArrowThumbnails = value
                IosMediaStorage.writeBoolPreference(profile, "nutube", "dearrow_thumbnails", value)
                IosYouTubeCommunitySettings.changed()
            }
            IosMediaSwitchRow("SponsorBlock", sponsorBlockEnabled) { value ->
                sponsorBlockEnabled = value
                IosMediaStorage.writeBoolPreference(profile, "nutube", "sponsorblock_enabled", value)
                IosYouTubeCommunitySettings.changed()
            }
            if (sponsorBlockEnabled) {
                IosMediaSwitchRow("Ask before skipping", sponsorBlockAsk) { value ->
                    sponsorBlockAsk = value
                    IosMediaStorage.writeBoolPreference(profile, "nutube", "sponsorblock_ask", value)
                    IosYouTubeCommunitySettings.changed()
                }
                IosMediaSwitchRow("Show skip notices", sponsorBlockNotice) { value ->
                    sponsorBlockNotice = value
                    IosMediaStorage.writeBoolPreference(profile, "nutube", "sponsorblock_notice", value)
                    IosYouTubeCommunitySettings.changed()
                }
                IosYouTubeCommunity.sponsorCategories.forEach { (category, label) ->
                    IosMediaSwitchRow(label, category in sponsorBlockCategories) { enabled ->
                        sponsorBlockCategories = sponsorBlockCategories.toMutableSet().apply {
                            if (enabled) add(category) else remove(category)
                        }
                        IosMediaStorage.writeStringListPreference(
                            profile,
                            "nutube",
                            "sponsorblock_categories",
                            sponsorBlockCategories.toList().sorted().ifEmpty { listOf("__none__") },
                        )
                        IosMediaStorage.writeBoolPreference(profile, "nutube", "sponsorblock_categories_configured", true)
                        IosYouTubeCommunitySettings.changed()
                    }
                }
            }
            Text("Live chat", style = MaterialTheme.typography.titleSmall)
            Text("Available on streams that expose a YouTube live chat.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Chat size")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("small" to "Small", "medium" to "Medium", "large" to "Large").forEach { (size, label) ->
                    FilterChip(
                        selected = liveChatSize == size,
                        onClick = {
                            liveChatSize = size
                            IosMediaStorage.writeStringPreference(profile, "nutube", "chat_size", size)
                        },
                        label = { Text(label) },
                    )
                }
            }
            Text("Chat position")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    "top_start" to "Top left", "center_start" to "Middle left", "bottom_start" to "Bottom left",
                    "top_center" to "Top center", "center_center" to "Center", "bottom_center" to "Bottom center",
                    "top_end" to "Top right", "center_end" to "Middle right", "bottom_end" to "Bottom right",
                ).forEach { (position, label) ->
                    FilterChip(
                        selected = liveChatPosition == position,
                        onClick = {
                            liveChatPosition = position
                            IosMediaStorage.writeStringPreference(profile, "nutube", "chat_position", position)
                        },
                        label = { Text(label) },
                    )
                }
            }
            OutlinedTextField(
                value = liveChatMessageColorInput,
                onValueChange = { value ->
                    liveChatMessageColorInput = value.filter { it in '0'..'9' || it.uppercaseChar() in 'A'..'F' }.take(6).uppercase()
                    parseChatColor(liveChatMessageColorInput)?.let { color ->
                        liveChatMessageColor = color
                        IosMediaStorage.writeIntPreference(profile, "nutube", "chat_text_color", color)
                    }
                },
                label = { Text("Message text color (hex)") },
                singleLine = true,
            )
            OutlinedTextField(
                value = liveChatNameColorInput,
                onValueChange = { value ->
                    liveChatNameColorInput = value.filter { it in '0'..'9' || it.uppercaseChar() in 'A'..'F' }.take(6).uppercase()
                    parseChatColor(liveChatNameColorInput)?.let { color ->
                        liveChatNameColor = color
                        IosMediaStorage.writeIntPreference(profile, "nutube", "chat_name_color", color)
                    }
                },
                label = { Text("Name color (hex)") },
                singleLine = true,
            )
            Text("Chat background opacity: $liveChatOpacity%")
            Slider(
                value = liveChatOpacity.toFloat(),
                onValueChange = { value ->
                    liveChatOpacity = value.toInt().coerceIn(0, 100)
                    IosMediaStorage.writeIntPreference(profile, "nutube", "chat_background_opacity", liveChatOpacity)
                },
                valueRange = 0f..100f,
            )
            IosMediaSwitchRow(stringResource(Res.string.mopt_autoplay_next), autoplayValue) { value ->
                savedAutoplay = value
                IosMediaStorage.writeBoolPreference(profile, "nutube", "autoplay_next", value)
                onAutoplayNextChange?.invoke(value)
            }
            IosMediaSwitchRow("Start captions automatically", autoSubtitlesValue) { value ->
                savedAutoSubtitles = value
                IosMediaStorage.writeBoolPreference(profile, "nutube", "auto_subtitles", value)
                onAutoSubtitlesChange?.invoke(value)
            }
            Text(stringResource(Res.string.mopt_speed))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { speed ->
                    FilterChip(
                        selected = savedYouTubePlaybackSpeed == speed,
                        onClick = {
                            savedYouTubePlaybackSpeed = speed
                            IosMediaStorage.writeFloatPreference(profile, "nutube", "playback_speed", speed)
                            onYouTubePlaybackSpeedChange?.invoke(speed)
                        },
                        label = { Text("${speed}×") },
                    )
                }
            }
            Text("Volume offset")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0, -3, -6, -9, -12, 3, 6).forEach { db ->
                    FilterChip(
                        selected = savedYouTubeVolumeOffset == db,
                        onClick = {
                            savedYouTubeVolumeOffset = db
                            IosMediaStorage.writeIntPreference(profile, "nutube", "volume_offset_db", db)
                            onYouTubeVolumeOffsetChange?.invoke(db)
                        },
                        label = { Text(if (db > 0) "+$db dB" else "$db dB") },
                    )
                }
            }
            Text("Preferred video quality")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0, 2160, 1440, 1080, 720, 480, 360).forEach { height ->
                    FilterChip(
                        selected = preferredVideoHeight == height,
                        onClick = {
                            preferredVideoHeight = height
                            IosMediaStorage.writeIntPreference(profile, "nutube", "preferred_height", height)
                        },
                        label = { Text(if (height == 0) "Auto" else "${height}p") },
                    )
                }
            }
            Text("Preferred video codec")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("auto" to "Auto", "avc" to "H.264", "vp9" to "VP9", "av1" to "AV1").forEach { (codec, label) ->
                    FilterChip(
                        selected = preferredVideoCodec == codec,
                        onClick = {
                            preferredVideoCodec = codec
                            IosMediaStorage.writeStringPreference(profile, "nutube", "codec_preference", codec)
                        },
                        label = { Text(label) },
                    )
                }
            }
            Text(
                "The codec preference applies when YouTube offers multiple formats at the chosen quality. H.264 is the compatibility option.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            IosMediaSwitchRow("Prefer compatible YouTube streams", youtubeCompatibilityMode) { enabled ->
                youtubeCompatibilityMode = enabled
                IosMediaStorage.writeBoolPreference(profile, "nutube", "compatibility_mode", enabled)
            }
            Text(
                "When enabled, NuTube requests H.264 and caps the starting resolution at 1080p. iOS does not expose the Android hardware-decoder profile used for automatic compatibility detection.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            IosMediaSwitchRow(stringResource(Res.string.ios_media_open_fullscreen), fullscreenValue) { value ->
                savedFullscreen = value
                IosMediaStorage.writeBoolPreference(profile, "nutube", "fullscreen", value)
                onFullscreenChange?.invoke(value)
            }
            Text(stringResource(Res.string.ios_media_double_tap_seek))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(5, 10, 15, 20, 25, 30).forEach { seconds ->
                    FilterChip(
                        selected = skipValue == seconds,
                        onClick = {
                            savedSkipSeconds = seconds
                            IosMediaStorage.writeIntPreference(profile, "nutube", "skip_seconds", seconds)
                            onSkipSecondsChange?.invoke(seconds)
                        },
                        label = { Text(stringResource(Res.string.mopt_seconds, seconds)) },
                    )
                }
            }
            Text(
                stringResource(Res.string.ios_media_stream_quality_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            if (includeMusicSwitches) {
                IosMediaSwitchRow(
                    stringResource(Res.string.mobile_music_while_browsing),
                    appSettings.musicWhileBrowsing,
                ) { enabled -> LiveTvPreferences.updateSettings { it.copy(musicWhileBrowsing = enabled) } }
                IosMediaSwitchRow(
                    stringResource(Res.string.mobile_music_background_play),
                    appSettings.musicBackgroundPlay,
                ) { enabled -> LiveTvPreferences.updateSettings { it.copy(musicBackgroundPlay = enabled) } }
            }
            IosMediaSwitchRow(stringResource(Res.string.mopt_autoplay), savedAutoplay) { enabled ->
                savedAutoplay = enabled
                IosMediaStorage.writeBoolPreference(profile, "music", "autoplay_next", enabled)
            }
            Text(stringResource(Res.string.mopt_speed))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { speed ->
                    FilterChip(
                        selected = savedPlaybackSpeed == speed,
                        onClick = {
                            savedPlaybackSpeed = speed
                            IosMusicPlayback.updatePlaybackSpeed(profile, speed)
                        },
                        label = { Text("${speed}×") },
                    )
                }
            }
            Text("Streaming quality")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(96, 192, 320).forEach { kbps ->
                    FilterChip(
                        selected = streamQualityKbps == kbps,
                        onClick = {
                            streamQualityKbps = kbps
                            IosMediaStorage.writeIntPreference(profile, "music", "stream_quality_kbps", kbps)
                        },
                        label = { Text(if (kbps == 320) "Best available" else "$kbps kbps") },
                    )
                }
            }
            Text("The selected limit applies when the next YouTube Music track starts.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Skip silence")
            IosMediaSwitchRow("Remove longer silent gaps", skipMusicSilence) { enabled ->
                skipMusicSilence = enabled
                IosMediaStorage.writeBoolPreference(profile, "music", "skip_silence", enabled)
                IosMusicPlayback.updateAudioEffects(profile)
            }
            Text("Fade between tracks")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0, 1, 2, 3, 5, 8, 10).forEach { seconds ->
                    FilterChip(
                        selected = musicFadeSeconds == seconds,
                        onClick = {
                            musicFadeSeconds = seconds
                            IosMusicPlayback.updateFadeSeconds(profile, seconds)
                        },
                        label = { Text(if (seconds == 0) "Off" else "$seconds sec") },
                    )
                }
            }
            Text("Equalizer")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("OFF" to "Off", "FLAT" to "Flat", "BASS" to "Bass", "VOCAL" to "Vocal", "ROCK" to "Rock").forEach { (preset, label) ->
                    FilterChip(
                        selected = musicEqualizerPreset == preset,
                        onClick = {
                            musicEqualizerPreset = preset
                            IosMediaStorage.writeStringPreference(profile, "music", "equalizer_preset", preset)
                            IosMusicPlayback.updateAudioEffects(profile)
                        },
                        label = { Text(label) },
                    )
                }
            }
            Text("iOS applies audio effects through the built-in player. Presets use fixed software EQ bands.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                stringResource(Res.string.ios_media_music_player_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text("Music add-ons", style = MaterialTheme.typography.titleMedium)
            IosMediaSwitchRow(
                "Prefer add-on sources in search and playback",
                preferMusicAddonResults,
            ) { enabled ->
                preferMusicAddonResults = enabled
                IosMediaStorage.writeBoolPreference(profile, "music", "prefer_addon_sources", enabled)
            }
            Text(
                "Playback only switches from YouTube Music when the source returns the same title, artist, and a close track duration.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text("Download quality")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(96, 192, 320).forEach { kbps ->
                    FilterChip(
                        selected = downloadQualityKbps == kbps,
                        onClick = {
                            downloadQualityKbps = kbps
                            IosMediaStorage.writeIntPreference(profile, "music", "download_quality_kbps", kbps)
                        },
                        label = { Text(if (kbps == 320) "Best available" else "$kbps kbps") },
                    )
                }
            }
            Text("YouTube Music downloads use M4A audio up to this bitrate, or the lowest available track when none fit.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    addonUrl,
                    { addonUrl = it; addonMessage = null },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text("Music add-on URL") },
                )
                Button(enabled = addonUrl.isNotBlank() && !addingAddon, onClick = {
                    addingAddon = true
                    addonMessage = null
                    val enteredUrl = addonUrl
                    scope.launch {
                        try {
                            val added = addonManager.add(enteredUrl)
                            musicAddons = addonManager.configs
                            addonUrl = ""
                            addonMessage = "Added ${added.name}."
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            addonMessage = failure.message ?: "Could not add this Music source."
                        } finally {
                            addingAddon = false
                        }
                    }
                }) { Text(if (addingAddon) "Checking…" else "Add") }
            }
            musicAddons.forEach { addon ->
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(addon.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(addon.baseUrl, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Switch(
                            checked = addon.enabled,
                            enabled = !addon.requiresLossless,
                            onCheckedChange = { enabled ->
                                addonManager.setEnabled(addon.id, enabled)
                                musicAddons = addonManager.configs
                            },
                        )
                        TextButton(onClick = {
                            addonManager.remove(addon.id)
                            musicAddons = addonManager.configs
                        }) { Text("Remove") }
                    }
                    TextButton(
                        enabled = testingAddon == null,
                        modifier = Modifier.align(Alignment.End),
                        onClick = {
                            testingAddon = addon.id
                            addonMessage = null
                            scope.launch {
                                try {
                                    addonManager.testConnection(addon.id)
                                    addonMessage = "Connected to ${addon.name}."
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    addonMessage = failure.message ?: "Could not reach ${addon.name}."
                                } finally {
                                    testingAddon = null
                                }
                            }
                        },
                    ) { Text(if (testingAddon == addon.id) "Testing…" else "Test connection") }
                    if (addon.qualities.isNotEmpty()) Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        addon.qualities.forEach { quality ->
                            FilterChip(
                                selected = addon.quality == quality.value,
                                onClick = {
                                    addonManager.setQuality(addon.id, quality.value)
                                    musicAddons = addonManager.configs
                                },
                                label = { Text(quality.label) },
                            )
                        }
                    }
                    if (addon.requiresLossless) Text(
                        "This source requires lossless output, which the iOS player does not expose.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            addonMessage?.let {
                val succeeded = it.startsWith("Added ") || it.startsWith("Connected to ")
                Text(it, color = if (succeeded) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
            }
            Text(
                "Add-ons use HTTPS JSON search and stream endpoints. HTTP is accepted only on the local network. Sources that require sign-in or BitChord verification are not available on iOS.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text("Google Drive song backup", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                driveClientId,
                { driveClientId = it; driveMessage = null },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Google OAuth client ID") },
            )
            OutlinedTextField(
                driveClientSecret,
                { driveClientSecret = it; driveMessage = null },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                label = { Text("Google OAuth client secret") },
            )
            Button(
                enabled = driveClientId.isNotBlank() && driveClientSecret.isNotBlank() && !driveState.busy,
                onClick = {
                    driveMessage = null
                    try {
                        val wasConnected = driveState.connected
                        val credentialsChanged =
                            driveClientId.trim() != driveManager.storedClientId ||
                                driveClientSecret.trim() != driveManager.storedClientSecret
                        driveManager.saveClientCredentials(driveClientId, driveClientSecret)
                        if (!wasConnected || credentialsChanged) driveManager.startSignIn()
                        else driveMessage = "Google Drive client credentials saved."
                    } catch (failure: Exception) {
                        driveMessage = failure.message ?: "Could not save the Google Drive client."
                    }
                },
            ) { Text(if (driveState.busy && driveState.signIn == null) "Connecting…" else if (driveState.connected) "Save client credentials" else "Save and connect") }
            driveState.signIn?.let { signIn ->
                Text("Enter ${signIn.userCode} at ${signIn.verificationUrl}.", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        runCatching {
                            val url = requireNotNull(NSURL.URLWithString(signIn.verificationUrl))
                            val browser = SFSafariViewController(uRL = url)
                            driveBrowser = browser
                            presenter.presentViewController(browser, true, null)
                        }.onFailure { driveMessage = "Could not open Google's activation page." }
                    }) { Text("Open activation page") }
                    TextButton(onClick = { driveManager.cancelSignIn() }) { Text("Cancel") }
                }
            }
            if (driveState.connected) {
                Text(
                    driveState.email?.let { "Connected to Google Drive as $it." } ?: "Connected to Google Drive.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !driveState.busy, onClick = {
                        driveMessage = null
                        driveManager.uploadAll(iosMusicDriveFiles(profile))
                    }) { Text("Upload music files") }
                    TextButton(enabled = !driveState.busy, onClick = { driveManager.disconnect() }) { Text("Disconnect") }
                }
                driveState.folderUrl?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (driveState.busy && driveState.total > 0) {
                LinearProgressIndicator(
                    progress = { (driveState.uploaded.toFloat() / driveState.total.coerceAtLeast(1)).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Uploaded ${driveState.uploaded} of ${driveState.total} files.", style = MaterialTheme.typography.bodySmall)
            } else if (driveState.busy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            driveMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            driveState.message?.let { message ->
                val succeeded = message.startsWith("Connected") || message.startsWith("Uploaded") || message.startsWith("Disconnected") || message.startsWith("Google Drive client saved")
                Text(message, style = MaterialTheme.typography.bodySmall, color = if (succeeded) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
            }
            Text(
                "Google OAuth credentials and refresh tokens are stored in this app profile's Keychain. Uploads include imported audio and completed Music downloads, up to 256 MB per file. Keep Nuvio open while uploads run; iOS may suspend them when the app is backgrounded.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text("Last.fm scrobbling", style = MaterialTheme.typography.titleMedium)
            if (lastFmAccount.signedIn) {
                Text("Signed in as ${lastFmAccount.username}", style = MaterialTheme.typography.bodySmall)
                IosMediaSwitchRow("Scrobble music played in Nuvio", lastFmAccount.enabled) { enabled ->
                    lastFmManager.setEnabled(enabled)
                    lastFmAccount = lastFmManager.account
                    lastFmMessage = null
                }
                TextButton(onClick = {
                    lastFmManager.signOut()
                    lastFmAccount = lastFmManager.account
                    lastFmPassword = ""
                    lastFmMessage = "Signed out of Last.fm."
                }) { Text("Disconnect Last.fm") }
            } else {
                OutlinedTextField(
                    lastFmApiKey,
                    { lastFmApiKey = it; lastFmMessage = null },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Last.fm API key") },
                )
                OutlinedTextField(
                    lastFmApiSecret,
                    { lastFmApiSecret = it; lastFmMessage = null },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    label = { Text("Last.fm shared secret") },
                )
                OutlinedTextField(
                    lastFmUsername,
                    { lastFmUsername = it; lastFmMessage = null },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Last.fm username") },
                )
                OutlinedTextField(
                    lastFmPassword,
                    { lastFmPassword = it; lastFmMessage = null },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    label = { Text("Last.fm password") },
                )
                Button(enabled = !lastFmBusy && lastFmApiKey.isNotBlank() && lastFmApiSecret.isNotBlank() && lastFmUsername.isNotBlank() && lastFmPassword.isNotBlank(), onClick = {
                    lastFmBusy = true
                    lastFmMessage = null
                    scope.launch {
                        try {
                            lastFmManager.login(lastFmApiKey, lastFmApiSecret, lastFmUsername, lastFmPassword)
                            lastFmAccount = lastFmManager.account
                            lastFmPassword = ""
                            lastFmMessage = "Connected to Last.fm."
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            lastFmMessage = failure.message ?: "Could not sign in to Last.fm."
                        } finally {
                            lastFmBusy = false
                        }
                    }
                }) { Text(if (lastFmBusy) "Signing in…" else "Sign in to Last.fm") }
            }
            lastFmMessage?.let {
                Text(
                    it,
                    color = if (it.startsWith("Connected") || it.startsWith("Signed out")) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                )
            }
            Text(
                "Last.fm API credentials and session are stored in this app profile's Keychain scope. Get an API key and secret from Last.fm; the password is sent only over HTTPS during sign-in.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun IosMediaSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.IosSponsorBlockFeedback(
    segment: IosSponsorBlockSegment?,
    notice: String?,
    onSkip: (IosSponsorBlockSegment) -> Unit,
    onDismiss: () -> Unit,
) {
    if (segment == null && notice == null) return
    Surface(
        modifier = Modifier.align(Alignment.BottomCenter).padding(14.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        tonalElevation = 6.dp,
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = segment?.let {
                    "${IosYouTubeCommunity.sponsorCategories.firstOrNull { row -> row.first == it.category }?.second ?: "SponsorBlock"} detected"
                } ?: notice.orEmpty(),
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            segment?.let {
                TextButton(onClick = { onSkip(it) }) { Text("Skip") }
                TextButton(onClick = onDismiss) { Text("Dismiss") }
            }
        }
    }
}

private fun chatColorHex(color: Int): String =
    (color.toLong() and 0x00FFFFFFL).toString(16).uppercase().padStart(6, '0')

private fun parseChatColor(value: String): Int? {
    if (value.length != 6 || value.any { it !in '0'..'9' && it.uppercaseChar() !in 'A'..'F' }) return null
    val rgb = value.toLongOrNull(16) ?: return null
    return (0xFF000000L or rgb).toInt()
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.IosLiveChatOverlay(
    messages: List<IosYouTubeLiveChatMessage>,
    loading: Boolean,
    error: String?,
    size: String,
    position: String,
    messageColor: Int,
    nameColor: Int,
    backgroundOpacity: Int,
    onClose: () -> Unit,
) {
    val alignment = when (position) {
        "top_start" -> Alignment.TopStart
        "center_start" -> Alignment.CenterStart
        "bottom_start" -> Alignment.BottomStart
        "top_center" -> Alignment.TopCenter
        "center_center" -> Alignment.Center
        "bottom_center" -> Alignment.BottomCenter
        "top_end" -> Alignment.TopEnd
        "bottom_end" -> Alignment.BottomEnd
        else -> Alignment.CenterEnd
    }
    val fontSize = when (size) {
        "small" -> 10.sp
        "large" -> 16.sp
        else -> 13.sp
    }
    val maxHeight = when (size) {
        "small" -> 150.dp
        "large" -> 260.dp
        else -> 210.dp
    }
    Surface(
        modifier = Modifier.align(alignment).padding(12.dp).fillMaxWidth(0.42f).heightIn(max = maxHeight),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = backgroundOpacity.coerceIn(0, 100) / 100f),
        tonalElevation = 3.dp,
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Live chat", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close live chat", modifier = Modifier.size(18.dp))
                }
            }
            when {
                error != null -> Text(error, color = MaterialTheme.colorScheme.error, fontSize = fontSize, maxLines = 3, overflow = TextOverflow.Ellipsis)
                messages.isEmpty() && loading -> Text("Connecting…", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = fontSize)
                messages.isEmpty() -> Text("Waiting for messages…", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = fontSize)
                else -> messages.takeLast(8).forEach { line ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(line.author, modifier = Modifier.weight(0.35f), color = Color(nameColor), fontSize = fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(line.message, modifier = Modifier.weight(0.65f), color = Color(messageColor), fontSize = fontSize, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun IosMediaPage(videos: Boolean, profile: Int, onClose: () -> Unit, modifier: Modifier, showClose: Boolean) {
    Column(modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
            Text(
                if (videos) "NuTube" else "Music",
                modifier = Modifier.padding(horizontal = 52.dp),
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (showClose) IconButton(onClick = onClose, modifier = Modifier.align(Alignment.CenterEnd)) {
                Icon(Icons.Rounded.Close, contentDescription = "Close")
            }
        }
        if (videos) IosNuTubePage(profile) else IosMusicPage(profile)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun IosNuTubePage(profile: Int) {
    val scope = rememberCoroutineScope()
    val settingsRevision = IosMediaStorage.mediaSettingsRevision
    val communityRevision = IosYouTubeCommunitySettings.revision
    val deArrowTitles by remember(profile, communityRevision) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "nutube", "dearrow_titles", true))
    }
    val deArrowThumbnails by remember(profile, communityRevision) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "nutube", "dearrow_thumbnails", true))
    }
    val sponsorBlockEnabled by remember(profile, communityRevision) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "nutube", "sponsorblock_enabled", false))
    }
    val sponsorBlockAsk by remember(profile, communityRevision) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "nutube", "sponsorblock_ask", false))
    }
    val sponsorBlockNotice by remember(profile, communityRevision) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "nutube", "sponsorblock_notice", true))
    }
    val sponsorBlockCategories = remember(profile, communityRevision) {
        val configured = IosMediaStorage.readBoolPreference(profile, "nutube", "sponsorblock_categories_configured", false)
        val saved = IosMediaStorage.readStringListPreference(profile, "nutube", "sponsorblock_categories")
            .filterNot { it == "__none__" }.toSet()
        if (configured) saved else IosYouTubeCommunity.defaultSponsorCategories
    }
    var communityBrandings by remember(profile) { mutableStateOf(emptyMap<String, IosYouTubeBranding>()) }
    var communityLookups by remember(profile) { mutableStateOf(emptySet<String>()) }
    var sponsorSegments by remember(profile) { mutableStateOf(emptyList<IosSponsorBlockSegment>()) }
    var sponsorPrompt by remember(profile) { mutableStateOf<IosSponsorBlockSegment?>(null) }
    var sponsorNoticeText by remember(profile) { mutableStateOf<String?>(null) }
    val communityLookupGate = remember(profile) { Semaphore(4) }
    val hideShorts by remember(profile, settingsRevision) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "nutube", "hide_shorts", false))
    }
    val hideWatched by remember(profile, settingsRevision) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "nutube", "hide_watched", false))
    }
    val hideUpcoming by remember(profile, settingsRevision) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "nutube", "hide_upcoming", true))
    }
    val liveChatSize by remember(profile, settingsRevision) {
        mutableStateOf(IosMediaStorage.readStringPreference(profile, "nutube", "chat_size", "medium"))
    }
    val liveChatPosition by remember(profile, settingsRevision) {
        mutableStateOf(IosMediaStorage.readStringPreference(profile, "nutube", "chat_position", "center_end"))
    }
    val liveChatMessageColor by remember(profile, settingsRevision) {
        mutableIntStateOf(IosMediaStorage.readIntPreference(profile, "nutube", "chat_text_color", -1))
    }
    val liveChatNameColor by remember(profile, settingsRevision) {
        mutableIntStateOf(IosMediaStorage.readIntPreference(profile, "nutube", "chat_name_color", 0xFF9BB8FF.toInt()))
    }
    val liveChatOpacity by remember(profile, settingsRevision) {
        mutableIntStateOf(IosMediaStorage.readIntPreference(profile, "nutube", "chat_background_opacity", 60))
    }
    val hiddenKeywords by remember(profile, settingsRevision) {
        mutableStateOf(IosMediaStorage.readStringListPreference(profile, "nutube", "hidden_keywords").map { it.lowercase() })
    }
    val hiddenChannelEntries by remember(profile, settingsRevision) {
        mutableStateOf(IosMediaStorage.readStringListPreference(profile, "nutube", "hidden_channels"))
    }
    val accountStore = remember(profile) { IosYouTubeAccounts(profile, "nutube") }
    val signedInYoutubeAccountId = accountStore.selected()?.id
    val youtube = remember(profile) { IosYouTubeApi(accountStore, profile) }
    var query by remember(profile) { mutableStateOf("") }
    var searchResults by remember(profile) { mutableStateOf(emptyList<IosVideoClip>()) }
    var remoteRows by remember(profile) { mutableStateOf(emptyList<IosVideoClip>()) }
    var playlists by remember(profile) { mutableStateOf(emptyList<IosYouTubePlaylist>()) }
    var pinnedPlaylistEntries by remember(profile, settingsRevision) {
        mutableStateOf(IosMediaStorage.readStringListPreference(profile, "nutube", "pinned_playlists"))
    }
    var selectedPlaylist by remember(profile) { mutableStateOf<IosYouTubePlaylist?>(null) }
    var selectedChannel by remember(profile) { mutableStateOf<Pair<String, String>?>(null) }
    var remoteContinuation by remember(profile) { mutableStateOf<String?>(null) }
    var saved by remember(profile) { mutableStateOf(IosMediaStorage.readVideos(profile, "saved")) }
    var later by remember(profile) { mutableStateOf(IosMediaStorage.readVideos(profile, "later")) }
    var history by remember(profile) { mutableStateOf(IosMediaStorage.readVideos(profile, "history")) }
    var tab by remember(profile) {
        val savedTab = IosMediaStorage.readStringPreference(profile, "nutube", "last_tab", "Search")
        val visible = iosNuTubeVisibleTabNames(profile)
        val rememberLastTab = IosMediaStorage.readBoolPreference(profile, "nutube", "remember_last_tab", true)
        val initialTab = if (rememberLastTab && savedTab in visible) savedTab else visible.firstOrNull() ?: "Home"
        mutableIntStateOf(IosNuTubeTabNames.indexOf(initialTab).takeIf { it >= 0 } ?: 1)
    }
    var accountRevision by remember(profile) { mutableIntStateOf(0) }
    var showAccounts by remember(profile) { mutableStateOf(false) }
    var showSettings by remember(profile) { mutableStateOf(false) }
    var autoPlayNext by remember(profile) { mutableStateOf(IosMediaStorage.readBoolPreference(profile, "nutube", "autoplay_next", true)) }
    var autoSubtitles by remember(profile) { mutableStateOf(IosMediaStorage.readBoolPreference(profile, "nutube", "auto_subtitles", true)) }
    var defaultFullscreen by remember(profile) { mutableStateOf(IosMediaStorage.readBoolPreference(profile, "nutube", "fullscreen", false)) }
    var skipSeconds by remember(profile) { mutableIntStateOf(IosMediaStorage.readIntPreference(profile, "nutube", "skip_seconds", 10).coerceIn(5, 30)) }
    var youtubePlaybackSpeed by remember(profile) {
        mutableStateOf(IosMediaStorage.readFloatPreference(profile, "nutube", "playback_speed", 1f).coerceIn(0.25f, 2f))
    }
    var youtubeVolumeOffsetDb by remember(profile) {
        mutableIntStateOf(IosMediaStorage.readIntPreference(profile, "nutube", "volume_offset_db", 0).coerceIn(-12, 6))
    }
    var fullScreen by remember(profile) { mutableStateOf(false) }
    var playerMinimized by remember(profile) { mutableStateOf(false) }
    var holdFullscreenUntilPortrait by remember(profile) { mutableStateOf(false) }
    var active by remember(profile) { mutableStateOf<IosVideoClip?>(null) }
    var showLiveChat by remember(profile) { mutableStateOf(false) }
    var liveChatLines by remember(profile) { mutableStateOf(emptyList<IosYouTubeLiveChatMessage>()) }
    var liveChatLoading by remember(profile) { mutableStateOf(false) }
    var liveChatError by remember(profile) { mutableStateOf<String?>(null) }
    var source by remember(profile) { mutableStateOf<TrailerPlaybackSource?>(null) }
    var resolving by remember(profile) { mutableStateOf(false) }
    var playbackGeneration by remember(profile) { mutableIntStateOf(0) }
    var pendingDownload by remember(profile) { mutableStateOf<IosVideoClip?>(null) }
    var downloadOptions by remember(profile) { mutableStateOf(emptyList<TrailerProgressiveDownloadOption>()) }
    var selectedDownloadOption by remember(profile) { mutableStateOf<TrailerProgressiveDownloadOption?>(null) }
    var error by remember(profile) { mutableStateOf<String?>(null) }
    var status by remember(profile) { mutableStateOf<String?>(null) }
    var qualityOptions by remember(profile) { mutableStateOf(emptyList<TrailerProgressiveDownloadOption>()) }
    var showQuality by remember(profile) { mutableStateOf(false) }
    var prefetchedClip by remember(profile) { mutableStateOf<IosVideoClip?>(null) }
    var prefetchedSource by remember(profile) { mutableStateOf<TrailerPlaybackSource?>(null) }
    var qualityLoading by remember(profile) { mutableStateOf(false) }
    var showPlayerPanel by remember(profile) { mutableStateOf(false) }
    var playerPanelTab by remember(profile) { mutableStateOf("Actions") }
    var playerComments by remember(profile) { mutableStateOf(emptyList<IosYouTubeComment>()) }
    var playerCommentsContinuation by remember(profile) { mutableStateOf<String?>(null) }
    var playerCommentBusy by remember(profile) { mutableStateOf(false) }
    var playerCommentError by remember(profile) { mutableStateOf<String?>(null) }
    var playerCommentGeneration by remember(profile) { mutableIntStateOf(0) }
    var playerReplyTo by remember(profile) { mutableStateOf<IosYouTubeComment?>(null) }
    var playerPanelPlaylists by remember(profile) { mutableStateOf(emptyList<IosYouTubePlaylist>()) }
    var playerPanelError by remember(profile) { mutableStateOf<String?>(null) }
    var videoLiked by remember(profile) { mutableStateOf(false) }
    var videoDisliked by remember(profile) { mutableStateOf(false) }
    var channelSubscribed by remember(profile) { mutableStateOf(false) }
    var playerMediaInfo by remember(profile) { mutableStateOf<PlayerMediaInfo?>(null) }
    var playerMediaInfoLoading by remember(profile) { mutableStateOf(false) }
    var playerLikedComments by remember(profile) { mutableStateOf(emptySet<String>()) }
    var searchGeneration by remember(profile) { mutableIntStateOf(0) }
    var searchFilter by remember(profile) { mutableStateOf(IosYouTubeSearchFilter.ALL) }
    var searchedQuery by remember(profile) { mutableStateOf<String?>(null) }
    var subscriptionData by remember(profile) { mutableStateOf<IosYouTubeSubscriptions?>(null) }
    var subscriptionsFilter by remember(profile) { mutableStateOf(IosSubscriptionsFilter.ALL) }
    var channelFilter by remember(profile) { mutableStateOf(IosChannelFilter.VIDEOS) }
    var showAllSubscriptions by remember(profile) { mutableStateOf(false) }
    var manageSubscriptions by remember(profile) { mutableStateOf(false) }
    var subscriptionsSort by remember(profile) { mutableStateOf(IosSubscriptionsSort.RELEVANT) }
    var showSubscriptionsSortMenu by remember(profile) { mutableStateOf(false) }
    var subscriptionMutation by remember(profile) { mutableStateOf<String?>(null) }
    var remoteRequestGeneration by remember(profile) { mutableIntStateOf(0) }
    val visibleTabNames = remember(profile, settingsRevision) { iosNuTubeVisibleTabNames(profile) }
    LaunchedEffect(visibleTabNames, tab) {
        val selectedName = IosNuTubeTabNames.getOrNull(tab)
        if (selectedName == null || selectedName !in visibleTabNames) {
            val first = visibleTabNames.firstOrNull() ?: "Search"
            tab = IosNuTubeTabNames.indexOf(first).coerceAtLeast(0)
            if (IosMediaStorage.readBoolPreference(profile, "nutube", "remember_last_tab", true)) {
                IosMediaStorage.writeStringPreference(profile, "nutube", "last_tab", first)
            }
        }
    }
    val downloadState by DownloadsRepository.uiState.collectAsStateWithLifecycle()
    val downloaded = downloadState.items.filter { it.parentMetaId.startsWith("youtube:") }.map { item ->
        IosVideoClip(item.videoId.ifBlank { item.parentMetaId.removePrefix("youtube:") }, item.title)
    }.filter { IosVideoLibrary.isVideoId(it.id) }.distinctBy { it.id }
    val baseRows = when {
        selectedChannel != null -> remoteRows
        tab in 1..8 || tab == 13 || tab == 14 -> remoteRows
        tab == 9 -> if (accountStore.selected() != null && remoteRows.isNotEmpty()) remoteRows else history
        tab == 10 -> saved
        tab == 11 -> later
        tab == 12 -> downloaded
        else -> searchResults
    }
    val rawRows = if (tab != 6) baseRows else if (selectedChannel != null) {
        when (channelFilter) {
            IosChannelFilter.VIDEOS -> remoteRows.filter { !it.isShort && !it.isLive }
            IosChannelFilter.SHORTS -> remoteRows.filter { it.isShort && !it.isLive }
            IosChannelFilter.LIVE -> remoteRows.filter { it.isLive }
        }
    } else {
        when (subscriptionsFilter) {
            IosSubscriptionsFilter.ALL -> remoteRows
            IosSubscriptionsFilter.VIDEOS -> remoteRows.filter { !it.isShort && !it.isLive }
            IosSubscriptionsFilter.SHORTS -> (subscriptionData?.shorts.orEmpty() + remoteRows.filter { it.isShort && !it.isLive })
                .distinctBy { it.id }
            IosSubscriptionsFilter.LIVE -> remoteRows.filter { it.isLive }
            IosSubscriptionsFilter.UNWATCHED -> remoteRows.filter {
                maxOf(it.percentWatched, IosMediaStorage.readVideoProgress(profile, it.id)) < 90
            }
        }
    }
    val hiddenChannelIds = hiddenChannelEntries.mapNotNull { it.substringBefore('|').takeIf(String::isNotBlank) }.toSet()
    fun isHiddenByVideoSettings(clip: IosVideoClip): Boolean {
        if (clip.isChannel) return false
        if (tab !in 0..8 && tab != 14) return false
        val text = "${clip.title} ${clip.channel}".lowercase()
        return (hideShorts && clip.isShort) ||
            (hideUpcoming && clip.isUpcoming) ||
            (hideWatched && maxOf(clip.percentWatched, IosMediaStorage.readVideoProgress(profile, clip.id)) >= 90) ||
            (clip.channelId.isNotBlank() && clip.channelId in hiddenChannelIds) ||
            hiddenKeywords.any { it in text }
    }
    val unbrandedRows = rawRows.filterNot(::isHiddenByVideoSettings)
    fun withCommunityBranding(clip: IosVideoClip): IosVideoClip {
        if (!deArrowTitles && !deArrowThumbnails) return clip
        val originalTitle = clip.originalTitle ?: clip.title
        val originalThumbnail = clip.originalThumbnailUrl ?: clip.thumbnailUrl
        val branding = communityBrandings[clip.id]
        return clip.copy(
            title = if (deArrowTitles) branding?.title ?: originalTitle else originalTitle,
            thumbnailUrl = if (deArrowThumbnails) branding?.thumbnailUrl ?: originalThumbnail else originalThumbnail,
            originalTitle = originalTitle,
            originalThumbnailUrl = originalThumbnail,
        )
    }
    val brandingSourceRows = unbrandedRows + subscriptionData?.relevant.orEmpty() + subscriptionData?.shorts.orEmpty()
    val brandingCandidateIds = remember(brandingSourceRows, deArrowTitles, deArrowThumbnails) {
        if (!deArrowTitles && !deArrowThumbnails) emptyList()
        else brandingSourceRows.asSequence().filterNot { it.isLive || it.isChannel }.map { it.id }.distinct().take(60).toList()
    }
    LaunchedEffect(profile, brandingCandidateIds) {
        val requested = brandingCandidateIds.filterNot { it in communityLookups }
        if (requested.isEmpty()) return@LaunchedEffect
        val results = supervisorScope {
            requested.map { videoId -> async {
                val branding = try {
                    communityLookupGate.withPermit { IosYouTubeCommunity.branding(videoId) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                videoId to branding
            } }.map { it.await() }
        }
        communityBrandings = communityBrandings + results.mapNotNull { (id, branding) -> branding?.let { id to it } }
        communityLookups = communityLookups + results.filter { it.second != null }.map { it.first }
    }
    val rows = unbrandedRows.map(::withCommunityBranding)
    val subscriptionChannels = remember(subscriptionData?.topChannels, subscriptionData?.channels) {
        val top = subscriptionData?.topChannels.orEmpty()
        val topIds = top.map { it.channelId }.toSet()
        top + subscriptionData?.channels.orEmpty().filterNot { it.channelId in topIds }
    }
    val pinnedPlaylistIds = pinnedPlaylistEntries.map { it.substringBefore('|') }.toSet()
    val pinnedPlaylistTitles = pinnedPlaylistEntries.mapNotNull { entry ->
        val id = entry.substringBefore('|').takeIf(String::isNotBlank) ?: return@mapNotNull null
        val title = entry.substringAfter('|', id).takeIf(String::isNotBlank) ?: id
        id to title
    }.toMap()
    val pinnedPlaylistRows = pinnedPlaylistTitles.map { (id, title) -> IosYouTubePlaylist(id, title, "") }
        .distinctBy { it.id }
        .sortedBy { it.title.lowercase() }
    val orderedPlaylists = remember(playlists, pinnedPlaylistIds, pinnedPlaylistTitles) {
        playlists.sortedWith(
            compareBy<IosYouTubePlaylist> { it.id !in pinnedPlaylistIds }
                .thenBy { pinnedPlaylistTitles[it.id]?.lowercase() ?: it.title.lowercase() },
        )
    }
    val windowSize = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val windowWidth = with(density) { windowSize.width.toDp() }
    val windowHeight = with(density) { windowSize.height.toDp() }
    val landscapePhone = windowWidth > windowHeight && minOf(windowWidth, windowHeight) < 600.dp

    LaunchedEffect(landscapePhone, active?.id, fullScreen) {
        if (!landscapePhone) {
            holdFullscreenUntilPortrait = false
        } else if (active != null && !fullScreen && !holdFullscreenUntilPortrait) {
            fullScreen = true
        }
    }

    fun leaveFullscreen() {
        if (landscapePhone) holdFullscreenUntilPortrait = true
        fullScreen = false
    }

    fun channelMatches(term: String, channel: IosVideoClip): Boolean {
        fun normalize(value: String) = value.lowercase().filter(Char::isLetterOrDigit)
        val normalizedQuery = normalize(term)
        if (normalizedQuery.isBlank()) return false
        val normalizedName = normalize(channel.title)
        if (normalizedName == normalizedQuery) return true
        if (normalizedQuery.length >= 4 && normalizedName.startsWith(normalizedQuery) && normalizedQuery.length * 10 >= normalizedName.length * 6) return true
        val handles = Regex("@([\\w.\\-]+)").findAll("${channel.channelHandle} ${channel.channel}")
            .map { normalize(it.groupValues[1]) }
        return handles.any { it == normalizedQuery }
    }

    fun startSearch(filter: IosYouTubeSearchFilter, rawQuery: String = query) {
        val term = rawQuery.trim().take(250)
        if (term.isBlank()) return
        val generation = ++searchGeneration
        val requestRevision = accountRevision
        searchFilter = filter
        searchedQuery = term
        resolving = true
        error = null
        status = null
        remoteContinuation = null
        searchResults = emptyList()
        scope.launch {
            try {
                val signedIn = accountStore.selected() != null
                val page = if (signedIn) youtube.searchPage(term, filter) else null
                val result = page?.videos ?: IosVideoLibrary.search(term, filter)
                val matchingChannel = if (filter == IosYouTubeSearchFilter.ALL) {
                    val channels = try {
                        if (signedIn) youtube.searchPage(term, IosYouTubeSearchFilter.CHANNELS).videos
                        else IosVideoLibrary.search(term, IosYouTubeSearchFilter.CHANNELS)
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        emptyList()
                    }
                    channels.firstOrNull { it.isChannel && channelMatches(term, it) }
                } else null
                if (generation == searchGeneration && requestRevision == accountRevision) {
                    remoteContinuation = page?.continuation
                    searchResults = listOfNotNull(matchingChannel) + result.filterNot { it.id == matchingChannel?.id }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (generation == searchGeneration && requestRevision == accountRevision) error = failure.message ?: "Search failed."
            } finally {
                if (generation == searchGeneration && requestRevision == accountRevision) resolving = false
            }
        }
    }

    fun changeList(key: String, old: List<IosVideoClip>, clip: IosVideoClip): List<IosVideoClip> {
        val next = if (old.any { it.id == clip.id }) old.filterNot { it.id == clip.id } else listOf(clip) + old
        IosMediaStorage.writeVideos(profile, key, next)
        return next
    }

    suspend fun resolvePreferredVideoSource(clip: IosVideoClip): TrailerPlaybackSource? {
        val requestedHeight = IosMediaStorage.readIntPreference(profile, "nutube", "preferred_height", 0)
            .takeIf { it in setOf(2160, 1440, 1080, 720, 480, 360) } ?: 0
        val compatibilityMode = IosMediaStorage.readBoolPreference(profile, "nutube", "compatibility_mode", false)
        val preferredHeight = if (compatibilityMode) when {
            requestedHeight <= 0 -> 1080
            else -> minOf(requestedHeight, 1080)
        } else requestedHeight
        val codec = if (compatibilityMode) "avc" else IosMediaStorage.readStringPreference(profile, "nutube", "codec_preference", "auto")
            .takeIf { it in setOf("auto", "avc", "vp9", "av1") } ?: "auto"
        return TrailerPlaybackResolver.resolveFromYouTubeUrl(
            youtubeUrl = clip.watchUrl,
            preferredVideoHeight = preferredHeight,
            preferredVideoCodec = codec,
        )
    }

    suspend fun withAutomaticCaption(clip: IosVideoClip, playback: TrailerPlaybackSource): TrailerPlaybackSource {
        if (!autoSubtitles) return playback
        return try {
            playback.copy(externalSubtitles = listOfNotNull(youtube.preferredCaptionTrack(clip.id)))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            playback
        }
    }

    fun play(clip: IosVideoClip) {
        val sourceClip = rawRows.firstOrNull { it.id == clip.id } ?: clip
        val generation = ++playbackGeneration
        IosMusicPlayback.pause()
        showLiveChat = false
        liveChatLines = emptyList()
        playerMinimized = false
        val keepFullscreen = fullScreen
        active = sourceClip
        fullScreen = keepFullscreen || defaultFullscreen || sourceClip.isShort
        holdFullscreenUntilPortrait = false
        source = null
        error = null
        history = (listOf(sourceClip) + history.filterNot { it.id == sourceClip.id }).take(100)
        IosMediaStorage.writeVideos(profile, "history", history)
        DownloadsRepository.ensureLoaded()
        val localFileUri = DownloadsRepository.findPlayableDownloadByVideoId(sourceClip.id)
            ?.let { DownloadsRepository.playableLocalFileUri(it) }
        if (localFileUri != null) {
            source = TrailerPlaybackSource(videoUrl = localFileUri)
            resolving = false
            return
        }
        resolving = true
        val prefetched = if (prefetchedClip?.id == sourceClip.id) prefetchedSource else null
        if (prefetched != null) {
            prefetchedClip = null
            prefetchedSource = null
        }
        scope.launch {
            try {
                val resolved = prefetched ?: resolvePreferredVideoSource(sourceClip)
                if (generation == playbackGeneration) {
                    source = resolved?.let { withAutomaticCaption(sourceClip, it) }
                    if (resolved == null) error = "This video could not be played on this build."
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (generation == playbackGeneration) error = failure.message ?: "This video could not be played."
            } finally {
                if (generation == playbackGeneration) resolving = false
            }
        }
    }

    fun download(clip: IosVideoClip) {
        if (resolving) return
        resolving = true
        status = null
        error = null
        scope.launch {
            try {
                val choices = TrailerPlaybackResolver.resolveProgressiveMp4OptionsFromYouTubeUrl(clip.watchUrl)
                if (choices.isEmpty()) {
                    error = "No direct MP4 format is available. iOS can download progressive MP4 streams; HLS conversion is not supported."
                    return@launch
                }
                downloadOptions = choices
                selectedDownloadOption = choices.first()
                pendingDownload = clip
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: "Could not load download qualities."
            } finally {
                resolving = false
            }
        }
    }

    fun beginDownload() {
        val clip = pendingDownload ?: return
        val option = selectedDownloadOption ?: return
        pendingDownload = null
        resolving = true
        status = null
        error = null
        scope.launch {
            try {
                val result = DownloadsRepository.enqueueFromStream(
                    contentType = "movie", videoId = clip.id, parentMetaId = "youtube:${clip.id}",
                    parentMetaType = "movie", title = clip.title, logo = null, poster = null, background = null,
                    seasonNumber = null, episodeNumber = null, episodeTitle = null, episodeThumbnail = null,
                    stream = StreamItem(name = clip.title, title = clip.title, url = option.url, addonName = "NuTube", addonId = "nuvio.nutube"),
                )
                status = if (result == DownloadEnqueueResult.Started || result == DownloadEnqueueResult.Replaced) {
                    "${option.label} download started. Follow its progress in Downloads."
                } else "The download could not be started (${result.name})."
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: "Download failed."
            } finally {
                resolving = false
            }
        }
    }

    fun loadPlayerComments(clip: IosVideoClip, token: String? = null, append: Boolean = false) {
        val generation = ++playerCommentGeneration
        playerCommentBusy = true
        playerCommentError = null
        scope.launch {
            try {
                val page = youtube.commentsPage(clip.id, token)
                if (generation == playerCommentGeneration && active?.id == clip.id) {
                    playerComments = if (append) (playerComments + page.comments).distinctBy { it.id } else page.comments
                    playerCommentsContinuation = page.continuation
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (generation == playerCommentGeneration) playerCommentError = failure.message ?: "Could not load YouTube comments."
            } finally {
                if (generation == playerCommentGeneration) playerCommentBusy = false
            }
        }
    }

    fun runPlayerAction(clip: IosVideoClip, action: suspend () -> Unit, onSuccess: () -> Unit = {}) {
        scope.launch {
            playerPanelError = null
            try {
                action()
                if (active?.id == clip.id) onSuccess()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                playerPanelError = failure.message ?: "YouTube could not complete this action."
            }
        }
    }

    fun mutateSubscription(channelId: String, subscribe: Boolean) {
        scope.launch {
            subscriptionMutation = channelId
            error = null
            try {
                youtube.setChannelSubscription(channelId, subscribe)
                status = if (subscribe) "Subscribed to channel." else "Unsubscribed from channel."
                if (!subscribe && selectedChannel?.first == channelId) selectedChannel = null
                accountRevision++
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: "Could not update this subscription."
            } finally {
                subscriptionMutation = null
            }
        }
    }

    fun openPlaylist(playlist: IosYouTubePlaylist, selectPlaylistsTab: Boolean = false) {
        val requestRevision = accountRevision
        val requestGeneration = ++remoteRequestGeneration
        resolving = true
        error = null
        status = null
        scope.launch {
            try {
                val page = youtube.playlistPage(playlist.id)
                if (requestGeneration == remoteRequestGeneration && requestRevision == accountRevision && accountStore.selected() != null) {
                    if (selectPlaylistsTab && "Playlists" in visibleTabNames) {
                        selectedChannel = null
                        selectedPlaylist = playlist
                        tab = 7
                        if (IosMediaStorage.readBoolPreference(profile, "nutube", "remember_last_tab", true)) {
                            IosMediaStorage.writeStringPreference(profile, "nutube", "last_tab", "Playlists")
                        }
                    }
                    selectedPlaylist = playlist
                    remoteRows = page.videos
                    remoteContinuation = page.continuation
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (requestGeneration == remoteRequestGeneration && requestRevision == accountRevision) {
                    error = failure.message ?: "Could not open this playlist."
                }
            } finally {
                if (requestGeneration == remoteRequestGeneration) resolving = false
            }
        }
    }

    LaunchedEffect(profile, tab, accountRevision, selectedPlaylist, selectedChannel) {
        if ((tab !in 1..9 && tab != 13 && tab != 14 && selectedChannel == null) || selectedPlaylist != null) return@LaunchedEffect
        val requestGeneration = ++remoteRequestGeneration
        val signedIn = accountStore.selected() != null
        val requiresAccount = selectedChannel == null && tab in 6..9
        remoteRows = emptyList()
        playlists = emptyList()
        remoteContinuation = null
        error = null
        status = null
        if (tab == 6 && selectedChannel == null) subscriptionData = null
        if (requiresAccount && !signedIn) {
            remoteRows = if (tab == 9) history else emptyList()
            if (tab != 9) error = "Sign in to YouTube to browse subscriptions, playlists, watch later and account history."
            return@LaunchedEffect
        }
        resolving = true
        try {
            when {
                selectedChannel != null -> {
                    val channelId = selectedChannel!!.first
                    // Android opens the channel's TabMediaItem, which retains the original
                    // browse endpoint and params from the Subscriptions tab. Keep that request
                    // context on iOS too; guessing from only the UC channel ID can return a
                    // successful channel shell with no uploads.
                    val channelSource = (subscriptionData?.topChannels.orEmpty() +
                        subscriptionData?.channels.orEmpty() + searchResults)
                        .firstOrNull { it.isChannel && it.channelId == channelId }
                    val page = youtube.channelPage(
                        channelId,
                        channelSource?.sourceBrowseId,
                        channelSource?.sourceBrowseParams,
                    )
                    if (requestGeneration == remoteRequestGeneration) {
                        // The TV uploads route occasionally returns an empty channel shell while
                        // the authenticated Subscriptions feed already contains that channel's
                        // recent uploads. Keep the channel view useful while YouTube's channel
                        // browse response catches up; channelPage still supplies continuation.
                        val selected = selectedChannel
                        val subscriptionFallback = selected?.let { (channelId, title) ->
                            subscriptionData?.videos.orEmpty().filter { clip ->
                                clip.channelId == channelId ||
                                    (clip.channel.isNotBlank() && clip.channel.equals(title, ignoreCase = true))
                            }
                        }.orEmpty()
                        remoteRows = page.videos.ifEmpty { subscriptionFallback }
                        remoteContinuation = page.continuation
                        if (remoteRows.isEmpty() && page.continuation == null) {
                            error = "YouTube returned no recent uploads for this channel. Tap Refresh to retry or go back to Subscriptions."
                        }
                        val current = selectedChannel
                        val resolvedTitle = page.channelTitle?.takeIf(String::isNotBlank)
                        if (current != null && current.second in setOf("Channel", "YouTube channel") && resolvedTitle != null) {
                            selectedChannel = current.first to resolvedTitle
                        }
                    }
                }
                tab == 1 -> {
                    val page = youtube.homePage()
                    if (requestGeneration == remoteRequestGeneration) {
                        remoteRows = page.videos
                        remoteContinuation = page.continuation
                        if (page.videos.isEmpty() && page.continuation == null) {
                            error = "YouTube Home returned no videos this app could display. Tap Refresh to retry."
                        }
                    }
                }
                tab == 2 -> {
                    val page = youtube.categoryPage("FEtopics_live")
                    if (requestGeneration == remoteRequestGeneration) {
                        remoteRows = page.videos
                        remoteContinuation = page.continuation
                    }
                }
                tab == 3 -> {
                    val page = youtube.categoryPage("FEtopics_music")
                    if (requestGeneration == remoteRequestGeneration) {
                        remoteRows = page.videos
                        remoteContinuation = page.continuation
                    }
                }
                tab == 4 -> {
                    val page = youtube.categoryPage("FEtopics_gaming")
                    if (requestGeneration == remoteRequestGeneration) {
                        remoteRows = page.videos
                        remoteContinuation = page.continuation
                    }
                }
                tab == 5 -> {
                    val page = youtube.categoryPage("FEtopics_sports")
                    if (requestGeneration == remoteRequestGeneration) {
                        remoteRows = page.videos
                        remoteContinuation = page.continuation
                    }
                }
                tab == 6 -> {
                    val page = kotlinx.coroutines.withTimeoutOrNull(45_000L) {
                        youtube.subscriptionsData()
                    } ?: error("YouTube took too long to load subscriptions. Tap Refresh to try again.")
                    if (requestGeneration == remoteRequestGeneration) {
                        subscriptionData = page
                        remoteRows = page.videos
                        remoteContinuation = page.continuation
                        status = page.feedNotice
                        if (page.feedError != null) {
                            error = if (page.videos.isNotEmpty() || page.shorts.isNotEmpty() || page.relevant.isNotEmpty()) {
                                "Some subscription videos could not be loaded: ${page.feedError}"
                            } else {
                                page.feedError
                            }
                        } else if (page.videos.isEmpty() && page.shorts.isEmpty() && page.relevant.isEmpty()) {
                            error = if (page.channels.isNotEmpty() || page.topChannels.isNotEmpty()) {
                                "YouTube returned your subscribed channels but no videos in the subscription feed. Refresh or open a channel to retry."
                            } else {
                                "YouTube returned no channels or videos for this account's subscription feed. Refresh or switch accounts to retry."
                            }
                        }
                    }
                }
                tab == 7 -> {
                    val library = youtube.library()
                    if (requestGeneration == remoteRequestGeneration) {
                        remoteRows = library.videos
                        playlists = library.playlists
                        remoteContinuation = library.continuation
                        error = library.playlistError
                    }
                }
                tab == 8 -> {
                    val page = youtube.watchLaterPage()
                    if (requestGeneration == remoteRequestGeneration) {
                        remoteRows = page.videos
                        remoteContinuation = page.continuation
                    }
                }
                tab == 9 -> {
                    val page = youtube.historyPage()
                    if (requestGeneration == remoteRequestGeneration) {
                        remoteRows = page.videos
                        remoteContinuation = page.continuation
                    }
                }
                tab == 13 -> {
                        val page = youtube.shortsPage()
                    if (requestGeneration == remoteRequestGeneration) {
                        remoteRows = page.videos
                        remoteContinuation = page.continuation
                    }
                }
                tab == 14 -> {
                    val page = youtube.categoryPage("FEtopics_news")
                    if (requestGeneration == remoteRequestGeneration) {
                        remoteRows = page.videos
                        remoteContinuation = page.continuation
                    }
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (requestGeneration == remoteRequestGeneration) {
                error = failure.message ?: "Could not load this YouTube page."
                if (tab == 9) remoteRows = history
            }
        } finally {
            if (requestGeneration == remoteRequestGeneration) resolving = false
        }
    }

    LaunchedEffect(profile) { DownloadsRepository.ensureLoaded() }
    LaunchedEffect(active?.id, showLiveChat) {
        val video = active
        liveChatLines = emptyList()
        liveChatError = null
        if (video == null || !video.isLive || !showLiveChat) return@LaunchedEffect
        liveChatLoading = true
        try {
            var page = youtube.liveChatPage(video.id)
            var continuation: String? = page.continuation
                ?: error("YouTube did not provide live chat for this stream.")
            while (continuation != null && showLiveChat && active?.id == video.id) {
                delay(page.timeoutMs.coerceIn(1_000L, 30_000L))
                page = youtube.liveChatPage(video.id, continuation)
                if (active?.id != video.id || !showLiveChat) return@LaunchedEffect
                liveChatLines = (liveChatLines + page.messages).distinctBy { it.id }.takeLast(8)
                continuation = page.continuation
                if (continuation == null) liveChatError = "The live chat ended."
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            liveChatError = failure.message ?: "Could not load this YouTube live chat."
        } finally {
            liveChatLoading = false
        }
    }
    Column(Modifier.fillMaxSize()) {
      val current = active?.let(::withCommunityBranding)
      if (current != null) {
        val playerState = remember(current.id) { TrailerPlaybackState() }
        val youtubeOutputMultiplier = 10.0.pow(youtubeVolumeOffsetDb.toDouble() / 20.0).toFloat().coerceIn(0f, 2f)
        LaunchedEffect(playerState.controller, youtubePlaybackSpeed, youtubeOutputMultiplier) {
            playerState.controller?.let { controller ->
                controller.setPlaybackSpeed(youtubePlaybackSpeed)
                controller.setOutputVolumeMultiplier(youtubeOutputMultiplier)
            }
        }
        DisposableEffect(playerState) {
            onDispose { playerState.controller?.setOutputVolumeMultiplier(1f) }
        }
        val consumedSponsorSegments = remember(current.id) { mutableSetOf<Long>() }
        LaunchedEffect(current.id, sponsorBlockEnabled, sponsorBlockCategories, communityRevision) {
            sponsorSegments = emptyList()
            sponsorPrompt = null
            if (!sponsorBlockEnabled || current.isLive || sponsorBlockCategories.isEmpty()) return@LaunchedEffect
            val segments = try {
                IosYouTubeCommunity.sponsorSegments(current.id, sponsorBlockCategories)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
            if (active?.id == current.id) sponsorSegments = segments
        }
        LaunchedEffect(current.id, playerState, sponsorSegments, sponsorBlockEnabled, sponsorBlockAsk) {
            if (!sponsorBlockEnabled || current.isLive || sponsorSegments.isEmpty()) return@LaunchedEffect
            while (true) {
                if (playerState.snapshot.isPlaying) {
                    val position = playerState.snapshot.positionMs
                    if (sponsorPrompt?.let { position > it.endMs + 200L } == true) sponsorPrompt = null
                    val segment = sponsorSegments.firstOrNull {
                        it.startMs !in consumedSponsorSegments &&
                            position >= it.startMs && position < it.endMs - 400L
                    }
                    if (segment != null) {
                        if (sponsorBlockAsk) {
                            sponsorPrompt = segment
                        } else {
                            consumedSponsorSegments += segment.startMs
                            playerState.seekTo(segment.endMs)
                            if (sponsorBlockNotice) {
                                val label = IosYouTubeCommunity.sponsorCategories.firstOrNull { it.first == segment.category }?.second
                                    ?: "SponsorBlock segment"
                                sponsorNoticeText = "Skipped $label"
                            }
                        }
                    }
                }
                delay(200L)
            }
        }
        LaunchedEffect(sponsorNoticeText) {
            if (sponsorNoticeText == null) return@LaunchedEffect
            delay(2_500L)
            sponsorNoticeText = null
        }
        fun skipSponsorSegment(segment: IosSponsorBlockSegment) {
            consumedSponsorSegments += segment.startMs
            playerState.seekTo(segment.endMs)
            sponsorPrompt = null
            if (sponsorBlockNotice) {
                val label = IosYouTubeCommunity.sponsorCategories.firstOrNull { it.first == segment.category }?.second
                    ?: "SponsorBlock segment"
                sponsorNoticeText = "Skipped $label"
            }
        }
        LaunchedEffect(current.id, current.resumePositionMs) {
            if (current.resumePositionMs > 0L) {
                playerState.snapshot = playerState.snapshot.copy(
                    positionMs = current.resumePositionMs,
                    isEnded = false,
                )
            }
        }
        LaunchedEffect(current.id, playerState) {
            while (true) {
                delay(5_000)
                val snapshot = playerState.snapshot
                if (snapshot.durationMs > 0L && snapshot.positionMs > 0L) {
                    IosMediaStorage.writeVideoProgress(
                        profile,
                        current,
                        snapshot.positionMs,
                        snapshot.durationMs,
                    )
                }
            }
        }
        LaunchedEffect(current.id, playerState, signedInYoutubeAccountId) {
            val accountId = signedInYoutubeAccountId ?: return@LaunchedEffect
            while (true) {
                delay(5_000)
                val snapshot = playerState.snapshot
                if (snapshot.durationMs > 0L && snapshot.positionMs > 0L) {
                    try {
                        youtube.reportHistoryPosition(accountId, current.id, snapshot.positionMs, snapshot.durationMs)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Keep local Continue Watching available when YouTube rejects its private tracking request.
                    }
                }
            }
        }
        var recoveryUsed by remember(current.id) { mutableStateOf(false) }
        var storyboard by remember(current.id) { mutableStateOf<IosYouTubeStoryboard?>(null) }
        var storyboardLookupAttempted by remember(current.id) { mutableStateOf(false) }
        LaunchedEffect(current.id, playerState.scrubPositionMs != null) {
            if (playerState.scrubPositionMs != null && !storyboardLookupAttempted) {
                storyboardLookupAttempted = true
                scope.launch {
                    val loaded = try {
                        kotlinx.coroutines.withTimeoutOrNull(10_000L) { youtube.storyboard(current.id) }
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                    if (active?.id == current.id) storyboard = loaded
                }
            }
        }
        val currentRowIndex = rows.indexOfFirst { it.id == current.id }
        val nextClip = rows.getOrNull(currentRowIndex + 1)
        val remainingMs = (playerState.snapshot.durationMs - playerState.snapshot.positionMs).coerceAtLeast(0L)
        val skip: (Boolean) -> Unit = { forward ->
            val delta = if (forward) skipSeconds * 1_000L else -skipSeconds * 1_000L
            playerState.seekTo((playerState.snapshot.positionMs + delta).coerceAtLeast(0L))
        }
        val previewBoard = storyboard
        val scrubPreview: (@Composable (positionMs: Long, fraction: Float) -> Unit)? =
            if (previewBoard == null) null else { positionMs, _ ->
                IosYouTubeStoryboardPreview(previewBoard, positionMs, playerState.snapshot.durationMs)
            }
        LaunchedEffect(playerState.error, current.id) {
            val statusCode = Regex("\\b(403|410|416)\\b").find(playerState.error.orEmpty())?.groupValues?.getOrNull(1)?.toIntOrNull()
            val resume = playerState.snapshot.positionMs
            if (statusCode == null || statusCode !in setOf(403, 410, 416) || recoveryUsed) return@LaunchedEffect
            recoveryUsed = true
            val generation = ++playbackGeneration
            playerState.error = null
            playerState.changePresentation()
            playerState.snapshot = playerState.snapshot.copy(positionMs = resume, isEnded = false)
            source = null
            resolving = true
            error = null
            try {
                val refreshed = resolvePreferredVideoSource(current)
                    ?: throw IllegalStateException("YouTube did not provide a replacement playback stream.")
                val refreshedWithCaption = withAutomaticCaption(current, refreshed)
                if (generation == playbackGeneration && active?.id == current.id) source = refreshedWithCaption
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (generation == playbackGeneration) {
                    playerState.error = "The YouTube playback URL expired. Try Retry to look up a fresh stream."
                }
            } finally {
                if (generation == playbackGeneration) resolving = false
            }
        }
        LaunchedEffect(current.id, nextClip?.id, autoPlayNext, current.isShort) {
            if (!autoPlayNext || current.isShort || nextClip == null) return@LaunchedEffect
            while (true) {
                val duration = playerState.snapshot.durationMs
                val position = playerState.snapshot.positionMs
                if (duration > 0L && duration - position in 1L..45_000L) break
                delay(500)
            }
            if (prefetchedClip?.id != nextClip.id) {
                try {
                    val resolved = resolvePreferredVideoSource(nextClip)
                    if (active?.id == current.id) {
                        prefetchedClip = nextClip
                        prefetchedSource = resolved?.let { withAutomaticCaption(nextClip, it) }
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Playback still resolves normally at the end if prefetch is unavailable.
                }
            }
        }
        LaunchedEffect(playerState.snapshot.isEnded, current.id, autoPlayNext, rows) {
            if (playerState.snapshot.isEnded && current.isShort) {
                playerState.seekTo(0L)
                playerState.togglePlayback()
            } else if (playerState.snapshot.isEnded && autoPlayNext) {
                val currentIndex = rows.indexOfFirst { it.id == current.id }
                rows.getOrNull(currentIndex + 1)?.let(::play)
            }
        }
        LaunchedEffect(current.id) {
            playerCommentGeneration++
            playerComments = emptyList()
            playerCommentsContinuation = null
            playerReplyTo = null
            playerPanelError = null
            videoLiked = false
            videoDisliked = false
            channelSubscribed = false
            playerMediaInfo = null
            playerLikedComments = emptySet()
        }
        fun requestQuality() {
            scope.launch {
                qualityLoading = true
                try {
                    qualityOptions = TrailerPlaybackResolver.resolveProgressiveMp4OptionsFromYouTubeUrl(current.watchUrl)
                    showQuality = true
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    error = failure.message ?: "Could not load available video formats."
                } finally {
                    qualityLoading = false
                }
            }
        }
        if (fullScreen) {
            if (!current.isShort) LockPlayerToLandscape()
            FullscreenPlayerDialog(onDismiss = ::leaveFullscreen) {
                val shortRows = rows.filter { it.isShort }
                val shortsModifier = if (current.isShort) Modifier.pointerInput(current.id, shortRows, remoteContinuation) {
                    var drag = 0f
                    detectVerticalDragGestures(
                        onVerticalDrag = { _, amount -> drag += amount },
                        onDragEnd = {
                            val direction = when {
                                drag < -64f -> 1
                                drag > 64f -> -1
                                else -> 0
                            }
                            drag = 0f
                            if (direction != 0) {
                                val currentIndex = shortRows.indexOfFirst { it.id == current.id }
                                val target = currentIndex + direction
                                if (target in shortRows.indices) play(shortRows[target])
                                else if (direction > 0 && tab == 13 && remoteContinuation != null) {
                                    val token = remoteContinuation
                                    val generation = ++remoteRequestGeneration
                                    if (token != null) {
                                        scope.launch {
                                            try {
                                                val nextPage = youtube.continuationPage(token, requireSignIn = false)
                                                if (generation == remoteRequestGeneration && tab == 13) {
                                                    val nextRows = nextPage.videos.filter { it.isShort && !it.isLive }
                                                    remoteRows = (remoteRows + nextRows).distinctBy { it.id }
                                                    remoteContinuation = nextPage.continuation
                                                    nextRows.firstOrNull()?.let(::play)
                                                }
                                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                                throw cancelled
                                            } catch (failure: Exception) {
                                                error = failure.message ?: "Could not load the next Shorts page."
                                            }
                                        }
                                    }
                                }
                            }
                        },
                    )
                } else Modifier
                Box(Modifier.fillMaxSize().then(shortsModifier)) {
                    TrailerPlayer(
                        source = source,
                        state = playerState,
                        isLoading = resolving,
                        errorMessage = error,
                        onRetry = { play(current) },
                        modifier = Modifier.fillMaxSize(),
                        title = current.title,
                        resizeMode = if (current.isShort) com.nuvio.app.features.player.PlayerResizeMode.Fill else com.nuvio.app.features.player.PlayerResizeMode.Fit,
                        onExitFullscreen = ::leaveFullscreen,
                        onDoubleTapSeek = skip,
                        doubleTapSeekSeconds = skipSeconds,
                        scrubPreview = scrubPreview,
                    )
                    if (!current.isShort) TextButton(
                        modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
                        onClick = ::requestQuality,
                    ) { Text(if (qualityLoading) "Loading quality…" else "Quality") }
                    if (current.isLive) TextButton(
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = 56.dp, end = 12.dp),
                        onClick = { showLiveChat = !showLiveChat },
                    ) { Text(if (showLiveChat) "Hide chat" else "Live chat") }
                    TextButton(
                        modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
                        onClick = { playerPanelTab = "Actions"; showPlayerPanel = true },
                    ) { Text("More") }
                    if (autoPlayNext && !current.isShort && nextClip != null && remainingMs in 1L..12_000L) {
                        Surface(
                            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp)
                                .clickable { play(nextClip) },
                            shape = RoundedCornerShape(14.dp),
                            tonalElevation = 6.dp,
                        ) {
                            Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (nextClip.thumbnailUrl.isNotBlank()) AsyncImage(
                                    model = nextClip.thumbnailUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(92.dp, 52.dp).clip(RoundedCornerShape(6.dp)),
                                )
                                Column {
                                    Text("Up next in ${(remainingMs + 999L) / 1_000L}", style = MaterialTheme.typography.labelMedium)
                                    Text(nextClip.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    if (current.isShort) Text(
                        "Shorts · swipe up or down",
                        modifier = Modifier.align(Alignment.TopStart).padding(16.dp),
                        color = androidx.compose.ui.graphics.Color.White,
                        style = MaterialTheme.typography.labelLarge,
                    )
                    IosSponsorBlockFeedback(
                        segment = sponsorPrompt,
                        notice = sponsorNoticeText,
                        onSkip = ::skipSponsorSegment,
                        onDismiss = {
                            sponsorPrompt?.let { consumedSponsorSegments += it.startMs }
                            sponsorPrompt = null
                        },
                    )
                    if (current.isLive && showLiveChat) IosLiveChatOverlay(
                        messages = liveChatLines,
                        loading = liveChatLoading,
                        error = liveChatError,
                        size = liveChatSize,
                        position = liveChatPosition,
                        messageColor = liveChatMessageColor,
                        nameColor = liveChatNameColor,
                        backgroundOpacity = liveChatOpacity,
                        onClose = { showLiveChat = false },
                    )
                }
            }
        } else {
            Box(
                Modifier.fillMaxWidth().then(
                    if (playerMinimized) Modifier.height(1.dp).alpha(0.01f) else Modifier.weight(0.6f),
                ),
            ) {
                TrailerPlayer(
                    source = source,
                    state = playerState,
                    isLoading = resolving,
                    errorMessage = error,
                    onRetry = { play(current) },
                    modifier = Modifier.fillMaxSize(),
                    title = current.title,
                    onDoubleTapSeek = skip,
                    doubleTapSeekSeconds = skipSeconds,
                    scrubPreview = scrubPreview,
                )
                IosSponsorBlockFeedback(
                    segment = sponsorPrompt,
                    notice = sponsorNoticeText,
                    onSkip = ::skipSponsorSegment,
                    onDismiss = {
                        sponsorPrompt?.let { consumedSponsorSegments += it.startMs }
                        sponsorPrompt = null
                    },
                )
                if (current.isLive) {
                    TextButton(
                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                        onClick = { showLiveChat = !showLiveChat },
                    ) { Text(if (showLiveChat) "Hide chat" else "Live chat") }
                    if (showLiveChat) IosLiveChatOverlay(
                        messages = liveChatLines,
                        loading = liveChatLoading,
                        error = liveChatError,
                        size = liveChatSize,
                        position = liveChatPosition,
                        messageColor = liveChatMessageColor,
                        nameColor = liveChatNameColor,
                        backgroundOpacity = liveChatOpacity,
                        onClose = { showLiveChat = false },
                    )
                }
            }
            if (playerMinimized) {
                Surface(
                    modifier = Modifier.fillMaxWidth().clickable { playerMinimized = false },
                    shape = RoundedCornerShape(14.dp),
                    tonalElevation = 2.dp,
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (current.thumbnailUrl.isNotBlank()) AsyncImage(
                            model = current.thumbnailUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(52.dp, 38.dp).clip(RoundedCornerShape(6.dp)),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(current.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Playing · tap to expand", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { playerState.togglePlayback() }) {
                            Icon(
                                if (playerState.snapshot.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (playerState.snapshot.isPlaying) "Pause" else "Play",
                            )
                        }
                        IconButton(onClick = { active = null; source = null; playerMinimized = false }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Stop video")
                        }
                    }
                }
            } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { holdFullscreenUntilPortrait = false; playerMinimized = false; fullScreen = true }) { Text("Full screen") }
                    TextButton(onClick = { playerMinimized = true }) { Text("Collapse") }
                    TextButton(onClick = { playerPanelTab = "Actions"; showPlayerPanel = true }) { Text("More") }
                    TextButton(onClick = ::requestQuality) { Text(if (qualityLoading) "Loading quality…" else "Quality") }
                    TextButton(onClick = { saved = changeList("saved", saved, current) }) {
                        Text(if (saved.any { it.id == current.id }) "Remove saved" else "Save")
                    }
                    TextButton(onClick = { later = changeList("later", later, current) }) {
                        Text(if (later.any { it.id == current.id }) "Remove from later" else "Watch later")
                    }
                    val playableDownload = downloadState.items.firstOrNull { it.videoId == current.id && it.status == DownloadStatus.Completed }
                    if (playableDownload == null) {
                        IconButton(onClick = { download(current) }) { Icon(Icons.Rounded.Download, contentDescription = "Download") }
                    }
                    TextButton(onClick = { active = null; source = null }) { Text("Back") }
                }
            if (autoPlayNext && !current.isShort && nextClip != null && remainingMs in 1L..12_000L) {
                TextButton(onClick = { play(nextClip) }) {
                    Text("Up next in ${(remainingMs + 999L) / 1_000L}: ${nextClip.title}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (showQuality) AlertDialog(
            onDismissRequest = { showQuality = false },
            title = { Text("Video quality") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (qualityOptions.isEmpty()) {
                        Text("The iOS player keeps adaptive quality on Auto. No direct MP4 formats are available for manual selection.")
                    } else {
                        Text("Choose a direct MP4 format. Auto remains available in the player by closing this panel.", style = MaterialTheme.typography.bodySmall)
                        qualityOptions.forEach { option ->
                            TextButton(modifier = Modifier.fillMaxWidth(), onClick = {
                                val resume = playerState.snapshot.positionMs
                                playerState.changePresentation()
                                playerState.snapshot = playerState.snapshot.copy(positionMs = resume, isEnded = false)
                                source = source?.copy(videoUrl = option.url, audioUrl = null)
                                    ?: TrailerPlaybackSource(videoUrl = option.url)
                                error = null
                                showQuality = false
                            }) { Text(option.label, modifier = Modifier.fillMaxWidth()) }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showQuality = false }) { Text("Done") } },
        )
        if (showPlayerPanel) androidx.compose.ui.window.Dialog(
            onDismissRequest = { showPlayerPanel = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                Column(
                    Modifier.fillMaxSize().padding(WindowInsets.safeDrawing.asPaddingValues()).padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(current.title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { showPlayerPanel = false }) { Text("Done") }
                    }
                    Text(current.channel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(
                            "Actions" to stringResource(Res.string.touch_media_more_and_quality),
                            "Comments" to stringResource(Res.string.touch_detail_comments_title),
                            "Playlists" to stringResource(Res.string.touch_yt_tab_playlists),
                            "Info" to stringResource(Res.string.touch_music_ui_info),
                        ).forEach { (panelTab, label) ->
                            TextButton(onClick = {
                                playerPanelTab = panelTab
                                if (panelTab == "Comments" && playerComments.isEmpty()) loadPlayerComments(current)
                                if (panelTab == "Playlists" && playerPanelPlaylists.isEmpty()) runPlayerAction(current, {
                                    playerPanelPlaylists = youtube.library().playlists
                                })
                            }) { Text(label, color = if (playerPanelTab == panelTab) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                        if (playerReplyTo != null) TextButton(onClick = { playerReplyTo = null; playerPanelTab = "Comments" }) { Text(stringResource(Res.string.touch_youtube_ui_replies)) }
                    }
                    playerPanelError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    when (playerPanelTab) {
                        "Comments", "Replies" -> {
                            playerCommentError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                            if (playerCommentBusy) CircularProgressIndicator(Modifier.padding(8.dp))
                            if (!playerCommentBusy && playerComments.isEmpty() && playerCommentError == null) Text(stringResource(Res.string.touch_youtube_ui_no_comments_to_show), modifier = Modifier.padding(12.dp))
                            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(playerComments, key = { it.id }) { comment ->
                                    Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp) {
                                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(comment.author, style = MaterialTheme.typography.titleSmall)
                                            Text(comment.text)
                                            Text(listOf(comment.age, comment.likes.takeIf(String::isNotBlank)?.let { "$it likes" }).filterNotNull().joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            TextButton(enabled = accountStore.selected() != null, onClick = {
                                                val liked = comment.id in playerLikedComments
                                                runPlayerAction(current, { youtube.setCommentRating(comment.id, if (liked) "remove" else "like") }) {
                                                    playerLikedComments = if (liked) playerLikedComments - comment.id else playerLikedComments + comment.id
                                                }
                                            }) { Text(stringResource(if (comment.id in playerLikedComments) Res.string.touch_youtube_ui_unlike_comment else Res.string.touch_youtube_ui_like_comment)) }
                                            if (comment.repliesContinuation != null) TextButton(onClick = {
                                                playerReplyTo = comment
                                                playerPanelTab = "Replies"
                                                loadPlayerComments(current, comment.repliesContinuation)
                                            }) { Text(stringResource(Res.string.touch_youtube_ui_replies)) }
                                        }
                                    }
                                }
                                if (!playerCommentBusy && playerCommentsContinuation != null) item {
                                    TextButton(onClick = { loadPlayerComments(current, playerCommentsContinuation, append = true) }) { Text("Load more comments") }
                                }
                            }
                        }
                        "Playlists" -> {
                            if (playerPanelPlaylists.isEmpty() && !playerCommentBusy) Text("YouTube did not return any playlists.", modifier = Modifier.padding(12.dp))
                            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(playerPanelPlaylists, key = { it.id }) { playlist ->
                                    TextButton(modifier = Modifier.fillMaxWidth(), onClick = {
                                        runPlayerAction(current, { youtube.addVideoToPlaylist(playlist.id, current.id) }) {
                                            status = "Saved to ${playlist.title}."
                                            showPlayerPanel = false
                                        }
                                    }) { Text(playlist.title, modifier = Modifier.fillMaxWidth()) }
                                }
                            }
                        }
                        "Info" -> {
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = {
                                    scope.launch {
                                        playerMediaInfoLoading = true
                                        try {
                                            playerMediaInfo = playerState.controller?.getMediaInfo()
                                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                            throw cancelled
                                        } catch (failure: Exception) {
                                            playerPanelError = failure.message ?: "Playback information is unavailable."
                                        } finally {
                                            playerMediaInfoLoading = false
                                        }
                                    }
                                }) { Text(if (playerMediaInfoLoading) "Loading…" else "Refresh playback info") }
                                playerMediaInfo?.let { info ->
                                    listOfNotNull(
                                        info.videoCodec?.let { "Video codec: $it" },
                                        if (info.videoWidth != null && info.videoHeight != null) "Picture: ${info.videoWidth} × ${info.videoHeight}" else null,
                                        info.videoFrameRate?.let { "Frame rate: ${it} fps" },
                                        info.bitDepth?.let { "Video bit depth: $it-bit" },
                                        info.hdr.takeIf { it.isNotEmpty() }?.let { "HDR: ${it.joinToString()}" },
                                        info.audioCodec?.let { "Audio codec: $it" },
                                        info.audioChannels?.let { "Audio channels: $it" },
                                        info.audioSampleRate?.let { "Audio sample rate: $it Hz" },
                                    ).forEach { Text(it) }
                                } ?: Text("MPV has not reported a decoded picture yet.", style = MaterialTheme.typography.bodySmall)
                                Text(stringResource(Res.string.ios_media_stream_info_limit), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        else -> {
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = {
                                    runPlayerAction(current, { youtube.setVideoRating(current.id, if (videoLiked) "remove" else "like") }) {
                                        videoLiked = !videoLiked
                                        if (videoLiked) videoDisliked = false
                                    }
                                }) { Text(stringResource(if (videoLiked) Res.string.touch_youtube_ui_liked else Res.string.touch_music_ui_like)) }
                                TextButton(onClick = {
                                    runPlayerAction(current, { youtube.setVideoRating(current.id, if (videoDisliked) "remove" else "dislike") }) {
                                        videoDisliked = !videoDisliked
                                        if (videoDisliked) videoLiked = false
                                    }
                                }) { Text(if (videoDisliked) "Remove dislike" else stringResource(Res.string.touch_youtube_ui_dislike)) }
                                if (current.channelId.isNotBlank()) TextButton(onClick = {
                                    runPlayerAction(current, { youtube.setChannelSubscription(current.channelId, !channelSubscribed) }) {
                                        channelSubscribed = !channelSubscribed
                                    }
                                }) { Text(if (channelSubscribed) "Unsubscribe from ${current.channel}" else "${stringResource(Res.string.touch_youtube_ui_subscribe)} ${current.channel}") }
                                TextButton(onClick = {
                                    UIPasteboard.generalPasteboard.string = current.watchUrl
                                    status = "Video link copied."
                                }) { Text("Copy video link") }
                                TextButton(onClick = { saved = changeList("saved", saved, current); status = "Updated Saved videos." }) { Text(stringResource(Res.string.touch_media_save)) }
                                TextButton(onClick = { later = changeList("later", later, current); status = "Updated Watch later." }) { Text(stringResource(Res.string.touch_media_watch_later)) }
                                TextButton(onClick = { showPlayerPanel = false; requestQuality() }) { Text(stringResource(Res.string.touch_player_toolbar_button_quality)) }
                                TextButton(onClick = { showPlayerPanel = false; download(current) }) { Text(stringResource(Res.string.touch_media_download)) }
                                TextButton(onClick = { playerPanelTab = "Comments"; loadPlayerComments(current) }) { Text(stringResource(Res.string.touch_detail_comments_title)) }
                                TextButton(onClick = { playerPanelTab = "Playlists"; runPlayerAction(current, { playerPanelPlaylists = youtube.library().playlists }) }) { Text(stringResource(Res.string.touch_youtube_ui_save_to_playlist)) }
                                TextButton(onClick = {
                                    playerPanelTab = "Info"
                                    scope.launch { playerMediaInfoLoading = true; playerMediaInfo = runCatching { playerState.controller?.getMediaInfo() }.getOrNull(); playerMediaInfoLoading = false }
                                }) { Text("Playback info") }
                                if (accountStore.selected() == null) Text("Sign in to YouTube to like, subscribe or save videos.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
      } else {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { showAccounts = true }, modifier = Modifier.weight(1f)) {
                Text(accountStore.selected()?.name ?: "Sign in to YouTube", Modifier.fillMaxWidth(),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (tab in 1..9 || tab == 13 || tab == 14) IconButton(onClick = { accountRevision++ }) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh")
            }
            IconButton(onClick = { showSettings = true }) {
                Icon(Icons.Rounded.Settings, contentDescription = "NuTube settings")
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            visibleTabNames.forEach { label ->
                val canonicalIndex = IosNuTubeTabNames.indexOf(label).coerceAtLeast(0)
                FilterChip(
                    selected = tab == canonicalIndex,
                    onClick = {
                        if (tab != canonicalIndex) {
                            searchGeneration++
                            remoteRequestGeneration++
                            resolving = false
                            error = null
                            tab = canonicalIndex
                            if (IosMediaStorage.readBoolPreference(profile, "nutube", "remember_last_tab", true)) {
                                IosMediaStorage.writeStringPreference(profile, "nutube", "last_tab", label)
                            }
                            selectedChannel = null
                            showAllSubscriptions = false
                            if (canonicalIndex != 7) selectedPlaylist = null
                            status = null
                        }
                    },
                    shape = RoundedCornerShape(20.dp),
                    label = { Text(label) },
                )
            }
        }
        if (tab == 6 && !showAllSubscriptions && subscriptionChannels.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(subscriptionChannels, key = { "subscription:${it.channelId}" }) { channel ->
                        val selected = selectedChannel?.first == channel.channelId
                        Column(
                            Modifier.clickable {
                                selectedChannel = if (selected) null else channel.channelId to channel.title
                                selectedPlaylist = null
                                channelFilter = IosChannelFilter.VIDEOS
                            }.padding(horizontal = 4.dp, vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            if (channel.thumbnailUrl.isNotBlank()) AsyncImage(
                                model = channel.thumbnailUrl,
                                contentDescription = channel.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(52.dp).clip(RoundedCornerShape(26.dp)),
                            )
                            Text(
                                channel.title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                            Text(if (channel.hasNew) "•" else " ", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                TextButton(onClick = { showAllSubscriptions = true }) {
                    Text(stringResource(Res.string.touch_youtube_subs_all))
                }
            }
        }
        if (tab == 1 && selectedPlaylist == null && pinnedPlaylistRows.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Pinned playlists", style = MaterialTheme.typography.titleSmall)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    pinnedPlaylistRows.forEach { playlist ->
                        FilterChip(
                            selected = false,
                            onClick = { openPlaylist(playlist, selectPlaylistsTab = true) },
                            label = { Text(playlist.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
            }
        }
        if (selectedChannel != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { selectedChannel = null }) { Text("‹ ${stringResource(Res.string.touch_youtube_subs_back)}") }
                Text(selectedChannel?.second.orEmpty(), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (tab == 6 && accountStore.selected() != null) TextButton(
                    enabled = subscriptionMutation == null,
                    onClick = { selectedChannel?.first?.let { mutateSubscription(it, subscribe = false) } },
                ) { Text(stringResource(Res.string.touch_youtube_ui_subscribed)) }
            }
        }
        if (tab == 6 && selectedChannel == null && !showAllSubscriptions) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IosSubscriptionsFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = subscriptionsFilter == filter,
                        onClick = { subscriptionsFilter = filter },
                        label = { Text(stringResource(filter.label)) },
                    )
                }
            }
        }
        if (tab == 6 && selectedChannel != null) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IosChannelFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = channelFilter == filter,
                        onClick = { channelFilter = filter },
                        label = { Text(stringResource(filter.label)) },
                    )
                }
            }
        }
        if (selectedPlaylist != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { selectedPlaylist = null }) {
                    Text(if (tab == 7) "‹ Playlists" else "‹ NuTube")
                }
                Text(selectedPlaylist?.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (tab == 0) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { if (query.isNotBlank() && !resolving) startSearch(searchFilter) }),
                placeholder = { Text("Search or paste a YouTube link", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                trailingIcon = {
                    IconButton(enabled = query.isNotBlank() && !resolving, onClick = { startSearch(searchFilter) }) {
                        Icon(Icons.Rounded.Search, contentDescription = "Search")
                    }
                },
            )
        }
        if (tab == 0 && selectedChannel == null && searchedQuery != null) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IosYouTubeSearchFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = searchFilter == filter,
                        onClick = { if (!resolving) startSearch(filter, searchedQuery.orEmpty()) },
                        label = { Text(stringResource(filter.label)) },
                    )
                }
            }
        }
        if (resolving) CircularProgressIndicator(Modifier.padding(10.dp))
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 6.dp)) }
        status?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp)) }
        val visibleSubscriptionRelevant = subscriptionData?.relevant.orEmpty()
            .filterNot(::isHiddenByVideoSettings).map(::withCommunityBranding)
        val visibleSubscriptionShorts = subscriptionData?.shorts.orEmpty()
            .filterNot(::isHiddenByVideoSettings).map(::withCommunityBranding)
        val hasSubscriptionRelevant = tab == 6 && selectedChannel == null && !showAllSubscriptions &&
            visibleSubscriptionRelevant.isNotEmpty()
        val hasSubscriptionShorts = tab == 6 && selectedChannel == null && !showAllSubscriptions &&
            subscriptionsFilter == IosSubscriptionsFilter.ALL && visibleSubscriptionShorts.isNotEmpty()
        if (rows.isEmpty() && !resolving && error == null && !(tab == 6 && showAllSubscriptions) &&
            !hasSubscriptionShorts && !hasSubscriptionRelevant
        ) {
            val emptyMessage = when {
                tab == 0 -> "Search for a video to get started."
                tab == 6 && selectedChannel != null ->
                    "YouTube returned no videos for this channel in this category. Tap Refresh to try again or choose another filter."
                tab == 6 && subscriptionData != null && subscriptionChannels.isEmpty() ->
                    "YouTube returned no subscribed channels or recent videos for this profile. Refresh or switch channel if this looks wrong."
                tab == 6 && subscriptionChannels.isNotEmpty() ->
                    "Your channel list loaded, but YouTube returned no recent videos. Tap Refresh to try again."
                tab == 6 -> "No recent videos from your subscriptions."
                else -> "Nothing here yet."
            }
            Text(emptyMessage, modifier = Modifier.padding(16.dp))
        }
        val displayGroups = remember(rows) { groupContiguousYouTubeShorts(rows) }
        val orderedSubscriptionChannels = when (subscriptionsSort) {
            IosSubscriptionsSort.RELEVANT -> subscriptionChannels
            IosSubscriptionsSort.NEW_ACTIVITY -> subscriptionChannels.sortedWith(
                compareByDescending<IosVideoClip> { it.hasNew }.thenBy { it.title.lowercase() },
            )
            IosSubscriptionsSort.AZ -> subscriptionChannels.sortedBy { it.title.lowercase() }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (tab == 6 && showAllSubscriptions) {
                item(key = "subscriptions_all_title") {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { showAllSubscriptions = false }) {
                            Text("‹ ${stringResource(Res.string.touch_youtube_subs_back)}")
                        }
                        Text(
                            stringResource(Res.string.touch_youtube_subs_all_subscriptions),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
                item(key = "subscriptions_all_controls") {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            TextButton(onClick = { showSubscriptionsSortMenu = true }) {
                                Text("${stringResource(subscriptionsSort.label)} ▾")
                            }
                            DropdownMenu(
                                expanded = showSubscriptionsSortMenu,
                                onDismissRequest = { showSubscriptionsSortMenu = false },
                            ) {
                                IosSubscriptionsSort.entries.forEach { sort ->
                                    DropdownMenuItem(
                                        text = { Text(stringResource(sort.label)) },
                                        onClick = { subscriptionsSort = sort; showSubscriptionsSortMenu = false },
                                    )
                                }
                            }
                        }
                        TextButton(onClick = { manageSubscriptions = !manageSubscriptions }) {
                            Text(stringResource(if (manageSubscriptions) Res.string.touch_youtube_subs_done else Res.string.touch_live_tv_ui_manage))
                        }
                    }
                }
                if (orderedSubscriptionChannels.isEmpty()) {
                    item(key = "subscriptions_all_empty") {
                        Text(
                            stringResource(Res.string.touch_youtube_subs_empty_channels),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(orderedSubscriptionChannels, key = { "all-subscription:${it.channelId}" }) { channel ->
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                            .clickable(enabled = !manageSubscriptions) {
                                selectedChannel = channel.channelId to channel.title
                                channelFilter = IosChannelFilter.VIDEOS
                                selectedPlaylist = null
                                showAllSubscriptions = false
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (channel.thumbnailUrl.isNotBlank()) AsyncImage(
                            model = channel.thumbnailUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(22.dp)),
                        )
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(channel.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (channel.hasNew) Text(
                                stringResource(Res.string.touch_youtube_subs_new_videos),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (manageSubscriptions) TextButton(
                            enabled = subscriptionMutation == null,
                            onClick = { mutateSubscription(channel.channelId, subscribe = false) },
                        ) { Text(stringResource(Res.string.touch_youtube_ui_subscribe)) }
                        else if (channel.hasNew) Text("●", color = MaterialTheme.colorScheme.primary)
                    }
                }
            } else {
            if (hasSubscriptionRelevant) {
                item(key = "youtube_subscription_relevant") {
                    IosYouTubeRelevantShelf(
                        subscriptionData?.relevantTitle.orEmpty(),
                        visibleSubscriptionRelevant,
                        ::play,
                    )
                }
            }
            if (hasSubscriptionShorts) {
                item(key = "youtube_subscription_shorts") {
                    IosYouTubeShortsShelf(visibleSubscriptionShorts, ::play)
                }
            }
            if (tab == 7 && selectedPlaylist == null && playlists.isNotEmpty()) {
                item(key = "youtube_library_playlists_heading") {
                    Text("Playlists", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
                }
                items(orderedPlaylists, key = { "playlist:" + it.id }) { playlist ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth().clickable { openPlaylist(playlist) },
                    ) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(playlist.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (playlist.videoCount.isNotBlank()) {
                                    Text(playlist.videoCount, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            val isPinned = playlist.id in pinnedPlaylistIds
                            TextButton(onClick = {
                                val next = if (isPinned) {
                                    pinnedPlaylistEntries.filterNot { it.substringBefore('|') == playlist.id }
                                } else {
                                    pinnedPlaylistEntries.filterNot { it.substringBefore('|') == playlist.id } + "${playlist.id}|${playlist.title}"
                                }
                                pinnedPlaylistEntries = next
                                IosMediaStorage.writeStringListPreference(profile, "nutube", "pinned_playlists", next)
                            }) { Text(if (isPinned) "Unpin" else "Pin") }
                        }
                    }
                }
            }
            itemsIndexed(displayGroups, key = { _, group -> "youtube:${group.first().id}" }) { groupIndex, group ->
                if (group.size > 1 && group.all(IosVideoClip::isShort)) {
                    IosYouTubeShortsShelf(group, ::play)
                } else {
                    group.forEach { clip ->
                        val download = if (clip.isChannel) null else downloadState.items.firstOrNull {
                            it.videoId == clip.id && it.parentMetaId == "youtube:${clip.id}"
                        }
                        IosYouTubeClipCard(
                            clip = clip,
                            profile = profile,
                            resolveChannel = { channelId, videoId -> youtube.feedChannel(channelId, videoId) },
                            isSaved = saved.any { it.id == clip.id },
                            isLater = later.any { it.id == clip.id },
                            downloadStatus = download?.status?.name,
                            canDownload = !resolving,
                            onOpen = {
                                if (clip.isChannel) {
                                    selectedChannel = clip.channelId to clip.title
                                    selectedPlaylist = null
                                } else play(clip)
                            },
                            onChannel = {
                                selectedChannel = clip.channelId to clip.channel.ifBlank { "Channel" }
                                selectedPlaylist = null
                            },
                            onHideChannel = {
                                val channelId = clip.channelId
                                if (channelId.isNotBlank()) {
                                    val channelName = clip.channel.ifBlank { "YouTube channel" }
                                    val existing = IosMediaStorage.readStringListPreference(profile, "nutube", "hidden_channels")
                                    val next = existing.filterNot { it.substringBefore('|') == channelId } + "$channelId|$channelName"
                                    IosMediaStorage.writeStringListPreference(profile, "nutube", "hidden_channels", next)
                                }
                            },
                            onSave = { saved = changeList("saved", saved, clip) },
                            onLater = { later = changeList("later", later, clip) },
                            onDownload = { download(clip) },
                            onRemoveDownload = { download?.let { DownloadsRepository.cancelDownload(it.id) } },
                        )
                    }
                }
            }
            if (!showAllSubscriptions && remoteContinuation != null && (tab == 0 || selectedChannel != null || tab in 1..9 || tab == 13 || tab == 14)) {
                item(key = "youtube_continuation") {
                    TextButton(enabled = !resolving, onClick = {
                        val token = remoteContinuation ?: return@TextButton
                        val requestRevision = accountRevision
                        val requestTab = tab
                        val requestChannel = selectedChannel?.first
                        val requestGeneration = ++remoteRequestGeneration
                        resolving = true
                        scope.launch {
                            try {
                                val nextPage = youtube.continuationPage(
                                    token,
                                    requireSignIn = tab in 6..9 || accountStore.selected() != null,
                                    filter = if (tab == 0 && selectedChannel == null) searchFilter else IosYouTubeSearchFilter.ALL,
                                )
                                if (requestGeneration == remoteRequestGeneration && requestRevision == accountRevision && requestTab == tab && requestChannel == selectedChannel?.first) {
                                    if (tab == 0 && selectedChannel == null) {
                                        searchResults = (searchResults + nextPage.videos).distinctBy { it.id }
                                    } else {
                                        val appended = if (tab == 13) nextPage.videos.filter { it.isShort && !it.isLive } else nextPage.videos
                                        remoteRows = (remoteRows + appended).distinctBy { it.id }
                                    }
                                    remoteContinuation = nextPage.continuation
                                }
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                if (requestGeneration == remoteRequestGeneration && requestRevision == accountRevision) {
                                    error = failure.message ?: "Could not load more YouTube videos."
                                }
                            } finally {
                                if (requestGeneration == remoteRequestGeneration) resolving = false
                            }
                        }
                    }) { Text("Load more") }
                }
            }
            }
        }
      }
    }
    if (showAccounts) IosYouTubeAccountsDialog(
        profile = profile,
        feature = "nutube",
        onDismiss = { showAccounts = false },
        onAccountChanged = {
            accountRevision++
            searchGeneration++
            remoteRequestGeneration++
            searchResults = emptyList()
            searchedQuery = null
            remoteRows = emptyList()
            subscriptionData = null
            showAllSubscriptions = false
            manageSubscriptions = false
            playlists = emptyList()
            selectedPlaylist = null
            selectedChannel = null
            remoteContinuation = null
            resolving = false
            error = null
        },
    )
    pendingDownload?.let { clip ->
        AlertDialog(
            onDismissRequest = { pendingDownload = null },
            title = { Text("Download ${clip.title}", maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Choose video quality")
                    downloadOptions.forEach { option ->
                        TextButton(
                            onClick = { selectedDownloadOption = option },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                (if (selectedDownloadOption == option) "✓ " else "") + option.label,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    Text(
                        "iOS downloads available progressive MP4 formats. HLS-only videos cannot be converted for offline download.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = selectedDownloadOption != null, onClick = ::beginDownload) { Text("Download") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDownload = null }) { Text("Cancel") }
            },
        )
    }
    if (showSettings) AlertDialog(
        onDismissRequest = { showSettings = false },
        title = { Text(stringResource(Res.string.mopt_playback)) },
        text = {
            IosMediaOptionsContent(
                videos = true,
                profile = profile,
                autoplayNext = autoPlayNext,
                autoSubtitles = autoSubtitles,
                fullscreen = defaultFullscreen,
                skipSeconds = skipSeconds,
                onAutoplayNextChange = { autoPlayNext = it },
                onAutoSubtitlesChange = { autoSubtitles = it },
                onFullscreenChange = { defaultFullscreen = it },
                onSkipSecondsChange = { skipSeconds = it },
                onYouTubePlaybackSpeedChange = { youtubePlaybackSpeed = it },
                onYouTubeVolumeOffsetChange = { youtubeVolumeOffsetDb = it },
            )
        },
        confirmButton = { TextButton(onClick = { showSettings = false }) { Text(stringResource(Res.string.touch_youtube_subs_done)) } },
    )
}

@OptIn(ExperimentalForeignApi::class)
@Composable
private fun IosMusicPage(profile: Int) {
    val scope = rememberCoroutineScope()
    val sources = remember(profile) { IosMusicSources(profile) }
    val accountStore = remember(profile) { IosYouTubeAccounts(profile, "music") }
    val youtubeMusic = remember(profile) { IosYouTubeMusicApi(accountStore) }
    val selectedYoutubeAccount = accountStore.selected()
    val selectedYoutubeAccountId = selectedYoutubeAccount?.id
    val cachedAccountLibrary = remember(profile, selectedYoutubeAccountId) {
        selectedYoutubeAccountId?.let { IosMediaStorage.readYouTubeMusicAccountLibrary(profile, it) }
    }
    var tracks by remember(profile) { mutableStateOf(IosMediaStorage.readMusic(profile)) }
    var collections by remember(profile) { mutableStateOf(IosMediaStorage.readCollections(profile)) }
    var offlineCollections by remember(profile) { mutableStateOf(IosMediaStorage.readOfflineMusicCollections(profile)) }
    var favorites by remember(profile) { mutableStateOf(IosMediaStorage.readMusicShelf(profile, "favorites")) }
    var recent by remember(profile) { mutableStateOf(IosMediaStorage.readMusicShelf(profile, "history")) }
    var savedAlbums by remember(profile) { mutableStateOf(IosMediaStorage.readMusicShelf(profile, "saved-albums")) }
    var followedArtists by remember(profile) { mutableStateOf(IosMediaStorage.readMusicShelf(profile, "followed-artists")) }
    var youtubeHomeShelves by remember(profile) { mutableStateOf(emptyList<IosYouTubeMusicShelf>()) }
    var youtubeHomeSupplementShelves by remember(profile) { mutableStateOf(emptyList<IosYouTubeMusicShelf>()) }
    var musicCuration by remember(profile, selectedYoutubeAccountId) {
        val scopePrefix = "${selectedYoutubeAccountId ?: "local"}|"
        mutableStateOf(IosMusicCurator.cached(profile)?.takeIf { it.fingerprint.startsWith(scopePrefix) } ?: IosMusicCuration())
    }
    var musicCurationLoading by remember(profile, selectedYoutubeAccountId) { mutableStateOf(false) }
    var musicCurationError by remember(profile, selectedYoutubeAccountId) { mutableStateOf<String?>(null) }
    var musicCurationRefresh by remember(profile, selectedYoutubeAccountId) { mutableIntStateOf(0) }
    var musicCurationLastLoadedAt by remember(profile, selectedYoutubeAccountId) { mutableLongStateOf(0L) }
    var musicCurationLastRefresh by remember(profile, selectedYoutubeAccountId) { mutableIntStateOf(0) }
    var youtubeHomeContinuation by remember(profile) { mutableStateOf<String?>(null) }
    var youtubeHomeSupplementsLoading by remember(profile) { mutableStateOf(false) }
    var youtubeHomeMoreLoading by remember(profile) { mutableStateOf(false) }
    var remoteLikedTracks by remember(profile, selectedYoutubeAccountId) {
        mutableStateOf(cachedAccountLibrary?.likedTracks.orEmpty())
    }
    var youtubePlaylists by remember(profile, selectedYoutubeAccountId) {
        mutableStateOf(cachedAccountLibrary?.playlists.orEmpty())
    }
    var remoteLikedIds by remember(profile, selectedYoutubeAccountId) {
        mutableStateOf<Set<String>>(cachedAccountLibrary?.likedTracks.orEmpty().mapTo(linkedSetOf()) { it.id })
    }
    var remoteLikedError by remember(profile, selectedYoutubeAccountId) { mutableStateOf<String?>(null) }
    var remotePlaylistError by remember(profile, selectedYoutubeAccountId) { mutableStateOf<String?>(null) }
    var accountLibraryLoading by remember(profile, selectedYoutubeAccountId) { mutableStateOf(false) }
    var accountLibraryLastLoadedAt by remember(profile, selectedYoutubeAccountId) {
        mutableStateOf(cachedAccountLibrary?.savedAtEpochMs ?: 0L)
    }
    var lastAccountLibraryRefreshToken by remember(profile, selectedYoutubeAccountId) { mutableIntStateOf(0) }
    var accountLibraryRefresh by remember(profile) { mutableIntStateOf(0) }
    var youtubeHomeRefresh by remember(profile) { mutableIntStateOf(0) }
    var youtubeHomeLoading by remember(profile) { mutableStateOf(false) }
    var youtubeHomeError by remember(profile) { mutableStateOf<String?>(null) }
    var libraryTracks by remember(profile) { mutableStateOf(emptyList<IosMusicTrack>()) }
    var showEditHome by remember(profile) { mutableStateOf(false) }
    var showJumpBackIn by remember(profile) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "music", "home_jump_back", true))
    }
    var showQuickPicks by remember(profile) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "music", "home_quick_picks", true))
    }
    var showMadeForYou by remember(profile) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "music", "home_made_for_you", true))
    }
    var showBecause by remember(profile) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "music", "home_because", true))
    }
    var showReleases by remember(profile) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "music", "home_releases", true))
    }
    var showMusicVideos by remember(profile) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "music", "home_videos", true))
    }
    var showPlaylistsOnHome by remember(profile) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "music", "home_playlists", true))
    }
    var showRecentsOnHome by remember(profile) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "music", "home_recents", true))
    }
    var showServiceOnHome by remember(profile) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "music", "home_service", true))
    }
    var homeRowOrder by remember(profile) {
        mutableStateOf(
            IosMediaStorage.readStringPreference(profile, "music", "home_order", "jump,quick,made,recents,playlists,because,releases,videos,service")
                .split(',').filter { it in setOf("jump", "quick", "made", "recents", "playlists", "because", "releases", "videos", "service") }
                .let { saved -> (saved + listOf("jump", "quick", "made", "recents", "playlists", "because", "releases", "videos", "service")).distinct() },
        )
    }
    var libraryKind by remember(profile) {
        mutableStateOf(IosMediaStorage.readStringPreference(profile, "music", "library_kind", "all"))
    }
    var librarySub by remember(profile) {
        mutableStateOf(IosMediaStorage.readStringPreference(profile, "music", "library_sub", "all"))
    }
    var libraryGrid by remember(profile) {
        mutableStateOf(IosMediaStorage.readBoolPreference(profile, "music", "library_grid", false))
    }
    var librarySort by remember(profile) {
        mutableStateOf(IosMediaStorage.readStringPreference(profile, "music", "library_sort", "recent"))
    }
    var showLibrarySortMenu by remember(profile) { mutableStateOf(false) }
    var youtubeResults by remember(profile) { mutableStateOf(emptyList<IosMusicTrack>()) }
    var youtubeSearchFolders by remember(profile) { mutableStateOf(emptyList<IosMusicFolder>()) }
    var youtubeSearchFilter by remember(profile) { mutableStateOf("Songs") }
    var youtubeQuery by remember(profile) { mutableStateOf("") }
    var route by remember(profile) { mutableStateOf(emptyList<IosMusicFolder>()) }
    val page = route.lastOrNull()
    var listing by remember(profile) { mutableStateOf(IosMusicListing()) }
    var query by remember(profile) { mutableStateOf("") }
    var busy by remember(profile) { mutableStateOf(false) }
    var revision by remember(profile) { mutableIntStateOf(0) }
    var saving by remember(profile) { mutableStateOf(false) }
    var saveName by remember(profile) { mutableStateOf("") }
    var playlistTrack by remember(profile) { mutableStateOf<IosMusicTrack?>(null) }
    var playlistName by remember(profile) { mutableStateOf("") }
    var navidromePlaylists by remember(profile) { mutableStateOf(emptyList<IosMusicPlaylist>()) }
    var serverDialog by remember(profile) { mutableStateOf<String?>(null) }
    var serverUrl by remember(profile) { mutableStateOf("") }
    var serverUser by remember(profile) { mutableStateOf("") }
    var serverPassword by remember(profile) { mutableStateOf("") }
    var url by remember(profile) { mutableStateOf("") }
    var title by remember(profile) { mutableStateOf("") }
    var error by remember(profile) { mutableStateOf<String?>(null) }
    var scrub by remember(profile) { mutableStateOf<Float?>(null) }
    var showAccounts by remember(profile) { mutableStateOf(false) }
    var showMusicSettings by remember(profile) { mutableStateOf(false) }
    var showMusicParty by remember(profile) { mutableStateOf(false) }
    var showMusicShare by remember(profile) { mutableStateOf(false) }
    var showNowPlaying by remember(profile) { mutableStateOf(false) }
    var accountRevision by remember(profile) { mutableIntStateOf(0) }
    var musicLoadGeneration by remember(profile) { mutableIntStateOf(0) }
    var preparingDownloads by remember(profile) { mutableStateOf(false) }
    var downloadStatus by remember(profile) { mutableStateOf<Boolean?>(null) }
    val settings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    val downloadState by DownloadsRepository.uiState.collectAsStateWithLifecycle()
    val downloadedMusic = remember(downloadState.items) {
        downloadState.items
            .filter { it.contentType.equals("music", ignoreCase = true) && it.status == DownloadStatus.Completed }
            .filter { it.videoId.isNotBlank() }
            .map { item ->
                val isYouTube = IosVideoLibrary.isVideoId(item.videoId)
                val uri = if (isYouTube) "youtube:${item.videoId}" else "download:${item.videoId}"
                IosMusicTrack(
                    id = uri,
                    title = item.title,
                    uri = uri,
                    artist = item.streamTitle.ifBlank { item.providerName.ifBlank { "Music" } },
                    albumName = item.streamSubtitle,
                    thumbnailUrl = item.poster.orEmpty().ifBlank { item.logo.orEmpty() },
                    sourceName = item.providerName.takeIf(String::isNotBlank),
                    fileExtension = item.fileName.musicFileExtension(),
                )
            }
    }
    val activeMusicDownloads = remember(downloadState.items) {
        downloadState.items
            .filter { it.contentType.equals("music", ignoreCase = true) && it.status != DownloadStatus.Completed }
            .sortedByDescending { it.createdAtEpochMs }
    }
    val savedCollectionDownloadIds = remember(page?.kind, page?.id, offlineCollections) {
        page?.let { current ->
            offlineCollections.firstOrNull { it.id == "${current.kind}:${current.id}" }?.videoIds
        }.orEmpty()
    }
    val collectionDownloadIds = remember(savedCollectionDownloadIds, listing.tracks) {
        (savedCollectionDownloadIds.takeIf { it.isNotEmpty() }
            ?: listing.tracks.asSequence()
                .filterNot { it.uri.startsWith("file:") || it.uri.startsWith("download:") }
                .map(IosMusicTrack::downloadIdentity)
                .toList())
            .distinct()
    }
    val collectionDownloads = remember(downloadState.items, collectionDownloadIds) {
        downloadState.items.asSequence()
            .filter { it.contentType.equals("music", ignoreCase = true) && it.videoId in collectionDownloadIds }
            .associateBy { it.videoId }
    }
    val collectionDownloadTotal = collectionDownloadIds.size
    val collectionDownloadedCount = collectionDownloadIds.count {
        collectionDownloads[it]?.status == DownloadStatus.Completed
    }
    val collectionFailedCount = collectionDownloadIds.count {
        collectionDownloads[it]?.status == DownloadStatus.Failed
    }
    val collectionPausedCount = collectionDownloadIds.count {
        collectionDownloads[it]?.status == DownloadStatus.Paused
    }
    val collectionDownloadProgress = if (collectionDownloadTotal == 0) 0f else {
        (collectionDownloadIds.sumOf { id ->
            val item = collectionDownloads[id] ?: return@sumOf 0.0
            when (item.status) {
                DownloadStatus.Completed -> 1.0
                DownloadStatus.Downloading, DownloadStatus.Paused -> item.progressFraction.toDouble()
                DownloadStatus.Failed -> 0.0
            }
        } / collectionDownloadTotal.toDouble()).toFloat().coerceIn(0f, 1f)
    }
    val collectionHasDownloadProgress = collectionDownloads.isNotEmpty()
    val queueForListing = if (page?.kind == "queue") IosMusicPlayback.queue else emptyList()
    val rootQueueCount = if (page == null) IosMusicPlayback.queue.size else null
    val rootDownloadedCount = if (page == null) downloadedMusic.size else null
    val downloadedRowsForListing = if (page?.kind in setOf("local", "library", "music-downloads", "offline-collection")) downloadedMusic else emptyList()
    val offlineCollectionsForListing = if (
        page == null || page.kind in setOf("local", "library", "library-playlists", "offline-collection")
    ) offlineCollections else emptyList()
    val downloadedSongsTitle = stringResource(Res.string.music_dl_downloaded_songs)
    val quickPickTracks = remember(
        musicCuration.quickPicks,
        youtubeHomeShelves,
        youtubeHomeSupplementShelves,
        favorites,
        remoteLikedTracks,
        recent,
        selectedYoutubeAccountId,
    ) {
        if (musicCuration.quickPicks.isNotEmpty()) return@remember musicCuration.quickPicks
        val excluded = recent.mapTo(mutableSetOf()) { it.id }
        val matchingShelf = youtubeHomeShelves.firstOrNull { shelf ->
            listOf("quick", "pick", "mix", "recommend").any { shelf.title.contains(it, ignoreCase = true) }
        }
        val direct = matchingShelf?.tracks.orEmpty().filterNot { it.id in excluded }.distinctBy { it.id }
        val candidates = if (youtubeHomeShelves.size > 1) {
            youtubeHomeShelves.drop(1).filterNot { shelf ->
                listOf("recent", "history", "listen again").any { shelf.title.contains(it, ignoreCase = true) }
            }
        } else youtubeHomeShelves
        val fromRecommendations = direct.ifEmpty {
            candidates.flatMap { it.tracks }.filterNot { it.id in excluded }.distinctBy { it.id }
        }.ifEmpty {
            youtubeHomeShelves.flatMap { it.tracks }.filterNot { it.id in excluded }.distinctBy { it.id }
        }.ifEmpty {
            youtubeHomeSupplementShelves.flatMap { it.tracks }.filterNot { it.id in excluded }.distinctBy { it.id }
        }
        if (fromRecommendations.isNotEmpty() || selectedYoutubeAccountId != null) fromRecommendations
        else (favorites + remoteLikedTracks + recent).distinctBy { it.id }
    }
    val serviceMusicShelves = youtubeHomeShelves

    fun open(next: IosMusicFolder) {
        route = route + next
        query = ""
        error = null
    }

    fun youtubeBrowseFolder(item: IosYouTubeMusicBrowseItem) = IosMusicFolder(
        title = item.title,
        kind = "youtube-${item.kind}",
        id = item.id,
        browseId = item.browseId,
        browseParams = item.params,
        thumbnailUrl = item.thumbnailUrl,
    )

    fun openServer(type: String) {
        serverDialog = type
        serverUrl = if (type == "Navidrome") sources.navidromeAddress else sources.webDavAddress
        serverUser = if (type == "Navidrome") sources.navidromeUsername else sources.webDavUsername
        serverPassword = ""
        error = null
    }

    fun persistAccountLibrary() {
        val id = accountStore.selected()?.id ?: return
        IosMediaStorage.writeYouTubeMusicAccountLibrary(
            profile = profile,
            accountId = id,
            likedTracks = remoteLikedTracks,
            playlists = youtubePlaylists,
        )
    }

    fun loadMoreYouTubeHome() {
        val token = youtubeHomeContinuation ?: return
        if (youtubeHomeMoreLoading || selectedYoutubeAccountId == null) return
        val requestRevision = accountRevision
        val requestAccountId = selectedYoutubeAccountId
        youtubeHomeMoreLoading = true
        youtubeHomeError = null
        scope.launch {
            try {
                val next = youtubeMusic.moreHome(token)
                if (requestRevision == accountRevision && accountStore.selected()?.id == requestAccountId) {
                    youtubeHomeShelves = (youtubeHomeShelves + next.shelves).distinctBy { shelf ->
                        shelf.title.lowercase() to (shelf.tracks.map(IosMusicTrack::id) to shelf.browseItems.map { it.kind to it.id })
                    }
                    youtubeHomeContinuation = next.continuation?.takeIf { it != token }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (requestRevision == accountRevision && accountStore.selected()?.id == requestAccountId) {
                    youtubeHomeError = failure.message ?: "Could not load more YouTube Music recommendations."
                }
            } finally {
                if (requestRevision == accountRevision) youtubeHomeMoreLoading = false
            }
        }
    }

    suspend fun optionalTracks(load: suspend () -> List<IosMusicTrack>): List<IosMusicTrack> = try {
        load()
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        emptyList()
    }
    suspend fun optionalFolders(load: suspend () -> List<IosMusicFolder>): List<IosMusicFolder> = try {
        load()
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        emptyList()
    }

    LaunchedEffect(profile) {
        IosMusicShareManager.stopUnlessProfile(profile)
        DownloadsRepository.ensureLoaded()
        IosMusicPlayback.restoreQueue(profile, IosMediaStorage.readMusicShelf(profile, "queue"))
    }
    LaunchedEffect(profile, downloadState.items) {
        DownloadsRepository.ensureLoaded()
        val retainedIds = DownloadsRepository.uiState.value.items.asSequence()
            .filter { it.contentType.equals("music", ignoreCase = true) }
            .map { it.videoId }
            .filter(String::isNotBlank)
            .toSet()
        val pruned = IosMediaStorage.pruneOfflineMusicCollections(profile, retainedIds)
        if (pruned != offlineCollections) offlineCollections = pruned
    }
    LaunchedEffect(IosMusicPlayback.nowPlayingRequested) {
        if (IosMusicPlayback.nowPlayingRequested) {
            showNowPlaying = true
            IosMusicPlayback.consumeNowPlayingRequest()
        }
    }

    LaunchedEffect(profile, accountRevision, accountLibraryRefresh) {
        val requestRevision = accountRevision
        val selectedAccount = accountStore.selected()
        val requestAccountId = selectedAccount?.id
        if (requestAccountId == null) {
            remoteLikedIds = emptySet()
            remoteLikedTracks = emptyList()
            youtubePlaylists = emptyList()
            remoteLikedError = null
            remotePlaylistError = null
            accountLibraryLoading = false
            accountLibraryLastLoadedAt = 0L
            IosMediaStorage.clearYouTubeMusicAccountLibrary(profile)
            return@LaunchedEffect
        }
        val cached = IosMediaStorage.readYouTubeMusicAccountLibrary(profile, requestAccountId)
        if (cached != null) {
            accountLibraryLastLoadedAt = cached.savedAtEpochMs
            remoteLikedTracks = cached.likedTracks
            remoteLikedIds = cached.likedTracks.mapTo(linkedSetOf()) { it.id }
            youtubePlaylists = cached.playlists
        } else {
            remoteLikedIds = emptySet()
            remoteLikedTracks = emptyList()
            youtubePlaylists = emptyList()
        }
        val libraryAge = Clock.System.now().toEpochMilliseconds() - accountLibraryLastLoadedAt
        if (accountLibraryRefresh == lastAccountLibraryRefreshToken && accountLibraryLastLoadedAt > 0L &&
            libraryAge in 0 until 10 * 60_000L
        ) {
            accountLibraryLoading = false
            return@LaunchedEffect
        }

        accountLibraryLoading = true
        remoteLikedError = null
        remotePlaylistError = null
        val (likedResult, playlistsResult) = supervisorScope {
            val liked = async<Result<List<IosMusicTrack>>> {
                try {
                    Result.success(youtubeMusic.likedTracks { firstPage ->
                        if (requestRevision == accountRevision && accountStore.selected()?.id == requestAccountId) {
                            val marked = firstPage.map { it.copy(starred = true) }
                            remoteLikedTracks = marked
                            remoteLikedIds = marked.mapTo(linkedSetOf()) { it.id }
                        }
                    })
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    Result.failure(failure)
                }
            }
            val playlists = async<Result<List<IosYouTubeMusicPlaylist>>> {
                try {
                    Result.success(youtubeMusic.playlists())
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    Result.failure(failure)
                }
            }
            liked.await() to playlists.await()
        }
        lastAccountLibraryRefreshToken = accountLibraryRefresh
        if (requestRevision == accountRevision && accountStore.selected()?.id == requestAccountId) {
            val latestLiked = likedResult.getOrNull()
            val latestPlaylists = playlistsResult.getOrNull()
            if (latestLiked != null) {
                remoteLikedTracks = latestLiked
                remoteLikedIds = latestLiked.mapTo(linkedSetOf()) { it.id }
            } else if (remoteLikedTracks.isEmpty() && cached != null) {
                remoteLikedTracks = cached.likedTracks
                remoteLikedIds = cached.likedTracks.mapTo(linkedSetOf()) { it.id }
            }
            if (latestPlaylists != null) youtubePlaylists = latestPlaylists
            remoteLikedError = likedResult.exceptionOrNull()?.message
            remotePlaylistError = playlistsResult.exceptionOrNull()?.message
            if (latestLiked != null || latestPlaylists != null) {
                IosMediaStorage.writeYouTubeMusicAccountLibrary(
                    profile = profile,
                    accountId = requestAccountId,
                    likedTracks = latestLiked ?: remoteLikedTracks,
                    playlists = latestPlaylists ?: youtubePlaylists,
                    savedAtEpochMs = if (latestLiked != null && latestPlaylists != null) {
                        Clock.System.now().toEpochMilliseconds()
                    } else {
                        cached?.savedAtEpochMs ?: 0L
                    },
                )
            }
            if (latestLiked != null && latestPlaylists != null) {
                accountLibraryLastLoadedAt = Clock.System.now().toEpochMilliseconds()
            } else {
                accountLibraryLastLoadedAt = 0L
            }
        }
        accountLibraryLoading = false
    }

    LaunchedEffect(profile, accountRevision, youtubeHomeRefresh) {
        val requestRevision = accountRevision
        if (accountStore.selected() == null) {
            youtubeHomeShelves = emptyList()
            youtubeHomeSupplementShelves = emptyList()
            youtubeHomeContinuation = null
            youtubeHomeError = null
            youtubeHomeLoading = false
            return@LaunchedEffect
        }
        youtubeHomeShelves = emptyList()
        youtubeHomeContinuation = null
        youtubeHomeLoading = true
        youtubeHomeError = null
        try {
            val home = youtubeMusic.homeFeed()
            if (requestRevision == accountRevision) {
                youtubeHomeShelves = home.shelves
                youtubeHomeContinuation = home.continuation
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (requestRevision == accountRevision) {
                youtubeHomeShelves = emptyList()
                youtubeHomeError = failure.message ?: "Could not load YouTube Music recommendations."
            }
        } finally {
            if (requestRevision == accountRevision) youtubeHomeLoading = false
        }
    }

    LaunchedEffect(profile, accountRevision, selectedYoutubeAccountId, youtubeHomeRefresh) {
        val requestRevision = accountRevision
        val requestAccountId = selectedYoutubeAccountId
        if (requestAccountId == null) {
            youtubeHomeSupplementShelves = emptyList()
            youtubeHomeSupplementsLoading = false
            return@LaunchedEffect
        }
        youtubeHomeSupplementShelves = emptyList()
        youtubeHomeSupplementsLoading = true
        val supplements = mutableListOf<IosYouTubeMusicShelf>()
        try {
            listOf("FEmusic_new_releases", "FEmusic_explore").forEach { browseId ->
                try {
                    supplements += youtubeMusic.homeSupplement(browseId)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Keep the independent Explore shelves best effort; the main Home feed has its own state.
                }
            }
            if (requestRevision == accountRevision && accountStore.selected()?.id == requestAccountId) {
                youtubeHomeSupplementShelves = supplements.distinctBy { shelf ->
                    shelf.title.lowercase() to (shelf.tracks.map(IosMusicTrack::id) to shelf.browseItems.map { it.kind to it.id })
                }
            }
        } finally {
            if (requestRevision == accountRevision) youtubeHomeSupplementsLoading = false
        }
    }

    LaunchedEffect(
        profile, page, selectedYoutubeAccountId, musicCurationRefresh,
        IosMediaStorage.musicStatsRevision, favorites, recent, collections, remoteLikedTracks,
    ) {
        if (page != null) return@LaunchedEffect
        val forceRefresh = musicCurationRefresh != musicCurationLastRefresh
        val now = Clock.System.now().toEpochMilliseconds()
        val requestAccountId = selectedYoutubeAccountId
        val curationFavorites = (favorites + remoteLikedTracks).distinctBy { it.id }
        val curationStats = IosMediaStorage.readMusicPlayStats(profile)
        val curationListens = IosMediaStorage.readMusicListeningTracks(profile)
        val fingerprint = IosMusicCurator.fingerprint(
            curationFavorites,
            recent,
            collections,
            curationStats,
            requestAccountId,
            curationListens,
        )
        if (!forceRefresh && musicCuration.fingerprint == fingerprint &&
            musicCurationLastLoadedAt > 0L && now - musicCurationLastLoadedAt < 30 * 60_000L
        ) return@LaunchedEffect
        val cached = IosMusicCurator.cached(profile)
        if (!forceRefresh && cached != null && cached.fingerprint == fingerprint &&
            !IosMusicCurator.isStale(cached, fingerprint, now)
        ) {
            musicCuration = cached
            musicCurationLastLoadedAt = cached.builtAtMs
            musicCurationLastRefresh = musicCurationRefresh
            return@LaunchedEffect
        }
        musicCurationLoading = true
        musicCurationError = null
        try {
            val result = IosMusicCurator.build(
                favorites = curationFavorites,
                recents = recent,
                playlists = collections,
                stats = curationStats,
                youtube = youtubeMusic.takeIf { requestAccountId != null },
                scope = requestAccountId,
                listeningTracks = curationListens,
            )
            if (page == null && selectedYoutubeAccountId == requestAccountId) {
                musicCuration = result
                musicCurationLastLoadedAt = Clock.System.now().toEpochMilliseconds()
                musicCurationLastRefresh = musicCurationRefresh
                IosMusicCurator.saveCache(profile, result)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (selectedYoutubeAccountId == requestAccountId) {
                musicCurationError = failure.message ?: "Could not build music recommendations."
            }
        } finally {
            musicCurationLoading = false
        }
    }

    LaunchedEffect(profile, page, revision, collections, offlineCollectionsForListing, accountRevision, youtubeResults, youtubeSearchFolders, tracks, favorites, recent, savedAlbums, followedArtists, downloadedRowsForListing, rootDownloadedCount, queueForListing, rootQueueCount, remoteLikedTracks, remoteLikedError, youtubePlaylists, remotePlaylistError) {
        val requestGeneration = ++musicLoadGeneration
        busy = true
        error = null
        try {
            val nextListing = when (page?.kind) {
                null -> IosMusicListing(folders = buildList {
                    add(IosMusicFolder("Music Library", "library"))
                    add(IosMusicFolder("Local Music", "local"))
                    add(IosMusicFolder("On this device", "device"))
                    add(IosMusicFolder("Favorites", "favorites"))
                    add(IosMusicFolder("Recently played", "history"))
                    add(IosMusicFolder("Discover", "discover"))
                    if ((rootDownloadedCount ?: 0) > 0) add(IosMusicFolder(downloadedSongsTitle, "music-downloads"))
                    offlineCollectionsForListing.forEach { add(IosMusicFolder(it.title, "offline-collection", it.id)) }
                    if (accountStore.selected() != null) {
                        add(IosMusicFolder("Explore", "youtube-explore"))
                        add(IosMusicFolder("New releases", "youtube-releases"))
                        add(IosMusicFolder("Charts", "youtube-charts"))
                        add(IosMusicFolder("YouTube Music home", "youtube-home"))
                        add(IosMusicFolder("YouTube Music liked music", "youtube-liked"))
                        add(IosMusicFolder("YouTube Music library songs", "youtube-library-songs"))
                        add(IosMusicFolder("YouTube Music playlists", "youtube-playlists"))
                        add(IosMusicFolder("YouTube Music history", "youtube-history"))
                    }
                    collections.keys.sorted().forEach { add(IosMusicFolder(it, "collection", it)) }
                    if ((rootQueueCount ?: 0) > 0) add(IosMusicFolder("Queue · $rootQueueCount", "queue"))
                    if (sources.hasNavidrome) add(IosMusicFolder("Navidrome", "server", "0"))
                    if (sources.hasWebDav) add(IosMusicFolder("WebDAV", "dav"))
                })
                "device" -> IosMusicListing(tracks = tracks)
                "local" -> {
                    val serverFavorites = if (sources.hasNavidrome) optionalTracks { sources.starredTracks() } else emptyList()
                    IosMusicListing(
                        folders = buildList {
                            add(IosMusicFolder("On this device", "device"))
                            if (downloadedRowsForListing.isNotEmpty()) add(IosMusicFolder(downloadedSongsTitle, "music-downloads"))
                            offlineCollectionsForListing.forEach { add(IosMusicFolder(it.title, "offline-collection", it.id)) }
                            if (collections.isNotEmpty()) add(IosMusicFolder("Playlists and collections", "library-playlists"))
                            if (sources.hasNavidrome) add(IosMusicFolder("Navidrome", "server", "0"))
                            if (sources.hasWebDav) add(IosMusicFolder("WebDAV", "dav"))
                        },
                        tracks = (tracks + downloadedRowsForListing + serverFavorites).distinctBy { it.id },
                    )
                }
                "library" -> {
                    val accountLibrary = if (accountStore.selected() != null) remoteLikedTracks else emptyList()
                    val accountLikes = if (accountStore.selected() != null) remoteLikedTracks else emptyList()
                    val serverFavorites = if (sources.hasNavidrome) optionalTracks { sources.starredTracks() } else emptyList()
                    val allLibraryTracks = (
                        tracks + favorites + recent + downloadedRowsForListing + accountLibrary + accountLikes + serverFavorites
                    ).distinctBy { it.id }
                    libraryTracks = allLibraryTracks
                    val albumFolders = allLibraryTracks.mapNotNull { track ->
                        track.albumName?.takeIf(String::isNotBlank)?.let { IosMusicFolder(it, "library-album", it) }
                    }
                    val artistFolders = allLibraryTracks.map { it.artist.trim() }
                        .filter(String::isNotBlank).distinct()
                        .map { IosMusicFolder(it, "library-artist", it) }
                    val playlistFolders = collections.keys.sorted().mapTo(mutableListOf()) {
                        IosMusicFolder(it, "collection", it)
                    }
                    playlistFolders += offlineCollectionsForListing.map {
                        IosMusicFolder(it.title, "offline-collection", it.id)
                    }
                    if (sources.hasNavidrome) playlistFolders += optionalFolders {
                        sources.playlists().map { IosMusicFolder(it.title, "playlist", it.id) }
                    }
                    if (accountStore.selected() != null) playlistFolders += youtubePlaylists.map {
                        IosMusicFolder(it.title, "youtube-playlist", it.id, it.browseId, it.params)
                    }
                    IosMusicListing(
                        folders = (playlistFolders + albumFolders + artistFolders +
                            savedAlbums.mapNotNull { track ->
                                track.albumName?.takeIf(String::isNotBlank)?.let { IosMusicFolder(it, "library-album", it) }
                            } + followedArtists.map { IosMusicFolder(it.artist, "library-artist", it.artist) })
                            .distinctBy { "${it.kind}:${it.id}" }
                            .sortedBy { it.title.lowercase() },
                        tracks = allLibraryTracks,
                    )
                }
                "library-albums" -> IosMusicListing(
                    folders = libraryTracks.mapNotNull { track ->
                        track.albumName?.takeIf(String::isNotBlank)?.let { album -> IosMusicFolder(album, "library-album", album) }
                    }.distinctBy { it.id }.sortedBy { it.title.lowercase() },
                )
                "library-artists" -> IosMusicListing(
                    folders = libraryTracks.map { it.artist.trim() }
                        .filter(String::isNotBlank).distinct().sortedBy { it.lowercase() }
                        .map { IosMusicFolder(it, "library-artist", it) },
                )
                "library-saved-albums" -> IosMusicListing(folders = savedAlbums.mapNotNull { track ->
                    track.albumName?.takeIf(String::isNotBlank)?.let { IosMusicFolder(it, "library-album", it) }
                })
                "library-followed-artists" -> IosMusicListing(folders = followedArtists.map { track ->
                    IosMusicFolder(track.artist, "library-artist", track.artist)
                })
                "library-album" -> IosMusicListing(tracks = libraryTracks.filter { it.albumName == page.id })
                "library-artist" -> IosMusicListing(tracks = libraryTracks.filter { it.artist.equals(page.id, true) })
                "library-playlists" -> IosMusicListing(folders = buildList {
                    collections.keys.sorted().forEach { add(IosMusicFolder(it, "collection", it)) }
                    offlineCollectionsForListing.forEach { add(IosMusicFolder(it.title, "offline-collection", it.id)) }
                    if (sources.hasNavidrome) sources.playlists().forEach { add(IosMusicFolder(it.title, "playlist", it.id)) }
                    if (accountStore.selected() != null) youtubePlaylists.forEach {
                        add(IosMusicFolder(it.title, "youtube-playlist", it.id, it.browseId, it.params))
                    }
                })
                "favorites" -> {
                    val serverRows = if (sources.hasNavidrome) optionalTracks { sources.starredTracks() } else emptyList()
                    val accountRows = if (selectedYoutubeAccount != null) remoteLikedTracks else emptyList()
                    IosMusicListing(tracks = (favorites + serverRows + accountRows).distinctBy { it.id })
                }
                "history" -> IosMusicListing(tracks = recent)
                "music-downloads" -> IosMusicListing(tracks = downloadedRowsForListing)
                "offline-collection" -> {
                    val videoIds = offlineCollectionsForListing.firstOrNull { it.id == page.id }?.videoIds.orEmpty().toSet()
                    IosMusicListing(tracks = downloadedRowsForListing.filter { track ->
                        val storedId = when {
                            track.uri.startsWith("youtube:") -> track.uri.removePrefix("youtube:")
                            track.uri.startsWith("download:") -> track.uri.removePrefix("download:")
                            else -> track.downloadIdentity()
                        }
                        storedId in videoIds || track.id in videoIds
                    })
                }
                "youtube-search" -> IosMusicListing(folders = youtubeSearchFolders, tracks = youtubeResults)
                "youtube-home" -> IosMusicListing(tracks = youtubeMusic.home())
                "discover" -> {
                    val discoverFavorites = (favorites + remoteLikedTracks).distinctBy { it.id }
                    val discoverStats = IosMediaStorage.readMusicPlayStats(profile)
                    val discoverListens = IosMediaStorage.readMusicListeningTracks(profile)
                    val discoverScope = accountStore.selected()?.id
                    val fingerprint = IosMusicCurator.fingerprint(
                        discoverFavorites, recent, collections, discoverStats, discoverScope, discoverListens,
                    )
                    val cached = IosMusicCurator.cached(profile)?.takeIf {
                        it.fingerprint == fingerprint && !IosMusicCurator.isStale(it, fingerprint, Clock.System.now().toEpochMilliseconds())
                    }
                    val curation = cached ?: IosMusicCurator.build(
                        favorites = discoverFavorites,
                        recents = recent,
                        playlists = collections,
                        stats = discoverStats,
                        youtube = youtubeMusic.takeIf { discoverScope != null },
                        scope = discoverScope,
                        listeningTracks = discoverListens,
                    ).also { IosMusicCurator.saveCache(profile, it) }
                    if (requestGeneration == musicLoadGeneration) {
                        musicCuration = curation
                        musicCurationLastLoadedAt = Clock.System.now().toEpochMilliseconds()
                        musicCurationLastRefresh = musicCurationRefresh
                    }
                    IosMusicListing(shelves = curation.shelves())
                }
                "youtube-explore" -> {
                    val moodSections = youtubeMusic.moodAndGenres()
                    IosMusicListing(folders = buildList {
                        add(IosMusicFolder("New releases", "youtube-releases"))
                        add(IosMusicFolder("Charts", "youtube-charts"))
                        moodSections.forEach { section ->
                            section.items.forEach { mood ->
                                add(
                                    IosMusicFolder(
                                        title = "${section.title} · ${mood.title}",
                                        kind = "youtube-mood",
                                        id = mood.browseId,
                                        browseId = mood.browseId,
                                        browseParams = mood.params,
                                        thumbnailUrl = mood.thumbnailUrl,
                                    ),
                                )
                            }
                        }
                    })
                }
                "youtube-mood" -> IosMusicListing(
                    shelves = youtubeMusic.moodGenreShelves(page.browseId ?: page.id, page.browseParams),
                )
                "youtube-releases" -> IosMusicListing(shelves = youtubeMusic.newReleases())
                "youtube-charts" -> IosMusicListing(shelves = youtubeMusic.charts())
                "youtube-liked", "youtube-library-songs" -> IosMusicListing(tracks = remoteLikedTracks)
                "youtube-playlists" -> {
                    IosMusicListing(folders = youtubePlaylists.map {
                        IosMusicFolder(it.title, "youtube-playlist", it.id, it.browseId, it.params)
                    })
                }
                "youtube-history" -> IosMusicListing(tracks = youtubeMusic.history())
                "youtube-playlist" -> IosMusicListing(
                    tracks = youtubeMusic.playlistTracks(page.id, page.browseId, page.browseParams),
                )
                "youtube-album" -> IosMusicListing(tracks = youtubeMusic.albumTracks(page.id))
                "youtube-artist" -> IosMusicListing(tracks = youtubeMusic.artistTracks(page.id))
                "collection" -> IosMusicListing(tracks = collections[page.id].orEmpty())
                "queue" -> IosMusicListing(tracks = queueForListing)
                "server" -> {
                    val offset = page.id.toIntOrNull() ?: 0
                    val albums = sources.albums(offset)
                    IosMusicListing(folders = buildList {
                        if (offset == 0) add(IosMusicFolder("Server playlists", "playlists"))
                        albums.forEach { add(IosMusicFolder("${it.title} · ${it.artist}", "album", it.id)) }
                        if (albums.size == 60) add(IosMusicFolder("More albums", "server", (offset + 60).toString()))
                    })
                }
                "playlists" -> IosMusicListing(folders = sources.playlists().map { IosMusicFolder(it.title, "playlist", it.id) })
                "album" -> IosMusicListing(tracks = sources.albumTracks(page.id))
                "playlist" -> IosMusicListing(tracks = sources.playlistTracks(page.id))
                "dav" -> sources.browseWebDav(page.id)
                else -> IosMusicListing()
            }
            if (requestGeneration == musicLoadGeneration) listing = nextListing
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (requestGeneration == musicLoadGeneration) {
                error = failure.message ?: "Could not load this music source."
                listing = IosMusicListing()
            }
        } finally {
            if (requestGeneration == musicLoadGeneration) busy = false
        }
    }

    LaunchedEffect(page?.kind, page?.id, downloadedMusic, downloadedSongsTitle) {
        when (page?.kind) {
            "music-downloads" -> listing = IosMusicListing(tracks = downloadedMusic)
            null -> {
                val folders = listing.folders.filterNot { it.kind == "music-downloads" }.toMutableList()
                if (downloadedMusic.isNotEmpty()) folders.add(IosMusicFolder(downloadedSongsTitle, "music-downloads"))
                if (folders != listing.folders) listing = listing.copy(folders = folders)
            }
        }
    }

    val importAudio = rememberIosMusicImporter { result ->
        result.fold(
            onSuccess = { track ->
                tracks = (listOf(track) + tracks.filterNot { it.id == track.id }).take(500)
                IosMediaStorage.writeMusic(profile, tracks)
                error = null
                revision++
            },
            onFailure = { error = it.message ?: "Could not import the audio file." },
        )
    }

    val current = IosMusicPlayback.current
    val playback = IosMusicPlayback.state
    fun runPlaybackAction(action: suspend () -> Unit) {
        scope.launch {
            try {
                action()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                playback.error = failure.message ?: "Music playback could not be updated."
            }
        }
    }
    fun playTrack(rows: List<IosMusicTrack>, index: Int) {
        if (index !in rows.indices) return
        scope.launch {
            try {
                IosMusicPlayback.play(profile, rows, index, sources)
                showNowPlaying = true
                recent = IosMediaStorage.readMusicShelf(profile, "history")
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: "Could not play this track."
            }
        }
    }

    fun downloadMusicTracks(displayRows: List<IosMusicTrack>) {
        if (preparingDownloads || busy) return
        val requestRevision = accountRevision
        val collectionPage = page
        preparingDownloads = true
        downloadStatus = null
        error = null
        scope.launch {
            var queued = 0
            var alreadyAvailable = 0
            var unavailable = 0
            var downloadFailure: String? = null
            val queuedTrackIds = mutableListOf<String>()
            val offlineCollectionPage = collectionPage?.takeIf {
                it.kind in setOf("playlist", "album", "collection", "library-album", "youtube-playlist", "youtube-album")
            }
            val offlineCollectionId = offlineCollectionPage?.let { "${it.kind}:${it.id}" }
            val offlineCollectionDirectory = offlineCollectionPage?.let { collection ->
                IosMediaStorage.offlineMusicCollectionDirectory(profile, offlineCollectionId.orEmpty(), collection.title)
            }
            try {
                DownloadsRepository.ensureLoaded()
                val rows = when (collectionPage?.kind) {
                    "playlist" -> sources.playlistTracks(collectionPage.id)
                    "album" -> sources.albumTracks(collectionPage.id)
                    "youtube-playlist" -> youtubeMusic.playlistTracksForDownload(
                        collectionPage.id,
                        collectionPage.browseId,
                        collectionPage.browseParams,
                    )
                    "youtube-album" -> youtubeMusic.albumTracks(collectionPage.id)
                    "youtube-artist" -> youtubeMusic.artistTracks(collectionPage.id)
                    else -> displayRows
                }
                val downloadable = rows.asSequence()
                    .filterNot { it.uri.startsWith("file:") || it.uri.startsWith("download:") }
                    .distinctBy(IosMusicTrack::downloadIdentity)
                    .toList()
                check(downloadable.isNotEmpty()) {
                    "These tracks are already on this device or have no supported offline source."
                }
                for (track in downloadable) {
                    currentCoroutineContext().ensureActive()
                    if (requestRevision != accountRevision) return@launch
                    val videoId = track.downloadIdentity()
                    val existing = DownloadsRepository.uiState.value.items.firstOrNull {
                        it.contentType.equals("music", ignoreCase = true) && it.videoId == videoId
                    }
                    if (existing != null && existing.status != DownloadStatus.Failed) {
                        alreadyAvailable++
                        queuedTrackIds += videoId
                        continue
                    }
                    var sourceClient: String? = null
                    val stream = try {
                        when {
                            track.uri.startsWith("youtube:") -> {
                                val youtubeId = track.uri.removePrefix("youtube:")
                                val audio = TrailerPlaybackResolver.resolveAudioDownloadOptionFromYouTubeUrl(
                                    "https://www.youtube.com/watch?v=$youtubeId",
                                    maxAudioBitrateKbps = IosMediaStorage.readIntPreference(
                                        profile,
                                        "music",
                                        "download_quality_kbps",
                                        320,
                                    ).coerceIn(96, 320),
                                ) ?: error("YouTube did not return a downloadable audio stream.")
                                require(audio.fileExtension == "m4a") { "This YouTube audio format cannot be saved on iOS." }
                                sourceClient = audio.client
                                StreamItem(
                                    name = track.artist,
                                    description = track.albumName,
                                    url = audio.url,
                                    addonName = "YouTube Music",
                                    addonId = "youtube-music",
                                    behaviorHints = StreamBehaviorHints(filename = "$youtubeId.m4a"),
                                )
                            }
                            track.uri.startsWith("navidrome:") -> {
                                val extension = track.fileExtension ?: error("Navidrome did not provide this track's file format.")
                                StreamItem(
                                    name = track.artist, description = track.albumName, url = sources.streamUrl(track),
                                    addonName = track.sourceName ?: "Navidrome", addonId = "navidrome",
                                    behaviorHints = StreamBehaviorHints(filename = "$videoId.$extension"),
                                )
                            }
                            track.uri.startsWith("webdav:") -> {
                                val extension = track.fileExtension ?: error("WebDAV did not provide this track's file format.")
                                val target = track.uri.removePrefix("webdav:")
                                val headers = sources.webDavHeaders(target)
                                StreamItem(
                                    name = track.artist, description = track.albumName, url = target,
                                    addonName = track.sourceName ?: "WebDAV", addonId = "webdav",
                                    behaviorHints = StreamBehaviorHints(
                                        filename = "$videoId.$extension",
                                        proxyHeaders = headers.takeIf { it.isNotEmpty() }?.let(::StreamProxyHeaders),
                                    ),
                                )
                            }
                            track.uri.startsWith("addon:") -> {
                                val resolved = sources.addonStream(track)
                                val extension = resolved.fileExtension ?: error("This Music add-on stream has no downloadable audio file format.")
                                StreamItem(
                                    name = track.artist, description = track.albumName, url = resolved.url,
                                    addonName = resolved.sourceName, addonId = "ios-music-addon",
                                    behaviorHints = StreamBehaviorHints(filename = "$videoId.$extension"),
                                )
                            }
                            track.uri.startsWith("https://", true) || track.uri.startsWith("http://", true) -> {
                                val extension = track.fileExtension ?: track.uri.musicFileExtension()
                                    ?: error("This audio URL does not include a supported file extension.")
                                StreamItem(
                                    name = track.artist, description = track.albumName, url = track.uri,
                                    addonName = track.sourceName ?: "Music URL", addonId = "ios-music-url",
                                    behaviorHints = StreamBehaviorHints(filename = "$videoId.$extension"),
                                )
                            }
                            else -> error("This Music source cannot be downloaded on iOS.")
                        }
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        unavailable++
                        if (downloadFailure == null) downloadFailure = failure.message
                        continue
                    }
                    when (DownloadsRepository.enqueueFromStream(
                        contentType = "music",
                        videoId = videoId,
                        parentMetaId = "music:$videoId",
                        parentMetaType = "music",
                        title = track.title,
                        logo = track.thumbnailUrl.takeIf(String::isNotBlank),
                        poster = track.thumbnailUrl.takeIf(String::isNotBlank),
                        background = null,
                        seasonNumber = null,
                        episodeNumber = null,
                        episodeTitle = null,
                        episodeThumbnail = null,
                        stream = stream,
                        sourceClient = sourceClient,
                        musicMaxAudioBitrateKbps = IosMediaStorage.readIntPreference(
                            profile,
                            "music",
                            "download_quality_kbps",
                            320,
                        ).coerceIn(96, 320),
                        musicCollectionDirectory = offlineCollectionDirectory,
                    )) {
                        DownloadEnqueueResult.Started, DownloadEnqueueResult.Replaced -> {
                            queued++
                            queuedTrackIds += videoId
                        }
                        else -> {
                            unavailable++
                            if (downloadFailure == null) downloadFailure = "A track's stream format is not supported for offline download."
                        }
                    }
                }
                if (requestRevision == accountRevision) {
                    downloadStatus = unavailable == 0 && (queued > 0 || alreadyAvailable > 0)
                    if (unavailable > 0) error = downloadFailure ?: "$unavailable track(s) could not be queued for download."
                    if (offlineCollectionPage != null && offlineCollectionId != null && queuedTrackIds.isNotEmpty()) {
                        IosMediaStorage.addOfflineMusicCollection(
                            profile,
                            IosOfflineMusicCollection(
                                id = offlineCollectionId,
                                title = offlineCollectionPage.title,
                                album = offlineCollectionPage.kind in setOf("album", "library-album", "youtube-album"),
                                videoIds = queuedTrackIds.distinct(),
                                directory = offlineCollectionDirectory.orEmpty(),
                            ),
                        )
                        offlineCollections = IosMediaStorage.readOfflineMusicCollections(profile)
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (requestRevision == accountRevision) {
                    downloadStatus = false
                    error = failure.message ?: "Music downloads could not be prepared."
                }
            } finally {
                preparingDownloads = false
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (page != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { route = route.dropLast(1); query = ""; error = null }) { Text("‹ Back") }
                Text(page.title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (page.kind == "local") TextButton(onClick = { showMusicShare = true }) { Text("Share") }
                if (page.kind in setOf("library", "library-playlists", "favorites", "youtube-liked", "youtube-library-songs", "youtube-playlists") && selectedYoutubeAccount != null) {
                    TextButton(
                        enabled = !accountLibraryLoading,
                        onClick = { error = null; accountLibraryRefresh++; revision++ },
                    ) { Text(if (accountLibraryLoading) "Updating…" else "Refresh") }
                }
                if (page.kind == "library") Box {
                    TextButton(onClick = { showLibrarySortMenu = true }) { Text("Sort") }
                    DropdownMenu(expanded = showLibrarySortMenu, onDismissRequest = { showLibrarySortMenu = false }) {
                        listOf("recent", "added", "az", "played").forEach { sort ->
                            DropdownMenuItem(
                                text = { Text("${if (librarySort == sort) "✓ " else ""}${when (sort) {
                                    "recent" -> "Recently played"
                                    "added" -> "Recently added"
                                    "played" -> "Most played"
                                    else -> "A–Z"
                                }}") },
                                onClick = {
                                    librarySort = sort
                                    IosMediaStorage.writeStringPreference(profile, "music", "library_sort", sort)
                                    showLibrarySortMenu = false
                                },
                            )
                        }
                    }
                }
                if (page.kind == "library" && libraryKind != "songs") TextButton(onClick = {
                    val next = !libraryGrid
                    libraryGrid = next
                    IosMediaStorage.writeBoolPreference(profile, "music", "library_grid", next)
                }) { Text(if (libraryGrid) "List" else "Grid") }
                if (page.kind == "library-album") {
                    val albumTracks = libraryTracks.filter { it.albumName == page.id }
                    val isSaved = savedAlbums.any { it.albumName == page.id }
                    TextButton(onClick = {
                        savedAlbums = if (isSaved) savedAlbums.filterNot { it.albumName == page.id }
                        else {
                            val representative = albumTracks.firstOrNull()?.copy(
                                id = "saved-album:${page.id}",
                                title = page.id,
                                uri = "album:${page.id}",
                            ) ?: IosMusicTrack("saved-album:${page.id}", page.id, "album:${page.id}", albumName = page.id)
                            listOf(representative) + savedAlbums.filterNot { it.albumName == page.id }
                        }
                        IosMediaStorage.writeMusicShelf(profile, "saved-albums", savedAlbums)
                        revision++
                    }) { Text(if (isSaved) "Remove saved" else "Save album") }
                }
                if (page.kind == "library-artist") {
                    val isFollowed = followedArtists.any { it.artist.equals(page.id, true) }
                    TextButton(onClick = {
                        followedArtists = if (isFollowed) followedArtists.filterNot { it.artist.equals(page.id, true) }
                        else listOf(IosMusicTrack("followed-artist:${page.id}", page.id, "artist:${page.id}", artist = page.id)) +
                            followedArtists.filterNot { it.artist.equals(page.id, true) }
                        IosMediaStorage.writeMusicShelf(profile, "followed-artists", followedArtists)
                        revision++
                    }) { Text(if (isFollowed) "Following" else "Follow") }
                }
                if (page.kind in setOf("playlist", "album", "youtube-playlist", "youtube-album", "youtube-artist", "youtube-home", "youtube-liked", "youtube-library-songs", "youtube-history", "favorites", "history", "collection", "queue", "library-album")) {
                    TextButton(
                        enabled = listing.tracks.isNotEmpty() && !preparingDownloads && !busy,
                        onClick = { downloadMusicTracks(listing.tracks) },
                    ) {
                        Text(
                            if (preparingDownloads) stringResource(Res.string.touch_music_ui_preparing)
                            else stringResource(Res.string.music_dl_all),
                        )
                    }
                }
                if (page.kind == "queue" && IosMusicPlayback.queue.isNotEmpty()) {
                    TextButton(onClick = { saving = true; saveName = "" }) { Text("Save queue") }
                }
                if (page.kind == "collection") {
                    TextButton(onClick = {
                        collections = collections - page.id
                        IosMediaStorage.writeCollections(profile, collections)
                        route = route.dropLast(1)
                        revision++
                    }) { Text("Delete") }
                }
                if (page.kind == "offline-collection") {
                    TextButton(onClick = {
                        IosMediaStorage.removeOfflineMusicCollection(profile, page.id)
                        offlineCollections = IosMediaStorage.readOfflineMusicCollections(profile)
                        route = route.dropLast(1)
                    }) { Text("Remove folder") }
                }
                if (page.kind == "playlist") {
                    TextButton(onClick = {
                        scope.launch {
                            try {
                                sources.deletePlaylist(page.id)
                                route = route.dropLast(1)
                                revision++
                            } catch (failure: Exception) {
                                error = failure.message ?: "Could not delete this playlist."
                            }
                        }
                    }) { Text("Delete") }
                }
                if (page.kind == "youtube-playlist") {
                    TextButton(onClick = {
                        val requestRevision = accountRevision
                        val playlistId = page.id
                        scope.launch {
                            try {
                                youtubeMusic.deletePlaylist(playlistId)
                                if (requestRevision != accountRevision) return@launch
                                youtubePlaylists = youtubePlaylists.filterNot { it.id == playlistId.removePrefix("VL") }
                                persistAccountLibrary()
                                route = route.dropLast(1)
                                revision++
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                if (requestRevision == accountRevision) {
                                    error = failure.message ?: "Could not delete this YouTube Music playlist."
                                }
                            }
                        }
                    }) { Text("Delete") }
                }
            }
        } else {
            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = importAudio) { Text("Add from Files") }
                TextButton(onClick = { open(IosMusicFolder("Music Library", "library")) }) { Text("Library") }
                TextButton(onClick = { open(IosMusicFolder("Local Music", "local")) }) { Text("Local") }
                TextButton(onClick = { showEditHome = true }) { Text("Edit Home") }
                TextButton(onClick = { showAccounts = true }) {
                    Text(accountStore.selected()?.name ?: "YouTube Music account")
                }
                TextButton(onClick = { openServer("Navidrome") }) { Text("Navidrome") }
                TextButton(onClick = { openServer("WebDAV") }) { Text("WebDAV") }
                TextButton(onClick = { showMusicParty = true }) { Text("Party") }
                TextButton(onClick = { showMusicSettings = true }) { Text("Settings") }
                TextButton(onClick = {
                    revision++
                    youtubeHomeRefresh++
                    if (selectedYoutubeAccount != null) accountLibraryRefresh++
                }) { Text("Refresh") }
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf("Songs", "Videos", "Albums", "Artists", "Playlists").forEach { filter ->
                    FilterChip(
                        selected = youtubeSearchFilter == filter,
                        onClick = { youtubeSearchFilter = filter },
                        label = { Text(filter) },
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    youtubeQuery,
                    { youtubeQuery = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text("Search YouTube Music") },
                )
                Button(enabled = youtubeQuery.isNotBlank() && !busy, onClick = {
                    val requestRevision = accountRevision
                    val searchText = youtubeQuery.trim()
                    error = null
                    busy = true
                    scope.launch {
                        try {
                            val matches = mutableListOf<IosMusicTrack>()
                            var browseItems = emptyList<IosYouTubeMusicBrowseItem>()
                            val sourceErrors = mutableListOf<String>()
                            if (youtubeSearchFilter in setOf("Songs", "Videos")) {
                                matches += tracks.filter {
                                    it.title.contains(searchText, true) || it.artist.contains(searchText, true) ||
                                        it.albumName.orEmpty().contains(searchText, true)
                                }
                            }
                            if (sources.hasNavidrome && youtubeSearchFilter in setOf("Songs", "Videos")) {
                                try {
                                    matches += sources.search(searchText)
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    sourceErrors += failure.message ?: "Navidrome search failed."
                                }
                            }
                            if (accountStore.selected() != null) {
                                try {
                                    val results = youtubeMusic.searchResults(searchText, youtubeSearchFilter)
                                    matches += results.tracks
                                    browseItems = results.browseItems
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    sourceErrors += failure.message ?: "YouTube Music search failed."
                                }
                            }
                            if (youtubeSearchFilter == "Songs") {
                                val addonResults = sources.searchAddons(searchText)
                                matches += addonResults.tracks
                                sourceErrors += addonResults.errors
                            }
                            check(matches.isNotEmpty() || browseItems.isNotEmpty()) {
                                sourceErrors.joinToString(" ").ifBlank { "Connect a music source or sign in to search its catalogue." }
                            }
                            if (requestRevision == accountRevision) {
                                youtubeResults = matches.distinctBy { it.id }.let { rows ->
                                    if (IosMediaStorage.readBoolPreference(profile, "music", "prefer_addon_sources", false)) {
                                        rows.sortedBy { !it.uri.startsWith("addon:") }
                                    } else rows
                                }
                                youtubeSearchFolders = browseItems.map(::youtubeBrowseFolder)
                                route = route + IosMusicFolder("Music results", "youtube-search")
                                query = ""
                                if (sourceErrors.isNotEmpty()) error = sourceErrors.joinToString(" ")
                            }
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            if (requestRevision == accountRevision) error = failure.message ?: "Music search failed."
                        } finally {
                            if (requestRevision == accountRevision) busy = false
                        }
                    }
                }) { Text("Search") }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(url, { url = it }, modifier = Modifier.weight(1f), singleLine = true, label = { Text("HTTPS audio URL") })
                OutlinedTextField(title, { title = it }, modifier = Modifier.weight(1f), singleLine = true, label = { Text("Title") })
                Button(enabled = url.startsWith("https://", true) && title.isNotBlank(), onClick = {
                    val track = IosMusicTrack(
                        "url:${Random.nextLong()}", title.trim(), url.trim(),
                        sourceName = "Direct audio URL",
                        fileExtension = url.trim().musicFileExtension(),
                    )
                    tracks = listOf(track) + tracks
                    IosMediaStorage.writeMusic(profile, tracks)
                    url = ""
                    title = ""
                    revision++
                }) { Text("Add") }
            }
        }
        if (current != null) {
            Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text("${current.title} · ${current.artist}", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                    if (playback.snapshot.durationMs > 0L) {
                        val duration = playback.snapshot.durationMs
                        Slider(
                            value = scrub ?: (playback.snapshot.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f),
                            onValueChange = { scrub = it },
                            onValueChangeFinished = {
                                scrub?.let { playback.seekTo((duration * it).toLong()) }
                                scrub = null
                            },
                        )
                        Text("${musicClock(scrub?.let { (duration * it).toLong() } ?: playback.snapshot.positionMs)} / ${musicClock(duration)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { showNowPlaying = true }) { Text("Now Playing") }
                        TextButton(onClick = { runPlaybackAction { IosMusicPlayback.previous(sources) } }) { Text("Previous") }
                        TextButton(onClick = { IosMusicPlayback.toggle() }) { Text(if (playback.snapshot.isPlaying) "Pause" else "Play") }
                        TextButton(onClick = { runPlaybackAction { IosMusicPlayback.next(sources) } }) { Text("Next") }
                        TextButton(onClick = { IosMusicPlayback.shuffle = !IosMusicPlayback.shuffle }) { Text(if (IosMusicPlayback.shuffle) "Shuffle on" else "Shuffle") }
                        TextButton(onClick = { IosMusicPlayback.repeatMode = (IosMusicPlayback.repeatMode + 1) % 3 }) {
                            Text(listOf("Repeat off", "Repeat all", "Repeat one")[IosMusicPlayback.repeatMode])
                        }
                        TextButton(onClick = {
                            IosMusicPlayback.stop(preserveSavedQueue = true)
                            IosMusicPlayback.restoreQueue(profile, IosMediaStorage.readMusicShelf(profile, "queue"))
                        }) { Text("Stop") }
                    }
                    playback.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 6.dp)) }
        if (page?.kind in setOf("library", "favorites", "youtube-liked", "youtube-library-songs") && !remoteLikedError.isNullOrBlank()) {
            Text(remoteLikedError.orEmpty(), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 6.dp))
        }
        if (page?.kind in setOf("library", "library-playlists", "youtube-playlists") && !remotePlaylistError.isNullOrBlank()) {
            Text(remotePlaylistError.orEmpty(), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 6.dp))
        }
        if (accountLibraryLoading && page?.kind in setOf(
                "library", "library-playlists", "favorites", "youtube-liked", "youtube-library-songs", "youtube-playlists",
            )
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Text("Updating YouTube Music library…", style = MaterialTheme.typography.bodySmall)
            }
        }
        downloadStatus?.let { succeeded ->
            Text(
                stringResource(if (succeeded) Res.string.music_dl_collection_queued else Res.string.music_dl_collection_error),
                color = if (succeeded) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }
        if (collectionHasDownloadProgress && collectionDownloadTotal > 0) {
            LinearProgressIndicator(
                progress = { collectionDownloadProgress },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            )
            val progressText = when {
                collectionDownloadedCount == collectionDownloadTotal -> "Downloaded all $collectionDownloadTotal tracks."
                collectionFailedCount > 0 -> "$collectionDownloadedCount of $collectionDownloadTotal tracks downloaded · $collectionFailedCount failed. Tap Download all to retry."
                collectionPausedCount > 0 -> "Paused · ${collectionDownloadedCount} of $collectionDownloadTotal tracks downloaded."
                else -> "Downloading ${(collectionDownloadProgress * 100).toInt()}% · $collectionDownloadedCount of $collectionDownloadTotal tracks complete."
            }
            Text(progressText, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        }
        if (page != null && listing.tracks.isNotEmpty()) {
            OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Filter tracks") })
        }
        if (busy) CircularProgressIndicator(Modifier.padding(10.dp))
        if (!busy && listing.folders.isEmpty() && listing.tracks.isEmpty() && listing.shelves.isEmpty() && error == null) {
            Text(if (page == null) "Add music from Files or connect a music server." else "This list is empty.", modifier = Modifier.padding(16.dp))
        }
        val musicStatsRevision = IosMediaStorage.musicStatsRevision
        val downloadedIds = downloadedMusic.mapTo(hashSetOf()) { it.id }
        fun folderTracks(folder: IosMusicFolder): List<IosMusicTrack> = when (folder.kind) {
            "library-album" -> libraryTracks.filter { it.albumName.equals(folder.id, true) }
            "library-artist" -> libraryTracks.filter { it.artist.equals(folder.id, true) }
            "collection" -> collections[folder.id].orEmpty()
            "offline-collection" -> {
                val ids = offlineCollections.firstOrNull { it.id == folder.id }?.videoIds.orEmpty().toSet()
                downloadedMusic.filter { track ->
                    val storedId = when {
                        track.uri.startsWith("youtube:") -> track.uri.removePrefix("youtube:")
                        track.uri.startsWith("download:") -> track.uri.removePrefix("download:")
                        else -> track.downloadIdentity()
                    }
                    storedId in ids || track.id in ids
                }
            }
            else -> emptyList()
        }
        fun folderVisibleForLibrary(folder: IosMusicFolder): Boolean {
            val matchesKind = when (libraryKind) {
                "playlists" -> folder.kind in setOf("collection", "offline-collection", "playlist", "youtube-playlist")
                "albums" -> folder.kind == "library-album"
                "artists" -> folder.kind == "library-artist"
                "songs" -> false
                else -> true
            }
            if (!matchesKind) return false
            return when (librarySub) {
                "youtube" -> folder.kind == "youtube-playlist" || folderTracks(folder).any { it.uri.startsWith("youtube:") }
                "phone" -> folder.kind == "collection" || folderTracks(folder).any { it.uri.startsWith("file:") }
                "saved" -> when (folder.kind) {
                    "library-album" -> savedAlbums.any { it.albumName.equals(folder.id, true) }
                    "library-artist" -> followedArtists.any { it.artist.equals(folder.id, true) }
                    else -> false
                }
                "from-songs" -> when (folder.kind) {
                    "library-album" -> savedAlbums.none { it.albumName.equals(folder.id, true) }
                    "library-artist" -> followedArtists.none { it.artist.equals(folder.id, true) }
                    else -> false
                }
                "downloaded" -> folder.kind == "offline-collection" || folderTracks(folder).any { it.id in downloadedIds }
                else -> true
            }
        }
        val visibleFolders = listing.folders.filter { folder ->
            folder.title.contains(query, true) && (page?.kind != "library" || folderVisibleForLibrary(folder))
        }.let { folders ->
            if (page?.kind != "library") folders else when (librarySort) {
                "recent" -> folders.sortedByDescending { folder -> folderTracks(folder).maxOfOrNull { IosMediaStorage.musicTrackLastPlayed(profile, it.id) } ?: 0L }
                "played" -> folders.sortedByDescending { folder -> folderTracks(folder).sumOf { IosMediaStorage.musicTrackPlayCount(profile, it.id) } }
                "added" -> folders.sortedByDescending { folder -> listing.folders.indexOf(folder) }
                else -> folders.sortedBy { it.title.lowercase() }
            }
        }
        val filteredTracks = listing.tracks.mapIndexed { sourceIndex, track -> sourceIndex to track }.filter { (_, track) ->
            query.isBlank() || track.title.contains(query, true) || track.artist.contains(query, true) || track.albumName.orEmpty().contains(query, true)
        }.filter { (_, track) ->
            if (page?.kind != "library") return@filter true
            if (libraryKind != "songs") return@filter false
            when (librarySub) {
                "youtube" -> track.uri.startsWith("youtube:")
                "phone" -> track.uri.startsWith("file:") || (!track.uri.startsWith("youtube:") && !track.uri.startsWith("navidrome:") && !track.uri.startsWith("webdav:"))
                "downloaded" -> track.id in downloadedIds
                else -> true
            }
        }
        val visibleTracks = if (page?.kind == "library") when (librarySort) {
            "recent" -> filteredTracks.sortedByDescending { IosMediaStorage.musicTrackLastPlayed(profile, it.second.id) }
            "played" -> filteredTracks.sortedByDescending { IosMediaStorage.musicTrackPlayCount(profile, it.second.id) }
            "added" -> filteredTracks
            else -> filteredTracks.sortedBy { it.second.title.lowercase() }
        } else filteredTracks
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (page?.kind == "local" && activeMusicDownloads.isNotEmpty()) {
                item(key = "music-local-downloads-heading") {
                    Text("Downloads", Modifier.padding(start = 12.dp, top = 8.dp), style = MaterialTheme.typography.titleMedium)
                }
                items(activeMusicDownloads, key = { "music-download:${it.id}" }) { download ->
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(download.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                when (download.status) {
                                    DownloadStatus.Downloading -> "Downloading · ${(download.progressFraction * 100).toInt()}%"
                                    DownloadStatus.Paused -> "Paused"
                                    DownloadStatus.Failed -> download.errorMessage ?: "Download failed"
                                    DownloadStatus.Completed -> "Downloaded"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (download.status == DownloadStatus.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { DownloadsRepository.cancelDownload(download.id) }) { Text("Remove") }
                    }
                }
            }
            if (page?.kind == "library") {
                item(key = "music-library-kinds") {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf("all" to "All", "playlists" to "Playlists", "songs" to "Songs", "albums" to "Albums", "artists" to "Artists").forEach { (kind, label) ->
                            FilterChip(
                                selected = libraryKind == kind,
                                onClick = {
                                    libraryKind = kind
                                    librarySub = "all"
                                    IosMediaStorage.writeStringPreference(profile, "music", "library_kind", kind)
                                    IosMediaStorage.writeStringPreference(profile, "music", "library_sub", "all")
                                },
                                label = { Text(label) },
                            )
                        }
                    }
                }
                if (libraryKind != "all") item(key = "music-library-sources") {
                    val sourceOptions = when (libraryKind) {
                        "playlists" -> listOf("all" to "All", "youtube" to "YouTube", "downloaded" to "Downloaded", "phone" to "On this device")
                        "songs" -> listOf("all" to "All", "youtube" to "YouTube", "phone" to "On this device", "downloaded" to "Downloaded")
                        "albums" -> listOf("all" to "All", "saved" to "Saved", "from-songs" to "From songs")
                        "artists" -> listOf("all" to "All", "saved" to "Followed", "from-songs" to "From songs")
                        else -> emptyList()
                    }
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        sourceOptions.forEach { (source, label) ->
                            FilterChip(
                                selected = librarySub == source,
                                onClick = {
                                    librarySub = source
                                    IosMediaStorage.writeStringPreference(profile, "music", "library_sub", source)
                                },
                                label = { Text(label) },
                            )
                        }
                    }
                }
                if ((libraryKind == "all" || libraryKind == "playlists") && librarySub == "all") item(key = "music-library-pins") {
                    IosMusicFolderShelf(
                        "Pinned",
                        listOf(
                            IosMusicFolder("Liked songs", "favorites"),
                            IosMusicFolder("Downloaded", "music-downloads"),
                            IosMusicFolder("History", "history"),
                        ),
                    ) { open(it) }
                }
                if (visibleFolders.isEmpty() && visibleTracks.isEmpty()) item(key = "music-library-empty") {
                    Text("Nothing matches these filters yet.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (page == null) homeRowOrder.forEach { row ->
                when (row) {
                    "jump" -> if (showJumpBackIn && recent.isNotEmpty()) item(key = "music-home-jump-back") {
                        IosMusicTrackShelf("Jump back in", recent.take(1)) { index -> playTrack(recent, index) }
                    }
                    "quick" -> if (showQuickPicks && quickPickTracks.isNotEmpty()) item(key = "music-home-quick-picks") {
                        IosMusicTrackShelf("Quick picks", quickPickTracks.take(12)) { index -> playTrack(quickPickTracks, index) }
                    }
                    "made" -> if (showMadeForYou && (musicCuration.madeForYouShelves().isNotEmpty() || musicCurationLoading)) item(key = "music-home-made-for-you") {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Made for you", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                if (musicCurationLoading) CircularProgressIndicator(Modifier.size(18.dp))
                                TextButton(onClick = { musicCurationRefresh++ }) { Text("Refresh") }
                            }
                            musicCurationError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                            musicCuration.madeForYouShelves().forEach { shelf ->
                                if (shelf.tracks.isNotEmpty()) IosMusicTrackShelf(shelf.title, shelf.tracks.take(16)) { index -> playTrack(shelf.tracks, index) }
                            }
                            if (musicCurationLoading && musicCuration.madeForYouShelves().isEmpty()) {
                                Text("Building recommendations from your listening history…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    "recents" -> if (showRecentsOnHome && recent.isNotEmpty()) item(key = "music-home-recents") {
                        IosMusicTrackShelf("Recently played", recent.take(16)) { index -> playTrack(recent, index) }
                    }
                    "playlists" -> if (showPlaylistsOnHome && collections.isNotEmpty()) item(key = "music-home-playlists") {
                        IosMusicFolderShelf("Your playlists", collections.keys.sorted().map { IosMusicFolder(it, "collection", it) }) { open(it) }
                    }
                    "because" -> if (showBecause) musicCuration.because.forEachIndexed { index, feed ->
                        if (feed.tracks.isNotEmpty()) item(key = "music-home-because-$index") {
                            IosMusicTrackShelf(feed.title, feed.tracks.take(16)) { trackIndex -> playTrack(feed.tracks, trackIndex) }
                        }
                    }
                    "releases" -> if (showReleases) {
                        if (musicCuration.releaseRadar.isNotEmpty()) item(key = "music-home-release-radar") {
                            IosMusicFolderShelf("New releases", musicCuration.releaseRadar.map { it.item }.map(::youtubeBrowseFolder), ::open)
                        }
                        if (musicCuration.fansAlsoLike.isNotEmpty()) item(key = "music-home-fans-also-like") {
                            IosMusicFolderShelf("Fans also like", musicCuration.fansAlsoLike.map(::youtubeBrowseFolder), ::open)
                        }
                    }
                    "videos" -> if (showMusicVideos && musicCuration.musicVideos.isNotEmpty()) item(key = "music-home-music-videos") {
                        IosMusicTrackShelf("Music Videos", musicCuration.musicVideos.take(16)) { index ->
                            playTrack(musicCuration.musicVideos, index)
                        }
                    }
                    "service" -> if (showServiceOnHome && selectedYoutubeAccount != null) item(key = "music-home-service") {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("YouTube Music", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                if (youtubeHomeLoading) CircularProgressIndicator(Modifier.size(18.dp))
                                TextButton(onClick = { accountRevision++ }) { Text("Refresh") }
                            }
                            (serviceMusicShelves + youtubeHomeSupplementShelves).forEach { shelf ->
                                if (shelf.tracks.isNotEmpty()) IosMusicTrackShelf(shelf.title, shelf.tracks.take(16)) { index -> playTrack(shelf.tracks, index) }
                                if (shelf.browseItems.isNotEmpty()) {
                                    IosMusicFolderShelf(shelf.title, shelf.browseItems.map(::youtubeBrowseFolder), ::open)
                                }
                            }
                            if (!youtubeHomeLoading && !youtubeHomeSupplementsLoading && serviceMusicShelves.isEmpty() &&
                                youtubeHomeSupplementShelves.isEmpty() && youtubeHomeError == null
                            ) {
                                Text("The service did not return more shelves.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (youtubeHomeSupplementsLoading || youtubeHomeMoreLoading) CircularProgressIndicator(Modifier.size(18.dp))
                            if (youtubeHomeContinuation != null) TextButton(
                                enabled = !youtubeHomeMoreLoading,
                                onClick = ::loadMoreYouTubeHome,
                            ) { Text(if (youtubeHomeMoreLoading) "Loading more…" else "Load more") }
                        }
                    }
                }
            }
            if (page?.kind == "library" && libraryGrid && libraryKind != "songs") {
                visibleFolders.chunked(2).forEachIndexed { rowIndex, folderRow ->
                    item(key = "music-library-grid:$rowIndex") {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            folderRow.forEach { folder ->
                                Surface(
                                    modifier = Modifier.weight(1f).clickable { open(folder) },
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                ) {
                                    Column(Modifier.heightIn(min = 88.dp).padding(12.dp), verticalArrangement = Arrangement.Bottom) {
                                        Text(folder.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            when (folder.kind) {
                                                "library-album" -> "Album"
                                                "library-artist" -> "Artist"
                                                else -> "Playlist"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                            if (folderRow.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            } else items(visibleFolders, key = { "folder:${it.kind}:${it.id}:${it.title}" }) { folder ->
                Row(Modifier.fillMaxWidth().clickable { open(folder) }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    folder.thumbnailUrl?.takeIf(String::isNotBlank)?.let { imageUrl ->
                        AsyncImage(
                            model = imageUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)),
                        )
                    }
                    Text(folder.title, modifier = Modifier.weight(1f))
                    Text("›")
                }
            }
            itemsIndexed(listing.shelves, key = { index, shelf -> "youtube-shelf:$index:${shelf.title}" }) { _, shelf ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (shelf.tracks.isNotEmpty()) {
                        IosMusicTrackShelf(shelf.title, shelf.tracks.take(20)) { index -> playTrack(shelf.tracks, index) }
                    }
                    if (shelf.browseItems.isNotEmpty()) {
                        IosMusicFolderShelf(shelf.title, shelf.browseItems.map(::youtubeBrowseFolder), ::open)
                    }
                }
            }
            itemsIndexed(visibleTracks, key = { _, entry -> "${entry.second.id}:${entry.first}" }) { rowIndex, entry ->
                val queueIndex = entry.first
                val track = entry.second
                val playRows = visibleTracks.map { it.second }
                val isYouTubeTrack = track.uri.startsWith("youtube:")
                val isFavorite = favorites.any { it.id == track.id } || track.starred == true ||
                    (isYouTubeTrack && selectedYoutubeAccount != null && track.id in remoteLikedIds)
                Surface(shape = RoundedCornerShape(10.dp), tonalElevation = 1.dp) {
                    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).clickable { playTrack(playRows, rowIndex) }.padding(vertical = 10.dp)) {
                            Text(track.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(listOf(track.artist, track.albumName, track.sourceName).filterNotNull().filter(String::isNotBlank).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        TextButton(onClick = { playTrack(playRows, rowIndex) }) { Text("Play") }
                        TextButton(onClick = { runPlaybackAction { IosMusicPlayback.enqueue(profile, track, sources) } }) { Text("Queue") }
                        if (isYouTubeTrack) IconButton(
                            enabled = !preparingDownloads && !busy,
                            onClick = { downloadMusicTracks(listOf(track)) },
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = "Download song")
                        }
                        TextButton(onClick = {
                            val requestRevision = accountRevision
                            scope.launch {
                                try {
                                    if (isYouTubeTrack && selectedYoutubeAccount != null) {
                                        if (requestRevision != accountRevision) return@launch
                                        val wasRemoteLiked = track.starred == true || track.id in remoteLikedIds
                                        val wasLocalFavorite = favorites.any { it.id == track.id }
                                        if (wasRemoteLiked) youtubeMusic.setLiked(track.uri, false)
                                        else if (!wasLocalFavorite) youtubeMusic.setLiked(track.uri, true)
                                        if (requestRevision != accountRevision) return@launch
                                        if (wasLocalFavorite) {
                                            IosMediaStorage.toggleMusicFavorite(profile, track)
                                            favorites = IosMediaStorage.readMusicShelf(profile, "favorites")
                                        }
                                        val remoteLikedNow = !wasRemoteLiked && !wasLocalFavorite
                                        remoteLikedIds = if (remoteLikedNow) remoteLikedIds + track.id else remoteLikedIds - track.id
                                        remoteLikedTracks = if (remoteLikedNow) {
                                            listOf(track.copy(starred = true)) + remoteLikedTracks.filterNot { it.id == track.id }
                                        } else {
                                            remoteLikedTracks.filterNot { it.id == track.id }
                                        }
                                        persistAccountLibrary()
                                        listing = listing.copy(tracks = listing.tracks.map {
                                            if (it.id == track.id) it.copy(starred = remoteLikedNow) else it
                                        })
                                        revision++
                                    } else if (track.uri.startsWith("navidrome:")) {
                                        sources.setStarred(track, track.starred != true)
                                        listing = listing.copy(tracks = listing.tracks.map {
                                            if (it.id == track.id) it.copy(starred = track.starred != true) else it
                                        })
                                    } else {
                                        IosMediaStorage.toggleMusicFavorite(profile, track)
                                        favorites = IosMediaStorage.readMusicShelf(profile, "favorites")
                                    }
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    if (!isYouTubeTrack || requestRevision == accountRevision) {
                                        error = failure.message ?: "Could not update this favorite."
                                    }
                                }
                            }
                        }) { Text(if (isFavorite) "★" else "☆") }
                        TextButton(onClick = {
                            playlistTrack = track
                            playlistName = ""
                            if (track.uri.startsWith("navidrome:") && sources.hasNavidrome) {
                                scope.launch { navidromePlaylists = runCatching { sources.playlists() }.getOrDefault(emptyList()) }
                            } else {
                                navidromePlaylists = emptyList()
                            }
                        }) { Text("Playlist") }
                        if (page?.kind == "queue" && queueIndex > IosMusicPlayback.index) {
                            TextButton(onClick = { IosMusicPlayback.removeQueued(queueIndex); revision++ }) { Text("Remove") }
                            if (queueIndex > IosMusicPlayback.index + 1) {
                                TextButton(onClick = { IosMusicPlayback.moveQueued(queueIndex, queueIndex - 1); revision++ }) { Text("↑") }
                            }
                            if (queueIndex < listing.tracks.lastIndex) {
                                TextButton(onClick = { IosMusicPlayback.moveQueued(queueIndex, queueIndex + 1); revision++ }) { Text("↓") }
                            }
                        }
                        if (page?.kind == "collection") TextButton(onClick = {
                            val updated = collections[page.id].orEmpty().filterNot { it.id == track.id }
                            collections = if (updated.isEmpty()) collections - page.id else collections + (page.id to updated)
                            IosMediaStorage.writeCollections(profile, collections)
                            revision++
                        }) { Text("Remove") }
                        if (page?.kind == "device" && track.uri.startsWith("file:")) TextButton(onClick = {
                            tracks = tracks.filterNot { it.id == track.id }
                            IosMediaStorage.writeMusic(profile, tracks)
                            val filePath = NSURL(string = track.uri)?.path
                            if (filePath != null) NSFileManager.defaultManager.removeItemAtPath(filePath, null)
                            revision++
                        }) { Text("Remove") }
                        if (page?.kind == "playlist" && track.uri.startsWith("navidrome:")) TextButton(onClick = {
                            scope.launch {
                                try {
                                    sources.removeFromPlaylist(page.id, queueIndex)
                                    listing = listing.copy(tracks = sources.playlistTracks(page.id))
                                } catch (failure: Exception) {
                                    error = failure.message ?: "Could not remove this track from the playlist."
                                }
                            }
                        }) { Text("Remove") }
                        if (page?.kind == "youtube-playlist" && track.uri.startsWith("youtube:") && track.playlistEntryId != null) TextButton(onClick = {
                            val entryId = track.playlistEntryId ?: return@TextButton
                            val requestRevision = accountRevision
                            scope.launch {
                                try {
                                    youtubeMusic.removeFromPlaylist(page.id, entryId, track.uri)
                                    if (requestRevision != accountRevision) return@launch
                                    listing = listing.copy(tracks = listing.tracks.filterNot { it.playlistEntryId == entryId })
                                    revision++
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    if (requestRevision == accountRevision) {
                                        error = failure.message ?: "Could not remove this track from the YouTube Music playlist."
                                    }
                                }
                            }
                        }) { Text("Remove") }
                    }
                }
            }
        }
    }

    if (saving) AlertDialog(
        onDismissRequest = { saving = false },
        title = { Text("Save queue") },
        text = { OutlinedTextField(saveName, { saveName = it }, singleLine = true, label = { Text("Playlist name") }) },
        confirmButton = { Button(enabled = saveName.isNotBlank(), onClick = {
            val name = saveName.trim()
            collections = collections + (name to IosMusicPlayback.queue)
            IosMediaStorage.writeCollections(profile, collections)
            saving = false
            revision++
        }) { Text(if (saveName.trim() in collections) "Replace" else "Save") } },
        dismissButton = { TextButton(onClick = { saving = false }) { Text("Cancel") } },
    )

    playlistTrack?.let { selectedTrack ->
        AlertDialog(
            onDismissRequest = { playlistTrack = null },
            title = { Text("Add to playlist") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    collections.keys.sorted().forEach { name ->
                        TextButton(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                val updated = (collections[name].orEmpty() + selectedTrack).distinctBy { it.id }
                                collections = collections + (name to updated)
                                IosMediaStorage.writeCollections(profile, collections)
                                playlistTrack = null
                                revision++
                            },
                        ) { Text(name) }
                    }
                    if (selectedTrack.uri.startsWith("navidrome:") && sources.hasNavidrome) {
                        Text("Navidrome playlists", style = MaterialTheme.typography.titleSmall)
                        navidromePlaylists.forEach { playlist ->
                            TextButton(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    scope.launch {
                                        try {
                                            sources.addToPlaylist(playlist.id, selectedTrack)
                                            playlistTrack = null
                                            revision++
                                        } catch (failure: Exception) {
                                            error = failure.message ?: "Could not add this track to the playlist."
                                        }
                                    }
                                },
                            ) { Text("Add to ${playlist.title}") }
                        }
                    }
                    if (selectedTrack.uri.startsWith("youtube:") && accountStore.selected() != null) {
                        Text("YouTube Music playlists", style = MaterialTheme.typography.titleSmall)
                        youtubePlaylists.forEach { playlist ->
                            TextButton(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    val requestRevision = accountRevision
                                    scope.launch {
                                        try {
                                            youtubeMusic.addToPlaylist(playlist.id, selectedTrack.uri)
                                            if (requestRevision != accountRevision) return@launch
                                            playlistTrack = null
                                            revision++
                                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                            throw cancelled
                                        } catch (failure: Exception) {
                                            if (requestRevision == accountRevision) {
                                                error = failure.message ?: "Could not add this track to the YouTube Music playlist."
                                            }
                                        }
                                    }
                                },
                            ) { Text("Add to ${playlist.title}") }
                        }
                    }
                    OutlinedTextField(
                        playlistName,
                        { playlistName = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("New playlist name") },
                    )
                }
            },
            confirmButton = {
                Row {
                    TextButton(enabled = playlistName.isNotBlank(), onClick = {
                        val name = playlistName.trim()
                        val updated = (collections[name].orEmpty() + selectedTrack).distinctBy { it.id }
                        collections = collections + (name to updated)
                        IosMediaStorage.writeCollections(profile, collections)
                        playlistTrack = null
                        revision++
                    }) { Text(if (playlistName.trim() in collections) "Local" else "Create local") }
                    if (selectedTrack.uri.startsWith("navidrome:") && sources.hasNavidrome) {
                        TextButton(enabled = playlistName.isNotBlank(), onClick = {
                            val name = playlistName.trim()
                            scope.launch {
                                try {
                                    val playlist = sources.createPlaylist(name)
                                    sources.addToPlaylist(playlist.id, selectedTrack)
                                    navidromePlaylists = navidromePlaylists + playlist
                                    playlistTrack = null
                                    revision++
                                } catch (failure: Exception) {
                                    error = failure.message ?: "Could not create the Navidrome playlist."
                                }
                            }
                        }) { Text("Create on server") }
                    }
                    if (selectedTrack.uri.startsWith("youtube:") && accountStore.selected() != null) {
                        TextButton(enabled = playlistName.isNotBlank(), onClick = {
                            val requestRevision = accountRevision
                            val name = playlistName.trim()
                            scope.launch {
                                try {
                                    val playlist = youtubeMusic.createPlaylist(name, selectedTrack.uri)
                                    if (requestRevision != accountRevision) return@launch
                                    youtubePlaylists = youtubePlaylists + playlist
                                    persistAccountLibrary()
                                    playlistTrack = null
                                    revision++
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    if (requestRevision == accountRevision) {
                                        error = failure.message ?: "Could not create the YouTube Music playlist."
                                    }
                                }
                            }
                        }) { Text("Create on YouTube") }
                    }
                }
            },
            dismissButton = { TextButton(onClick = { playlistTrack = null }) { Text("Cancel") } },
        )
    }

    if (showAccounts) IosYouTubeAccountsDialog(
        profile = profile,
        feature = "music",
        onDismiss = { showAccounts = false },
        onAccountChanged = {
            accountRevision++
            musicLoadGeneration++
            busy = false
            listing = IosMusicListing()
            remoteLikedIds = emptySet()
            remoteLikedTracks = emptyList()
            youtubeHomeShelves = emptyList()
            youtubeHomeError = null
            libraryTracks = emptyList()
            youtubePlaylists = emptyList()
            youtubeResults = emptyList()
            if (route.lastOrNull()?.kind?.startsWith("youtube-") == true) {
                route = emptyList()
                listing = IosMusicListing()
            }
            error = null
        },
    )

    if (showMusicSettings) AlertDialog(
        onDismissRequest = { showMusicSettings = false },
        title = { Text(stringResource(Res.string.touch_music_settings_title)) },
        text = {
            IosMediaOptionsContent(videos = false, profile = profile, includeMusicSwitches = true)
        },
        confirmButton = { TextButton(onClick = { showMusicSettings = false }) { Text(stringResource(Res.string.touch_youtube_subs_done)) } },
    )

    if (showMusicParty) Dialog(
        onDismissRequest = { showMusicParty = false },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        IosMusicPartyPanel(profile, youtubeMusic) { showMusicParty = false }
    }

    if (showMusicShare) Dialog(
        onDismissRequest = { showMusicShare = false },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        IosMusicSharePanel(profile) { showMusicShare = false }
    }

    if (showEditHome) AlertDialog(
        onDismissRequest = { showEditHome = false },
        title = { Text("Edit Music Home") },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                homeRowOrder.forEachIndexed { index, row ->
                    val label = when (row) {
                        "jump" -> "Jump back in"
                        "quick" -> "Quick picks"
                        "made" -> "Made for you"
                        "recents" -> "Recently played"
                        "playlists" -> "Your playlists"
                        "because" -> "Because you listened to"
                        "releases" -> "New releases and similar artists"
                        "videos" -> "Music Videos"
                        else -> "YouTube Music shelves"
                    }
                    val enabled = when (row) {
                        "jump" -> showJumpBackIn
                        "quick" -> showQuickPicks
                        "made" -> showMadeForYou
                        "recents" -> showRecentsOnHome
                        "playlists" -> showPlaylistsOnHome
                        "because" -> showBecause
                        "releases" -> showReleases
                        "videos" -> showMusicVideos
                        else -> showServiceOnHome
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(label)
                            Row {
                                TextButton(
                                    enabled = index > 0,
                                    onClick = {
                                        val order = homeRowOrder.toMutableList()
                                        val item = order.removeAt(index)
                                        order.add(index - 1, item)
                                        homeRowOrder = order
                                        IosMediaStorage.writeStringPreference(profile, "music", "home_order", order.joinToString(","))
                                    },
                                ) { Text("↑") }
                                TextButton(
                                    enabled = index < homeRowOrder.lastIndex,
                                    onClick = {
                                        val order = homeRowOrder.toMutableList()
                                        val item = order.removeAt(index)
                                        order.add(index + 1, item)
                                        homeRowOrder = order
                                        IosMediaStorage.writeStringPreference(profile, "music", "home_order", order.joinToString(","))
                                    },
                                ) { Text("↓") }
                            }
                        }
                        Switch(
                            checked = enabled,
                            enabled = row != "service" || selectedYoutubeAccount != null,
                            onCheckedChange = { value ->
                                when (row) {
                                    "jump" -> { showJumpBackIn = value; IosMediaStorage.writeBoolPreference(profile, "music", "home_jump_back", value) }
                                    "quick" -> { showQuickPicks = value; IosMediaStorage.writeBoolPreference(profile, "music", "home_quick_picks", value) }
                                    "made" -> { showMadeForYou = value; IosMediaStorage.writeBoolPreference(profile, "music", "home_made_for_you", value) }
                                    "recents" -> { showRecentsOnHome = value; IosMediaStorage.writeBoolPreference(profile, "music", "home_recents", value) }
                                    "playlists" -> { showPlaylistsOnHome = value; IosMediaStorage.writeBoolPreference(profile, "music", "home_playlists", value) }
                                    "because" -> { showBecause = value; IosMediaStorage.writeBoolPreference(profile, "music", "home_because", value) }
                                    "releases" -> { showReleases = value; IosMediaStorage.writeBoolPreference(profile, "music", "home_releases", value) }
                                    "videos" -> { showMusicVideos = value; IosMediaStorage.writeBoolPreference(profile, "music", "home_videos", value) }
                                    else -> { showServiceOnHome = value; IosMediaStorage.writeBoolPreference(profile, "music", "home_service", value) }
                                }
                            },
                        )
                    }
                }
                if (selectedYoutubeAccount == null) Text("Sign in to YouTube Music to show its recommendation shelves.", style = MaterialTheme.typography.bodySmall)
                Text("Rows appear when local music or the signed-in service has matching content.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { showEditHome = false }) { Text("Done") } },
    )

    if (showNowPlaying && current != null) {
        val currentTrack = current
        val isCurrentFavorite = favorites.any { it.id == currentTrack.id } || currentTrack.starred == true ||
            (currentTrack.uri.startsWith("youtube:") && selectedYoutubeAccount != null && currentTrack.id in remoteLikedIds)
        IosMusicNowPlayingDialog(
            profile = profile,
            track = currentTrack,
            sources = sources,
            youtubeMusic = youtubeMusic,
            collections = collections,
            navidromePlaylists = navidromePlaylists,
            youtubePlaylists = youtubePlaylists,
            isFavorite = isCurrentFavorite,
            canStartRadio = selectedYoutubeAccount != null,
            onToggleFavorite = {
                runPlaybackAction {
                    if (currentTrack.uri.startsWith("youtube:") && selectedYoutubeAccount != null) {
                        val liked = currentTrack.id in remoteLikedIds || currentTrack.starred == true
                        youtubeMusic.setLiked(currentTrack.uri, !liked)
                        remoteLikedIds = if (liked) remoteLikedIds - currentTrack.id else remoteLikedIds + currentTrack.id
                    } else {
                        IosMediaStorage.toggleMusicFavorite(profile, currentTrack)
                        favorites = IosMediaStorage.readMusicShelf(profile, "favorites")
                    }
                    revision++
                }
            },
            onStartRadio = {
                runPlaybackAction {
                    val station = youtubeMusic.radio(currentTrack.uri.removePrefix("youtube:"))
                    check(station.isNotEmpty()) { "YouTube Music did not return radio tracks for this song." }
                    IosMusicPlayback.play(profile, station, 0, sources)
                }
            },
            onOpenAlbum = { browseId, title, thumbnailUrl ->
                showNowPlaying = false
                open(IosMusicFolder(title, "youtube-album", browseId, browseId = browseId, thumbnailUrl = thumbnailUrl))
            },
            onOpenArtist = { browseId, name, thumbnailUrl ->
                showNowPlaying = false
                open(IosMusicFolder(name, "youtube-artist", browseId, browseId = browseId, thumbnailUrl = thumbnailUrl))
            },
            onAddToCollection = { name ->
                val updated = (collections[name].orEmpty() + currentTrack).distinctBy { it.id }
                collections = collections + (name to updated)
                IosMediaStorage.writeCollections(profile, collections)
                revision++
            },
            onCreateCollection = { name ->
                collections = collections + (name to listOf(currentTrack))
                IosMediaStorage.writeCollections(profile, collections)
                revision++
            },
            onAddToNavidromePlaylist = { playlist ->
                runPlaybackAction { sources.addToPlaylist(playlist.id, currentTrack) }
            },
            onAddToYouTubePlaylist = { playlist ->
                runPlaybackAction { youtubeMusic.addToPlaylist(playlist.id, currentTrack.uri) }
            },
            onDismiss = { showNowPlaying = false },
        )
    }

    serverDialog?.let { selected ->
        var connecting by remember(selected) { mutableStateOf(false) }
        var dialogError by remember(selected) { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { if (!connecting) serverDialog = null },
            title = { Text("$selected setup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(serverUrl, { serverUrl = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("HTTPS server URL") })
                    OutlinedTextField(serverUser, { serverUser = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Username") })
                    OutlinedTextField(serverPassword, { serverPassword = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation(), label = { Text("Password") })
                    if (selected == "Navidrome") Text("Navidrome uses the Subsonic API. Its derived access token is stored in the iOS Keychain.", style = MaterialTheme.typography.bodySmall)
                    else Text("WebDAV folders are read over HTTPS. The password is stored in the iOS Keychain.", style = MaterialTheme.typography.bodySmall)
                    dialogError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = { Button(enabled = !connecting, onClick = {
                connecting = true
                dialogError = null
                scope.launch {
                    try {
                        if (selected == "Navidrome") sources.connectNavidrome(serverUrl, serverUser, serverPassword)
                        else sources.connectWebDav(serverUrl, serverUser, serverPassword)
                        revision++
                        serverDialog = null
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        dialogError = failure.message ?: "Could not connect to $selected."
                    } finally {
                        connecting = false
                    }
                }
            }) { Text(if (connecting) "Connecting…" else "Connect") } },
            dismissButton = { TextButton(enabled = !connecting, onClick = {
                if (selected == "Navidrome") sources.disconnectNavidrome() else sources.disconnectWebDav()
                revision++
                serverDialog = null
            }) { Text("Disconnect") } },
        )
    }
}

@Composable
private fun IosMusicTrackShelf(
    title: String,
    tracks: List<IosMusicTrack>,
    onTrackClick: (Int) -> Unit,
) {
    if (tracks.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(tracks, key = { index, track -> "${track.id}:$index" }) { index, track ->
                Column(
                    Modifier.width(144.dp).clickable { onTrackClick(index) },
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (track.thumbnailUrl.isNotBlank()) AsyncImage(
                        model = track.thumbnailUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().height(108.dp).clip(RoundedCornerShape(10.dp)),
                    ) else Surface(
                        modifier = Modifier.fillMaxWidth().height(108.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {}
                    Text(track.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun IosMusicFolderShelf(
    title: String,
    folders: List<IosMusicFolder>,
    onFolderClick: (IosMusicFolder) -> Unit,
) {
    if (folders.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(folders, key = { "${it.kind}:${it.id}" }) { folder ->
                Surface(
                    modifier = Modifier.width(168.dp).clickable { onFolderClick(folder) },
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 1.dp,
                ) {
                    Column {
                        folder.thumbnailUrl?.takeIf(String::isNotBlank)?.let { imageUrl ->
                            AsyncImage(
                                model = imageUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth().height(96.dp),
                            )
                        }
                        Text(
                            folder.title,
                            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

private fun musicClock(milliseconds: Long): String {
    val total = milliseconds.coerceAtLeast(0L) / 1_000L
    val hours = total / 3_600L
    val minutes = total / 60L % 60L
    val seconds = total % 60L
    return if (hours > 0L) "$hours:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
    else "${total / 60L}:${seconds.toString().padStart(2, '0')}"
}

@Composable
private fun rememberIosMusicImporter(onResult: (Result<IosMusicTrack>) -> Unit): () -> Unit {
    val presenter = LocalUIViewController.current
    val scope = rememberCoroutineScope()
    val latest = androidx.compose.runtime.rememberUpdatedState(onResult)
    val delegate = remember {
        object : NSObject(), UIDocumentPickerDelegateProtocol {
            override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
                val url = didPickDocumentsAtURLs.firstOrNull() as? NSURL ?: return
                scope.launch {
                    val imported = withContext(Dispatchers.Default) { runCatching { copyImportedAudio(url) } }
                    latest.value(imported)
                }
            }
        }
    }
    return {
        val picker = UIDocumentPickerViewController(
            documentTypes = listOf("public.audio", "public.mp3", "public.mpeg-4-audio", "public.aac-audio"),
            inMode = UIDocumentPickerMode.UIDocumentPickerModeImport,
        )
        picker.delegate = delegate
        picker.allowsMultipleSelection = false
        presenter.presentViewController(picker, true, null)
    }
}

@OptIn(ExperimentalForeignApi::class)
private suspend fun copyImportedAudio(url: NSURL): IosMusicTrack {
    val accessed = url.startAccessingSecurityScopedResource()
    try {
        val source = requireNotNull(url.path) { "The selected audio file has no path." }
        val folder = "${NSHomeDirectory()}/Documents/NuvioMusic"
        check(NSFileManager.defaultManager.createDirectoryAtPath(folder, true, null, null)) { "Could not create the music library." }
        val rawName = url.lastPathComponent.orEmpty().ifBlank { "audio-${Random.nextLong()}.m4a" }
        val safeName = rawName.replace('/', '_').replace('\\', '_')
        val destination = "$folder/${Random.nextLong().toULong().toString(16)}-$safeName"
        check(NSFileManager.defaultManager.copyItemAtPath(source, destination, null)) { "Could not copy the audio file." }
        val localUrl = NSURL.fileURLWithPath(destination).absoluteString ?: "file://$destination"
        val metadata = loadImportedAudioMetadata(destination)
        val coverPath = metadata.artwork?.takeIf { it.isNotEmpty() && it.size <= 8 * 1024 * 1024 }?.let { artwork ->
            val extension = artwork.audioArtworkExtension()
            val path = "$destination.cover.$extension"
            path.takeIf { artwork.writeImportedArtwork(it) }
        }
        return IosMusicTrack(
            id = destination.substringAfterLast('/'),
            title = metadata.title ?: rawName.substringBeforeLast('.', rawName),
            uri = localUrl,
            artist = metadata.artist ?: "Unknown Artist",
            albumName = metadata.album,
            duration = metadata.duration.orEmpty(),
            thumbnailUrl = coverPath?.let { NSURL.fileURLWithPath(it).absoluteString }.orEmpty(),
            sourceName = "On this device",
            fileExtension = rawName.substringAfterLast('.', "").lowercase().takeIf { it in IOS_MUSIC_DOWNLOAD_EXTENSIONS },
        )
    } finally {
        if (accessed) url.stopAccessingSecurityScopedResource()
    }
}

private data class IosImportedAudioMetadata(
    val title: String?,
    val artist: String?,
    val album: String?,
    val duration: String? = null,
    val artwork: ByteArray? = null,
)

@OptIn(ExperimentalForeignApi::class)
private fun loadImportedAudioMetadata(path: String): IosImportedAudioMetadata {
    // Avoid materializing an entire imported audio file (which can be hundreds of MB) just to
    // read tags. ID3 lives at the start and MP4 metadata is usually near either end.
    val windows = readImportedAudioWindows(path)
    if (windows.isEmpty()) return IosImportedAudioMetadata(null, null, null)
    val id3 = windows.map(::readId3Metadata)
    val mp4 = windows.map(::readMp4Metadata)
    return IosImportedAudioMetadata(
        title = id3.firstNotNullOfOrNull { it.title } ?: mp4.firstNotNullOfOrNull { it.title },
        artist = id3.firstNotNullOfOrNull { it.artist } ?: mp4.firstNotNullOfOrNull { it.artist },
        album = id3.firstNotNullOfOrNull { it.album } ?: mp4.firstNotNullOfOrNull { it.album },
        duration = id3.firstNotNullOfOrNull { it.duration } ?: mp4.firstNotNullOfOrNull { it.duration },
        artwork = id3.firstNotNullOfOrNull { it.artwork } ?: mp4.firstNotNullOfOrNull { it.artwork },
    )
}

@OptIn(ExperimentalForeignApi::class)
private fun readImportedAudioWindows(path: String): List<ByteArray> {
    val file = fopen(path, "rb") ?: return emptyList()
    return try {
        if (fseek(file, 0, SEEK_END) != 0) return emptyList()
        val fileSize = ftell(file)
        if (fileSize <= 0L || fseek(file, 0, SEEK_SET) != 0) return emptyList()
        val windowSize = 8 * 1024 * 1024
        fun readAt(offset: Long, length: Int): ByteArray? {
            if (length <= 0 || fseek(file, offset, SEEK_SET) != 0) return null
            val result = ByteArray(length)
            val read = result.usePinned { pinned ->
                fread(pinned.addressOf(0), 1.convert(), result.size.convert(), file).toLong()
            }
            return result.takeIf { read == length.toLong() }
        }
        if (fileSize <= windowSize.toLong()) {
            listOfNotNull(readAt(0L, fileSize.toInt()))
        } else {
            listOfNotNull(
                readAt(0L, windowSize),
                readAt(fileSize - windowSize.toLong(), windowSize),
            )
        }
    } finally {
        fclose(file)
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun ByteArray.writeImportedArtwork(path: String): Boolean {
    val file = fopen(path, "wb") ?: return false
    return try {
        if (isEmpty()) return false
        usePinned { pinned ->
            fwrite(pinned.addressOf(0), 1.convert(), size.convert(), file).toLong() == size.toLong()
        }
    } finally {
        fclose(file)
    }
}

private fun ByteArray.audioArtworkExtension(): String = when {
    size >= 8 && u8(0) == 0x89 && ascii(1, 3) == "PNG" -> "png"
    size >= 12 && ascii(0, 4) == "RIFF" && ascii(8, 4) == "WEBP" -> "webp"
    else -> "jpg"
}

private fun readId3Metadata(bytes: ByteArray): IosImportedAudioMetadata {
    if (bytes.size >= 10 && bytes[0] == 'I'.code.toByte() && bytes[1] == 'D'.code.toByte() && bytes[2] == '3'.code.toByte()) {
        val version = bytes.u8(3)
        if (version in 2..4) {
            val declaredTagEnd = 10L + bytes.syncSafeInt(6)
            val tagEnd = declaredTagEnd.coerceAtMost(bytes.size.toLong()).toInt()
            val tagIsComplete = declaredTagEnd <= bytes.size.toLong()
            val frameHeaderLength = if (version == 2) 6 else 10
            val frameIdLength = if (version == 2) 3 else 4
            var offset = 10
            if (bytes.u8(5) and 0x40 != 0 && offset + 4 <= tagEnd) {
                val extensionSize = if (version == 4) bytes.syncSafeInt(offset) else bytes.bigEndianInt(offset)
                offset = (offset + 4L + extensionSize.coerceAtLeast(0)).coerceAtMost(tagEnd.toLong()).toInt()
            }
            var title: String? = null
            var artist: String? = null
            var album: String? = null
            var durationMs: Long? = null
            var artwork: ByteArray? = null
            while (offset + frameHeaderLength <= tagEnd) {
                val frameId = bytes.ascii(offset, frameIdLength)
                if (frameId.all { it == '\u0000' || it == ' ' }) break
                val frameSize = if (version == 2) bytes.u24(offset + 3)
                else if (version == 4) bytes.syncSafeInt(offset + 4)
                else bytes.bigEndianInt(offset + 4)
                if (frameSize <= 0) break
                val valueStart = offset + frameHeaderLength
                val valueEnd = (valueStart.toLong() + frameSize).coerceAtMost(tagEnd.toLong()).toInt()
                if (valueEnd <= valueStart) break
                val value = when (frameId) {
                    "TIT2", "TT2", "TPE1", "TP1", "TALB", "TAL", "TLEN" -> decodeId3Text(bytes, valueStart, valueEnd)
                    else -> null
                }
                when (frameId) {
                    "TIT2", "TT2" -> if (title == null) title = value
                    "TPE1", "TP1" -> if (artist == null) artist = value
                    "TALB", "TAL" -> if (album == null) album = value
                    "TLEN" -> if (durationMs == null) durationMs = value?.toLongOrNull()?.takeIf { it > 0L }
                    "APIC", "PIC" -> if (artwork == null) {
                        // The first bounded file window may end in the middle of a large APIC
                        // frame. Do not persist a truncated image as if it were complete.
                        if (tagIsComplete && valueStart.toLong() + frameSize <= bytes.size.toLong()) {
                            artwork = readId3Artwork(bytes, valueStart, valueEnd, version)
                        }
                    }
                }
                offset = valueEnd
            }
            if (title != null || artist != null || album != null || durationMs != null || artwork != null) {
                return IosImportedAudioMetadata(
                    title = title,
                    artist = artist,
                    album = album,
                    duration = durationMs?.let(::formatImportedAudioDuration),
                    artwork = artwork,
                )
            }
        }
    }

    if (bytes.size >= 128 && bytes.ascii(bytes.size - 128, 3) == "TAG") {
        val start = bytes.size - 125
        return IosImportedAudioMetadata(
            title = bytes.latin1(start, 30),
            artist = bytes.latin1(start + 30, 30),
            album = bytes.latin1(start + 60, 30),
        )
    }
    return IosImportedAudioMetadata(null, null, null)
}

private fun readMp4Metadata(bytes: ByteArray): IosImportedAudioMetadata {
    var title: String? = null
    var artist: String? = null
    var album: String? = null
    var durationMs: Long? = null
    var artwork: ByteArray? = null

    fun readItems(start: Int, end: Int, depth: Int) {
        if (depth > 8) return
        var offset = start
        while (offset + 8 <= end) {
            val size = bytes.bigEndianUnsignedInt(offset)
            if (size < 8 || size > Int.MAX_VALUE || offset.toLong() + size > end.toLong()) break
            val itemType = bytes.ascii(offset + 4, 4)
            val itemEnd = offset + size.toInt()
            var child = offset + 8
            while (child + 8 <= itemEnd) {
                val childSize = bytes.bigEndianUnsignedInt(child)
                if (childSize < 8 || childSize > Int.MAX_VALUE || child.toLong() + childSize > itemEnd.toLong()) break
                if (bytes.ascii(child + 4, 4) == "data" && childSize >= 16) {
                    val valueBytes = bytes.copyOfRange(child + 16, child + childSize.toInt())
                    val value = valueBytes.decodeToString().trim('\u0000', ' ', '\n', '\r')
                    if (itemType == "covr" && artwork == null && valueBytes.isNotEmpty()) artwork = valueBytes
                    if (value.isNotEmpty()) when (itemType) {
                        "\u00A9nam" -> if (title == null) title = value
                        "\u00A9ART", "aART" -> if (artist == null) artist = value
                        "\u00A9alb" -> if (album == null) album = value
                    }
                    break
                }
                child += childSize.toInt()
            }
            offset = itemEnd
        }
    }

    fun scan(start: Int, end: Int, depth: Int) {
        if (depth > 8) return
        var offset = start
        while (offset + 8 <= end) {
            val size = bytes.bigEndianUnsignedInt(offset)
            if (size < 8 || size > Int.MAX_VALUE || offset.toLong() + size > end.toLong()) break
            val type = bytes.ascii(offset + 4, 4)
            val atomEnd = offset + size.toInt()
            val contentStart = offset + 8 + if (type == "meta") 4 else 0
            when (type) {
                "moov", "udta", "meta" -> scan(contentStart.coerceAtMost(atomEnd), atomEnd, depth + 1)
                "ilst" -> readItems(contentStart.coerceAtMost(atomEnd), atomEnd, depth + 1)
                "mvhd" -> {
                    if (atomEnd - offset >= 32) {
                        val version = bytes.u8(offset + 8)
                        val timescaleOffset = if (version == 1) offset + 28 else offset + 20
                        val durationOffset = if (version == 1) offset + 32 else offset + 24
                        val durationLength = if (version == 1) 8 else 4
                        if (timescaleOffset + 4 <= atomEnd && durationOffset + durationLength <= atomEnd) {
                            val timescale = bytes.bigEndianUnsignedInt(timescaleOffset)
                            val duration = if (version == 1) bytes.bigEndianLong(durationOffset)
                            else bytes.bigEndianUnsignedInt(durationOffset)
                            if (timescale > 0L && duration > 0L) {
                                durationMs = ((duration.toDouble() * 1_000.0) / timescale.toDouble()).toLong()
                                    .takeIf { it > 0L }
                            }
                        }
                    }
                }
            }
            offset = atomEnd
        }
    }

    scan(0, bytes.size, 0)
    // A fast-start MP4 has moov near the front; otherwise the bounded tail window can still
    // contain a complete moov atom after the much larger mdat payload.
    if (title == null || artist == null || album == null || durationMs == null || artwork == null) {
        for (marker in 4 until (bytes.size - 4).coerceAtLeast(4)) {
            if (bytes.ascii(marker, 4) != "moov") continue
            val atomStart = marker - 4
            val atomSize = bytes.bigEndianUnsignedInt(atomStart)
            if (atomSize < 8 || atomSize > Int.MAX_VALUE || atomStart.toLong() + atomSize > bytes.size.toLong()) continue
            scan(atomStart, atomStart + atomSize.toInt(), 0)
        }
    }
    return IosImportedAudioMetadata(
        title = title,
        artist = artist,
        album = album,
        duration = durationMs?.let(::formatImportedAudioDuration),
        artwork = artwork,
    )
}

private fun readId3Artwork(bytes: ByteArray, start: Int, end: Int, version: Int): ByteArray? {
    if (start + 5 >= end) return null
    val encoding = bytes.u8(start)
    var cursor = start + 1
    if (version == 2) {
        if (cursor + 4 >= end) return null
        cursor += 3 // PIC stores a three-byte image format instead of a MIME string.
        cursor += 1 // Picture type.
    } else {
        while (cursor < end && bytes.u8(cursor) != 0) cursor++ // MIME type terminator.
        if (cursor + 1 >= end) return null
        cursor += 2 // MIME terminator and picture type.
    }
    if (encoding == 1 && cursor + 1 < end && bytes.u8(cursor) == 0xFF && bytes.u8(cursor + 1) == 0xFE) cursor += 2
    else if (encoding == 1 && cursor + 1 < end && bytes.u8(cursor) == 0xFE && bytes.u8(cursor + 1) == 0xFF) cursor += 2
    val wide = encoding == 1 || encoding == 2
    if (wide) {
        while (cursor + 1 < end && (bytes.u8(cursor) != 0 || bytes.u8(cursor + 1) != 0)) cursor += 2
        cursor += 2
    } else {
        while (cursor < end && bytes.u8(cursor) != 0) cursor++
        cursor++
    }
    return if (cursor < end) bytes.copyOfRange(cursor, end).takeIf { it.isNotEmpty() } else null
}

private fun formatImportedAudioDuration(durationMs: Long): String {
    val totalSeconds = durationMs.coerceAtLeast(0L) / 1_000L
    val hours = totalSeconds / 3_600L
    val minutes = totalSeconds / 60L % 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "$hours:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
    } else {
        "${totalSeconds / 60L}:${seconds.toString().padStart(2, '0')}"
    }
}

private fun decodeId3Text(bytes: ByteArray, start: Int, end: Int): String? {
    if (start >= end) return null
    val encoding = bytes.u8(start)
    var offset = start + 1
    val value = when (encoding) {
        0 -> bytes.latin1(offset, end - offset)
        1, 2 -> {
            var littleEndian = encoding == 1
            if (offset + 1 < end && bytes.u8(offset) == 0xFE && bytes.u8(offset + 1) == 0xFF) {
                littleEndian = false
                offset += 2
            } else if (offset + 1 < end && bytes.u8(offset) == 0xFF && bytes.u8(offset + 1) == 0xFE) {
                littleEndian = true
                offset += 2
            }
            val chars = mutableListOf<Char>()
            while (offset + 1 < end) {
                val first = bytes.u8(offset)
                val second = bytes.u8(offset + 1)
                if (first == 0 && second == 0) break
                chars += if (littleEndian) ((second shl 8) or first).toChar() else ((first shl 8) or second).toChar()
                offset += 2
            }
            chars.joinToString("")
        }
        3 -> bytes.copyOfRange(offset, end).decodeToString().substringBefore('\u0000')
        else -> null
    }
    return value?.trim()?.takeIf(String::isNotEmpty)
}

private fun ByteArray.u8(index: Int): Int = this[index].toInt() and 0xff
private fun ByteArray.u24(index: Int): Int = (u8(index) shl 16) or (u8(index + 1) shl 8) or u8(index + 2)
private fun ByteArray.syncSafeInt(index: Int): Int = (u8(index) shl 21) or (u8(index + 1) shl 14) or (u8(index + 2) shl 7) or u8(index + 3)
private fun ByteArray.bigEndianInt(index: Int): Int = (u8(index) shl 24) or (u8(index + 1) shl 16) or (u8(index + 2) shl 8) or u8(index + 3)
private fun ByteArray.bigEndianLong(index: Int): Long =
    (u8(index).toLong() shl 56) or (u8(index + 1).toLong() shl 48) or
        (u8(index + 2).toLong() shl 40) or (u8(index + 3).toLong() shl 32) or
        (u8(index + 4).toLong() shl 24) or (u8(index + 5).toLong() shl 16) or
        (u8(index + 6).toLong() shl 8) or u8(index + 7).toLong()
private fun ByteArray.bigEndianUnsignedInt(index: Int): Long =
    (u8(index).toLong() shl 24) or (u8(index + 1).toLong() shl 16) or (u8(index + 2).toLong() shl 8) or u8(index + 3).toLong()
private fun ByteArray.ascii(start: Int, length: Int): String =
    if (start < 0 || length < 0 || start.toLong() + length > size.toLong()) "" else CharArray(length) { u8(start + it).toChar() }.concatToString()
private fun ByteArray.latin1(start: Int, length: Int): String? =
    if (start < 0 || length < 0 || start.toLong() + length > size.toLong()) null else CharArray(length) { u8(start + it).toChar() }
        .concatToString().trim('\u0000', ' ')
