package com.nuvio.app.features.player

/**
 * How long the player screen takes to rebuild. It rebuilds on every playback tick (4x a second), on
 * the main thread, so a slow rebuild freezes every button. The iPhone health line in diagnostics
 * reports it, which tells a slow player screen apart from any other main-thread block.
 *
 * Main thread only.
 */
internal object PlayerUiCost {
    private var worstMs = 0L
    private var totalMs = 0L
    private var count = 0

    fun record(elapsedMs: Long) {
        if (elapsedMs > worstMs) worstMs = elapsedMs
        totalMs += elapsedMs
        count++
    }

    /** Summary since the last call, then starts over. */
    fun takeSummary(): String {
        val summary = if (count == 0) "none" else "${count}x, avg ${totalMs / count} ms, worst $worstMs ms"
        worstMs = 0L
        totalMs = 0L
        count = 0
        return summary
    }
}
