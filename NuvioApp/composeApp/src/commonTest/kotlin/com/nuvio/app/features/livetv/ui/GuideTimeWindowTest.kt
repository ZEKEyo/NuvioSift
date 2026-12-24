package com.nuvio.app.features.livetv.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GuideTimeWindowTest {
    private val hour = 3_600_000L
    // The time ruler may begin on a half-hour rather than a clock hour.
    private val start = 1_800_000L
    private val end = start + 48 * hour + hour / 2

    @Test
    fun nearbyPixelOffsetsShareTheSameBucket() {
        val first = guideTimeWindow(start, end, 1_010, 300, 240f)
        val second = guideTimeWindow(start, end, 1_020, 300, 240f)
        assertEquals(first, second)
        assertEquals(start + 3 * hour, first.startMs)
        assertEquals(start + 7 * hour, first.endMs)
    }

    @Test
    fun includesLongProgramsAndReplayGapsCrossingEitherEdge() {
        val window = GuideTimeWindow(start + 4 * hour, start + 8 * hour)
        assertTrue(window.overlaps(start, start + 5 * hour))
        assertTrue(window.overlaps(start + 7 * hour, end))
        assertTrue(window.overlaps(start, end))
        assertFalse(window.overlaps(start, window.startMs))
        assertFalse(window.overlaps(window.endMs, end))
        assertFalse(window.overlaps(window.startMs, window.startMs))
    }

    @Test
    fun clipsAtBothEndsAndUsesSmallInitialWindow() {
        assertEquals(GuideTimeWindow(start, start + 3 * hour),
            guideTimeWindow(start, end, 0, 0, 240f))
        assertEquals(start, guideTimeWindow(start, end, 0, 300, 240f).startMs)
        assertEquals(end, guideTimeWindow(start, end, 11_340, 300, 240f).endMs)
    }

    @Test
    fun everyVisibleHalfHourProgramIsRetainedAcrossPhoneAndTabletWidths() {
        val duration = end - start
        for (hourPx in listOf(240f, 511.5f, 720f)) {
            val totalPx = (duration.toDouble() / hour * hourPx).toInt()
            for (width in listOf(280, 600, 1_200, 2_000)) {
                for (offset in 0..(totalPx - width).coerceAtLeast(0) step 31) {
                    val window = guideTimeWindow(start, end, offset, width, hourPx)
                    val visibleStart = start + offset.toDouble() / hourPx * hour
                    val visibleEnd = minOf(end.toDouble(), visibleStart + width.toDouble() / hourPx * hour)
                    assertTrue(window.startMs <= visibleStart)
                    assertTrue(window.endMs >= visibleEnd)
                    assertTrue((window.startMs - start) % hour == 0L)
                    for (slot in 0 until 97) {
                        val programStart = start + slot * hour / 2
                        val programEnd = programStart + hour / 2
                        if (programStart < visibleEnd && programEnd > visibleStart) {
                            assertTrue(window.overlaps(programStart, programEnd))
                        }
                    }
                }
            }
        }
    }

    @Test
    fun boundsCompositionWorkOnDefaultTwoDayGuide() {
        val window = guideTimeWindow(start, end, 24 * 240, 300, 240f)
        val cells = (0 until 97).count { slot ->
            val from = start + slot * hour / 2
            window.overlaps(from, from + hour / 2)
        }
        // A representative phone composes 8 half-hour cells rather than all 97.
        assertEquals(8, cells)
    }
}
