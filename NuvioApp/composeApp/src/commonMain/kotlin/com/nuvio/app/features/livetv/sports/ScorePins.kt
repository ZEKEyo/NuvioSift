/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv.sports

/** Ephemeral per-profile selection. Keep only identifiers, never the game or its streams. */
data class ScorePins(val profile: Int = -1, val ids: List<String> = emptyList()) {
    fun toggle(owner: Int, event: String): ScorePins {
        val current = ids.takeIf { owner == profile }.orEmpty()
        return ScorePins(owner, if (event in current) current - event else (current + event).takeLast(3))
    }

    fun visible(owner: Int, settings: SportsSettings): List<String> =
        if (owner == profile && settings.showInSidebar && !settings.hideScores && settings.pinnedScores != false)
            ids else emptyList()
}
