/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv.sports

/** Android installs the on-demand resolver. Other platforms continue using the feed URLs. */
internal object SportsArtwork {
    var crest: (suspend (TeamInfo) -> String?)? = null
    var league: (suspend (League, String?) -> String?)? = null
}
