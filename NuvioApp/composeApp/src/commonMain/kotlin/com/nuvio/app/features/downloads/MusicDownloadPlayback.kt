package com.nuvio.app.features.downloads

/** Platform music player hook for a completed audio download. */
expect object MusicDownloadPlayback {
    fun play(item: DownloadItem, localFileUri: String, profileId: Int)
}
