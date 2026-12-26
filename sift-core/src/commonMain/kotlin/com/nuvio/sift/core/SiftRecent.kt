package com.nuvio.sift.core

import kotlin.coroutines.cancellation.CancellationException

/**
 * What somebody did lately and wants to find on every device: the source and subtitle last used for a
 * show, the last played link, and recent searches. One small encrypted list per Nuvio account, next to
 * the saved setup (`sift-addon/lib/recent.js`, which merges and trims by the same rules).
 *
 * Every item carries the time it was made, and the newest one wins, so devices can't undo each other.
 * A removed item stays as an empty one for a while: that is how the others learn of it.
 */
object SiftRecent {
    const val PATH = "/v1/setup/recent"

    const val SOURCE = "source"
    const val SUBTITLE = "subtitle"
    const val SEARCH = "search"
    const val LINK = "link"

    /** How many of each kind are kept, per profile. */
    val LIMITS = mapOf(SOURCE to 100, SUBTITLE to 100, SEARCH to 12, LINK to 20)
    private const val REMOVED_LIMIT = 60
    const val MAX_VALUE = 6_000
    const val MAX_NAME = 300

    private const val DAY_MS = 24 * 60 * 60_000L
    private const val KEEP_REMOVED_MS = 60 * DAY_MS
    private const val KEEP_LINK_MS = 7 * DAY_MS

    /** [value] is null for something that was removed. */
    data class Item(val at: Long, val value: String?)

    fun key(kind: String, profile: Int, name: String) = "$kind:$profile:$name"

    fun merge(a: Map<String, Item>, b: Map<String, Item>): Map<String, Item> {
        val all = LinkedHashMap(a)
        for ((key, item) in b) all[key] = newer(all[key], item)
        return all
    }

    private fun newer(a: Item?, b: Item): Item = when {
        a == null || b.at > a.at -> b
        b.at < a.at -> a
        // The same moment: any fixed choice will do, as long as every device makes the same one.
        a.value.orEmpty() >= b.value.orEmpty() -> a
        else -> b
    }

    /** Leaves out what is too old or beyond the limits, the oldest first. */
    fun trim(items: Map<String, Item>, nowMs: Long): Map<String, Item> {
        val kept = LinkedHashMap<String, Item>()
        items.entries
            .filter { (key, item) ->
                val kind = key.substringBefore(':')
                kind in LIMITS && when {
                    item.value == null -> nowMs - item.at < KEEP_REMOVED_MS
                    kind == LINK -> nowMs - item.at < KEEP_LINK_MS
                    else -> true
                }
            }
            .groupBy { (key, item) -> key.split(':', limit = 3).take(2).joinToString(":") + (item.value == null) }
            .values
            .forEach { group ->
                val limit = if (group[0].value.value == null) REMOVED_LIMIT else LIMITS.getValue(group[0].key.substringBefore(':'))
                group.sortedWith(NEWEST_FIRST).take(limit).forEach { kept[it.key] = it.value }
            }
        return kept
    }

    internal val NEWEST_FIRST: Comparator<Map.Entry<String, Item>> =
        compareByDescending<Map.Entry<String, Item>> { it.value.at }.thenBy { it.key }

    /**
     * The show an episode belongs to, the same on every device. The video id says it best ("tt123:1:5");
     * [contentId] can be another catalogue's id for the same show, and only counts for ids nobody shares.
     */
    fun showKey(contentId: String?, videoId: String?): String? {
        val parts = videoId.orEmpty().split(':')
        val first = parts[0].lowercase()
        return when {
            first.length > 2 && first.startsWith("tt") && first.drop(2).all { it.isDigit() } -> parts[0]
            first in CATALOGUES && parts.size >= 2 -> "${parts[0]}:${parts[1]}"
            !contentId.isNullOrBlank() -> contentId
            else -> parts[0].takeIf { it.isNotEmpty() }
        }
    }

    private val CATALOGUES = setOf("kitsu", "mal", "anilist", "anidb", "tmdb")

    /** The name a played link is kept under, or null when the video id doesn't tell episodes apart. */
    fun linkName(type: String, videoId: String, parentMetaId: String?, season: Int?, episode: Int?): String? =
        "${type.lowercase()}|$videoId".takeIf { videoId.isNotBlank() && ((season == null && episode == null) || videoId != parentMetaId?.trim()) }

