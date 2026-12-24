/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.data.*
import com.nuvio.app.features.livetv.model.PlaylistSource
import com.nuvio.app.features.livetv.sync.LiveTvDriveSync
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GuideBadgeSyncTest {
    private val key = LiveTvKeys.showQualityBadges
    private val alias = MobileSetupSettings.LAYOUT + key
    private fun bool(value: Boolean) = buildJsonObject { put("t", "b"); put("v", value) }
    private fun phone(saved: Map<String, PrefValue> = emptyMap()) =
        LiveTvPreferencesStore().apply { installPersistence({ saved }, {}) }

    private fun merge(base: JsonObject?, local: JsonObject, remote: JsonObject) =
        LiveTvDriveSync.merge(base, local, remote, localWinsWithoutBase = false, removedHere = emptySet())

    @Test fun freshAndMigratedPhonesDoNotInventAnIndependentBadgeChoice() {
        val fresh = phone()
        assertTrue(fresh.currentSettings().showQualityBadges)
        assertFalse(key in fresh.exportForSync())
        val legacy = phone(mapOf(key to PrefValue.Bool(false)))
        assertFalse(legacy.currentSettings().showQualityBadges)
        assertFalse(alias in legacy.exportForSync())
    }

    @Test fun incomingTvChoiceSurvivesRepeatedImportsAndAnUnrelatedPhoneEdit() {
        for (hasPlaylist in listOf(false, true)) for (enabled in listOf(false, true)) {
            val mobile = phone()
            val old = buildJsonObject {
                put(key, bool(!enabled))
                put(alias, bool(!enabled))
                if (hasPlaylist) put(LiveTvKeys.playlists, buildJsonObject {
                    put("t", "str")
                    put("v", LiveTvCodec.encodePlaylists(listOf(PlaylistSource("a", "Test", "https://example.invalid/list"))))
                })
            }
            mobile.importFromSync(old)
            val tv = JsonObject(old + (key to bool(enabled)))
            var base = old
            repeat(3) {
                val received = merge(base, mobile.exportForSync(), tv)
                mobile.importFromSync(received)
                assertEquals(enabled, mobile.currentSettings().showQualityBadges)
                mobile.updateSettings { it.copy(showProgramTimes = !it.showProgramTimes) }
                val published = merge(received, mobile.exportForSync(), tv)
                assertEquals(bool(enabled), published[key])
                base = received
            }
        }
    }

    @Test fun previouslyAppliedStaleAliasDoesNotCountAsANewEditButAnExplicitChangeDoes() {
        val previous = buildJsonObject { put(key, bool(true)); put(alias, bool(false)) }
        val mobile = phone(mapOf(key to PrefValue.Bool(false), alias to PrefValue.Bool(false)))
        val healed = merge(previous, mobile.exportForSync(), previous)
        assertEquals(bool(true), healed[key])
        mobile.importFromSync(healed)
        mobile.updateSettings { it.copy(showQualityBadges = false) }
        val edited = mobile.exportForSync()
        assertFalse(alias in edited)
        assertEquals(bool(false), merge(healed, edited, previous)[key])
    }

    @Test fun profileAliasesCannotOverrideCanonicalSlotsOrChangeOtherMobileLayoutOptions() {
        val mobile = phone()
        val unrelated = LiveTvKeys.showProgramTimes
        mobile.importFromSync(buildJsonObject {
            put(key, bool(true))
            put(key + "_p2", bool(false))
            put(alias + "_p2", bool(true))
            put(unrelated, bool(true))
            put(MobileSetupSettings.LAYOUT + unrelated, bool(false))
        })
        assertTrue(mobile.currentSettings().showQualityBadges)
        assertEquals(bool(false), mobile.exportForSync()[key + "_p2"])
        assertFalse(mobile.currentSettings().showProgramTimes)
    }

    @Test fun phoneLayoutStaysLocalAcrossSyncUntilEdited() {
        val times = LiveTvKeys.showProgramTimes
        val layout = MobileSetupSettings.LAYOUT + times
        val mobile = phone()
        val tv = buildJsonObject { put(times, bool(true)); put(layout, bool(false)) }
        repeat(3) {
            mobile.importFromSync(tv)
            assertFalse(mobile.currentSettings().showProgramTimes)
            mobile.updateSettings { it.copy(showGroupCounts = !it.showGroupCounts) }
            val local = mobile.exportForSync()
            assertEquals(bool(true), LiveTvDriveSync.withoutLayoutEcho(tv, local)[times])
            assertEquals(bool(true), merge(tv, local, tv)[times])
            assertEquals(bool(false), local[times])
        }
        mobile.updateSettings { it.copy(showProgramTimes = true) }
        val edited = merge(tv, mobile.exportForSync(), tv)
        assertEquals(bool(true), edited[layout])
        mobile.updateSettings { it.copy(showProgramTimes = false) }
        assertEquals(bool(false), merge(edited, mobile.exportForSync(), edited)[times])
    }

    @Test fun echoCorrectionRequiresTheSameProfileAndAnUnchangedKnownLayout() {
        val key = LiveTvKeys.showGroupCounts
        val layout = MobileSetupSettings.LAYOUT
        val base = buildJsonObject {
            for (slot in listOf(key, key + "_p2", "future_setting")) {
                put(slot, bool(true))
                put(layout + slot, bool(false))
            }
        }
        val local = JsonObject(base + mapOf(
            key to bool(false), key + "_p2" to bool(false),
            layout + key to bool(true), "future_setting" to bool(false),
        ))
        val fixed = LiveTvDriveSync.withoutLayoutEcho(base, local)
        assertEquals(bool(false), fixed[key])
        assertEquals(bool(true), fixed[key + "_p2"])
        assertEquals(bool(false), fixed["future_setting"])
        assertEquals(local, LiveTvDriveSync.withoutLayoutEcho(null, local))
        assertEquals(local, LiveTvDriveSync.withoutLayoutEcho(JsonObject(base - (layout + key + "_p2")), local))
    }
}
