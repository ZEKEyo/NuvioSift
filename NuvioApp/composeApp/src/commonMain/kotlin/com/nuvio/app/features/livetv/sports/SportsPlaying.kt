/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv.sports

/** A network hint or the nearest kickoff does not establish what the shared player is showing. */
internal fun playingEventId(
    playingKey: String?,
    events: List<SportsEvent>,
    matches: Map<String, List<ChannelMatch>>,
    now: Long,
    picked: String? = null,
): String? {
    if (playingKey == null) return null
    var best = 0
    var result: String? = null
    for (event in events) {
        if (event.state != GameState.LIVE) continue
        if (event.id == picked) return event.id
        for (match in matches[event.id].orEmpty()) {
            if (match.channel.key != playingKey || !match.sure) continue
            val listing = match.program
            // Prefer a current listing to a named event feed. Ties between games are ambiguous.
            val rank = when {
                listing != null && (now < listing.startMs || now >= listing.stopMs) -> continue
                listing != null && match.how is MatchReason.Guide -> 2
                match.how == MatchReason.ChannelName || match.how is MatchReason.FromAddon -> 1
                else -> continue
            }
            if (rank > best) {
                best = rank
                result = event.id
            } else if (rank == best && result != event.id) {
                result = null
            }
        }
    }
    return result
}
