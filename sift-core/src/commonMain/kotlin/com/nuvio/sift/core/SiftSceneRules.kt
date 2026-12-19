package com.nuvio.sift.core

/**
 * Scene-skip rules shared by every Sift app: Android TV (`NuvioTV/`) and iPhone + Windows
 * (`NuvioApp/`). Both builds compile this file directly, so a change here reaches all three apps.
 * Plain Kotlin only: no Android, JVM or iOS APIs.
 */
object SiftSceneRules {
    /** Community scene hub on the Sift website. */
    const val HUB_ENDPOINT = "https://sift-nuvio.vercel.app/scenes"

    /**
     * Scenes closer than this are joined into one skip. Kept short so two separate scenes never
     * become one long skip (it used to be 90 s, which hid whole stretches of story).
     */
    const val SCENE_GAP_MS = 20_000L

    /**
     * The visual detector checks sampled frames, so one scene shows up as separate hits with gaps.
     * Its own hits join across a wider gap (two Wolf of Wall Street hits of one scene sit 22 s apart).
     */
    const val VISUAL_HIT_GAP_MS = 60_000L

    /** Anything shorter than this is noise and is dropped when scenes are merged. */
    const val MIN_SCENE_MS = 1_000L

    /**
     * Sorts scenes and joins the ones that overlap or sit less than [gapMs] apart.
     * When two scenes join, the one with the higher [priority] (e.g. your own flag over a
     * subtitle clue) keeps its details, and [join] builds the joined scene from it.
     */
    fun <T> merge(
        input: List<T>,
        gapMs: Long = SCENE_GAP_MS,
        startOf: (T) -> Long,
        endOf: (T) -> Long,
        priority: (T) -> Int,
        join: (winner: T, other: T, startMs: Long, endMs: Long) -> T,
    ): List<T> {
        if (input.size <= 1) return input.sortedBy(startOf)
        val sorted = input
            .filter { endOf(it) > startOf(it) + MIN_SCENE_MS }
            .sortedWith(compareBy<T>(startOf).thenByDescending(priority))
        if (sorted.isEmpty()) return emptyList()
        val merged = ArrayList<T>()
        var cur = sorted[0]
        for (i in 1 until sorted.size) {
            val nxt = sorted[i]
            if (startOf(nxt) <= endOf(cur) + gapMs) {
                val nxtWins = priority(nxt) > priority(cur)
                val winner = if (nxtWins) nxt else cur
                val other = if (nxtWins) cur else nxt
                cur = join(
                    winner,
                    other,
                    minOf(startOf(cur), startOf(nxt)),
                    maxOf(endOf(cur), endOf(nxt)),
                )
            } else {
                merged.add(cur)
                cur = nxt
            }
        }
        merged.add(cur)
        return merged
    }
}
