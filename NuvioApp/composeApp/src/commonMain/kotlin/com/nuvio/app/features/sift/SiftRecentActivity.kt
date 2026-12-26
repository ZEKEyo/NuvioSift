package com.nuvio.app.features.sift

import com.nuvio.app.core.sync.AppForegroundMonitor
import com.nuvio.app.core.sync.AppVisibility
import com.nuvio.app.features.livetv.model.LiveTvClock
import com.nuvio.app.features.livetv.data.LiveTvDirs
import com.nuvio.app.features.livetv.data.LiveTvFiles
import com.nuvio.app.features.livetv.sync.LiveTvCloudSync
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.search.SearchHistoryRepository
import com.nuvio.sift.core.SiftRecent
import com.nuvio.sift.core.SiftRecentAnswer
import com.nuvio.sift.core.SiftRecentHost
import com.nuvio.sift.core.SiftRecentLedger
import com.nuvio.sift.core.SiftRecentSync
import com.nuvio.sift.core.SiftSetupSync
import kotlin.concurrent.Volatile
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Nuvio Sift: last used sources and subtitles, last played links and recent searches, the same on every
 * device of a Nuvio account (see [SiftRecent]). Everything here also works without an account: then the
 * list just stays on this device. It follows the account while Setup Sync and its Nuvio Sift part are on.
 */
internal object SiftRecentActivity : SiftRecentHost {
    private const val FILE = "sift_recent.json"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = SynchronizedObject()
    private val writing = Mutex()
    private val rounds = Mutex()
    private val sync = SiftRecentSync(this)
    @Volatile private var ledger: SiftRecentLedger? = null
    private var started = false

    /** When the next round is due; 0 = none planned. */
    private val dueAtMs = MutableStateFlow(0L)

    // ------------------------------------------------------------------ what the app remembers

    fun newest(kind: String): List<String> = current().newest(kind, profile())
    fun value(kind: String, name: String): String? = current().value(kind, profile(), name)
    fun removed(kind: String, name: String): Boolean = current().removed(kind, profile(), name)

    /** Keeps [value], or removes what is there (null). */
    fun remember(kind: String, name: String, value: String?) {
        val before = current()
        if (update { it.with(kind, profile(), name, value, nowMs()) } !== before) plan(SiftRecentSync.SAVE_AFTER_MS)
    }

    fun forgetAll(vararg kinds: String) {
        update { kinds.fold(it) { list, kind -> list.withoutKind(kind, profile(), nowMs()) } }
        plan(SiftRecentSync.SAVE_AFTER_MS)
    }

    // ------------------------------------------------------------------ when it syncs

    fun start() {
        if (started) return
        started = true
        scope.launch {
            while (isActive) {
                val at = dueAtMs.first { it > 0 }
                val wait = at - nowMs()
                if (wait > 0) {
                    withTimeoutOrNull(wait) { dueAtMs.first { it != at } }
                    continue
                }
                dueAtMs.compareAndSet(at, 0L)
                round()
            }
        }
        // As soon as Setup Sync is on for the account that is signed in.
        scope.launch {
            LiveTvCloudSync.state.map { it.signedIn && it.enabled }.distinctUntilChanged().collect { if (it) plan(3_000) }
        }
        scope.launch {
            AppForegroundMonitor.events().collect { if (it == AppVisibility.Foreground) lookSoon() else round(leaving = true) }
        }
        scope.launch {
            while (isActive) {
                delay(SiftSetupSync.LOOK_EVERY_MS)
                lookSoon()
            }
        }
    }

    /** Somebody is about to see one of these lists (or came back to the app): get what other devices added. */
    fun lookSoon() = plan(0)

    private fun plan(inMs: Long) {
        val at = nowMs() + inMs
        dueAtMs.update { if (it == 0L || at < it) at else it }
    }

    internal suspend fun round(leaving: Boolean = false) {
        val wait = rounds.withLock {
            val account = LiveTvCloudSync.recentAccount() ?: return
            sync.round(account, leaving)
        }
        if (wait > 0) plan(wait)
    }

