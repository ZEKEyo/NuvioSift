package com.nuvio.app.features.livetv.sync

import com.nuvio.app.features.addons.RawHttpResponse
import com.nuvio.app.features.addons.httpRequestRaw
import com.nuvio.app.features.livetv.data.LiveTvDirs
import com.nuvio.app.features.livetv.data.LiveTvFiles
import com.nuvio.app.features.livetv.data.LiveTvKeys
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.data.PrefValue
import com.nuvio.app.features.livetv.data.exportForSync
import com.nuvio.app.features.sharing.SharingPolicy
import com.nuvio.app.features.search.SearchHistoryRepository
import com.nuvio.app.features.sift.SiftLastUsed
import com.nuvio.app.features.sift.SiftPreferencesRepository
import com.nuvio.app.features.sift.SiftRecentActivity
import com.nuvio.app.features.streams.StreamLinkCacheRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Account sync from end to end on this PC: the app's real settings, merge and files, and a pretend service
 * whose answers can be a minute old. With `SIFT_SYNC_TEST_URL` set, the same runs against the real service
 * code (`node sift-addon/test-sync.js --serve` prints what to set).
 */
class AccountSyncTest {
    private class Copy(val revision: Int, val data: JsonObject)

    private abstract class Service : AccountSyncService {
        var account: String? = "a"
        var uploads = 0
        var requests = 0
        /** Runs just before the next save reaches the service. */
        var beforeSaving: () -> Unit = {}
        var broken = false

        abstract fun saved(account: String): Copy?
        abstract fun save(account: String, data: JsonObject)
        /** From now on the CDN keeps answering with what it has. */
        abstract fun lag(on: Boolean)
        protected abstract suspend fun answer(method: String, path: String, headers: Map<String, String>, body: String): RawHttpResponse

        override suspend fun renewSignIn() = false
        override suspend fun request(method: String, path: String, headers: Map<String, String>, body: String): RawHttpResponse {
            requests++
            if (broken) return RawHttpResponse(503, "", path, "down", emptyMap())
            if (method == "PUT") {
                uploads++
                beforeSaving().also { beforeSaving = {} }
            }
            return answer(method, path, headers, body)
        }

        fun change(account: String, vararg entries: Pair<String, JsonObject>) = save(account, JsonObject(saved(account)!!.data + entries))
    }

    /** Behaves like sift-addon/lib/setup.js behind its CDN. */
    private class PretendService : Service() {
        private val saved = mutableMapOf<String, Copy>()
        private val previous = mutableMapOf<String, Copy>()
        private var late: Map<String, Copy>? = null

        override fun tokenFor(uid: String) = if (uid == account) "token-$uid" else null
        override fun saved(account: String) = saved[account]
        override fun lag(on: Boolean) { late = if (on) saved.toMap() else null }
        override fun save(account: String, data: JsonObject) {
            saved[account]?.let { previous[account] = it }
            saved[account] = Copy((saved[account]?.revision ?: 100) + 1, data)
        }

        private fun tag(copy: Copy) = "\"version-${copy.revision}\""
        private fun reply(status: Int, body: JsonObject = JsonObject(emptyMap())) = RawHttpResponse(status, "", "", body.toString(), emptyMap())

        private val recent = mutableMapOf<String, JsonObject>()
        private fun recent(uid: String, method: String, headers: Map<String, String>, body: String): RawHttpResponse {
            fun answer(items: JsonObject) = reply(200, buildJsonObject { put("tag", "\"${items.hashCode()}\""); put("items", items) })
            if (method == "GET") {
                val items = recent[uid] ?: return reply(404)
                return if (headers["If-None-Match"] == "\"${items.hashCode()}\"") reply(304) else answer(items)
            }
            fun at(item: Any?) = (item as? JsonObject)?.get("at")?.jsonPrimitive?.content?.toLong() ?: 0
            val sent = Json.parseToJsonElement(body).jsonObject.getValue("items").jsonObject
            val old = recent[uid].orEmpty()
            return answer(JsonObject(old + sent.filter { (key, item) -> at(item) >= at(old[key]) }).also { recent[uid] = it })
        }

