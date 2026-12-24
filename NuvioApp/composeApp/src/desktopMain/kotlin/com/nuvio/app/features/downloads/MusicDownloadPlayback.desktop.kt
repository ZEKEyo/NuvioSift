package com.nuvio.app.features.downloads

/** Nuvio Sift has no music player. */
actual object MusicDownloadPlayback {
    actual fun play(item: DownloadItem, localFileUri: String, profileId: Int) = Unit
}