    /** Whether a link also works from another device: not one that lives on this device or in this house. */
    fun travels(url: String): Boolean {
        val lower = url.trim().lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        val authority = lower.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@')
        if (authority.startsWith("[")) return false
        val host = authority.substringBefore(':')
        if ('.' !in host || host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".home") || host.endsWith(".internal")) return false
        val numbers = host.split('.').map { it.toIntOrNull() ?: return true }
        val (a, b) = numbers
        return !(a == 0 || a == 10 || a == 127 || (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 169 && b == 254) || (a == 100 && b in 64..127))
    }
}

/** This device's copy of the list. Never changed in place; the apps keep the newest one and store it. */
data class SiftRecentLedger(
    /** The account the items belong to; null until the first sync. */
    val owner: String? = null,
    /** Names the saved copy this device saw last. */
    val tag: String = "",
    val items: Map<String, SiftRecent.Item> = emptyMap(),
    /** Counts the changes made here, and how many of them are saved to the account. */
    val changes: Long = 0,
    val savedChanges: Long = 0,
    /** Profiles whose history from before this list existed was added; null = never do that. */
    val seeded: Set<Int>? = emptySet(),
) {
    val unsaved: Boolean get() = changes != savedChanges

    fun value(kind: String, profile: Int, name: String): String? = items[SiftRecent.key(kind, profile, name)]?.value

    /** Whether somebody removed it (on any device). */
    fun removed(kind: String, profile: Int, name: String): Boolean =
        items[SiftRecent.key(kind, profile, name)]?.let { it.value == null } == true

    /** The values of one kind, the newest first. */
    fun newest(kind: String, profile: Int): List<String> {
        val start = SiftRecent.key(kind, profile, "")
        return items.entries.filter { it.key.startsWith(start) && it.value.value != null }
            .sortedWith(SiftRecent.NEWEST_FIRST).mapNotNull { it.value.value }
    }

    /** Keeps [value] under [name], or removes what is there (null). */
    fun with(kind: String, profile: Int, name: String, value: String?, nowMs: Long): SiftRecentLedger {
        if (name.isBlank() || name.length > SiftRecent.MAX_NAME || (value?.length ?: 0) > SiftRecent.MAX_VALUE) return this
        val key = SiftRecent.key(kind, profile, name)
        val old = items[key]
        // Nothing new: no reason for a save. Only searches are shown in order, so there the order counts too.
        if (old != null && old.value == value && (value == null || kind != SiftRecent.SEARCH || newest(kind, profile).firstOrNull() == value)) return this
        if (old == null && value == null) return this
        // Always newer than what it replaces, even when another device's clock is ahead.
        val item = SiftRecent.Item(maxOf(nowMs, (old?.at ?: 0) + 1), value)
        return copy(items = SiftRecent.trim(items + (key to item), nowMs), changes = changes + 1)
    }

    fun withoutKind(kind: String, profile: Int?, nowMs: Long): SiftRecentLedger =
        items.filter { (key, item) ->
            val (itemKind, itemProfile) = key.split(':', limit = 3)
            item.value != null && itemKind == kind && (profile == null || itemProfile == profile.toString())
        }.keys.fold(this) { ledger, key ->
            val (_, itemProfile, name) = key.split(':', limit = 3)
            ledger.with(kind, itemProfile.toInt(), name, null, nowMs)
        }

    /** One account's items never go to another: when somebody else signs in, the list starts empty. */
    fun ownedBy(account: String): SiftRecentLedger = when (owner) {
        account -> this
        null -> copy(owner = account)
        else -> SiftRecentLedger(owner = account, seeded = null)
    }

    /** Adds the history from before this list existed, oldest first. It counts as older than anything else. */
    fun seed(profile: Int, history: List<Triple<String, String, String>>): SiftRecentLedger {
        if (seeded == null || profile in seeded) return this
        val added = history.mapIndexedNotNull { index, (kind, name, value) ->
            val key = SiftRecent.key(kind, profile, name)
            if (key in items || name.isBlank() || name.length > SiftRecent.MAX_NAME || value.length > SiftRecent.MAX_VALUE) null
            else key to SiftRecent.Item(index + 1L, value)
        }
        return copy(items = items + added, seeded = seeded + profile, changes = if (added.isEmpty()) changes else changes + 1)
    }

    fun received(saved: Map<String, SiftRecent.Item>, tag: String, nowMs: Long): SiftRecentLedger =
        copy(items = SiftRecent.trim(SiftRecent.merge(items, saved), nowMs), tag = tag)
}

