package com.nuvio.tv.core.sift

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import com.nuvio.sift.core.SiftRecent
import com.nuvio.sift.core.SiftRecentAnswer
import com.nuvio.sift.core.SiftRecentHost
import com.nuvio.sift.core.SiftRecentLedger
import com.nuvio.sift.core.SiftRecentSync
import com.nuvio.sift.core.SiftSetupSync
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.livetv.data.BackgroundWork
import com.nuvio.tv.livetv.sync.LiveTvCloudSync
import com.nuvio.vpn.android.VpnBackup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File

/**
 * Nuvio Sift: last used sources and subtitles, last played links and recent searches, the same on every
 * device of a Nuvio account (see [SiftRecent]; the phone and PC app have the same). Everything here also
 * works without an account: then the list just stays on this TV. It follows the account while Setup Sync
 * and its Nuvio Sift part are on.
 */
object SiftRecentActivity : SiftRecentHost {
    private const val FILE = "sift_recent.json"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writing = Mutex()
    private val rounds = Mutex()
    private val sync = SiftRecentSync(this)

    @Volatile private var app: Context? = null
    @Volatile private var cloud: LiveTvCloudSync? = null
    @Volatile private var profiles: ProfileManager? = null
    /** This TV's own searches, oldest first (from their data store). */
    @Volatile private var ownSearches: suspend () -> List<String> = { emptyList() }
    @Volatile private var history: List<Triple<String, String, String>> = emptyList()
    @Volatile private var loaded = false

    private val _ledger = MutableStateFlow(SiftRecentLedger())
    val ledger: StateFlow<SiftRecentLedger> get() { load(); return _ledger.asStateFlow() }

    /** When the next round is due; 0 = none planned. */
    private val dueAtMs = MutableStateFlow(0L)

    /** Called when the app starts, before anything is remembered. */
    fun install(context: Context) { app = context.applicationContext }

    // ------------------------------------------------------------------ what the app remembers

    fun value(kind: String, name: String, profile: Int = profile()): String? = ledger.value.value(kind, profile, name)
    fun removed(kind: String, name: String, profile: Int = profile()): Boolean = ledger.value.removed(kind, profile, name)

    /** Keeps [value], or removes what is there (null). */
    fun remember(kind: String, name: String, value: String?, profile: Int = profile()) {
        val before = ledger.value
        if (update { it.with(kind, profile, name, value, nowMs()) } != before) plan(SiftRecentSync.SAVE_AFTER_MS)
    }

    fun forgetAll(vararg kinds: String, profile: Int = profile()) {
        update { kinds.fold(it) { list, kind -> list.withoutKind(kind, profile, nowMs()) } }
        plan(SiftRecentSync.SAVE_AFTER_MS)
    }

    fun profile(): Int = profiles?.activeProfileId?.value ?: 1

    // ------------------------------------------------------------------ when it syncs

    @Synchronized
    fun start(context: Context, cloudSync: LiveTvCloudSync, profileManager: ProfileManager, searches: suspend () -> List<String>) {
        if (cloud != null) return
        install(context)
        profiles = profileManager
        ownSearches = searches
        cloud = cloudSync
        scope.launch {
            while (isActive) {
                val at = dueAtMs.first { it > 0 }
                val wait = at - nowMs()
                if (wait > 0) {
                    withTimeoutOrNull(wait) { dueAtMs.first { it != at } }
                    continue
                }
                dueAtMs.compareAndSet(at, 0L)
                // "Start in Full Screen": the channel comes first.
                BackgroundWork.awaitLiveHold()
                round()
            }
        }
        // As soon as Setup Sync is on for the account that is signed in.
        scope.launch {
            cloudSync.state.map { it.signedIn && it.enabled }.distinctUntilChanged().collect { if (it) plan(5_000) }
        }
        (context.applicationContext as? Application)?.registerActivityLifecycleCallbacks(Visibility())
        scope.launch {
            while (isActive) {
                delay(SiftSetupSync.LOOK_EVERY_MS)
                lookSoon()
            }
        }
    }

    /** Coming back looks for news; leaving saves what changed: a TV is often switched off right after. */
    private class Visibility : Application.ActivityLifecycleCallbacks {
        private val shown = HashSet<Activity>()

        override fun onActivityStarted(activity: Activity) {
            if (shown.isEmpty()) lookSoon()
            shown += activity
        }

