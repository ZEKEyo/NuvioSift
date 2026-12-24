package com.nuvio.app.features.livetv.ondemand

import com.nuvio.app.features.watching.domain.isSeriesLikeWatchingContentType
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlin.concurrent.Volatile

/**
 * Continue Watching: one card per title, even when it was watched both from your provider (On
 * Demand, or its download, saved under an On Demand id) and from your addons (saved under the
 * title's own id). Each way keeps its own place, so the same movie showed twice; only the one
 * watched last is shown, and removing that card removes the others with it.
 */
object VodContinueTwins {
    /** Shown card's id → the ids of the same title hidden behind it. */
    @Volatile private var hidden: Map<String, List<String>> = emptyMap()

    /** The ids of the same title hidden behind the card with [parentMetaId]. */
    fun twinsOf(parentMetaId: String): List<String> = hidden[parentMetaId].orEmpty()

    /** [entries] with each On Demand title's older copies taken out (newest first). */
    fun collapse(entries: List<WatchProgressEntry>): List<WatchProgressEntry> {
        if (entries.none { isOnDemand(it.parentMetaId) }) return entries
        val sorted = entries.sortedByDescending { it.lastUpdatedEpochMs }
        val keys = sorted.map(::nameKey)
        val groups = sorted.indices.filter { keys[it] != null }.groupBy { keys[it]!! }
        val drop = HashSet<Int>()
        val twins = HashMap<String, MutableList<String>>()
        groups.values.forEach { idx ->
            // Only a title with an On Demand copy; everything else stays as it was.
            if (idx.size < 2 || idx.none { isOnDemand(sorted[it].parentMetaId) }) return@forEach
            val shown = sorted[idx.first()].parentMetaId
            idx.drop(1).forEach { i ->
                val id = sorted[i].parentMetaId
                if (id == shown) return@forEach // another episode of the same show
                drop += i
                twins.getOrPut(shown) { mutableListOf() }.let { if (id !in it) it += id }
            }
        }
        // Added to, not replaced: this also runs on parts of the list (metadata look-ups).
        if (twins.isNotEmpty()) hidden = hidden + twins
        return if (drop.isEmpty()) sorted else sorted.filterIndexed { i, _ -> i !in drop }
    }

    private fun isOnDemand(id: String) = id.startsWith(OnDemandPlayback.PROVIDER_ID + ":")

    private fun nameKey(e: WatchProgressEntry): String? {
        val name = VodTitles.displayTitle(e.title).lowercase()
            .replace(TRAILING_YEAR, "")
            .filter { it.isLetterOrDigit() }
        if (name.isEmpty()) return null
        return (if (e.parentMetaType.isSeriesLikeWatchingContentType()) "s|" else "m|") + name
    }

    private val TRAILING_YEAR = Regex("""[\s(\[]*(19|20)\d{2}[)\]]?\s*$""")
}
