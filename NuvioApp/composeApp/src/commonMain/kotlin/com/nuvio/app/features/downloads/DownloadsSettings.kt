package com.nuvio.app.features.downloads

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.settings.SettingsGroup
import com.nuvio.app.features.settings.SettingsGroupDivider
import com.nuvio.app.features.settings.SettingsNavigationRow
import com.nuvio.app.features.settings.SettingsSection
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.compose_settings_root_downloads_title
import nuvio.composeapp.generated.resources.dlp_backup
import nuvio.composeapp.generated.resources.dlp_movies
import nuvio.composeapp.generated.resources.dlp_movies_desc
import nuvio.composeapp.generated.resources.dlp_quality
import nuvio.composeapp.generated.resources.dlp_when
import nuvio.composeapp.generated.resources.dlp_where
import nuvio.composeapp.generated.resources.playlist_download_choose
import org.jetbrains.compose.resources.stringResource

/**
 * Settings › Downloads (also the ⚙ on the Downloads page): every download choice in one place. Where films,
 * NuTube videos and songs save, their quality, Wi-Fi and keeping going with the app closed, Google Drive.
 */
internal fun LazyListScope.downloadsSettingsContent(isTablet: Boolean) {
    item(key = "downloads_where") {
        SettingsSection(title = stringResource(Res.string.dlp_where), isTablet = isTablet) {
            SettingsGroup(isTablet = isTablet) {
                val picker = rememberPlaylistDownloadFolderPicker(ProfileRepository.activeProfileId)
                if (picker != null) {
                    SettingsNavigationRow(
                        title = stringResource(Res.string.dlp_movies),
                        description = stringResource(Res.string.dlp_movies_desc),
                        isTablet = isTablet,
                        trailingContent = { DownloadSettingValue(picker.folder?.label ?: stringResource(Res.string.playlist_download_choose)) },
                        onClick = picker.choose,
                    )
                }
                MediaDownloads.whereRows?.let { rows ->
                    if (picker != null) SettingsGroupDivider(isTablet = isTablet)
                    rows(isTablet)
                }
            }
        }
    }
    MediaDownloads.qualityRows?.let { rows ->
        item(key = "downloads_quality") {
            val media by LiveTvPreferences.settings.collectAsStateWithLifecycle()
            if (!media.videosEnabled && !media.musicEnabled) return@item
            SettingsSection(title = stringResource(Res.string.dlp_quality), isTablet = isTablet) {
                SettingsGroup(isTablet = isTablet) { rows(isTablet) }
            }
        }
    }
    MediaDownloads.whenRows?.let { rows ->
        item(key = "downloads_when") {
            SettingsSection(title = stringResource(Res.string.dlp_when), isTablet = isTablet) {
                SettingsGroup(isTablet = isTablet) { rows(isTablet) }
            }
        }
    }
    MediaDownloads.backupRows?.let { rows ->
        item(key = "downloads_backup") {
            val media by LiveTvPreferences.settings.collectAsStateWithLifecycle()
            if (!media.musicEnabled) return@item
            SettingsSection(title = stringResource(Res.string.dlp_backup), isTablet = isTablet) {
                SettingsGroup(isTablet = isTablet) { rows(isTablet) }
            }
        }
    }
}

/** Settings › Downloads on its own, from the ⚙ on the Downloads page. */
@Composable
internal fun DownloadsSettingsScreen(onBack: () -> Unit) {
    NuvioScreen(titleAddsStatusBar = true) {
        stickyHeader {
            NuvioScreenHeader(
                title = stringResource(Res.string.compose_settings_root_downloads_title),
                onBack = onBack,
            )
        }
        downloadsSettingsContent(isTablet = false)
    }
}

/** The value shown at the end of a Settings › Downloads row ("Same as movies", "High · 320 kbps"). */
@Composable
internal fun DownloadSettingValue(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.nuvio.colors.accent,
        maxLines = 1,
        modifier = Modifier.padding(start = 8.dp),
    )
}

/** A Settings › Downloads row that picks one of a few choices in a small dialog. */
@Composable
internal fun DownloadChoiceRow(
    title: String,
    description: String?,
    choices: List<String>,
    selected: Int,
    isTablet: Boolean,
    onPick: (Int) -> Unit,
) {
    var showing by remember { mutableStateOf(false) }
    SettingsNavigationRow(
        title = title,
        description = description,
        isTablet = isTablet,
        trailingContent = { DownloadSettingValue(choices.getOrNull(selected).orEmpty()) },
        onClick = { showing = true },
    )
    if (showing) AlertDialog(
        onDismissRequest = { showing = false },
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                choices.forEachIndexed { index, label ->
                    Row(
                        Modifier.fillMaxWidth().clickable { showing = false; onPick(index) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = index == selected, onClick = { showing = false; onPick(index) })
                        Text(label)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { showing = false }) { Text(stringResource(Res.string.action_cancel)) } },
    )
}
