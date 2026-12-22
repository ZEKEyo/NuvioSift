package com.nuvio.app.features.sift

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MuteScheduleDecideTest {
    private val lead = 100_000L
    private val endLead = 40_000L

    private fun schedule(vararg rangesMs: Pair<Long, Long>) = MuteSchedule().apply {
        rangesMs.forEach { (start, end) -> add(start * 1_000L, end * 1_000L) }
    }

    private fun MuteSchedule.at(ms: Long) = decide(ms * 1_000L, lead, endLead)

    @Test
    fun mutesBeforeTheWordAndUnmutesBeforeItsEnd() {
        val s = schedule(10_000L to 10_500L)
        assertFalse(s.at(9_899L).muted)
        assertTrue(s.at(9_900L).muted)
        assertTrue(s.at(10_459L).muted)
        assertFalse(s.at(10_460L).muted)
    }

    @Test
    fun saysHowLongUntilTheNextChange() {
        val s = schedule(10_000L to 10_500L, 20_000L to 20_400L)
        assertEquals(900_000L, s.at(9_000L).untilChangeUs)
        assertEquals(460_000L, s.at(10_000L).untilChangeUs)
        assertEquals(8_900_000L, s.at(11_000L).untilChangeUs)
        assertEquals(Long.MAX_VALUE, s.at(21_000L).untilChangeUs)
    }

    @Test
    fun aVeryShortRangeStillMutes() {
        val s = schedule(10_000L to 10_010L)
        assertTrue(s.at(9_900L).muted)
        assertTrue(s.at(9_939L).muted)
        assertFalse(s.at(10_000L).muted)
    }

    @Test
    fun anEmptyScheduleNeverMutes() {
        val decision = MuteSchedule().at(5_000L)
        assertFalse(decision.muted)
        assertEquals(Long.MAX_VALUE, decision.untilChangeUs)
    }

    /** Plays through the film the way the player loop does, sleeping for as long as `decide` allows. */
    @Test
    fun pollingLoopNeverMissesTheStartOfAWord() {
        val words = List(200) { i -> (5_000L + i * 1_370L) to (5_000L + i * 1_370L + 180L + i % 7 * 40L) }
        val s = schedule(*words.toTypedArray())
        var ms = 0L
        var muted = false
        val mutedAt = HashMap<Long, Boolean>()
        while (ms < 290_000L) {
            val decision = s.at(ms)
            muted = decision.muted
            val sleep = (decision.untilChangeUs / 1_000L - 150L).coerceIn(10L, 100L)
            for (t in ms until ms + sleep) mutedAt[t] = muted
            ms += sleep
        }
        // 50 ms of already queued audio plays before a volume change is heard.
        words.forEach { (start, _) ->
            assertTrue(mutedAt[start - 50L] == true, "word at $start ms was heard")
        }
    }
}
