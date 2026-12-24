package com.nuvio.app

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.max
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.LocalNuvioBottomNavigationOverlayPadding
import com.nuvio.app.core.ui.LocalNuvioNavBarScrollState
import com.nuvio.app.core.ui.LocalVerticalBarWidth
import com.nuvio.app.core.ui.NuvioNavBarScrollState
import com.nuvio.app.core.ui.NuvioClassicNavigationBar
import com.nuvio.app.core.ui.DesktopNavigationBar
import com.nuvio.app.core.ui.FloatingNavigationBar
import com.nuvio.app.core.ui.FloatingNavigationItem
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.rememberNuvioNavBarScrollState
import com.nuvio.app.features.home.HomeCatalogSettingsRepository
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.ui.MediaPages
import com.nuvio.app.features.livetv.ui.MediaPagesInline
import com.nuvio.app.features.livetv.sports.SportsRepository
import com.nuvio.app.features.profiles.NuvioProfile
import com.nuvio.app.features.profiles.ProfileSwitcherTab
import com.nuvio.app.features.settings.DesktopNavigationLayout
import com.nuvio.app.features.settings.NavBarStyle
import com.nuvio.app.features.settings.ThemeSettingsRepository
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_nav_home
import nuvio.composeapp.generated.resources.compose_nav_library
import nuvio.composeapp.generated.resources.compose_nav_profile
import nuvio.composeapp.generated.resources.compose_nav_search
import nuvio.composeapp.generated.resources.compose_nav_settings
import nuvio.composeapp.generated.resources.livetv_title
import nuvio.composeapp.generated.resources.livetv_sports
import nuvio.composeapp.generated.resources.sidebar_library
import nuvio.composeapp.generated.resources.sidebar_search
import nuvio.composeapp.generated.resources.phone_menu_more
import nuvio.composeapp.generated.resources.mobile_videos_enabled
import nuvio.composeapp.generated.resources.mobile_music_enabled
import org.jetbrains.compose.resources.stringResource

// On a phone, rotating for full screen can cross the tablet breakpoint. Switching between
// the inline page and the dialog disposes the player, so keep its host until NuTube closes.
@Composable
internal fun rememberTabLayout(wide: Boolean, keepNuTubeHost: Boolean): Boolean =
    if (keepNuTubeHost) remember { wide } else wide

