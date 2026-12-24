package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.data.LiveTvPreferencesStore
import com.nuvio.app.features.livetv.data.exportForSync
import com.nuvio.app.features.livetv.data.importFromSync
import com.nuvio.app.features.livetv.sync.CloudPreferencePatch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Backups made with Nuvio + IPTV can hold VPN profiles (private keys). Sift has no built-in VPN, so it never keeps them. */
class LeftOutPartsBackupTest {
    private fun entry(value: String) = buildJsonObject { put("t", "str"); put("v", value) }

    @Test fun vpnProfilesFromAnotherAppsBackupAreNotKept() {
        val store = object : LiveTvPreferencesStore() {
            init { installPersistence(load = { null }, save = {}) }
        }
        val playlists = entry("""[{"id":"one","name":"One","url":"https://example.test/list.m3u"}]""")
        store.importFromSync(JsonObject(mapOf("vpn_profiles_v1" to entry("""{"profiles":[{"id":"x"}]}"""), "playlists" to playlists)))
        val exported = store.exportForSync()
        assertFalse("vpn_profiles_v1" in store.rawData.value)
        assertFalse("vpn_profiles_v1" in exported)
        assertEquals(setOf("one"), store.currentPlaylists().map { it.id }.toSet())
    }

    @Test fun vpnProfilesAloneAreNotASetup() {
        assertFalse(CloudPreferencePatch.hasChoices(JsonObject(mapOf("vpn_profiles_v1" to entry("{}")))))
    }
}
