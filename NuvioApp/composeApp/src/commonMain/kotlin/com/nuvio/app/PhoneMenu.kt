package com.nuvio.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioDragHandle
import com.nuvio.app.core.ui.NuvioReorderableItem
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.data.PrefValue
import com.nuvio.app.features.livetv.data.str
import com.nuvio.app.features.livetv.model.LiveTvSettings
import com.nuvio.app.features.livetv.ondemand.OnDemandRepository
import com.nuvio.app.features.livetv.sports.SportsRepository
import com.nuvio.app.features.livetv.ui.MediaPages
import com.nuvio.app.features.settings.SettingsGroup
import com.nuvio.app.features.settings.SettingsGroupDivider
import com.nuvio.app.features.settings.SettingsNavigationRow
import com.nuvio.app.features.settings.SettingsSection
import com.nuvio.app.features.settings.settingsCardSegment
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_nav_home
import nuvio.composeapp.generated.resources.compose_nav_library
import nuvio.composeapp.generated.resources.compose_nav_search
import nuvio.composeapp.generated.resources.compose_settings_page_root
import nuvio.composeapp.generated.resources.compose_settings_root_downloads_title
import nuvio.composeapp.generated.resources.compose_settings_root_switch_profile_title
import nuvio.composeapp.generated.resources.livetv_calendar
import nuvio.composeapp.generated.resources.livetv_on_demand
import nuvio.composeapp.generated.resources.livetv_recordings
import nuvio.composeapp.generated.resources.livetv_sports
import nuvio.composeapp.generated.resources.livetv_title
import nuvio.composeapp.generated.resources.mobile_music_enabled
import nuvio.composeapp.generated.resources.mobile_videos_enabled
import nuvio.composeapp.generated.resources.phone_menu_bar
import nuvio.composeapp.generated.resources.phone_menu_drag
import nuvio.composeapp.generated.resources.phone_menu_edit
import nuvio.composeapp.generated.resources.phone_menu_hint
import nuvio.composeapp.generated.resources.phone_menu_more
import nuvio.composeapp.generated.resources.phone_menu_moved
import nuvio.composeapp.generated.resources.phone_menu_off
import nuvio.composeapp.generated.resources.phone_menu_pages
import nuvio.composeapp.generated.resources.phone_menu_reset
import nuvio.composeapp.generated.resources.phone_menu_section_app
import nuvio.composeapp.generated.resources.sidebar_library
import nuvio.composeapp.generated.resources.sidebar_search
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * The phone's menu bar (Settings › Menu & Features): which pages sit in the bottom bar (up to
 * [PhoneMenu.MAX_BAR]) and which under More, in the order chosen. [tab] is the page's own tab;
 * pages without one open their screen when tapped.
 */
internal enum class MenuPage(val id: String, val tab: AppScreenTab?) {
    Home("home", AppScreenTab.Home),
    Search("search", AppScreenTab.Search),
    Library("library", AppScreenTab.Library),
    LiveTv("livetv", AppScreenTab.LiveTv),
    Sports("sports", AppScreenTab.Sports),
    OnDemand("ondemand", null),
    Calendar("calendar", null),
    Recordings("recordings", null),
    Downloads("downloads", null),
    NuTube("nutube", null),
    Music("music", null),
    Settings("settings", AppScreenTab.Settings),
    ;

    val canTurnOff: Boolean get() = this != Home && this != Settings

    /** Hiding these shortcuts must leave their other entry points and background work intact. */
    val localShortcut: Boolean get() = when (this) {
        Search, Library, Calendar, Recordings, Downloads -> true
        else -> false
    }

    companion object {
        fun ofId(id: String): MenuPage? = entries.firstOrNull { it.id == id }
        fun ofTab(tab: AppScreenTab): MenuPage? = entries.firstOrNull { it.tab == tab }
    }
}

