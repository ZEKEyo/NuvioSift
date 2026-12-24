/*
 * Nuvio + IPTV has a YouTube page ("NuTube") and a music player. Sift leaves both out. The fork's menus, Home and
 * settings ask for them in many places; these empty stand-ins keep that code as it is, so its updates still merge.
 */
package com.nuvio.tv.mediaextras

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.nuvio.tv.livetv.home.LiveHero
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.ui.navigation.Screen
import com.nuvio.tv.youtube.YouTubeHistoryItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

internal const val VIDEOS_AVAILABLE = false
internal const val MUSIC_AVAILABLE = false

internal val LocalMediaAccess = compositionLocalOf<MediaAccess?> { null }

internal class MediaAccess {
    val videos: Boolean get() = false
    val music: Any? get() = null
    val openVideos: () -> Unit = {}
    val openMusic: () -> Unit = {}
    var savedVideo: SavedVideoLaunch? = null
    var openChannel: Pair<String, String>? = null
}

internal class SavedVideoLaunch(val videoId: String, val uri: String, val title: String, val poster: String?, val fromStart: Boolean)

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun rememberMediaAccess(profile: Int, settings: LiveTvSettings, route: String?, nav: NavHostController): MediaAccess? = null

/** Only reached from a saved start page or link of a build that had these pages. */
@Composable
internal fun MediaDestination(video: Boolean, nav: NavHostController) {
    LaunchedEffect(nav) {
        val expected = if (video) Screen.Videos.route else Screen.Music.route
        if (nav.currentDestination?.route == expected && !nav.popBackStack()) {
            nav.navigate(Screen.Settings.route) { popUpTo(expected) { inclusive = true } }
        }
    }
}

@Suppress("UNUSED_PARAMETER")
internal fun rememberHomeVideos(enabled: Boolean = true): List<YouTubeHistoryItem> = emptyList()

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun VideoHomeRow(
    entries: List<YouTubeHistoryItem>,
    inset: Dp,
    initialFocus: Boolean = false,
    cardWidth: Dp = 260.dp,
    cornerRadius: Dp = 12.dp,
    titleStyle: TextStyle? = null,
    titleBottom: Dp = 14.dp,
    topGap: Dp = 0.dp,
) = Unit

internal object VideoHomeHero {
    val hero: StateFlow<LiveHero?> = MutableStateFlow(null)
}

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun MusicSettingsCategoryContent(initialFocusRequester: FocusRequester? = null) = Unit

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun NuTubeSettingsCategoryContent(initialFocusRequester: FocusRequester? = null) = Unit