/** What [SiftRecentSync] needs from an app. */
interface SiftRecentHost {
    fun nowMs(): Long
    /** Changes this device's list and stores it; one change at a time. Returns the new list. */
    fun update(change: (SiftRecentLedger) -> SiftRecentLedger): SiftRecentLedger
    /** The active profile, and its history from before the list existed (kind, name, value; oldest first). */
    fun history(): Pair<Int, List<Triple<String, String, String>>>
    /** Asks for the list ([send] null), or sends it. Throws when the account changed meanwhile. */
    suspend fun call(account: String, tag: String, send: Map<String, SiftRecent.Item>?): SiftRecentAnswer
}

class SiftRecentAnswer(val status: Int, val tag: String = "", val items: Map<String, SiftRecent.Item>? = null)

/** Decides when to save and when to look. The apps call it one at a time. */
class SiftRecentSync(private val host: SiftRecentHost) {
    private var lookedAtMs = 0L
    private var savedAtMs = 0L
    private var pausedUntilMs = 0L
    private var conflicts = 0

    /**
     * Saves what changed here, or else looks for news. Returns how long to wait before calling again to
     * finish a save, or 0 when there is nothing left to do.
     */
    suspend fun round(account: String, leaving: Boolean = false): Long {
        val now = host.nowMs()
        val (profile, history) = host.history()
        val mine = host.update { it.ownedBy(account).seed(profile, history) }
        if (now < pausedUntilMs) return 0
        // A save that has to wait doesn't keep this device from looking.
        val later = if (mine.unsaved) maxOf(0, savedAtMs + (if (leaving) SAVE_GAP_LEAVING_MS else SAVE_GAP_MS) - now) else 0
        val saving = mine.unsaved && later == 0L
        if (!saving && now - lookedAtMs < LOOK_AGAIN_AFTER_MS) return later

        val answer = try {
            host.call(account, mine.tag, mine.items.takeIf { saving })
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            pausedUntilMs = now + PAUSE_MS
            return 0
        }
        lookedAtMs = now
        when (answer.status) {
            200 -> {
                conflicts = 0
                if (saving) savedAtMs = now
                val saved = answer.items ?: return later
                host.update {
                    if (it.owner != account) return@update it
                    val merged = it.received(saved, answer.tag, now)
                    if (saving) merged.copy(savedChanges = mine.changes) else merged
                }
            }
            304 -> Unit
            // Nothing saved yet, or not any more: this device's list is the start of a new one.
            404 -> if (!saving && mine.items.isNotEmpty()) {
                host.update { if (it.owner == account) it.copy(tag = "", changes = it.changes + 1) else it }
                return FIRST_SAVE_AFTER_MS
            } else if (saving) pausedUntilMs = now + NOT_THERE_PAUSE_MS
            // Another device saved less than a minute ago.
            409 -> if (++conflicts <= 3) return CONFLICT_WAIT_MS else {
                conflicts = 0
                pausedUntilMs = now + PAUSE_MS
            }
            413, 429 -> pausedUntilMs = now + LIMIT_PAUSE_MS
            else -> pausedUntilMs = now + PAUSE_MS
        }
        return if (pausedUntilMs > now) 0 else later
    }

    companion object {
        /** Saves are scarce (the free store allows few a month), so changes are gathered for a while… */
        const val SAVE_AFTER_MS = 2 * 60_000L
        private const val SAVE_GAP_MS = 5 * 60_000L
        /** …but somebody leaving the app may be on their way to another device. */
        private const val SAVE_GAP_LEAVING_MS = 2 * 60_000L
        const val LOOK_AGAIN_AFTER_MS = 45_000L
        private const val FIRST_SAVE_AFTER_MS = 1_000L
        private const val CONFLICT_WAIT_MS = 65_000L
        private const val PAUSE_MS = 10 * 60_000L
        private const val NOT_THERE_PAUSE_MS = 60 * 60_000L
        private const val LIMIT_PAUSE_MS = 3 * 60 * 60_000L
    }
}