internal data class PhoneMenuLayout(
    val order: List<MenuPage>,
    val bar: Set<MenuPage>,
    val hidden: Set<MenuPage> = emptySet(),
)

internal object PhoneMenu {
    const val MAX_BAR = 5
    private const val ROW_KEY = "phone_menu:"

    /** The menu setup controls Android navigation and the order/visibility of iOS root tabs. */
    val supported: Boolean get() = true

    private val _inUse = MutableStateFlow(false)
    /** True while the app's bar follows this setup (so Live TV can drop its page buttons). */
    val inUse: StateFlow<Boolean> = _inUse.asStateFlow()
    fun setInUse(value: Boolean) { _inUse.value = value }

    val defaultLayout = PhoneMenuLayout(
        order = MenuPage.entries.toList(),
        bar = setOf(MenuPage.Home, MenuPage.Search, MenuPage.Library, MenuPage.LiveTv, MenuPage.Sports),
    )

    /** Kept on this device for each profile (how a phone's bar looks is the phone's own choice). */
    private fun key(profile: Int = LiveTvPreferences.activeProfile.value) = "phone_menu_p$profile"

    val layout: Flow<PhoneMenuLayout> =
        combine(LiveTvPreferences.rawDevice, LiveTvPreferences.activeProfile) { device, profile ->
            decode(device.str(key(profile)))
        }

    fun current(): PhoneMenuLayout = decode(LiveTvPreferences.rawDevice.value.str(key()))

    fun decode(raw: String?): PhoneMenuLayout {
        if (raw.isNullOrBlank()) return defaultLayout
        val order = mutableListOf<MenuPage>()
        val bar = mutableSetOf<MenuPage>()
        val hidden = mutableSetOf<MenuPage>()
        raw.split(',').forEach { part ->
            val page = MenuPage.ofId(part.substringBefore(':').trim()) ?: return@forEach
            if (page in order) return@forEach
            order += page
            when (part.substringAfter(':', "bar").trim()) {
                "bar" -> bar += page
                "off" -> if (page.localShortcut) hidden += page
            }
        }
        // Pages added in a later version go at the end, under More.
        MenuPage.entries.filter { it !in order }.forEach { order += it }
        // Home is always first and always in the bar.
        order.remove(MenuPage.Home)
        order.add(0, MenuPage.Home)
        bar += MenuPage.Home
        return PhoneMenuLayout(order, bar, hidden)
    }

    fun encode(layout: PhoneMenuLayout): String =
        layout.order.joinToString(",") { page ->
            when (page) {
                in layout.hidden -> "${page.id}:off"
                in layout.bar -> "${page.id}:bar"
                else -> "${page.id}:more"
            }
        }

    /** Bumped on every change, so the Menu & Features list (a lazy list) redraws in the new order. */
    private val changes = androidx.compose.runtime.mutableIntStateOf(0)

    /** [current], read so that a lazy list's item builder follows changes. */
    fun observedLayout(): PhoneMenuLayout {
        changes.intValue
        return current()
    }

    private fun save(layout: PhoneMenuLayout) {
        val k = key()
        LiveTvPreferences.editDevice { it[k] = PrefValue.Str(encode(layout)) }
        changes.intValue++
    }

    fun reset() {
        val k = key()
        LiveTvPreferences.editDevice { it.remove(k) }
        changes.intValue++
    }

    /** The pages that show in the bar, in order, and whether More is needed for the rest. */
    fun barPages(layout: PhoneMenuLayout, visible: Set<MenuPage>): List<MenuPage> =
        layout.order.filter { it in visible && it !in layout.hidden && it in layout.bar }.take(MAX_BAR)

    fun morePages(layout: PhoneMenuLayout, visible: Set<MenuPage>): List<MenuPage> {
        val bar = barPages(layout, visible).toSet()
        return layout.order.filter { it in visible && it !in layout.hidden && it !in bar }
    }

