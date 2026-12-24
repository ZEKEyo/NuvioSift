package com.nuvio.app.features.sift

import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.features.livetv.data.LiveTvPreferencesStore
import com.nuvio.app.features.livetv.data.exportForBackup
import com.nuvio.app.features.livetv.data.exportForSync
import com.nuvio.app.features.livetv.data.importFromSync
import com.nuvio.app.features.livetv.sync.LiveTvDriveSync
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Sift's own settings in a saved setup: account sync, Google Drive and backup files all use the same export. */
class SiftSettingsSyncTest {
    private val switches = mutableMapOf<String, Boolean>()
    private val texts = mutableMapOf<String, String>()

    @BeforeTest
    fun aFreshDevice() {
        switches.clear()
        texts.clear()
        SiftPreferencesRepository.installPersistence(
            load = { switches[it] },
            save = { key, value -> switches[key] = value },
            loadString = { texts[it] },
            saveString = { key, value -> texts[key] = value },
        )
        SiftPreferencesRepository.ensureLoaded()
    }

    @AfterTest
    fun leaveNothingBehind() = aFreshDevice()

    private fun store() = LiveTvPreferencesStore().apply { installPersistence({ null }, {}) }
    private fun entry(value: Boolean) = buildJsonObject { put("t", "b"); put("v", value) }
    private fun entry(type: String, value: JsonPrimitive) = buildJsonObject { put("t", type); put("v", value) }
    private fun JsonObject.sift() = filterKeys { it.startsWith("sift_setting_v1_") }

    @Test
    fun aFreshDeviceHasNothingToSay() {
        assertTrue(SiftPreferencesRepository.exportSynced().isEmpty())
        assertTrue(store().exportForSync().sift().isEmpty())
    }

    @Test
    fun choicesTravelUnderTheSharedNamesAndDeviceSettingsStay() {
        SiftPreferencesRepository.setDubtitles(false)
        SiftPreferencesRepository.setSceneSkipAction("hide_mute")
        SiftPreferencesRepository.setSubtitlesPerAddon(7)
        SiftPreferencesRepository.setListenToAudio(false)
        SiftPreferencesRepository.setMpvReadaheadSecs(120)
        val setup = store().exportForSync()
        assertEquals(
            mapOf(
                "sift_setting_v1_dubtitles" to entry(false),
                "sift_setting_v1_scene_skip_action" to entry("str", JsonPrimitive("hide_mute")),
                "sift_setting_v1_subtitles_per_addon" to entry("i", JsonPrimitive(7)),
            ),
            setup.sift(),
        )

        aFreshDevice()
        val other = store()
        other.importFromSync(setup)
        val settings = SiftPreferencesRepository.settings.value
        assertFalse(settings.dubtitles)
        assertEquals("hide_mute", settings.sceneSkipAction)
        assertEquals(7, settings.subtitlesPerAddon)
        assertTrue(settings.listenToAudio)
        assertEquals(80, settings.mpvReadaheadSecs)
        assertEquals(setup.sift(), other.exportForSync().sift())
    }

    @Test
    fun everyProfileKeepsItsOwnChoice() {
        switches[ProfileScopedKey.of(SiftPreferencesRepository.DUBTITLES_KEY, 1)] = false
        switches[ProfileScopedKey.of(SiftPreferencesRepository.DUBTITLES_KEY, 3)] = true
        val setup = store().exportForSync()
        assertEquals(mapOf("sift_setting_v1_dubtitles" to entry(false), "sift_setting_v1_dubtitles_p3" to entry(true)), setup.sift())
        aFreshDevice()
        store().importFromSync(setup)
        assertEquals(false, switches[ProfileScopedKey.of(SiftPreferencesRepository.DUBTITLES_KEY, 1)])
        assertEquals(true, switches[ProfileScopedKey.of(SiftPreferencesRepository.DUBTITLES_KEY, 3)])
        assertEquals(2, switches.size)
    }

    @Test
    fun aSetupWithoutAChoiceOrWithANonsenseOneLeavesThisDeviceAlone() {
        SiftPreferencesRepository.setDubtitles(false)
        SiftPreferencesRepository.setSceneSkipAction("auto_skip")
        val store = store()
        store.importFromSync(JsonObject(mapOf(
            "sift_setting_v1_scene_skip_action" to entry("str", JsonPrimitive("delete everything")),
            "sift_setting_v1_subtitles_per_addon" to entry("i", JsonPrimitive(9_999)),
            "sift_setting_v1_mute_swears" to entry("str", JsonPrimitive("yes")),
        )))
        val settings = SiftPreferencesRepository.settings.value
        assertFalse(settings.dubtitles)
        assertEquals("auto_skip", settings.sceneSkipAction)
        assertEquals(0, settings.subtitlesPerAddon)
        assertTrue(settings.muteSwears)
    }

    @Test
    fun whatANewerVersionSavedIsPassedOn() {
        val newer = mapOf("sift_setting_v1_from_the_future" to entry(true), "sift_setting_v1_from_the_future_p2" to entry(false))
        val store = store()
        store.importFromSync(JsonObject(newer))
        assertEquals(newer, store.exportForSync().sift())
        assertTrue(switches.isEmpty())
    }

    @Test
    fun aBackupFileHasThemToo() {
        SiftPreferencesRepository.setPreferDubSources(true)
        assertEquals(entry(true), store().exportForBackup()["sift_setting_v1_prefer_dub_sources"])
    }

    @Test
    fun combiningNeverTurnsAMissingChoiceIntoARemoval() {
        val key = "sift_setting_v1_dubtitles"
        val base = JsonObject(mapOf(key to entry(false)))
        val without = JsonObject(emptyMap())
        // Signed out here (everything cleared), or a device that never had the setting.
        assertEquals(entry(false), LiveTvDriveSync.merge(base, without, base, false, emptySet())[key])
        assertEquals(entry(false), LiveTvDriveSync.merge(base, base, without, false, emptySet())[key])
        // A real change on either side wins over the old value.
        val changed = JsonObject(mapOf(key to entry(true)))
        assertEquals(entry(true), LiveTvDriveSync.merge(base, changed, base, false, emptySet())[key])
        assertEquals(entry(true), LiveTvDriveSync.merge(base, base, changed, false, emptySet())[key])
    }
}
