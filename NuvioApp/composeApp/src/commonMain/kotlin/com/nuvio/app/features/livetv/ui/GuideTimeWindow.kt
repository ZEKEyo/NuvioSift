package com.nuvio.app.features.livetv.ui

import kotlin.math.ceil
import kotlin.math.floor

private const val HOUR_MS = 3_600_000L

/** Half-open time window used only for composition, not for EPG reads or playback. */
internal data class GuideTimeWindow(val startMs: Long, val endMs: Long) {
    fun overlaps(start: Long, stop: Long): Boolean =
        stop > start && start < endMs && stop > startMs
}

/**
 * Bucket a pixel viewport to full hours relative to the start of the grid, adding
 * an hour of overscan on both sides. A fling can move through the buffer without
 * recomposing every pixel. Long programmes that cross either edge still render.
 */
internal fun guideTimeWindow(
    gridStart: Long,
    gridEnd: Long,
    scrollPx: Int,
    viewportPx: Int,
    hourWidthPx: Float,
): GuideTimeWindow {
    if (gridEnd <= gridStart || hourWidthPx <= 0f) return GuideTimeWindow(gridStart, gridEnd)
    val offset = scrollPx.coerceAtLeast(0).toDouble()
    // Before the first layout, compose two hours rather than the entire timeline.
    val width = if (viewportPx > 0) viewportPx.toDouble() else 2.0 * hourWidthPx
    val left = floor(offset / hourWidthPx).toLong() - 1
    val right = ceil((offset + width) / hourWidthPx).toLong() + 1
    return GuideTimeWindow(
        (gridStart + left * HOUR_MS).coerceIn(gridStart, gridEnd),
        (gridStart + right * HOUR_MS).coerceIn(gridStart, gridEnd),
    )
}
