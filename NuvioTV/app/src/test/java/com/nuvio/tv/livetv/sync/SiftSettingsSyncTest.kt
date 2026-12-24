package com.nuvio.tv.livetv.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nuvio.sift.core.SiftSyncedSettings
import com.nuvio.tv.data.local.ProfileDataStore
import com.nuvio.tv.data.local.ProfileDataStoreFactory
import com.nuvio.tv.domain.model.UserProfile
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Sift's own settings on their way between this TV's profiles and the setup shared with the phone and the PC. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class SiftSettingsSyncTest {
    private class MemoryStore : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(data.value).also { data.value = it }
    }

    private val stores = mutableMapOf<Int, MemoryStore>()
    private val profiles = MutableStateFlow(listOf(profile(1), profile(2)))
    private val factory = mockk<ProfileDataStoreFactory> {
        every { get(any(), "player_settings") } answers { stores.getOrPut(firstArg()) { MemoryStore() } }
        every { isProfileDeleted(any()) } returns false
    }
    private val sync = SiftSettingsSync(mockk<ProfileDataStore> { every { profilesList } returns profiles }, factory)

    private fun profile(number: Int) = mockk<UserProfile> { every { id } returns number }
    private fun entry(type: String, value: Any) = JSONObject().put("t", type).put("v", value)
    private fun exported() = JSONObject().also { runBlocking { sync.exportInto(it) } }
    private fun restore(vararg entries: Pair<String, JSONObject>) =
        runBlocking { sync.restoreFrom(JSONObject().also { for ((key, value) in entries) it.put(key, value) }) }

    @Test fun `every name is one the other apps know and one this TV really stores`() {
        val settings = File("src/main/java/com/nuvio/tv/data/local/PlayerSettingsDataStore.kt").readText()
        for ((name, key) in SiftSettingsSync.KEYS) {
            val kind = requireNotNull(SiftSyncedSettings.named(name)) { name }.kind
            val storedAs = when (kind) {
                SiftSyncedSettings.Kind.SWITCH -> "booleanPreferencesKey"
                SiftSyncedSettings.Kind.NUMBER -> "intPreferencesKey"
                SiftSyncedSettings.Kind.CHOICE -> "stringPreferencesKey"
            }
            assertTrue("$name is not stored as $storedAs(\"$key\")", settings.contains("$storedAs(\"$key\")"))
            assertTrue(SiftSettingsSync.owns(SiftSyncedSettings.key(name, 1)))
            assertTrue(SiftSettingsSync.owns(SiftSyncedSettings.key(name, 4)))
        }
        assertFalse(SiftSettingsSync.owns("sift_setting_v1_ai_proofreader")) // Only the phone and the PC have it.
        assertFalse(SiftSettingsSync.owns("sift_dubtitles"))
    }

    @Test fun `only choices somebody made are saved, for each profile`() = runBlocking {
        assertEquals(0, exported().length())
        factory.get(1, "player_settings").edit {
            it[booleanPreferencesKey("sift_dubtitles")] = false
            it[stringPreferencesKey("sift_scene_skip_action")] = "hide_mute"
            it[booleanPreferencesKey("sift_listen")] = false // Depends on the device.
            it[booleanPreferencesKey("tunneling_enabled")] = true
        }
        factory.get(2, "player_settings").edit { it[intPreferencesKey("sift_subtitles_per_addon")] = 12 }
        val setup = exported()
        assertEquals(
            setOf("sift_setting_v1_dubtitles", "sift_setting_v1_scene_skip_action", "sift_setting_v1_subtitles_per_addon_p2"),
            setup.keys().asSequence().toSet()
        )
        assertEquals("""{"t":"i","v":12}""", setup.getJSONObject("sift_setting_v1_subtitles_per_addon_p2").toString())

        // Another TV takes them over and says the same afterwards.
        stores.clear()
        sync.restoreFrom(setup)
        assertTrue(sameSetup(setup, exported()))
    }

    @Test fun `nonsense, unknown and missing settings change nothing`() {
        restore("sift_setting_v1_dubtitles" to entry("b", false))
        restore(
            "sift_setting_v1_scene_skip_action" to entry("str", "delete everything"),
            "sift_setting_v1_subtitles_per_addon" to entry("i", 5_000),
            "sift_setting_v1_dubtitles_anime_only" to entry("str", "yes"),
            "sift_setting_v1_from_the_future" to entry("b", true),
            "sift_setting_v1_dubtitles_p5" to entry("b", true),
        )
        assertEquals(setOf("sift_setting_v1_dubtitles"), exported().keys().asSequence().toSet())
        assertEquals(setOf(1, 2), stores.keys)
    }

    @Test fun `numbers arrive whatever way they were read`() {
        restore("sift_setting_v1_subtitles_per_addon" to entry("i", 12L))
        assertEquals(12, exported().getJSONObject("sift_setting_v1_subtitles_per_addon").getInt("v"))
    }

    @Test fun `only a Sift choice wakes the sync`() = runTest {
        var changes = 0
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { sync.changes.collect { changes++ } }
        assertEquals(1, changes)
        factory.get(1, "player_settings").edit { it[booleanPreferencesKey("tunneling_enabled")] = true }
        assertEquals(1, changes)
        factory.get(2, "player_settings").edit { it[booleanPreferencesKey("sift_dubtitles")] = false }
        assertEquals(2, changes)
        factory.get(2, "player_settings").edit { it[booleanPreferencesKey("sift_dubtitles")] = false }
        assertEquals(2, changes)
    }
}
