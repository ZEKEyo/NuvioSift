package com.nuvio.app.features.sift

import com.nuvio.app.features.sift.DesktopNudeNetScanner.FrameDetection

/**
 * Both scan modes confirm a possible hit immediately using nearby samples. A hit a minute
 * later cannot confirm it. Keep only scores and timestamps, never decoded images.
 */
internal class DesktopSceneSamples(
    private val read: (Long) -> FrameDetection?,
    private val report: (Long, Long, FrameDetection) -> Unit,
) {
    private val samples = mutableMapOf<Long, FrameDetection>()
    private val misses = mutableMapOf<Long, Int>()
    var consecutiveFailures = 0
        private set
    val unreadable get() = misses.size
    val checked get() = samples.size

    fun needsSample(ms: Long) = ms !in samples && (misses[ms] ?: 0) < 2

    private fun sample(ms: Long): FrameDetection? {
        samples[ms]?.let { return it }
        if (!needsSample(ms)) return null
        val detection = read(ms)
        if (detection == null) {
            misses[ms] = (misses[ms] ?: 0) + 1
            consecutiveFailures++
        } else {
            samples[ms] = detection
            misses.remove(ms)
            consecutiveFailures = 0
        }
        return detection
    }

    fun inspect(ms: Long, durationMs: Long) {
        if (ms !in 0 until durationMs || !needsSample(ms)) return
        val hit = sample(ms) ?: return
        if (!hit.explicit) return
        // Don't wait for a whole scene to finish scanning before shielding playback.
        if (hit.confidence >= 0.72f) report(ms, ms + 2_000L, hit)
        val before = if (ms >= 1_000L) sample(ms - 1_000L) else null
        val after = if (ms + 1_000L < durationMs) sample(ms + 1_000L) else null
        if (before?.explicit != true && after?.explicit != true && hit.confidence < 0.72f) return
        val start = if (before?.explicit == true || before?.leadIn == true) ms - 1_000L else ms
        val end = if (after?.explicit == true || after?.leadIn == true) ms + 3_000L else ms + 2_000L
        if (hit.confidence >= 0.72f && start == ms && end == ms + 2_000L) return
        val peak = listOfNotNull(before, hit, after).filter { it.explicit }.maxBy { it.confidence }
        report(start, end, peak)
    }
}
