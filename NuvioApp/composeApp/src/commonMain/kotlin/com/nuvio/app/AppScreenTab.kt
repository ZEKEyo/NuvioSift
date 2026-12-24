package com.nuvio.app

import com.nuvio.app.core.ui.NativeNavigationTab

enum class AppScreenTab {
    Home,
    Search,
    Library,
    LiveTv,
    Sports,
    NuTube,
    Music,
    Settings,
    /** The phone menu's More tab: pages that aren't in the bar (Settings › Menu & Features). */
    More,
    ;

    companion object {
        fun fromName(name: String): AppScreenTab =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: Home
    }
}

/** The tab [step] places along the desktop menu, wrapping around and skipping pages that are switched off. */
internal fun neighbourRootTab(
    current: AppScreenTab,
    step: Int,
    showLiveTv: Boolean,
    showSports: Boolean,
): AppScreenTab {
    val tabs = listOfNotNull(
        AppScreenTab.Home,
        AppScreenTab.Search,
        AppScreenTab.Library,
        AppScreenTab.LiveTv.takeIf { showLiveTv },
        AppScreenTab.Sports.takeIf { showSports },
        AppScreenTab.Settings,
    )
    val index = tabs.indexOf(current).coerceAtLeast(0)
    return tabs[(index + step).mod(tabs.size)]
}

internal enum class AppRootContent {
    Home,
    Search,
    Library,
    LiveTv,
    Sports,
    More,
    Settings,
}

internal fun AppScreenTab.toRootContent(): AppRootContent = when (this) {
    AppScreenTab.Home -> AppRootContent.Home
    AppScreenTab.Search -> AppRootContent.Search
    AppScreenTab.Library -> AppRootContent.Library
    AppScreenTab.LiveTv -> AppRootContent.LiveTv
    AppScreenTab.Sports -> AppRootContent.Sports
    AppScreenTab.NuTube -> AppRootContent.Home
    AppScreenTab.Music -> AppRootContent.Home
    AppScreenTab.More -> AppRootContent.More
    AppScreenTab.Settings -> AppRootContent.Settings
}

internal data class NativeRootTabSelection(
    val selectedTab: AppScreenTab,
    val isReselection: Boolean,
)

internal fun resolveNativeRootTabSelection(
    currentRouteIsRoot: Boolean,
    selectedTab: AppScreenTab,
    requestedTab: AppScreenTab,
): NativeRootTabSelection {
    if (!currentRouteIsRoot) return NativeRootTabSelection(selectedTab, isReselection = false)
    if (requestedTab == selectedTab) return NativeRootTabSelection(selectedTab, isReselection = true)
    return NativeRootTabSelection(requestedTab, isReselection = false)
}

internal fun AppScreenTab.toNativeNavigationTab(): NativeNavigationTab = when (this) {
    AppScreenTab.Home -> NativeNavigationTab.Home
    AppScreenTab.Search -> NativeNavigationTab.Search
    AppScreenTab.Library -> NativeNavigationTab.Library
    AppScreenTab.LiveTv -> NativeNavigationTab.LiveTv
    AppScreenTab.Sports -> NativeNavigationTab.Sports
    AppScreenTab.NuTube -> NativeNavigationTab.NuTube
    AppScreenTab.Music -> NativeNavigationTab.Music
    AppScreenTab.Settings -> NativeNavigationTab.Settings
    AppScreenTab.More -> NativeNavigationTab.More
}

internal fun NativeNavigationTab.toAppScreenTab(): AppScreenTab = when (this) {
    NativeNavigationTab.Home -> AppScreenTab.Home
    NativeNavigationTab.Search -> AppScreenTab.Search
    NativeNavigationTab.Library -> AppScreenTab.Library
    NativeNavigationTab.LiveTv -> AppScreenTab.LiveTv
    NativeNavigationTab.Sports -> AppScreenTab.Sports
    NativeNavigationTab.NuTube -> AppScreenTab.NuTube
    NativeNavigationTab.Music -> AppScreenTab.Music
    NativeNavigationTab.Settings -> AppScreenTab.Settings
    NativeNavigationTab.More -> AppScreenTab.More
}

/** Keep the root selection reachable when a synced tab visibility setting changes. */
internal fun rootTabVisibilityFallback(
    selectedTab: AppScreenTab,
    showLiveTv: Boolean,
    showSports: Boolean,
    showNuTube: Boolean = true,
    showMusic: Boolean = true,
): AppScreenTab = when {
    selectedTab == AppScreenTab.NuTube && !showNuTube -> AppScreenTab.Home
    selectedTab == AppScreenTab.Music && !showMusic -> AppScreenTab.Home
    selectedTab == AppScreenTab.LiveTv && !showLiveTv ->
        if (showSports) AppScreenTab.Sports else AppScreenTab.Home
    selectedTab == AppScreenTab.Sports && !showSports ->
        if (showLiveTv) AppScreenTab.LiveTv else AppScreenTab.Home
    else -> selectedTab
}