        override fun onActivityStopped(activity: Activity) {
            shown -= activity
            if (shown.isEmpty() && !activity.isChangingConfigurations) scope.launch { round(leaving = true) }
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    /** Somebody is about to see one of these lists (or came back to the app): get what other devices added. */
    fun lookSoon() = plan(0)

    private fun plan(inMs: Long) {
        val at = nowMs() + inMs
        dueAtMs.update { if (it == 0L || at < it) at else it }
    }

    private suspend fun round(leaving: Boolean = false) {
        val wait = rounds.withLock {
            val account = cloud?.recentAccount() ?: return
            history = app?.let { SiftLastUsed.history(it, profile()) }.orEmpty() +
                runCatching { ownSearches() }.getOrDefault(emptyList()).map { Triple(SiftRecent.SEARCH, it.lowercase(), it) }
            sync.round(account, leaving)
        }
        if (wait > 0) plan(wait)
    }

    // ------------------------------------------------------------------ SiftRecentHost

    override fun nowMs(): Long = System.currentTimeMillis()

    override fun update(change: (SiftRecentLedger) -> SiftRecentLedger): SiftRecentLedger {
        load()
        val (before, after) = synchronized(this) {
            val old = _ledger.value
            old to change(old).also { _ledger.value = it }
        }
        if (after == before) return after
        scope.launch { writing.withLock { save() } }
        if (after.items != before.items) SiftLastUsed.changedElsewhere()
        return after
    }

    override fun history(): Pair<Int, List<Triple<String, String, String>>> = profile() to history

    override suspend fun call(account: String, tag: String, send: Map<String, SiftRecent.Item>?): SiftRecentAnswer {
        val sync = checkNotNull(cloud)
        val links = sync.recentLinksAllowed()
        val body = send?.let { items ->
            JSONObject().put("items", encodeItems(items.filterKeys { links || !it.startsWith(SiftRecent.LINK + ":") }))
                .apply { if (tag.isNotEmpty()) put("baseTag", tag) }
        }
        val (status, answer) = sync.recentCall(account, body, tag)
        val items = answer?.optJSONObject("items")?.let(::decodeItems)?.filterKeys { links || !it.startsWith(SiftRecent.LINK + ":") }
        return SiftRecentAnswer(status, answer?.optString("tag").orEmpty(), items)
    }

    // ------------------------------------------------------------------ how it is stored

    @Synchronized
    private fun load() {
        if (loaded) return
        val file = file() ?: return
        loaded = true
        // Links can hold a login, so the file is encrypted like the saved setup's copy.
        runCatching { if (file.exists()) _ledger.value = decode(VpnBackup.openCache(file.readText())) }
    }

    private fun save() {
        val file = file() ?: return
        runCatching {
            val staged = File(file.parentFile, "$FILE.tmp")
            staged.writeText(VpnBackup.sealCache(encode(_ledger.value)))
            if (!staged.renameTo(file)) staged.delete()
        }
    }

    private fun file(): File? = app?.let { File(it.filesDir, FILE) }

    private fun encodeItems(items: Map<String, SiftRecent.Item>) = JSONObject().apply {
        for ((key, item) in items) put(key, JSONObject().put("at", item.at).put("v", item.value ?: JSONObject.NULL))
    }

    private fun decodeItems(json: JSONObject): Map<String, SiftRecent.Item> = buildMap {
        for (key in json.keys()) {
            val item = json.optJSONObject(key) ?: continue
            put(key, SiftRecent.Item(item.optLong("at"), if (item.isNull("v")) null else item.optString("v")))
        }
    }

    internal fun encode(ledger: SiftRecentLedger): String = JSONObject()
        .put("owner", ledger.owner ?: JSONObject.NULL)
        .put("tag", ledger.tag)
        .put("changes", ledger.changes)
        .put("saved", ledger.savedChanges)
        .put("seeded", ledger.seeded?.joinToString(",") ?: JSONObject.NULL)
        .put("items", encodeItems(ledger.items))
        .toString()

    internal fun decode(text: String): SiftRecentLedger {
        val json = JSONObject(text)
        return SiftRecentLedger(
            owner = if (json.isNull("owner")) null else json.getString("owner"),
            tag = json.optString("tag"),
            items = decodeItems(json.getJSONObject("items")),
            changes = json.optLong("changes"),
            savedChanges = json.optLong("saved"),
            seeded = if (json.isNull("seeded")) null else json.getString("seeded").split(',').mapNotNull { it.toIntOrNull() }.toSet(),
        )
    }
}
