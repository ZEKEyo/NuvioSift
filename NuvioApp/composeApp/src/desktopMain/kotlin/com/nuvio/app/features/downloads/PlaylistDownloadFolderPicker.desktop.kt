package com.nuvio.app.features.downloads

import androidx.compose.runtime.Composable

/** Downloads on the PC always go to the app's own folder. */
@Composable
internal actual fun rememberPlaylistDownloadFolderPicker(
    profileId: Int,
    onResult: (DownloadFolder?) -> Unit,
): PlaylistDownloadFolderPicker? = null
