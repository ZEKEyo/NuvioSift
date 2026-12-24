package com.nuvio.app.features.livetv.ui

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.settings.SettingsGroup
import com.nuvio.app.features.settings.SettingsGroupDivider
import com.nuvio.app.features.settings.SettingsNavigationRow
import com.nuvio.app.features.settings.SettingsSwitchRow
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.mobile_music_background_play
import nuvio.composeapp.generated.resources.mobile_music_background_play_desc
import nuvio.composeapp.generated.resources.mobile_music_enabled
import nuvio.composeapp.generated.resources.mobile_music_enabled_desc
import nuvio.composeapp.generated.resources.mobile_music_while_browsing
import nuvio.composeapp.generated.resources.mobile_music_while_browsing_desc
import nuvio.composeapp.generated.resources.mobile_videos_enabled
import nuvio.composeapp.generated.resources.mobile_videos_enabled_desc
import nuvio.composeapp.generated.resources.settings_media_open
import nuvio.composeapp.generated.resources.settings_media_open_desc
import org.jetbrains.compose.resources.stringResource

/**
 * Settings › NuTube and Settings › Music: their own pages (they used to sit in Settings › Live TV),
 * like the TV app. The switches are the same synced Live TV settings as before.
 */
internal fun LazyListScope.nuTubeSettingsContent(isTablet: Boolean) {
    item(key = "nutube_settings") { MediaSettingsBody(videos = true, isTablet = isTablet) }
    item(key = "nutube_options") { MediaOptionsCard(videos = true, isTablet = isTablet) }
}

internal fun LazyListScope.musicSettingsContent(isTablet: Boolean) {
    item(key = "music_settings") { MediaSettingsBody(videos = false, isTablet = isTablet) }
    item(key = "music_options") { MediaOptionsCard(videos = false, isTablet = isTablet) }
}

/** Every setting the page's ⚙ has (same list, same saved values), under the switches. Only while the section is on. */
@Composable
private fun MediaOptionsCard(videos: Boolean, isTablet: Boolean) {
    val settings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    val profile by LiveTvPreferences.activeProfile.collectAsStateWithLifecycle()
    val on = if (videos) settings.videosEnabled else settings.musicEnabled
    val options = MediaPages.options
    if (!on || options == null) return
    SettingsGroup(isTablet = isTablet, modifier = Modifier.padding(top = 12.dp)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) { options(videos, profile) }
    }
}

/** The Music page uses the same synced switches as Settings › Music. */
@Composable
internal fun MusicPageSwitches() {
    val settings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    @Composable
    fun SwitchLine(title: String, value: Boolean, update: (Boolean) -> Unit) {
        androidx.compose.foundation.layout.Row(
            Modifier.fillMaxWidth().clickable { update(!value) }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.weight(1f))
            Switch(checked = value, onCheckedChange = update)
        }
    }
    SwitchLine(stringResource(Res.string.mobile_music_while_browsing), settings.musicWhileBrowsing) { value ->
        LiveTvPreferences.updateSettings { it.copy(musicWhileBrowsing = value) }
    }
    SwitchLine(stringResource(Res.string.mobile_music_background_play), settings.musicBackgroundPlay) { value ->
        LiveTvPreferences.updateSettings { it.copy(musicBackgroundPlay = value) }
    }
}

@Composable
private fun MediaSettingsBody(videos: Boolean, isTablet: Boolean) {
    val settings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    val on = if (videos) settings.videosEnabled else settings.musicEnabled
    SettingsGroup(isTablet = isTablet) {
        if (videos) {
            SettingsSwitchRow(
                title = stringResource(Res.string.mobile_videos_enabled),
                description = stringResource(Res.string.mobile_videos_enabled_desc),
                checked = settings.videosEnabled,
                isTablet = isTablet,
                onCheckedChange = { v -> LiveTvPreferences.updateSettings { it.copy(videosEnabled = v) } },
            )
        } else {
            SettingsSwitchRow(
                title = stringResource(Res.string.mobile_music_enabled),
                description = stringResource(Res.string.mobile_music_enabled_desc),
                checked = settings.musicEnabled,
                isTablet = isTablet,
                onCheckedChange = { v -> LiveTvPreferences.updateSettings { it.copy(musicEnabled = v) } },
            )
            if (on) {
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    title = stringResource(Res.string.mobile_music_while_browsing),
                    description = stringResource(Res.string.mobile_music_while_browsing_desc),
                    checked = settings.musicWhileBrowsing,
                    isTablet = isTablet,
                    onCheckedChange = { v -> LiveTvPreferences.updateSettings { it.copy(musicWhileBrowsing = v) } },
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    title = stringResource(Res.string.mobile_music_background_play),
                    description = stringResource(Res.string.mobile_music_background_play_desc),
                    checked = settings.musicBackgroundPlay,
                    isTablet = isTablet,
                    onCheckedChange = { v -> LiveTvPreferences.updateSettings { it.copy(musicBackgroundPlay = v) } },
                )
            }
        }
        if (on) {
            // Its own settings (account, sources, playback) live inside the page itself.
            SettingsGroupDivider(isTablet = isTablet)
            SettingsNavigationRow(
                title = stringResource(Res.string.settings_media_open, stringResource(if (videos) Res.string.mobile_videos_enabled else Res.string.mobile_music_enabled)),
                description = stringResource(Res.string.settings_media_open_desc),
                isTablet = isTablet,
                onClick = { MediaPages.open(if (videos) MediaPages.VIDEOS else MediaPages.MUSIC) },
            )
        }
    }
}
