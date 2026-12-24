package com.nuvio.app.features.downloads

import androidx.compose.runtime.Composable
import kotlinx.coroutines.flow.StateFlow

/** NuTube videos and Music songs on the Downloads page (Android). */
enum class MediaDownloadKind { Video, Song }

enum class MediaDownloadState { Waiting, WaitingForWifi, Downloading, Paused, Failed, Done }

/**
 * One NuTube video or song download, as the Downloads page shows it. [detail] is the grey line under the
 * title ("Sky Lab · 1080p"); songs carry their album so the page can show album covers.
 */
data class MediaDownload(
    val key: String,
    val kind: MediaDownloadKind,
    val title: String,
    val detail: String,
    val artwork: String?,
    val bytes: Long,
    val total: Long,
    val state: MediaDownloadState,
    val albumKey: String? = null,
    val albumTitle: String? = null,
    val artist: String? = null,
) {
    val active: Boolean get() = state != MediaDownloadState.Done
    val progress: Float get() = if (total > 0L) (bytes.toFloat() / total).coerceIn(0f, 1f) else 0f
}

/** The Android side of the Downloads page: NuTube's and Music's downloads, and what can be done with them. */
interface MediaDownloadSource {
    val items: StateFlow<List<MediaDownload>>
    /** Reads the lists again (the page just opened). */
    fun refresh()
    fun pause(item: MediaDownload)
    fun resume(item: MediaDownload)
    fun remove(item: MediaDownload)
    /** Plays a video; for a song, opens Music › Local. */
    fun open(item: MediaDownload)
    fun pauseAll()
    fun resumeAll()
    /** Opens Music › Local (downloaded songs by album). */
    fun openMusic()
    /** Free space where downloads go, in bytes, or null when unknown. */
    fun freeBytes(): Long?
    /** Drawn once on the Downloads page: the video player, menus and folder pickers it opens. */
    @Composable fun Host()
    /** The ⋯ menu of a downloaded video. */
    fun openMenu(item: MediaDownload)
}

/** Hooks the Android app fills in; the Downloads page and Settings › Downloads read them. */
object MediaDownloads {
    var source: MediaDownloadSource? = null

    /** Settings › Downloads rows from the Android side, drawn inside each card (after the app's own rows). */
    var whereRows: (@Composable (isTablet: Boolean) -> Unit)? = null
    var qualityRows: (@Composable (isTablet: Boolean) -> Unit)? = null
    var whenRows: (@Composable (isTablet: Boolean) -> Unit)? = null
    var backupRows: (@Composable (isTablet: Boolean) -> Unit)? = null
}
