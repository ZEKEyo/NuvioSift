package com.nuvio.app.features.downloads

import com.nuvio.app.features.livetv.ui.IosMusicPlayback
import com.nuvio.app.features.livetv.ui.IosMusicSources
import com.nuvio.app.features.livetv.ui.IosMusicTrack
import com.nuvio.app.features.livetv.ui.MediaPages
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

actual object MusicDownloadPlayback {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    actual fun play(item: DownloadItem, localFileUri: String, profileId: Int) {
        if (!MediaPages.available) return
        val track = IosMusicTrack(
            id = "download:${item.id}",
            title = item.title,
            uri = localFileUri,
            artist = item.streamTitle.ifBlank { "YouTube Music" },
            albumName = item.streamSubtitle,
            thumbnailUrl = item.poster.orEmpty().ifBlank { item.logo.orEmpty() },
        )
        scope.launch {
            IosMusicPlayback.play(profileId, listOf(track), 0, IosMusicSources(profileId))
        }
    }
}
