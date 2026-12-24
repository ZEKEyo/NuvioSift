package com.nuvio.app.features.downloads

actual object MusicDownloadPlayback {
    actual fun play(item: DownloadItem, localFileUri: String, profileId: Int) = Unit
}
