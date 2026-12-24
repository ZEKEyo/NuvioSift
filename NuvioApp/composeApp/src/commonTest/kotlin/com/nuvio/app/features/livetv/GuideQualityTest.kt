/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.model.ChannelPlacement
import com.nuvio.app.features.livetv.model.GuideQuality
import com.nuvio.app.features.livetv.model.LiveChannel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GuideQualityTest {
    private val station = LiveChannel("station", "a", "Test", "News HD", null, null, null, "g", "UHD", 1, "")

    @Test fun measuredQualityWinsForEveryCopyWithoutLookingUpAStream() {
        val copy = station.copy(key = ChannelPlacement.keyFor(station.key, "other"))
        val measured = GuideQuality.lastPlayed(copy, mapOf(station.key to "1920×1080 · 59.94 fps"))
        assertEquals("FHD", GuideQuality.badge(copy, measured))
        assertEquals("SD", GuideQuality.badge(station, "SD"))
        assertEquals("4K", GuideQuality.badge(station, "3840×2160"))
    }

    @Test fun announcementUsesTheNameFirstAndSkipsUnknownQuality() {
        assertEquals("HD", GuideQuality.badge(station, null))
        assertEquals("FHD", GuideQuality.of("News ᶠᴴᴰ"))
        assertEquals("4K", GuideQuality.of("News", "Movies UHD"))
        assertEquals("SD", GuideQuality.of("News 480p"))
        assertNull(GuideQuality.of("HDNet", "Movies"))
    }
}
