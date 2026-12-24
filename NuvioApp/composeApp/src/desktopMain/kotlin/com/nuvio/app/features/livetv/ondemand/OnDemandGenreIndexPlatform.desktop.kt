package com.nuvio.app.features.livetv.ondemand

/** The PC keeps the genres the playlists and addons give; it doesn't fetch the big genre list yet. */
internal actual object OnDemandGenreIndexPlatform {
    actual val available: Boolean = false
    actual suspend fun ensure(scope: OnDemandTidyScope, current: () -> Boolean): Boolean = false
}
