/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Installed by Android at startup. Never retain an Activity in the renderer. */
internal object MediaPages {
    const val VIDEOS = "videos"
    const val MUSIC = "music"

    /**
     * Draws NuTube or Music. [inline]: the menu-bar page content area (the bar stays visible), or null
     * to fill the app screen when opened from another entry point.
     */
    var content: (@Composable (videos: Boolean, profile: Int, close: () -> Unit, inline: Modifier?, nativeTabDestination: Boolean) -> Unit)? = null

    /** Platform-wide gate for the standalone NuTube and Music pages. */
    var featurePagesEnabled = true
        set(value) {
            field = value
            if (!value && _showing.value != null) close()
        }

    private var platformVideosAvailable = false

    /** True while the menu-bar screen is showing the open page itself, so [MediaPagesHost] leaves it alone. */
    internal var hostedInline by mutableStateOf(false)
    val available get() = featurePagesEnabled && content != null
    /** The page's settings list is reused by Settings › NuTube and Settings › Music. */
    var options: (@Composable (videos: Boolean, profile: Int) -> Unit)? = null
    /** Platform-supported download settings shown under Settings › Downloads. */
    var downloadsOptions: (@Composable (isTablet: Boolean) -> Unit)? = null
    /** Where the phone's own music page opens when Music › Local sends you there (navidrome, webdav, queues); read once. */
    var localStart: String? = null
    var videosAvailable: Boolean
        get() = featurePagesEnabled && platformVideosAvailable
        set(value) { platformVideosAvailable = value }
    /**
     * The music bar shown above the menu bar on every page while a song is loaded (Android). Draws into the given
     * modifier's spot and returns true while it's on screen; its own Now Playing opens the Music page when needed.
     */
    var musicBar: (@Composable (Modifier) -> Boolean)? = null
    var forget: ((Int) -> Unit)? = null
    /** Optional platform-owned player surface that must stay mounted while its page is closed. */
    var backgroundContent: (@Composable () -> Unit)? = null
    /** Optional app-wide media bar rendered above the native tab bar on iOS. */
    var miniPlayerContent: (@Composable () -> Unit)? = null
    var onClose: (() -> Unit)? = null
    /** iPhone native-tab owner can route media entry points into the matching tab directly. */
    var selectNativeTab: ((String) -> Unit)? = null
    private val _showing = MutableStateFlow<String?>(null)
    /** NuTube ([VIDEOS]) or Music ([MUSIC]) while one is open, from anywhere in the app. */
    val showing: StateFlow<String?> = _showing.asStateFlow()

    /** The profile the host last saw, so only a real switch closes the open page. */
    internal var hostProfile: Int? = null
    /** True only when the optional native iOS tab opened the full-screen media page. */
    internal var openedFromNativeTab: Boolean = false

    fun open(which: String, fromNativeTab: Boolean = false) {
        if (which != VIDEOS && which != MUSIC) return
        if (!featurePagesEnabled || (which == VIDEOS && !platformVideosAvailable) ||
            (which == MUSIC && content == null)
        ) return
        val nativeTab = when (which) {
            VIDEOS -> "NuTube"
            MUSIC -> "Music"
            else -> null
        }
        val select = selectNativeTab
        val routeToNativeTab = !fromNativeTab && nativeTab != null && select != null
        openedFromNativeTab = fromNativeTab || routeToNativeTab
        _showing.value = which
        if (routeToNativeTab) select?.invoke(nativeTab!!)
    }
    fun close() {
        openedFromNativeTab = false
        _showing.value = null
        onClose?.invoke()
    }
}

/**
 * Draws NuTube or Music over the app while one is open (from the menu bar, More, Live TV or
 * Settings). Put once near the top of the app.
 */
@Composable
internal fun MediaPagesHost(includeBackgroundContent: Boolean = true) {
    if (includeBackgroundContent) MediaPages.backgroundContent?.invoke()
    val showing by MediaPages.showing.collectAsStateWithLifecycle()
    val settings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    val profile by LiveTvPreferences.activeProfile.collectAsStateWithLifecycle()
    // Closed on a profile switch, like the old page in Live TV.
    LaunchedEffect(profile) {
        if (MediaPages.hostProfile != null && MediaPages.hostProfile != profile) MediaPages.close()
        MediaPages.hostProfile = profile
    }
    val which = showing
    if (which != null) {
        // A native iOS NuTube/Music tab renders its own root destination below. Keep
        // the shared host from painting a second page over that tab.
        val allowed = if (which == MediaPages.VIDEOS) MediaPages.videosAvailable && settings.videosEnabled
        else MediaPages.available && settings.musicEnabled
        if (!allowed) {
            MediaPages.close()
        } else if (!MediaPages.hostedInline && !MediaPages.openedFromNativeTab) {
            MediaPages.content?.invoke(which == MediaPages.VIDEOS, profile, {
                val returnToHome = MediaPages.openedFromNativeTab
                MediaPages.close()
                if (returnToHome) com.nuvio.app.core.ui.nativeTabSelect("Home")
            }, null, false)
        }
    }
    if (includeBackgroundContent) MediaPages.miniPlayerContent?.invoke()
}

/** Renders the media page inside its own native tab destination on iOS. */
@Composable
internal fun MediaPagesDestination(which: String) {
    val settings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    val profile by LiveTvPreferences.activeProfile.collectAsStateWithLifecycle()
    val allowed = if (which == MediaPages.VIDEOS) {
        MediaPages.videosAvailable && settings.videosEnabled
    } else {
        MediaPages.available && settings.musicEnabled
    }
    if (!allowed) return
    MediaPages.content?.invoke(
        which == MediaPages.VIDEOS,
        profile,
        {
            MediaPages.close()
            com.nuvio.app.core.ui.nativeTabSelect("Home")
        },
        null,
        true,
    )
}

/**
 * NuTube or Music as a page of the menu-bar screen: drawn in [modifier]'s room, under the menu bar, so the bar stays
 * on screen like it does for Library or Live TV. Only while that screen is the one showing.
 */
@Composable
internal fun MediaPagesInline(modifier: Modifier) {
    val showing by MediaPages.showing.collectAsStateWithLifecycle()
    val settings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    val profile by LiveTvPreferences.activeProfile.collectAsStateWithLifecycle()
    val which = showing
    val allowed = which != null && (if (which == MediaPages.VIDEOS) MediaPages.videosAvailable && settings.videosEnabled
        else MediaPages.available && settings.musicEnabled)
    DisposableEffect(allowed) {
        MediaPages.hostedInline = allowed
        onDispose { MediaPages.hostedInline = false }
    }
    if (!allowed) return
    MediaPages.content?.invoke(which == MediaPages.VIDEOS, profile, { MediaPages.close() }, modifier, false)
}
