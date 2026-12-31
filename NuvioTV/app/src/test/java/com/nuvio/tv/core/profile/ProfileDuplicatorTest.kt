package com.nuvio.tv.core.profile

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.nuvio.tv.core.sync.mergeCredentialRows
import com.nuvio.tv.data.mediaserver.MemoryServerPersistence
import com.nuvio.tv.data.mediaserver.ServerRepository
import com.nuvio.tv.data.mediaserver.SyncedServer
import com.nuvio.tv.data.mediaserver.serversForDuplicate
import com.nuvio.tv.data.remote.supabase.SupabaseProviderCredential
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileDuplicatorTest {
    private val theme = stringPreferencesKey("theme")
    private val extra = booleanPreferencesKey("extra")
    private val dismissed = stringSetPreferencesKey("dismissed_next_up_keys")
    private val torbox = stringPreferencesKey("torbox_api_key")

    private fun server(id: String, imports: Boolean? = false, name: String = id) = SyncedServer(
        id = id, providerId = "plex", name = name, address = "http://$id", remoteServerId = id,
        remoteUserId = "u", userName = "user", token = "token-$id", importWatchState = imports
    )

    private fun key(provider: String, value: String) =
        SupabaseProviderCredential(provider, buildJsonObject { put("api_key", value) })

    @Test
    fun `the target ends up with the source's settings and nothing left of its own`() {
        val copy = duplicatedPreferences(
            source = preferencesOf(theme to "red"),
            target = preferencesOf(theme to "blue", extra to true),
            keepTargets = emptySet()
        )
        assertEquals(preferencesOf(theme to "red"), copy)
    }

    @Test
    fun `what someone dismissed in Continue Watching stays theirs`() {
        val copy = duplicatedPreferences(
            source = preferencesOf(theme to "red", dismissed to setOf("theirs")),
            target = preferencesOf(dismissed to setOf("mine")),
            keepTargets = ProfileDuplicator.NEVER_COPIED_KEYS
        )
        assertEquals(setOf("mine"), copy[dismissed])
        val fresh = duplicatedPreferences(
            preferencesOf(dismissed to setOf("theirs")), preferencesOf(), ProfileDuplicator.NEVER_COPIED_KEYS
        )
        assertNull(fresh[dismissed])
    }

    @Test
    fun `keys are copied and a missing one never clears the target's`() {
        assertEquals("new", duplicatedPreferences(preferencesOf(torbox to "new"), preferencesOf(torbox to "old"), emptySet())[torbox])
        assertEquals("old", duplicatedPreferences(preferencesOf(torbox to ""), preferencesOf(torbox to "old"), emptySet())[torbox])
        assertEquals(
            listOf(key("TMDB", "new"), key("mdblist", "mine")),
            mergeCredentialRows(
                source = listOf(key("TMDB", "new"), key("mdblist", "")),
                target = listOf(key("tmdb", "old"), key("mdblist", "mine"))
            )
        )
    }

    @Test
    fun `no store with watch history or a tracking sign-in is on the list`() {
        val history = listOf("watch", "history", "library", "trakt_auth", "mdblist_sync", "mdblist_playback", "simkl",
            "shuffle", "track_preference", "cache", "startup_sync", "diagnostics")
        assertTrue(ProfileDuplicator.SETTINGS_STORES.none { store -> history.any { it in store } })
    }

    @Test
    fun `servers get sign-ins of their own and ones importing watch history stay behind`() {
        val persistence = MemoryServerPersistence()
        val repository = ServerRepository(persistence, emptyList(), CoroutineScope(Dispatchers.Unconfined))
        val sent = repository.copyProfile(1, 2, remote = listOf(server("a"), server("b", imports = true)))
        assertEquals(listOf("a"), sent.map { it.id })

        // Duplicating the duplicate: read from this TV, with a separate stored sign-in.
        assertEquals(listOf("token-a"), repository.copyProfile(2, 3, remote = null).map { it.token })
        repository.removeProfile(3)
        repository.selectProfile(2)
        val kept = repository.uiState.value.connections.single()
        assertEquals("a", kept.id)
        assertEquals("token-a", repository.syncSnapshot(2)?.servers?.single()?.token)
        assertTrue(repository.syncSnapshot(2)!!.pendingPush)
    }

    @Test
    fun `the account's servers win and removed ones do not return`() {
        val removed = server("old")
        val copied = serversForDuplicate(
            stored = listOf(server("a", name = "Old name"), removed, server("only here")),
            remote = listOf(server("a", name = "New name")),
            syncedKeys = setOf(server("a").key, removed.key)
        )
        assertEquals(listOf("New name", "only here"), copied.map { it.name })
    }
}
