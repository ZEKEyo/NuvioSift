package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.ui.theme.NuvioTheme

/*
 * Settings › Downloads: where movies and episodes are saved. The ⚙ on the Downloads page opens this page. (In
 * Nuvio + IPTV it also holds the choices for its YouTube videos and songs, which Sift leaves out.)
 */
@Composable
fun DownloadsSettingsContent(initialFocusRequester: FocusRequester? = null) {
    val context = LocalContext.current
    val app = context.applicationContext
    val profile = com.nuvio.tv.livetv.ondemand.activeDownloadProfile()
    val first = initialFocusRequester ?: remember { FocusRequester() }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
        SettingsDetailHeader(title = stringResource(R.string.dls_title), subtitle = stringResource(R.string.dls_subtitle))
        LazyColumn(
            state = rememberSettingsSearchListState(),
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
        ) {
            item(key = "where") {
                SettingsGroupCard(title = stringResource(R.string.dls_where)) {
                    if (profile != null) {
                        val downloads = remember(app) { com.nuvio.tv.livetv.ondemand.vodDownloads(app) }
                        val folder by downloads.folder(profile).collectAsState()
                        var picking by remember { mutableStateOf(false) }
                        SettingsActionRow(
                            title = stringResource(R.string.dls_movies),
                            subtitle = stringResource(R.string.dls_movies_hint),
                            value = folder?.label ?: stringResource(R.string.dls_not_chosen),
                            modifier = Modifier.focusRequester(first),
                            onClick = { picking = true },
                        )
                        if (picking) com.nuvio.tv.livetv.ondemand.PlaylistDownloadFolderPicker(
                            profile = profile,
                            onChosen = { picking = false },
                            onDismiss = { picking = false },
                        )
                    }
                }
            }
        }
    }
}