    /** Ordered iOS root destinations; SwiftUI moves items after the fifth into its native More list. */
    fun nativeTabOrder(layout: PhoneMenuLayout, visible: Set<MenuPage>): String =
        layout.order.mapNotNull { page ->
            if (page !in visible) return@mapNotNull null
            when (page) {
                MenuPage.Home -> AppScreenTab.Home.name
                MenuPage.Search -> AppScreenTab.Search.name
                MenuPage.Library -> AppScreenTab.Library.name
                MenuPage.LiveTv -> AppScreenTab.LiveTv.name
                MenuPage.Sports -> AppScreenTab.Sports.name
                MenuPage.NuTube -> AppScreenTab.NuTube.name
                MenuPage.Music -> AppScreenTab.Music.name
                else -> null
            }
        }.distinct().joinToString(",")

    /**
     * Puts [page] in the bar or under More. A full bar makes room by moving its last page (never
     * Home) to More; that page is returned so the person can be told.
     */
    fun setPlace(page: MenuPage, inBar: Boolean, visible: Set<MenuPage>): MenuPage? {
        if (page == MenuPage.Home) return null
        val l = current()
        var bar = if (inBar) l.bar + page else l.bar - page
        var moved: MenuPage? = null
        if (inBar) {
            val shown = l.order.filter { it in bar && (it in visible || it == page) }.take(MAX_BAR + 1)
            if (shown.size > MAX_BAR) {
                moved = shown.lastOrNull { it != page && it != MenuPage.Home }
                if (moved != null) bar = bar - moved
            }
        }
        if (bar != l.bar || page in l.hidden) save(l.copy(bar = bar, hidden = l.hidden - page))
        return moved
    }

    fun isRowKey(key: Any): Boolean = key is String && key.startsWith(ROW_KEY)
    fun rowKey(page: MenuPage) = ROW_KEY + page.id

    /** Drag to reorder in Menu & Features. Home stays first. */
    fun moveByKey(fromKey: Any, toKey: Any): Boolean {
        val from = MenuPage.ofId((fromKey as? String)?.removePrefix(ROW_KEY) ?: return false) ?: return false
        val to = MenuPage.ofId((toKey as? String)?.removePrefix(ROW_KEY) ?: return false) ?: return false
        if (from == MenuPage.Home || to == MenuPage.Home || from == to) return false
        val l = current()
        val order = l.order.toMutableList()
        val target = order.indexOf(to)
        order.remove(from)
        order.add(target, from)
        save(l.copy(order = order))
        return true
    }

    fun isOn(page: MenuPage, layout: PhoneMenuLayout, live: LiveTvSettings, sportsOn: Boolean): Boolean =
        when (page) {
            MenuPage.LiveTv -> live.showInSidebar
            MenuPage.Sports -> sportsOn
            MenuPage.OnDemand -> live.onDemandEnabled
            MenuPage.NuTube -> live.videosEnabled
            MenuPage.Music -> live.musicEnabled
            else -> page !in layout.hidden
        }

    fun turnOff(page: MenuPage) {
        if (!page.canTurnOff) return
        if (page.localShortcut) {
            val layout = current()
            save(layout.copy(bar = layout.bar - page, hidden = layout.hidden + page))
        } else {
            setFeatureEnabled(page, false)
        }
    }

    fun setFeatureEnabled(page: MenuPage, on: Boolean) {
        when (page) {
            MenuPage.LiveTv -> LiveTvPreferences.updateSettings { it.copy(showInSidebar = on) }
            MenuPage.Sports -> SportsRepository.updateSettings { it.copy(showInSidebar = on) }
            MenuPage.OnDemand -> LiveTvPreferences.updateSettings { it.copy(onDemandEnabled = on) }
            MenuPage.NuTube -> LiveTvPreferences.updateSettings { it.copy(videosEnabled = on) }
            MenuPage.Music -> LiveTvPreferences.updateSettings { it.copy(musicEnabled = on) }
            else -> Unit
        }
    }
}