@Composable
internal fun MainTabsDestination(
    selectedTab: AppScreenTab,
    initialHomeReady: Boolean,
    rootRouteActive: Boolean,
    useTabletFloatingTabBar: Boolean,
    useNativeNavigation: Boolean,
    useNativeTabBar: Boolean,
    liquidGlassNativeTabBarSupported: Boolean,
    liquidGlassNativeTabBarEnabled: Boolean,
    desktopNavigationLayout: DesktopNavigationLayout,
    requests: AppTabRequests,
    state: AppTabState,
    actions: (isTabletLayout: Boolean) -> AppTabActions,
    onBack: () -> Unit,
    onTabSelected: (AppScreenTab) -> Unit,
    onProfileSelected: (NuvioProfile) -> Unit,
    onAddProfileRequested: () -> Unit,
) {
    PlatformBackHandler(enabled = rootRouteActive && !isDesktop, onBack = onBack)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val screenWidth = maxWidth
        // The phone menu (Settings › Menu & Features) arranges the phone's bar. Desktop has its own sidebar and top bar.
        val useMenu = PhoneMenu.supported && !useNativeNavigation && !isDesktop
        val mediaShowing by MediaPages.showing.collectAsStateWithLifecycle()
        val isTabletLayout = rememberTabLayout(
            wide = useTabletFloatingTabBar || screenWidth >= 768.dp,
            keepNuTubeHost = useMenu && mediaShowing == MediaPages.VIDEOS,
        )
        val tabActions = remember(actions, isTabletLayout) { actions(isTabletLayout) }
        val useNativeBottomTabs = if (useNativeNavigation) {
            useNativeTabBar
        } else {
            liquidGlassNativeTabBarSupported && liquidGlassNativeTabBarEnabled && initialHomeReady
        }
        val useDesktopSidebar = isDesktop &&
            isTabletLayout &&
            !useNativeBottomTabs &&
            desktopNavigationLayout == DesktopNavigationLayout.Sidebar
        val useDesktopTopBar = isDesktop && !useNativeBottomTabs && !useDesktopSidebar
        val useFloatingTopBar = !isDesktop && isTabletLayout && !useNativeBottomTabs
        val topChromePadding = if (useFloatingTopBar || useDesktopTopBar) {
            val statusBarPadding = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            if (useDesktopTopBar) {
                statusBarPadding + 48.dp + 64.dp
            } else {
                max(statusBarPadding + 24.dp, 48.dp) + 64.dp
            }
        } else {
            null
        }
        val tabsRouteActiveState = rememberUpdatedState(rootRouteActive)
        val navBarScrollState = rememberNuvioNavBarScrollState()
        LaunchedEffect(selectedTab) {
            navBarScrollState.switchToTab(selectedTab)
        }
        val navBarHazeState = rememberHazeState()
        val navBarStyleSetting by remember { ThemeSettingsRepository.navBarStyle }.collectAsStateWithLifecycle()
        val homeCatalogSettingsUiState by remember { HomeCatalogSettingsRepository.uiState }.collectAsStateWithLifecycle()

        val isSidebarAlwaysExpanded = useDesktopSidebar && navBarStyleSetting == NavBarStyle.EXPANDED
        val contentStartPadding = if (useDesktopSidebar) {
            if (isSidebarAlwaysExpanded) DesktopSidebarExpandedWidth else DesktopSidebarCollapsedWidth
        } else {
            0.dp
        }
        val navBarGlowEnabled by ThemeSettingsRepository.navBarGlowEnabled.collectAsStateWithLifecycle()
        var isTopProfileSwitcherOpen by remember { mutableStateOf(false) }
        val liveTvSettings by remember { LiveTvPreferences.settings }.collectAsStateWithLifecycle()
        val showLiveTvTab = liveTvSettings.showInSidebar
        val liveTvLabel = stringResource(Res.string.livetv_title)
        val sportsSettings by remember { SportsRepository.settings }.collectAsStateWithLifecycle()
        val showSportsTab = sportsSettings.showInSidebar
        val sportsLabel = stringResource(Res.string.livetv_sports)
        val nuTubeLabel = stringResource(Res.string.mobile_videos_enabled)
        val musicLabel = stringResource(Res.string.mobile_music_enabled)
        val showNuTubeTab = MediaPages.videosAvailable && liveTvSettings.videosEnabled
        val showMusicTab = MediaPages.available && liveTvSettings.musicEnabled
        // Settings › Menu & Features: the pages the person put in the bar, then More for the rest.
        // iPhone's native tab bar exposes the enabled media destinations and supplies More itself.
        LaunchedEffect(useMenu) { PhoneMenu.setInUse(useMenu) }
        val menuLayout by remember { PhoneMenu.layout }.collectAsStateWithLifecycle(PhoneMenu.current())
        val visiblePages = rememberVisibleMenuPages()
        val barPages = PhoneMenu.barPages(menuLayout, visiblePages)
        val showMore = PhoneMenu.morePages(menuLayout, visiblePages).isNotEmpty()
        val pageLabels = MenuPage.entries.associateWith { it.label() }
        val moreLabel = stringResource(Res.string.phone_menu_more)
        val profileLabel = stringResource(Res.string.compose_nav_profile)
        val selectedMenuPage = MenuPage.ofTab(selectedTab)
        val moreSelected = selectedTab == AppScreenTab.More ||
            (useMenu && selectedMenuPage != null && selectedMenuPage !in barPages)
        // NuTube and Music show as pages above the menu bar: their item is the lit one while they're open.
        fun pageSelected(page: MenuPage) = when {
            page == MenuPage.NuTube -> mediaShowing == MediaPages.VIDEOS
            page == MenuPage.Music -> mediaShowing == MediaPages.MUSIC
            mediaShowing != null -> false
            else -> page.tab != null && page.tab == selectedTab
        }
        fun openPage(page: MenuPage) {
            val tab = page.tab
            // Any other page leaves NuTube or Music.
            if (page != MenuPage.NuTube && page != MenuPage.Music) MediaPages.close()
            if (tab != null) onTabSelected(tab) else tabActions.onOpenMenuPage(page)
        }
        val availableTab = when {
            selectedTab == AppScreenTab.More && (!useMenu || !showMore) -> AppScreenTab.Home
            useMenu && selectedMenuPage in menuLayout.hidden -> AppScreenTab.Home
            useMenu && selectedTab == AppScreenTab.LiveTv && !showLiveTvTab -> AppScreenTab.Home
            else -> rootTabVisibilityFallback(
                selectedTab = selectedTab,
                showLiveTv = showLiveTvTab,
                showSports = showSportsTab,
                showNuTube = showNuTubeTab,
                showMusic = showMusicTab,
            )
        }
        LaunchedEffect(rootRouteActive, selectedTab, availableTab) {
            if (rootRouteActive && availableTab != selectedTab) onTabSelected(availableTab)
        }
        val menuItems = barPages.map { page ->
            if (page == MenuPage.Settings) {
                FloatingNavigationItem(
                    selected = mediaShowing == null && selectedTab == AppScreenTab.Settings,
                    onClick = { MediaPages.close(); onTabSelected(AppScreenTab.Settings) },
                    label = profileLabel,
                    content = { onClick ->
                        ProfileSwitcherTab(
                            selected = mediaShowing == null && selectedTab == AppScreenTab.Settings,
                            onClick = onClick,
                            onProfileSelected = onProfileSelected,
                            onAddProfileRequested = onAddProfileRequested,
                            hazeState = navBarHazeState,
                            popupBelowAnchor = isTabletLayout,
                        )
                    },
                )
            } else {
                FloatingNavigationItem(
                    selected = pageSelected(page),
                    onClick = { openPage(page) },
                    icon = if (page.drawable == null) page.vector else null,
                    drawable = page.drawable,
                    label = pageLabels.getValue(page),
                )
            }
        } + listOfNotNull(
            if (showMore) FloatingNavigationItem(
                selected = mediaShowing == null && moreSelected,
                onClick = { MediaPages.close(); onTabSelected(AppScreenTab.More) },
                icon = MoreTabIcon,
                label = moreLabel,
            ) else null,
        )
        val legacyNavigationItems = listOfNotNull(
            FloatingNavigationItem(
                selected = mediaShowing == null && selectedTab == AppScreenTab.Home,
                onClick = { MediaPages.close(); onTabSelected(AppScreenTab.Home) },
                icon = Icons.Filled.Home,
                label = stringResource(Res.string.compose_nav_home),
                focusName = "home",
            ),
            FloatingNavigationItem(
                selected = mediaShowing == null && selectedTab == AppScreenTab.Search,
                onClick = { MediaPages.close(); onTabSelected(AppScreenTab.Search) },
                drawable = Res.drawable.sidebar_search,
                label = stringResource(Res.string.compose_nav_search),
                focusName = "search",
            ),
            FloatingNavigationItem(
                selected = mediaShowing == null && selectedTab == AppScreenTab.Library,
                onClick = { MediaPages.close(); onTabSelected(AppScreenTab.Library) },
                drawable = Res.drawable.sidebar_library,
                label = stringResource(Res.string.compose_nav_library),
                focusName = "library",
            ),
            if (showLiveTvTab) FloatingNavigationItem(
                selected = mediaShowing == null && selectedTab == AppScreenTab.LiveTv,
                onClick = { MediaPages.close(); onTabSelected(AppScreenTab.LiveTv) },
                icon = Icons.Filled.LiveTv,
                label = liveTvLabel,
                focusName = "live_tv",
            ) else null,
            if (showSportsTab) FloatingNavigationItem(
                selected = mediaShowing == null && selectedTab == AppScreenTab.Sports,
                onClick = { MediaPages.close(); onTabSelected(AppScreenTab.Sports) },
                icon = Icons.Filled.SportsSoccer,
                label = sportsLabel,
                focusName = "sports",
            ) else null,
            if (useNativeNavigation && !useNativeTabBar && showNuTubeTab) FloatingNavigationItem(
                selected = mediaShowing == MediaPages.VIDEOS || selectedTab == AppScreenTab.NuTube,
                onClick = { onTabSelected(AppScreenTab.NuTube) },
                icon = Icons.Filled.OndemandVideo,
                label = nuTubeLabel,
            ) else null,
            if (useNativeNavigation && !useNativeTabBar && showMusicTab) FloatingNavigationItem(
                selected = mediaShowing == MediaPages.MUSIC || selectedTab == AppScreenTab.Music,
                onClick = { onTabSelected(AppScreenTab.Music) },
                icon = Icons.Filled.MusicNote,
                label = musicLabel,
            ) else null,
            FloatingNavigationItem(
                selected = mediaShowing == null && selectedTab == AppScreenTab.Settings,
                onClick = { MediaPages.close(); onTabSelected(AppScreenTab.Settings) },
                label = stringResource(if (isDesktop) Res.string.compose_nav_settings else Res.string.compose_nav_profile),
                focusName = "settings",
                content = { onClick ->
                    ProfileSwitcherTab(
                        selected = mediaShowing == null && selectedTab == AppScreenTab.Settings,
                        onClick = onClick,
                        onProfileSelected = onProfileSelected,
                        onAddProfileRequested = onAddProfileRequested,
                        hazeState = navBarHazeState,
                        onPopupStateChanged = { isTopProfileSwitcherOpen = it },
                        avatarSize = if (isDesktop && screenWidth < 800.dp) 26 else if (isDesktop && screenWidth > 1600.dp) 30 else 28,
                        popupBelowAnchor = isDesktop || isTabletLayout,
                    )
                },
            ),
        )
        val floatingNavigationItems = if (useMenu) menuItems else legacyNavigationItems
        // The music bar above the menu bar (while a song is loaded): pages leave room for it.
        var musicBarShown by remember { mutableStateOf(false) }
        val musicBarRoom = if (musicBarShown) MusicBarRoom else 0.dp

        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .alpha(if (initialHomeReady) 1f else 0f),
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0),
            bottomBar = {
                if (!isDesktop && !isTabletLayout && !useNativeBottomTabs && navBarStyleSetting == NavBarStyle.CLASSIC && useMenu) {
                    NuvioClassicNavigationBar(itemCount = floatingNavigationItems.size) {
                        barPages.forEach { page ->
                            val drawable = page.drawable
                            when {
                                page == MenuPage.Settings -> NavItem(
                                    selected = mediaShowing == null && selectedTab == AppScreenTab.Settings,
                                    onClick = { MediaPages.close(); onTabSelected(AppScreenTab.Settings) },
                                ) {
                                    ProfileSwitcherTab(
                                        selected = mediaShowing == null && selectedTab == AppScreenTab.Settings,
                                        onClick = { MediaPages.close(); onTabSelected(AppScreenTab.Settings) },
                                        onProfileSelected = onProfileSelected,
                                        onAddProfileRequested = onAddProfileRequested,
                                    )
                                }
                                drawable != null -> NavItem(
                                    selected = pageSelected(page),
                                    onClick = { openPage(page) },
                                    icon = drawable,
                                    contentDescription = pageLabels.getValue(page),
                                )
                                else -> NavItem(
                                    selected = pageSelected(page),
                                    onClick = { openPage(page) },
                                    icon = page.vector,
                                    contentDescription = pageLabels.getValue(page),
                                )
                            }
                        }
                        if (showMore) {
                            NavItem(
                                selected = mediaShowing == null && moreSelected,
                                onClick = { MediaPages.close(); onTabSelected(AppScreenTab.More) },
                                icon = MoreTabIcon,
                                contentDescription = moreLabel,
                            )
                        }
                    }
                } else if (!isDesktop && !isTabletLayout && !useNativeBottomTabs && navBarStyleSetting == NavBarStyle.CLASSIC) {
                    NuvioClassicNavigationBar(itemCount = floatingNavigationItems.size) {
                        NavItem(
                            selected = mediaShowing == null && selectedTab == AppScreenTab.Home,
                            onClick = { MediaPages.close(); onTabSelected(AppScreenTab.Home) },
                            icon = Icons.Filled.Home,
                            contentDescription = stringResource(Res.string.compose_nav_home),
                        )
                        NavItem(
                            selected = mediaShowing == null && selectedTab == AppScreenTab.Search,
                            onClick = { MediaPages.close(); onTabSelected(AppScreenTab.Search) },
                            icon = Res.drawable.sidebar_search,
                            contentDescription = stringResource(Res.string.compose_nav_search),
                        )
                        NavItem(
                            selected = mediaShowing == null && selectedTab == AppScreenTab.Library,
                            onClick = { MediaPages.close(); onTabSelected(AppScreenTab.Library) },
                            icon = Res.drawable.sidebar_library,
                            contentDescription = stringResource(Res.string.compose_nav_library),
                        )
                        if (showLiveTvTab) {
                            NavItem(
                                selected = mediaShowing == null && selectedTab == AppScreenTab.LiveTv,
                                onClick = { MediaPages.close(); onTabSelected(AppScreenTab.LiveTv) },
                                icon = Icons.Filled.LiveTv,
                                contentDescription = liveTvLabel,
                            )
                        }
                        if (showSportsTab) {
                            NavItem(
                                selected = mediaShowing == null && selectedTab == AppScreenTab.Sports,
                                onClick = { MediaPages.close(); onTabSelected(AppScreenTab.Sports) },
                                icon = Icons.Filled.SportsSoccer,
                                contentDescription = sportsLabel,
                            )
                        }
                        NavItem(
                            selected = mediaShowing == null && selectedTab == AppScreenTab.Settings,
                            onClick = { MediaPages.close(); onTabSelected(AppScreenTab.Settings) },
                        ) {
                            ProfileSwitcherTab(
                                selected = mediaShowing == null && selectedTab == AppScreenTab.Settings,
                                onClick = { MediaPages.close(); onTabSelected(AppScreenTab.Settings) },
                                onProfileSelected = onProfileSelected,
                                onAddProfileRequested = onAddProfileRequested,
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize()) {
                val requiresNavBarHaze = if (useDesktopTopBar) {
                    true
                } else if (isTabletLayout) {
                    useFloatingTopBar
                } else {
                    !useNativeBottomTabs && navBarStyleSetting != NavBarStyle.CLASSIC
                }
                val navBarUsesScrollState = !useDesktopSidebar && (
                    useDesktopTopBar ||
                        useFloatingTopBar ||
                        (!isDesktop && !isTabletLayout && !useNativeBottomTabs && navBarStyleSetting != NavBarStyle.CLASSIC)
                    )
                val shouldAttachNestedScroll = navBarUsesScrollState && if (isDesktop || isTabletLayout) {
                    true
                } else {
                    navBarStyleSetting == NavBarStyle.ADAPTIVE
                }
                CompositionLocalProvider(
                    LocalVerticalBarWidth provides if (useDesktopSidebar) contentStartPadding else LocalVerticalBarWidth.current,
                    LocalNuvioBottomNavigationOverlayPadding provides (
                        when {
                            useNativeNavigation && useNativeTabBar -> 0.dp
                            useNativeBottomTabs -> 49.dp
                            !isDesktop && !isTabletLayout && navBarStyleSetting != NavBarStyle.CLASSIC -> 72.dp
                            else -> 0.dp
                        } + musicBarRoom
                    ),
                    LocalNuvioNavBarScrollState provides if (navBarUsesScrollState) navBarScrollState else null,
                ) {
                    AppTabHost(
                        selectedTab = selectedTab,
                        requests = requests,
                        state = state.copy(
                            tabsRouteActiveState = tabsRouteActiveState,
                            topChromePadding = topChromePadding,
                        ),
                        actions = tabActions,
                        showsNativeProfileControl = useNativeNavigation && useNativeTabBar,
                        modifier = Modifier
                            .fillMaxSize()
                            .then(
                                when {
                                    MediaPages.hostedInline -> Modifier.clearAndSetSemantics {}
                                    requiresNavBarHaze -> Modifier.hazeSource(state = navBarHazeState)
                                    else -> Modifier
                                },
                            )
                            .then(if (shouldAttachNestedScroll) Modifier.nestedScroll(navBarScrollState.nestedScrollConnection) else Modifier)
                            .padding(innerPadding)
                            .padding(start = contentStartPadding),
                    )
                }

                if (useDesktopSidebar) {
                    DesktopHoverSidebarHost(
                        selectedTab = selectedTab,
                        showLiveTv = showLiveTvTab,
                        showSports = showSportsTab,
                        navBarStyleSetting = navBarStyleSetting,
                        onTabSelected = onTabSelected,
                        onProfileSelected = onProfileSelected,
                        onAddProfileRequested = onAddProfileRequested,
                        modifier = Modifier.align(Alignment.CenterStart),
                    )
                }

                // NuTube or Music opened from the menu bar (or a menu-bar page): a page here, under the bar.
                if (useMenu && !isTabletLayout && !useNativeBottomTabs && rootRouteActive) {
                    val barRoom = if (navBarStyleSetting != NavBarStyle.CLASSIC) {
                        72.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                    } else 0.dp
                    MediaPagesInline(Modifier.fillMaxSize().padding(innerPadding).padding(bottom = barRoom + musicBarRoom))
                }

                // Music playing: its bar sits just above the menu bar on every page.
                val musicBar = MediaPages.musicBar
                if (musicBar != null && rootRouteActive && !useNativeBottomTabs) {
                    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                    val above = when {
                        isTabletLayout -> navBottom + 8.dp
                        navBarStyleSetting != NavBarStyle.CLASSIC -> navBottom + 72.dp
                        else -> innerPadding.calculateBottomPadding() + 6.dp
                    }
                    val shown = musicBar(
                        Modifier.align(Alignment.BottomCenter).widthIn(max = 560.dp).fillMaxWidth().padding(bottom = above),
                    )
                    SideEffect { musicBarShown = shown }
                } else {
                    SideEffect { musicBarShown = false }
                }

                if (isTabletLayout && !useNativeBottomTabs && !isDesktop) {
                    val tabletNavBarScrollState = remember { NuvioNavBarScrollState().apply { collapse() } }
                    FloatingNavigationBar(
                        modifier = Modifier.align(Alignment.TopCenter).widthIn(max = 416.dp),
                        scrollState = tabletNavBarScrollState,
                        hazeState = navBarHazeState,
                        contentPadding = PaddingValues(
                            top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 10.dp,
                            bottom = 8.dp,
                        ),
                        compactSize = true,
                        items = floatingNavigationItems,
                        glowEnabled = navBarGlowEnabled,
                    )
                }

                if (useDesktopTopBar) {
                    DesktopNavigationBar(
                        items = floatingNavigationItems,
                        modifier = Modifier.align(Alignment.TopCenter),
                        contentPadding = PaddingValues(
                            top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 10.dp,
                            bottom = 8.dp,
                        ),
                        scrollState = navBarScrollState,
                        hazeState = navBarHazeState,
                        navBarStyle = navBarStyleSetting,
                        isHeroEnabled = homeCatalogSettingsUiState.heroEnabled,
                        profileSwitcherOpen = isTopProfileSwitcherOpen,
                        windowWidth = screenWidth,
                        glowEnabled = navBarGlowEnabled,
                    )
                }

                if (!isDesktop && !isTabletLayout && !useNativeBottomTabs && navBarStyleSetting != NavBarStyle.CLASSIC) {
                    when (navBarStyleSetting) {
                        NavBarStyle.EXPANDED -> navBarScrollState.expand()
                        NavBarStyle.COMPACT -> navBarScrollState.collapse()
                        else -> {}
                    }
                    FloatingNavigationBar(
                        modifier = Modifier.align(Alignment.BottomCenter),
                        scrollState = navBarScrollState,
                        hazeState = if (MediaPages.hostedInline) null else navBarHazeState,
                        items = floatingNavigationItems,
                        glowEnabled = navBarGlowEnabled,
                    )
                }
            }
        }
    }
}

@Composable
private fun DesktopHoverSidebarHost(
    selectedTab: AppScreenTab,
    showLiveTv: Boolean,
    showSports: Boolean,
    navBarStyleSetting: NavBarStyle,
    onTabSelected: (AppScreenTab) -> Unit,
    onProfileSelected: (NuvioProfile) -> Unit,
    onAddProfileRequested: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sidebarHoverSource = remember { MutableInteractionSource() }
    val isSidebarHovered by sidebarHoverSource.collectIsHoveredAsState()
    var isProfileStackVisible by remember { mutableStateOf(false) }

    val isSidebarExpanded = when (navBarStyleSetting) {
        NavBarStyle.EXPANDED -> true
        NavBarStyle.COMPACT -> isProfileStackVisible
        else -> isSidebarHovered || isProfileStackVisible
    }

    val expansion by animateFloatAsState(
        targetValue = if (isSidebarExpanded) 1f else 0f,
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "desktop_sidebar_expansion",
    )

    DesktopHoverSidebar(
        selectedTab = selectedTab,
        showLiveTv = showLiveTv,
        showSports = showSports,
        onTabSelected = onTabSelected,
        onProfileSelected = onProfileSelected,
        onAddProfileRequested = onAddProfileRequested,
        sidebarExpanded = isSidebarExpanded,
        sidebarWidth = lerp(DesktopSidebarCollapsedWidth, DesktopSidebarExpandedWidth, expansion),
        backgroundAlpha = when {
            selectedTab != AppScreenTab.Home -> 1f
            navBarStyleSetting == NavBarStyle.EXPANDED -> 0f
            else -> expansion
        },
        hoverSource = sidebarHoverSource,
        profileStackVisible = isProfileStackVisible,
        onProfileStackVisibleChange = { isProfileStackVisible = it },
        modifier = modifier,
    )
}

/** Height the music bar takes above the menu bar, left free at the bottom of pages. */
private val MusicBarRoom = 66.dp