        override suspend fun answer(method: String, path: String, headers: Map<String, String>, body: String): RawHttpResponse {
            val uid = headers.getValue("Authorization").removePrefix("Bearer token-")
            if (path.endsWith("/recent")) return recent(uid, method, headers, body)
            val now = saved[uid]
            if (method == "DELETE") return reply(200).also { saved.remove(uid) }
            if (method == "PUT") {
                val sent = Json.parseToJsonElement(body).jsonObject
                if (now != null && now.revision != sent.getValue("baseRevision").jsonPrimitive.int) return reply(409)
                if (now != null) assertEquals(tag(now), sent["baseTag"]?.jsonPrimitive?.contentOrNull)
                save(uid, sent.getValue("data").jsonObject)
                return reply(200, buildJsonObject { put("revision", saved.getValue(uid).revision); put("tag", tag(saved.getValue(uid))) })
            }
            if (path.endsWith("/previous")) {
                val older = previous[uid] ?: return reply(404)
                return reply(200, buildJsonObject { put("data", older.data); put("currentRevision", now!!.revision) })
            }
            val served = late?.let { it[uid] } ?: now ?: return reply(404)
            if (headers["If-None-Match"] == tag(served)) return reply(304)
            if ((headers["X-Setup-Revision"]?.toInt() ?: 0) > served.revision) return reply(304)
            return reply(200, buildJsonObject { put("revision", served.revision); put("tag", tag(served)); put("data", served.data) })
        }
    }

    /** The real service code on this PC, with a pretend store and sign-in behind it. */
    private class RealService(private val url: String) : Service() {
        private val run = System.nanoTime().toString()
        private val tokens = mutableMapOf<String, String>()
        private fun control(path: String): String = runBlocking { httpRequestRaw("GET", "$url/test/$path", emptyMap(), "").body }
        private fun token(account: String) = tokens.getOrPut(account) { control("token?user=$account-$run") }
        private fun call(method: String, account: String, body: String = "") = runBlocking {
            httpRequestRaw(method, "$url/v1/setup", mapOf("Authorization" to "Bearer ${token(account)}", "apikey" to "public-key", "Content-Type" to "application/json"), body)
        }

        override fun tokenFor(uid: String) = if (uid == account) token(uid) else null
        override fun saved(account: String): Copy? {
            val reply = call("GET", account)
            if (reply.status == 404) return null
            check(reply.status == 200) { "${reply.status} ${reply.body}" }
            val body = Json.parseToJsonElement(reply.body).jsonObject
            return Copy(body.getValue("revision").jsonPrimitive.int, body.getValue("data").jsonObject)
        }
        override fun save(account: String, data: JsonObject) {
            val body = buildJsonObject { put("baseRevision", saved(account)?.revision ?: 0); put("device", "another one"); put("data", data) }
            val reply = call("PUT", account, body.toString())
            check(reply.status == 200) { "${reply.status} ${reply.body}" }
        }
        override fun lag(on: Boolean) { control("lag?on=$on") }
        override suspend fun answer(method: String, path: String, headers: Map<String, String>, body: String) =
            httpRequestRaw(method, url + path, headers + ("apikey" to "public-key"), body, followRedirects = false)
    }

    private val realUrl: String? = System.getenv("SIFT_SYNC_TEST_URL")?.takeIf { it.isNotBlank() }
    private val service: Service = realUrl?.let(::RealService) ?: PretendService()
    private val sync = LiveTvCloudSync
    private val switches = mutableMapOf<String, Boolean>()
    private val texts = mutableMapOf<String, String>()

    @BeforeTest
    fun aFreshDevice() {
        sync.signedOut()
        for (account in listOf("a", "b")) for (key in listOf("enabled", "declined")) LiveTvDriveHttp.putString("cloud_${key}_$account", null)
        for (key in listOf("base_user", "last_sync", "local_hash", "agreed_revision", "owner", "seen", "safety_backup_version")) LiveTvDriveHttp.putString("cloud_$key", null)
        for (file in listOf("cloud_base.json", "cloud_copy.json")) LiveTvFiles.delete(LiveTvDirs.STATE, file)
        LiveTvPreferences.installPersistence({ null }, {})
        SharingPolicy.install(null) { true }
        clearSift()
        SiftRecentActivity.reset()
        sync.service = service
    }

    @AfterTest
    fun leaveNothingBehind() {
        service.lag(false)
        aFreshDevice()
        sync.service = NuvioAccountSync
    }