/** Pages that exist right now: switched on, and with something to show. */
@Composable
internal fun rememberVisibleMenuPages(): Set<MenuPage> {
    val live by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    val sports by remember { SportsRepository.settings }.collectAsStateWithLifecycle()
    val playlists by LiveTvPreferences.playlists.collectAsStateWithLifecycle()
    val hasOnDemand by OnDemandRepository.hasContent.collectAsStateWithLifecycle()
    val onDemand = live.onDemandEnabled && (hasOnDemand || playlists.any { it.enabled && it.importVod })
    return remember(live.showInSidebar, sports.showInSidebar, live.videosEnabled, live.musicEnabled, onDemand) {
        MenuPage.entries.filter { page ->
            when (page) {
                MenuPage.LiveTv -> live.showInSidebar
                MenuPage.Sports -> sports.showInSidebar
                MenuPage.OnDemand -> onDemand
                MenuPage.Recordings -> live.showInSidebar
                MenuPage.NuTube -> MediaPages.videosAvailable && live.videosEnabled
                MenuPage.Music -> MediaPages.available && live.musicEnabled
                else -> true
            }
        }.toSet()
    }
}

@Composable
internal fun MenuPage.label(): String = stringResource(
    when (this) {
        MenuPage.Home -> Res.string.compose_nav_home
        MenuPage.Search -> Res.string.compose_nav_search
        MenuPage.Library -> Res.string.compose_nav_library
        MenuPage.LiveTv -> Res.string.livetv_title
        MenuPage.Sports -> Res.string.livetv_sports
        MenuPage.OnDemand -> Res.string.livetv_on_demand
        MenuPage.Calendar -> Res.string.livetv_calendar
        MenuPage.Recordings -> Res.string.livetv_recordings
        MenuPage.Downloads -> Res.string.compose_settings_root_downloads_title
        MenuPage.NuTube -> Res.string.mobile_videos_enabled
        MenuPage.Music -> Res.string.mobile_music_enabled
        MenuPage.Settings -> Res.string.compose_settings_page_root
    },
)

/** Search and Library use Nuvio's own drawings; the rest are Material icons. */
internal val MenuPage.drawable: DrawableResource?
    get() = when (this) {
        MenuPage.Search -> Res.drawable.sidebar_search
        MenuPage.Library -> Res.drawable.sidebar_library
        else -> null
    }

internal val MenuPage.vector: ImageVector
    get() = when (this) {
        MenuPage.Home -> Icons.Filled.Home
        MenuPage.Search -> Icons.Filled.Home // drawn from [drawable]
        MenuPage.Library -> Icons.Filled.Home // drawn from [drawable]
        MenuPage.LiveTv -> Icons.Filled.LiveTv
        MenuPage.Sports -> Icons.Filled.SportsSoccer
        MenuPage.OnDemand -> Icons.Filled.Movie
        MenuPage.Calendar -> Icons.Filled.CalendarMonth
        MenuPage.Recordings -> Icons.Filled.FiberManualRecord
        MenuPage.Downloads -> Icons.Filled.Download
        MenuPage.NuTube -> Icons.Filled.OndemandVideo
        MenuPage.Music -> Icons.Filled.MusicNote
        MenuPage.Settings -> Icons.Rounded.Settings
    }

/** The More tab's icon: four squares ("all pages"), not three dots (those mean "options"). */
internal val MoreTabIcon: ImageVector get() = Icons.Filled.GridView

