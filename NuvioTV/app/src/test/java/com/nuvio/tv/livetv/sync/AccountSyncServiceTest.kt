package com.nuvio.tv.livetv.sync

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import com.nuvio.tv.core.auth.AuthManager
import com.nuvio.tv.domain.model.ServerCapabilities
import com.nuvio.tv.domain.model.ServerConfiguration
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.settings.sharing.SharingPolicy
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.user.UserSession
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.spyk
import java.io.File
import java.lang.reflect.InvocationTargetException
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** This TV's side of account sync against a pretend service, whose answers can be a minute old like the real one's. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class AccountSyncServiceTest {
    @get:Rule val temporary = TemporaryFolder()
    private lateinit var context: Context
    private lateinit var prefs: LiveTvPreferences
    private lateinit var local: JSONObject
    private val applied = mutableListOf<JSONObject>()
    private val owners = mutableListOf<Any>()
    private var account = "account-a"
    private val service = Service()

    /** One saved copy per account, like sift-addon/lib/setup.js. */
    private inner class Service {
        inner class Copy(val revision: Int, val data: JSONObject) { val tag = "\"version-$revision\"" }

        val saved = mutableMapOf<String, Copy>()
        /** What the CDN still answers with. */
        val late = mutableMapOf<String, Copy>()
        val requests = mutableListOf<String>()
        val uploads = mutableListOf<JSONObject>()
        var beforeSaving: () -> Unit = {}

        fun saveFromAnotherDevice(account: String, vararg changes: Pair<String, JSONObject>) {
            val now = saved.getValue(account)
            saved[account] = Copy(now.revision + 1, copy(now.data).also { for ((key, value) in changes) it.put(key, value) })
        }

        fun answer(request: Request): Pair<Int, JSONObject> {
            val account = request.header("Authorization")!!.removePrefix("Bearer token-")
            requests += request.method
            val current = saved[account]
            if (request.method == "PUT") {
                beforeSaving().also { beforeSaving = {} }
                val body = JSONObject(Buffer().also { request.body!!.writeTo(it) }.readUtf8())
                val latest = saved[account]
                if (latest != null && latest.revision != body.getInt("baseRevision")) {
                    return 409 to JSONObject().put("revision", latest.revision)
                }
                if (latest != null) assertEquals(latest.tag, body.getString("baseTag"))
                uploads += copy(body.getJSONObject("data"))
                val next = Copy((latest?.revision ?: 100) + 1, copy(body.getJSONObject("data")))
                saved[account] = next
                return 200 to JSONObject().put("revision", next.revision).put("tag", next.tag)
            }
            val served = late[account] ?: current ?: return 404 to JSONObject()
            if (request.header("If-None-Match") == served.tag) return 304 to JSONObject()
            if ((request.header("X-Setup-Revision")?.toInt() ?: 0) > served.revision) return 304 to JSONObject()
            return 200 to JSONObject().put("revision", served.revision).put("tag", served.tag).put("data", copy(served.data))
        }
    }

    @Before fun setUp() {
        val application = RuntimeEnvironment.getApplication()
        val labels = object : Resources(application.assets, application.resources.displayMetrics, application.resources.configuration) {
            override fun getText(id: Int): CharSequence = "text-$id"
        }
        context = object : ContextWrapper(application) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = temporary.root
            override fun getResources(): Resources = labels
            override fun createConfigurationContext(configuration: Configuration): Context = this
        }
        store().edit().clear().commit()
        SharingPolicy.install(null) { true }
        local = setup("mine", DUBTITLES to switch(true))
        prefs = mockk()
        coEvery { prefs.exportForSync() } answers { copy(local) }
        coEvery { prefs.exportForBackup() } answers { copy(local) }
        coEvery { prefs.removedSourceIds() } returns emptySet()
        coEvery { prefs.forgetRemovedSources(any()) } just Runs
        every { prefs.syncHasSources(any()) } answers { playlists(firstArg<JSONObject?>()).isNotEmpty() }
    }

    @After fun tearDown() {
        SharingPolicy.install(null) { true }
        owners.forEach { (field(it, "scope") as CoroutineScope).cancel() }
    }

    @Test fun `a second look sends only the tag of the copy it has and saves nothing`() {
        val cloud = signedInAndSynced()
        val savedAt = store().getLong("last_sync", 0L)
        service.requests.clear()
        round(cloud)
        assertEquals(listOf("GET"), service.requests)
        assertTrue(applied.isEmpty())
        assertTrue(store().getLong("last_sync", 0L) >= savedAt)
    }

    @Test fun `an answer from before this TV's own save undoes nothing`() {
        val cloud = signedInAndSynced()
        service.late["account-a"] = service.saved.getValue("account-a")
        local.put(DUBTITLES, switch(false))
        round(cloud)
        assertEquals(false, service.saved.getValue("account-a").data.getJSONObject(DUBTITLES).getBoolean("v"))
        // The TV is switched off and on again while the CDN still has the older copy.
        val restarted = client()
        repeat(2) { round(restarted) }
        assertEquals(1, service.uploads.size)
        assertTrue(applied.isEmpty())
        assertFalse(local.getJSONObject(DUBTITLES).getBoolean("v"))
    }

    @Test fun `news from another device arrives and is not sent back`() {
        val cloud = signedInAndSynced()
        service.saveFromAnotherDevice("account-a", ACTION to choice("auto_skip"), "sift_setting_v1_from_a_newer_app" to switch(true))
        round(cloud)
        assertEquals("auto_skip", local.getJSONObject(ACTION).getString("v"))
        assertTrue(local.has("sift_setting_v1_from_a_newer_app"))
        assertTrue(local.getJSONObject(DUBTITLES).getBoolean("v"))
        round(cloud)
        assertTrue(service.uploads.isEmpty())
    }

    @Test fun `two devices saving at the same moment both keep their change`() {
        val cloud = signedInAndSynced()
        local.put(DUBTITLES, switch(false))
        service.beforeSaving = { service.saveFromAnotherDevice("account-a", ACTION to choice("hide_mute")) }
        round(cloud)
        val saved = service.saved.getValue("account-a").data
        for (setup in listOf(saved, local)) {
            assertFalse(setup.getJSONObject(DUBTITLES).getBoolean("v"))
            assertEquals("hide_mute", setup.getJSONObject(ACTION).getString("v"))
        }
    }

    @Test fun `a change made while saving goes out with the next round`() {
        val cloud = signedInAndSynced()
        local.put(DUBTITLES, switch(false))
        service.beforeSaving = { local.put(ACTION, choice("hide_mute")) }
        round(cloud)
        assertFalse(service.saved.getValue("account-a").data.has(ACTION))
        setField(cloud, "userId", "account-a")
        suspendInvoke<Unit>(cloud, "syncIfChanged")
        assertEquals("hide_mute", service.saved.getValue("account-a").data.getJSONObject(ACTION).getString("v"))
        // And then it is quiet again.
        val requests = service.requests.size
        suspendInvoke<Unit>(cloud, "syncIfChanged")
        assertEquals(requests, service.requests.size)
    }

    @Test fun `signing out clears settings here and signing in again brings them back`() {
        val cloud = signedInAndSynced()
        LiveTvCloudSync.localDataCleared(context)
        local.remove(DUBTITLES)
        round(cloud)
        assertTrue(local.getJSONObject(DUBTITLES).getBoolean("v"))
        assertTrue(service.saved.getValue("account-a").data.has(DUBTITLES))
        assertTrue(service.uploads.isEmpty())
    }

    @Test fun `another account gets its own setup and nothing of the previous one`() {
        signedInAndSynced()
        service.saved["account-b"] = service.Copy(500, setup("theirs", DUBTITLES to switch(false)))
        account = "account-b"
        store().edit().putBoolean("enabled_account-b", true).commit()
        val cloud = client()
        round(cloud)
        assertEquals(setOf("theirs"), playlists(local))
        assertFalse(local.getJSONObject(DUBTITLES).getBoolean("v"))
        assertTrue(service.uploads.isEmpty())
        assertEquals(setOf("mine"), playlists(service.saved.getValue("account-a").data))
        // Back again: the first account's setup returns as well.
        account = "account-a"
        round(client())
        assertEquals(setOf("mine"), playlists(local))
        assertTrue(service.uploads.isEmpty())
    }

    @Test fun `what only this TV has makes it ask before changing accounts`() {
        signedInAndSynced()
        service.saved["account-b"] = service.Copy(500, setup("theirs"))
        local = setup("not saved anywhere", DUBTITLES to switch(true))
        account = "account-b"
        store().edit().putBoolean("enabled_account-b", true).commit()
        val cloud = client()
        round(cloud)
        assertEquals(setOf("not saved anywhere"), playlists(local))
        assertEquals(CloudPrompt.Choose, cloud.state.value.prompt)
        assertFalse(store().getBoolean("enabled_account-b", true))
        assertTrue(service.uploads.isEmpty())
    }

    @Test fun `the seen copy is only used for its own account and its file can go missing`() {
        val cloud = signedInAndSynced()
        assertNull(invoke(cloud, "seenCopy", "account-b"))
        File(temporary.root, "livetv_cloud_copy.json").delete()
        local.put(DUBTITLES, switch(false))
        round(cloud) // Finds out that the file is gone…
        round(cloud) // …and asks for the whole copy.
        assertFalse(service.saved.getValue("account-a").data.getJSONObject(DUBTITLES).getBoolean("v"))
    }

    /** Signed in with a saved copy that is the same as this TV's setup. */
    private fun signedInAndSynced(): LiveTvCloudSync {
        service.saved["account-a"] = service.Copy(100, copy(local))
        store().edit().putBoolean("enabled_account-a", true).commit()
        val cloud = client()
        round(cloud)
        assertEquals(100, store().getInt("agreed_revision", 0))
        assertTrue(service.uploads.isEmpty())
        assertTrue(applied.isEmpty())
        return cloud
    }

    private fun round(cloud: LiveTvCloudSync) {
        suspendInvoke<Unit>(cloud, "reconcileAndReport", account, null)
        assertFalse(cloud.state.value.busy)
    }

    private fun client(): LiveTvCloudSync {
        val drive = spyk(LiveTvDriveSync(context, prefs, mockk<LiveTvRepository>()), recordPrivateCalls = true)
        coEvery { drive.applyLocally(any(), any()) } answers {
            copy(firstArg<JSONObject>()).also { applied += it; local = it }
            Unit
        }
        val auth = mockk<Auth>()
        every { auth.currentSessionOrNull() } answers {
            val owner = account
            mockk<UserSession> {
                every { user } returns mockk { every { id } returns owner }
                every { accessToken } returns "token-$owner"
            }
        }
        val configuration = ServerConfiguration("https://api.nuvio.tv", "key", ServerCapabilities(true, true), false)
        val cloud = LiveTvCloudSync(context, prefs, drive, mockk<AuthManager>(), auth, configuration)
        owners.addAll(listOf(drive, cloud))
        setField(cloud, "http", OkHttpClient.Builder().addInterceptor { chain ->
            val (code, body) = service.answer(chain.request())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("fixture")
                .body(body.toString().toResponseBody("application/json".toMediaType())).build()
        }.build())
        return cloud
    }

    private fun setup(playlist: String, vararg settings: Pair<String, JSONObject>) = JSONObject()
        .put("playlists", choice(JSONArray().put(JSONObject().put("id", playlist)).toString()))
        .also { for ((key, value) in settings) it.put(key, value) }
    private fun choice(value: String) = JSONObject().put("t", "str").put("v", value)
    private fun switch(on: Boolean) = JSONObject().put("t", "b").put("v", on)
    private fun copy(data: JSONObject) = JSONObject(data.toString())
    private fun playlists(data: JSONObject?): Set<String> = data?.optJSONObject("playlists")?.optString("v")
        ?.takeIf { it.isNotBlank() }?.let { raw -> JSONArray(raw).let { list -> (0 until list.length()).map { list.getJSONObject(it).getString("id") }.toSet() } }.orEmpty()

    private fun store() = context.getSharedPreferences("livetv_cloud_sync", Context.MODE_PRIVATE)
    private fun field(owner: Any, name: String): Any? = generateSequence<Class<*>>(owner.javaClass) { it.superclass }
        .firstNotNullOf { type -> type.declaredFields.firstOrNull { it.name == name } }.apply { isAccessible = true }.get(owner)
    private fun setField(owner: Any, name: String, value: Any) = owner.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(owner, value)
    private fun method(owner: Any, name: String, count: Int) = owner.javaClass.declaredMethods.single { it.name == name && it.parameterCount == count }.apply { isAccessible = true }
    private fun invoke(owner: Any, name: String, vararg arguments: Any?): Any? = try {
        method(owner, name, arguments.size).invoke(owner, *arguments)
    } catch (wrapped: InvocationTargetException) { throw wrapped.targetException }
    private fun <T> suspendInvoke(owner: Any, name: String, vararg arguments: Any?): T = runBlocking {
        suspendCoroutineUninterceptedOrReturn<T> { continuation ->
            try { method(owner, name, arguments.size + 1).invoke(owner, *arguments, continuation) }
            catch (wrapped: InvocationTargetException) { throw wrapped.targetException }
        }
    }

    private companion object {
        const val DUBTITLES = "sift_setting_v1_dubtitles"
        const val ACTION = "sift_setting_v1_scene_skip_action"
    }
}
