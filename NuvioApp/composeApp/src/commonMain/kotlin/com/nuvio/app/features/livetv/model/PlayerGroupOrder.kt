/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv.model

// Adapted from the TV play bar. Use its wire format so settings travel in both directions.
/** One list in the play bar's Channel Row: Recently watched, Favorites, or one of your groups. */
internal data class PanelRowList(val id: String, val on: Boolean)

/** Reading and writing [LiveTvSettings.panelRowLists]. */
internal object PanelRowLists {
    const val RECENT = ChannelGroup.RECENT
    const val FAVORITES = ChannelGroup.FAVORITES

    /** Every list, on or off, in order. Recently watched and Favorites are always there. */
    fun parse(s: LiveTvSettings): List<PanelRowList> {
        if (s.panelRowLists.isBlank()) {
            // Before lists could be picked: the one list the old setting chose.
            return if (s.panelRow == "FAVORITES") listOf(PanelRowList(FAVORITES, true), PanelRowList(RECENT, false))
            else listOf(PanelRowList(RECENT, true), PanelRowList(FAVORITES, false))
        }
        val out = s.panelRowLists.split('\n').mapNotNull { line ->
            val bar = line.indexOf('|')
            if (bar < 1 || bar == line.lastIndex) null else PanelRowList(line.substring(bar + 1), line.substring(0, bar) == "1")
        }.distinctBy { it.id }.toMutableList()
        if (out.none { it.id == RECENT }) out += PanelRowList(RECENT, false)
        if (out.none { it.id == FAVORITES }) out += PanelRowList(FAVORITES, false)
        return out
    }

    fun encode(lists: List<PanelRowList>): String =
        lists.joinToString("\n") { (if (it.on) "1|" else "0|") + it.id }

    fun shown(s: LiveTvSettings): Boolean = s.panelRow != "OFF"

    /** The row on or off, keeping its lists as they are. */
    fun setShown(s: LiveTvSettings, on: Boolean): LiveTvSettings =
        s.copy(panelRow = if (on) "RECENT" else "OFF", panelRowLists = encode(parse(s)))

    fun withLists(s: LiveTvSettings, lists: List<PanelRowList>): LiveTvSettings =
        s.copy(panelRowLists = encode(lists))
}

/** Only offer groups the active playlist and parental controls have already admitted. */
internal fun panelShortcuts(settings: LiveTvSettings, available: Set<String>): List<String> =
    if (!PanelRowLists.shown(settings)) emptyList() else PanelRowLists.parse(settings)
        .filter { it.on && it.id in available }.map { it.id }

internal fun openingShortcut(settings: LiveTvSettings, available: Set<String>): String? {
    val ids = panelShortcuts(settings, available)
    return settings.panelRowLast.takeIf { settings.panelRowOpens == "last" && it in ids }
        ?: ids.firstOrNull()
}