@Composable
private fun MenuPageIcon(page: MenuPage, tint: androidx.compose.ui.graphics.Color) {
    val d = page.drawable
    if (d != null) Icon(painterResource(d), contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
    else Icon(page.vector, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
}

/**
 * The More tab: every page that isn't in the bar, then Settings (when it isn't in the bar),
 * Switch Profile and Edit menu.
 */
@Composable
internal fun MoreScreen(
    onOpenPage: (MenuPage) -> Unit,
    onEditMenu: () -> Unit,
    onSwitchProfile: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val layout by remember { PhoneMenu.layout }.collectAsStateWithLifecycle(PhoneMenu.current())
    val visible = rememberVisibleMenuPages()
    val more = PhoneMenu.morePages(layout, visible)
    val pages = more.filter { it != MenuPage.Settings }
    val settingsHere = MenuPage.Settings in more
    NuvioScreen(titleAddsStatusBar = true, modifier = modifier.fillMaxSize()) {
        stickyHeader {
            NuvioScreenHeader(title = stringResource(Res.string.phone_menu_more))
        }
        if (pages.isNotEmpty()) item(key = "more_pages") {
            SettingsSection(title = stringResource(Res.string.phone_menu_pages), isTablet = false) {
                SettingsGroup(isTablet = false) {
                    pages.forEachIndexed { i, page ->
                        if (i > 0) SettingsGroupDivider(isTablet = false)
                        val d = page.drawable
                        SettingsNavigationRow(
                            title = page.label(),
                            description = null,
                            icon = if (d == null) page.vector else null,
                            iconPainter = d?.let { painterResource(it) },
                            isTablet = false,
                            onClick = { onOpenPage(page) },
                        )
                    }
                }
            }
        }
        item(key = "more_app") {
            SettingsSection(title = stringResource(Res.string.phone_menu_section_app), isTablet = false) {
                SettingsGroup(isTablet = false) {
                    var first = true
                    if (settingsHere) {
                        SettingsNavigationRow(
                            title = MenuPage.Settings.label(),
                            description = null,
                            icon = MenuPage.Settings.vector,
                            isTablet = false,
                            onClick = { onOpenPage(MenuPage.Settings) },
                        )
                        first = false
                    }
                    if (onSwitchProfile != null) {
                        if (!first) SettingsGroupDivider(isTablet = false)
                        SettingsNavigationRow(
                            title = stringResource(Res.string.compose_settings_root_switch_profile_title),
                            description = null,
                            icon = Icons.Filled.People,
                            isTablet = false,
                            onClick = onSwitchProfile,
                        )
                        first = false
                    }
                    if (!first) SettingsGroupDivider(isTablet = false)
                    SettingsNavigationRow(
                        title = stringResource(Res.string.phone_menu_edit),
                        description = null,
                        icon = Icons.Filled.Edit,
                        isTablet = false,
                        onClick = onEditMenu,
                    )
                }
            }
        }
    }
}

/** Settings › Menu & Features: Bar / More / Off for each page, and drag to change the order. */
internal fun LazyListScope.phoneMenuSettingsContent(isTablet: Boolean) {
    item(key = "phone_menu_header") {
        val tokens = MaterialTheme.nuvio
        SettingsSection(
            title = stringResource(Res.string.phone_menu_pages),
            isTablet = isTablet,
            actions = {
                Text(
                    text = stringResource(Res.string.phone_menu_reset),
                    style = MaterialTheme.typography.labelLarge,
                    color = tokens.colors.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button) { PhoneMenu.reset() }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                )
            },
        ) {
            Text(
                text = if (isIos) {
                    "Enabled tabs follow this order. iOS puts tabs after the fifth under More."
                } else {
                    stringResource(Res.string.phone_menu_hint, PhoneMenu.MAX_BAR)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textMuted,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            )
        }
    }
    // iOS configures root tabs only; Android also exposes Live TV subpages here.
    val nativeTabPages = setOf(
        MenuPage.Home, MenuPage.Search, MenuPage.Library, MenuPage.LiveTv,
        MenuPage.Sports, MenuPage.NuTube, MenuPage.Music,
    )
    val pages = PhoneMenu.observedLayout().order.filter { page ->
        (if (isIos) page in nativeTabPages else true) &&
            (page != MenuPage.NuTube || MediaPages.videosAvailable) &&
            (page != MenuPage.Music || MediaPages.available)
    }
    itemsIndexed(pages, key = { _, p -> PhoneMenu.rowKey(p) }) { index, page ->
        val layout by remember { PhoneMenu.layout }.collectAsStateWithLifecycle(PhoneMenu.current())
        PhoneMenuRow(
            page,
            layout,
            isFirst = index == 0,
            isLast = index == pages.lastIndex,
            isTablet = isTablet,
            isNativeTabs = isIos,
        )
    }
}

@Composable
private fun androidx.compose.foundation.lazy.LazyItemScope.PhoneMenuRow(
    page: MenuPage,
    layout: PhoneMenuLayout,
    isFirst: Boolean,
    isLast: Boolean,
    isTablet: Boolean,
    isNativeTabs: Boolean,
) {
    val tokens = MaterialTheme.nuvio
    val live by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    val sports by remember { SportsRepository.settings }.collectAsStateWithLifecycle()
    val visible = rememberVisibleMenuPages()
    val movedText = stringResource(Res.string.phone_menu_moved)
    val labels = MenuPage.entries.associateWith { it.label() }
    val on = PhoneMenu.isOn(page, layout, live, sports.showInSidebar)
    val inBar = page in layout.bar
    NuvioReorderableItem(key = PhoneMenu.rowKey(page), enabled = page != MenuPage.Home) { handle, dragging ->
        Column(modifier = Modifier.settingsCardSegment(isFirst = isFirst, isLast = isLast, isLifted = dragging)) {
            if (!isFirst) SettingsGroupDivider(isTablet = isTablet)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(start = if (isTablet) 20.dp else 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MenuPageIcon(page, if (on) tokens.colors.accent else tokens.colors.textMuted)
                Spacer(Modifier.width(14.dp))
                Text(
                    text = page.label(),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (on) tokens.colors.textPrimary else tokens.colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (page != MenuPage.Home) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (isNativeTabs) {
                            if (page.canTurnOff) {
                                PlaceChip("On", selected = on) { PhoneMenu.setFeatureEnabled(page, true) }
                                PlaceChip(stringResource(Res.string.phone_menu_off), selected = !on) {
                                    PhoneMenu.turnOff(page)
                                }
                            }
                        } else {
                            PlaceChip(stringResource(Res.string.phone_menu_bar), selected = on && inBar) {
                                if (!on) PhoneMenu.setFeatureEnabled(page, true)
                                PhoneMenu.setPlace(page, true, visible + page)?.let { moved ->
                                    NuvioToastController.show(movedText.replace("%1\$s", labels.getValue(moved)))
                                }
                            }
                            PlaceChip(stringResource(Res.string.phone_menu_more), selected = on && !inBar) {
                                if (!on) PhoneMenu.setFeatureEnabled(page, true)
                                PhoneMenu.setPlace(page, false, visible)
                            }
                            if (page.canTurnOff) {
                                PlaceChip(stringResource(Res.string.phone_menu_off), selected = !on) {
                                    PhoneMenu.turnOff(page)
                                }
                            }
                        }
                    }
                    if (handle != null) {
                        with(handle) {
                            NuvioDragHandle(
                                contentDescription = stringResource(Res.string.phone_menu_drag),
                                tint = tokens.colors.textMuted,
                            )
                        }
                    }
                } else {
                    Spacer(Modifier.width(48.dp))
                }
            }
        }
    }
}

@Composable
private fun PlaceChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    val shape = RoundedCornerShape(50)
    Box(
        modifier = Modifier
            .heightIn(min = 32.dp)
            .clip(shape)
            .then(
                if (selected) Modifier.background(tokens.colors.accent, shape)
                else Modifier.border(1.dp, tokens.colors.borderDefault, shape),
            )
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) tokens.colors.onAccent else tokens.colors.textSecondary,
            maxLines = 1,
        )
    }
}