    private fun clearSift() {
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

    private val sift get() = SiftPreferencesRepository.settings.value
    private fun setPlaylists(vararg ids: String) = LiveTvPreferences.edit { p ->
        // Nothing listens there: a download fails at once.
        p[LiveTvKeys.playlists] = PrefValue.Str(ids.joinToString(",", "[", "]") { """{"id":"$it","name":"$it","url":"http://127.0.0.1:1/$it.m3u"}""" })
    }
    private fun playlists(data: JsonObject = LiveTvPreferences.exportForSync()): Set<String> =
        data[LiveTvKeys.playlists]?.jsonObject?.get("v")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            ?.let { list -> Json.parseToJsonElement(list).jsonArray.map { it.jsonObject.getValue("id").jsonPrimitive.content }.toSet() }.orEmpty()
    private fun entry(type: String, value: JsonPrimitive) = buildJsonObject { put("t", type); put("v", value) }
    private fun valueOf(data: JsonObject?, key: String) = data?.get(key)?.jsonObject?.get("v")?.jsonPrimitive?.content

    private suspend fun settled(until: (CloudSyncState) -> Boolean) = withTimeout(90_000) {
        while (sync.state.value.busy || !until(sync.state.value)) delay(20)
    }

    /** Another device's change to the same account's recent activity, straight through the service. */
    private suspend fun elsewhere(vararg items: Triple<String, Long, String?>) {
        val body = buildJsonObject {
            put("items", JsonObject(items.associate { (key, at, v) -> key to buildJsonObject { put("at", at); put("v", v) } }))
        }
        assertEquals(200, sync.recentCall("a", body, "").first)
    }

    @Test
    fun `recent searches, last used sources and links follow the account`() = runBlocking {
        synced()
        val now = System.currentTimeMillis()
        elsewhere(
            Triple("search:1:dune", now - 9_000, "Dune"),
            Triple("source:1:tt1", now - 9_000, "{\"addon\":\"Torrentio\",\"text\":\"Show.S01E01.1080p\",\"language\":\"en\"}"),
            Triple("link:1:series|tt1:1:1", now - 9_000,
                "{\"url\":\"https://cdn.example/a.mkv\",\"streamName\":\"1080p\",\"addonName\":\"\",\"addonId\":\"\",\"cachedAtMs\":${now - 9_000}}"),
        )
        SearchHistoryRepository.recordSearch("Alien")
        SiftRecentActivity.round() // Saves "Alien" and brings the rest along.

        assertEquals(listOf("Alien", "Dune"), SearchHistoryRepository.uiState.value.take(2))
        assertEquals("Torrentio", SiftLastUsed.source("tt1")?.addon)
        val key = StreamLinkCacheRepository.contentKey("series", "tt1:1:1", "tt1", 1, 1)
        assertEquals("https://cdn.example/a.mkv", StreamLinkCacheRepository.getValid(key, 60_000)?.url)
        assertNull(StreamLinkCacheRepository.getValid(key, 1_000), "too old for this device's setting")

        // Removed here: gone from the account as well.
        SearchHistoryRepository.removeSearch("Dune")
        assertFalse("Dune" in SearchHistoryRepository.uiState.value)
        assertTrue(SiftRecentActivity.removed("search", "dune"))

        // Somebody else signs in: nothing of the first account goes along.
        service.account = "b"
        SiftRecentActivity.update { it.ownedBy("b") }
        assertTrue(SiftRecentActivity.newest("search").isEmpty())
    }

    /** This device has a setup and its account has the same one saved. */
    private suspend fun synced() {
        setPlaylists("mine")
        SiftPreferencesRepository.setDubtitles(false)
        sync.signedIn("a", "me@example.test")
        assertEquals(CloudPrompt.BackUp, sync.state.value.prompt)
        assertNull(service.saved("a"))
        sync.answerBackUp(true)
        settled { it.enabled }
        service.uploads = 0
        service.requests = 0
    }

    @Test
    fun theFirstDeviceIsAskedAndANewDeviceGetsEverything() = runBlocking {
        synced()
        val saved = assertNotNull(service.saved("a"))
        assertEquals(setOf("mine"), playlists(saved.data))
        assertEquals("false", valueOf(saved.data, DUBTITLES))

        aFreshDevice()
        sync.signedIn("a", "me@example.test")
        assertNull(sync.state.value.prompt)
        assertTrue(sync.state.value.enabled)
        assertEquals(setOf("mine"), playlists())
        assertFalse(sift.dubtitles)
        assertEquals(0, service.uploads)
    }

    @Test
    fun aDeviceWithItsOwnSetupIsAskedAndCombiningKeepsBoth() = runBlocking {
        synced()
        aFreshDevice()
        setPlaylists("other")
        SiftPreferencesRepository.setSceneSkipAction("auto_skip")
        sync.signedIn("a", null)
        assertEquals(CloudPrompt.Choose, sync.state.value.prompt)
        assertEquals(setOf("other"), playlists())
        sync.answerChoose(CloudChoice.Combine)
        settled { it.enabled }
        for (setup in listOf(LiveTvPreferences.exportForSync(), service.saved("a")!!.data)) {
            assertEquals(setOf("mine", "other"), playlists(setup))
            assertEquals("false", valueOf(setup, DUBTITLES))
            assertEquals("auto_skip", valueOf(setup, ACTION))
        }
    }

    @Test
    fun aChangeIsSavedOnceAndThenItIsQuiet() = runBlocking {
        synced()
        sync.syncIfChanged()
        assertEquals(0, service.requests)
        SiftPreferencesRepository.setSceneSkipAction("auto_skip")
        sync.syncIfChanged()
        assertEquals("auto_skip", valueOf(service.saved("a")!!.data, ACTION))
        assertEquals(1, service.uploads)
        val before = service.requests
        repeat(3) { sync.look() }
        assertEquals(1, service.uploads)
        assertEquals(before + 3, service.requests)
        assertNull(sync.state.value.message)
    }

    @Test
    fun anAnswerFromBeforeTheLastSaveUndoesNothing() = runBlocking {
        synced()
        service.saved("a") // The CDN has it.
        service.lag(true)
        SiftPreferencesRepository.setDubtitles(true)
        sync.syncIfChanged()
        repeat(2) { sync.look() }
        assertTrue(sift.dubtitles)
        SiftPreferencesRepository.setSceneSkipAction("hide_mute")
        sync.syncIfChanged()
        assertEquals("hide_mute", sift.sceneSkipAction)
        assertEquals(2, service.uploads)
        service.lag(false)
        val saved = service.saved("a")!!.data
        assertEquals("true", valueOf(saved, DUBTITLES))
        assertEquals("hide_mute", valueOf(saved, ACTION))
    }

    @Test
    fun newsArrivesAndIsNotSentBack() = runBlocking {
        synced()
        service.change("a", ACTION to entry("str", JsonPrimitive("auto_skip")), "sift_setting_v1_from_a_newer_app" to entry("b", JsonPrimitive(true)))
        sync.look()
        assertEquals("auto_skip", sift.sceneSkipAction)
        assertFalse(sift.dubtitles)
        sync.look()
        assertEquals(0, service.uploads)
        SiftPreferencesRepository.setDubtitles(true)
        sync.syncIfChanged()
        assertEquals("true", valueOf(service.saved("a")!!.data, "sift_setting_v1_from_a_newer_app"))
    }

    @Test
    fun twoDevicesSavingAtTheSameMomentBothKeepTheirChange() = runBlocking {
        synced()
        SiftPreferencesRepository.setDubtitles(true)
        service.beforeSaving = { service.change("a", ACTION to entry("str", JsonPrimitive("hide_mute"))) }
        sync.syncIfChanged()
        for (setup in listOf(LiveTvPreferences.exportForSync(), service.saved("a")!!.data)) {
            assertEquals("true", valueOf(setup, DUBTITLES))
            assertEquals("hide_mute", valueOf(setup, ACTION))
        }
        assertNull(sync.state.value.message?.takeIf { "Try again" in it })
    }

    @Test
    fun aChangeMadeWhileSavingGoesOutWithTheNextRound() = runBlocking {
        synced()
        SiftPreferencesRepository.setDubtitles(true)
        service.beforeSaving = { SiftPreferencesRepository.setSceneSkipAction("hide_mute") }
        sync.syncIfChanged()
        assertNull(valueOf(service.saved("a")!!.data, ACTION))
        sync.syncIfChanged()
        assertEquals("hide_mute", valueOf(service.saved("a")!!.data, ACTION))
        assertEquals("hide_mute", sift.sceneSkipAction)
    }

    @Test
    fun signingOutAndInAgainBringsTheSettingsBack() = runBlocking {
        synced()
        sync.signedOut()
        clearSift()
        sync.localDataCleared()
        assertTrue(sift.dubtitles)
        sync.signedIn("a", null)
        assertFalse(sift.dubtitles)
        assertEquals("false", valueOf(service.saved("a")!!.data, DUBTITLES))
        assertEquals(0, service.uploads)
    }

    @Test
    fun aFreshInstallAloneDoesNotOfferToBackUpDefaults() = runBlocking {
        sync.signedIn("a", null)
        assertNull(sync.state.value.prompt)
        assertFalse(sync.state.value.enabled)
        assertEquals(0, service.uploads)
    }

    @Test
    fun changingAccountsWithUnsavedChangesKeepsThemAndAsks() = runBlocking {
        synced()
        sync.signedOut()
        setPlaylists("mine", "unsaved")
        service.account = "b"
        service.save("b", JsonObject(mapOf(DUBTITLES to entry("b", JsonPrimitive(true)))))
        LiveTvDriveHttp.putBoolean("cloud_enabled_b", true)
        sync.signedIn("b", null)
        assertEquals(CloudPrompt.Choose, sync.state.value.prompt)
        assertEquals(setOf("mine", "unsaved"), playlists())
        assertFalse(sift.dubtitles)
        assertEquals(0, service.uploads)
    }

    @Test
    fun anotherAccountNeverGetsThisOnesSetup() = runBlocking {
        synced()
        sync.signedOut()
        // Somebody else signs in for the first time: this device's setup is not theirs.
        service.account = "b"
        sync.signedIn("b", null)
        assertEquals(CloudPrompt.BackUp, sync.state.value.prompt)
        sync.answerBackUp(false)
        settled { it.prompt == null }
        assertNull(service.saved("b"))

        // They have a saved setup and had sync on here before: the device changes over to it, and back again.
        service.save("b", JsonObject(mapOf(
            LiveTvKeys.playlists to entry("str", JsonPrimitive("""[{"id":"theirs","name":"theirs","url":"http://127.0.0.1:1/theirs.m3u"}]""")),
            DUBTITLES to entry("b", JsonPrimitive(true)),
        )))
        LiveTvDriveHttp.putBoolean("cloud_enabled_b", true)
        service.uploads = 0
        sync.signedIn("b", null)
        assertEquals(setOf("theirs"), playlists())
        assertTrue(sift.dubtitles)
        sync.signedOut()
        service.account = "a"
        sync.signedIn("a", null)
        assertEquals(setOf("mine"), playlists())
        assertFalse(sift.dubtitles)
        assertEquals(0, service.uploads)
        assertEquals(setOf("mine"), playlists(service.saved("a")!!.data))
        assertEquals(setOf("theirs"), playlists(service.saved("b")!!.data))
    }

    @Test
    fun aServiceThatIsDownLosesNothing() = runBlocking {
        synced()
        service.broken = true
        SiftPreferencesRepository.setSceneSkipAction("auto_skip")
        sync.syncIfChanged()
        assertNotNull(sync.state.value.message)
        assertEquals("auto_skip", sift.sceneSkipAction)
        assertEquals(setOf("mine"), playlists())
        service.broken = false
        sync.syncIfChanged()
        assertEquals("auto_skip", valueOf(service.saved("a")!!.data, ACTION))
        assertNull(sync.state.value.message)
    }

    @Test
    fun theEarlierCopyCanBeBroughtBackAndTheSavedOneDeleted() = runBlocking {
        synced()
        if (realUrl == null) { // The real service keeps "previous" for changes that are ten minutes apart.
            SiftPreferencesRepository.setDubtitles(true)
            sync.syncIfChanged()
            sync.restorePrevious()
            settled { !sift.dubtitles }
            settled { it.message != null }
            assertEquals("false", valueOf(service.saved("a")!!.data, DUBTITLES))
        }
        sync.deleteCloudCopy()
        settled { !it.enabled }
        assertNull(service.saved("a"))
        assertEquals(setOf("mine"), playlists())
    }

    private companion object {
        const val DUBTITLES = "sift_setting_v1_dubtitles"
        const val ACTION = "sift_setting_v1_scene_skip_action"
    }
}
