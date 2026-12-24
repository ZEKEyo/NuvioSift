package com.nuvio.app.features.livetv.data

import com.nuvio.app.features.livetv.model.PlaylistSource
import com.nuvio.app.features.livetv.sync.LiveTvDriveSync
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class XtreamLineupSyncTest {
    private val url = "https://lineup.example/playlist.m3u"
    private val login = PlaylistSource(
        id = "account", name = "Provider", url = "",
        xtreamServer = "https://provider.example", xtreamUsername = "fixture", xtreamPassword = "test"
    )

    private fun encode(source: PlaylistSource) = LiveTvCodec.encodePlaylists(listOf(source))
    private fun decode(raw: String?) = LiveTvCodec.decodePlaylists(raw).single()
    private fun setup(source: PlaylistSource) = LiveTvBackup.exportForSync(
        mapOf(LiveTvKeys.playlists to PrefValue.Str(encode(source)))
    )

    @Test
    fun lineupIsPortableAndChangedSourceReloads() {
        val data = setup(login.copy(lineupM3uUrl = url))
        val imported = LiveTvBackup.importInto(mapOf(LiveTvKeys.playlists to PrefValue.Str(encode(login))), data)
        assertEquals(url, decode(imported.data.str(LiveTvKeys.playlists)).lineupM3uUrl)
        assertTrue(login.id in imported.changed)
    }

    @Test
    fun legacyBackupsPreserveAnExistingLineupWhileAnExplicitClearPropagates() {
        val configured = login.copy(lineupM3uUrl = url)
        val local = mapOf(LiveTvKeys.playlists to PrefValue.Str(encode(configured)))
        val legacy = LiveTvBackup.importInto(local, setup(login))
        assertEquals(url, decode(legacy.data.str(LiveTvKeys.playlists)).lineupM3uUrl)
        val cleared = LiveTvBackup.importInto(local, setup(login.copy(lineupM3uUrl = "")))
        assertEquals("", decode(cleared.data.str(LiveTvKeys.playlists)).lineupM3uUrl)
        assertTrue(login.id in cleared.changed)
        val differentLogin = LiveTvBackup.importInto(local, setup(login.copy(xtreamUsername = "another")))
        assertNull(decode(differentLogin.data.str(LiveTvKeys.playlists)).lineupM3uUrl)
    }

    @Test
    fun deviceRenameCanMergeWithALineupUpdateOrClear() {
        fun source(data: kotlinx.serialization.json.JsonObject): PlaylistSource =
            decode(LiveTvBackup.valueOf(data, LiveTvKeys.playlists))
        val configured = setup(login.copy(lineupM3uUrl = url))
        val legacyRename = setup(login.copy(name = "Renamed"))
        for (base in listOf(null, configured)) {
            val stays = source(LiveTvDriveSync.merge(base, configured, legacyRename, false, emptySet()))
            assertEquals("Renamed", stays.name)
            assertEquals(url, stays.lineupM3uUrl)
        }
        val clear = setup(login.copy(lineupM3uUrl = ""))
        val cleared = source(LiveTvDriveSync.merge(configured, configured, clear, false, emptySet()))
        assertEquals("", cleared.lineupM3uUrl)
    }
}
