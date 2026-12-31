package com.nuvio.app.features.profiles

import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.core.sync.SupabaseProviderCredential
import com.nuvio.app.core.sync.mergeCredentialRows
import com.nuvio.app.features.servers.SyncedServer
import com.nuvio.app.features.servers.serversForDuplicate
import com.nuvio.app.features.sift.SiftPreferencesRepository
import com.nuvio.app.features.sift.SiftSettingsSnapshot
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ProfileDuplicateTest {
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

    private fun server(id: String, imports: Boolean? = false, name: String = id) = SyncedServer(
        id = id, providerId = "plex", name = name, address = "http://$id", remoteServerId = id,
        remoteUserId = "u", userName = "user", token = "t", importWatchState = imports,
    )

    private fun key(provider: String, value: String) =
        SupabaseProviderCredential(provider, buildJsonObject { put("api_key", value) })

    @Test
    fun siftSettingsBecomeTheSourcesIncludingOnesItNeverChanged() {
        val active = ProfileRepository.activeProfileId
        val source = active + 1
        // The profile in use changed things the source never touched.
        SiftPreferencesRepository.setSeekThumbnails(false)
        SiftPreferencesRepository.setMpvReadaheadSecs(120)
        SiftPreferencesRepository.setSceneSkipAction("auto_skip")
        switches[ProfileScopedKey.of(SiftPreferencesRepository.DUBTITLES_KEY, source)] = false

        SiftPreferencesRepository.copyProfile(source, active)

        assertEquals(SiftSettingsSnapshot(dubtitles = false), SiftPreferencesRepository.settings.value)
    }

    @Test
    fun whatSiftRemembersPerShowIsNotCopied() {
        val active = ProfileRepository.activeProfileId
        SiftPreferencesRepository.writeString("sift_last_used_index", "[\"a\"]")
        SiftPreferencesRepository.writeString("sift_saved_discoveries_v1", "[1]")

        SiftPreferencesRepository.copyProfile(active, active + 1)

        assertNull(texts[ProfileScopedKey.of("sift_last_used_index", active + 1)])
        assertEquals("[1]", texts[ProfileScopedKey.of("sift_saved_discoveries_v1", active + 1)])
    }

    @Test
    fun serversThatImportWatchHistoryStayBehind() {
        val copied = serversForDuplicate(listOf(server("a"), server("b", imports = true)), null, emptySet())
        assertEquals(listOf("a"), copied.map { it.id })
        // The account may not say so (an older app saved it); this device knows.
        val fromAccount = serversForDuplicate(listOf(server("b", imports = true)), listOf(server("b", imports = null)), setOf("x"))
        assertEquals(emptyList(), fromAccount)
    }

    @Test
    fun theAccountsServersWinAndRemovedOnesDoNotReturn() {
        val removedElsewhere = server("old")
        val copied = serversForDuplicate(
            stored = listOf(server("a", name = "Old name"), removedElsewhere, server("only here")),
            remote = listOf(server("a", name = "New name")),
            syncedKeys = setOf(server("a").key, removedElsewhere.key),
        )
        assertEquals(listOf("New name", "only here"), copied.map { it.name })
    }

    @Test
    fun aBlankSourceKeyNeverClearsTheTargets() {
        val merged = mergeCredentialRows(
            source = listOf(key("TMDB", "new"), key("mdblist", "")),
            target = listOf(key("tmdb", "old"), key("mdblist", "mine")),
        )
        assertEquals(listOf(key("TMDB", "new"), key("mdblist", "mine")), merged)
    }
}