    // ------------------------------------------------------------------ SiftRecentHost

    override fun nowMs(): Long = LiveTvClock.nowMs()

    override fun update(change: (SiftRecentLedger) -> SiftRecentLedger): SiftRecentLedger {
        val (before, after) = synchronized(lock) {
            val old = current()
            old to change(old).also { ledger = it }
        }
        if (after == before) return after
        scope.launch { writing.withLock { runCatching { LiveTvFiles.writeSmallAtomic(LiveTvDirs.STATE, FILE, encode(current())) } } }
        if (after.items != before.items) {
            SiftLastUsed.changedElsewhere()
            SearchHistoryRepository.changedElsewhere()
        }
        return after
    }

    override fun history(): Pair<Int, List<Triple<String, String, String>>> = profile() to
        SiftLastUsed.history() + SearchHistoryRepository.history().map { Triple(SiftRecent.SEARCH, it.lowercase(), it) }

    override suspend fun call(account: String, tag: String, send: Map<String, SiftRecent.Item>?): SiftRecentAnswer {
        val links = LiveTvCloudSync.recentLinksAllowed()
        val body = send?.let { items ->
            buildJsonObject {
                if (tag.isNotEmpty()) put("baseTag", tag)
                put("items", encodeItems(items.filterKeys { links || !it.startsWith(SiftRecent.LINK + ":") }))
            }
        }
        val (status, answer) = LiveTvCloudSync.recentCall(account, body, tag)
        val items = (answer?.get("items") as? JsonObject)?.let(::decodeItems)?.filterKeys { links || !it.startsWith(SiftRecent.LINK + ":") }
        return SiftRecentAnswer(status, (answer?.get("tag") as? JsonPrimitive)?.contentOrNull.orEmpty(), items)
    }

    private fun profile(): Int = ProfileRepository.activeProfileId

    private fun current(): SiftRecentLedger = ledger ?: synchronized(lock) {
        ledger ?: (runCatching { LiveTvFiles.readSmallAtomic(LiveTvDirs.STATE, FILE)?.let(::decode) }.getOrNull() ?: SiftRecentLedger())
            .also { ledger = it }
    }

    /** Tests start with a new device. */
    internal fun reset() {
        synchronized(lock) { ledger = SiftRecentLedger() }
        dueAtMs.value = 0L
    }

    // ------------------------------------------------------------------ how it is written

    private fun encodeItems(items: Map<String, SiftRecent.Item>) = JsonObject(items.mapValues { (_, item) ->
        buildJsonObject { put("at", item.at); put("v", item.value) }
    })

    private fun decodeItems(json: JsonObject): Map<String, SiftRecent.Item> = buildMap {
        for ((key, element) in json) {
            val item = element as? JsonObject ?: continue
            val at = (item["at"] as? JsonPrimitive)?.longOrNull ?: continue
            val value: JsonElement? = item["v"]
            put(key, SiftRecent.Item(at, (value as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content))
        }
    }

    internal fun encode(ledger: SiftRecentLedger): String = buildJsonObject {
        put("owner", ledger.owner)
        put("tag", ledger.tag)
        put("changes", ledger.changes)
        put("saved", ledger.savedChanges)
        put("seeded", ledger.seeded?.joinToString(","))
        put("items", encodeItems(ledger.items))
    }.toString()

    internal fun decode(text: String): SiftRecentLedger {
        val json = Json.parseToJsonElement(text).jsonObject
        fun string(key: String) = json[key]?.jsonPrimitive?.contentOrNull
        return SiftRecentLedger(
            owner = string("owner"),
            tag = string("tag").orEmpty(),
            items = decodeItems(json.getValue("items").jsonObject),
            changes = string("changes")?.toLongOrNull() ?: 0,
            savedChanges = string("saved")?.toLongOrNull() ?: 0,
            seeded = string("seeded")?.split(',')?.mapNotNull { it.toIntOrNull() }?.toSet(),
        )
    }
}
