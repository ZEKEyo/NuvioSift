package com.nuvio.app.features.livetv.sports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SportsScoreRefreshPolicyTest {
    @Test fun badLeagueBacksOffWithoutTreatingTransientFailureAsPermanent() {
        assertEquals(900_000L, sportsScoreRetryDelayMs("ESPN: HTTP 400; the shared copy is out of date"))
        assertEquals(900_000L, sportsScoreRetryDelayMs("HTTP 404"))
        assertEquals(60_000L, sportsScoreRetryDelayMs("HTTP 503"))
        assertEquals(60_000L, sportsScoreRetryDelayMs("timeout"))
    }
    @Test fun onlyQuietPreviouslyLoadedVisibleLeaguesPreferCompactCache() {
        assertTrue(sportsMayReuseQuietCompact(false, true, true, true, false, false))
        assertFalse(sportsMayReuseQuietCompact(true, true, true, true, false, false))
        assertFalse(sportsMayReuseQuietCompact(false, true, true, false, false, false))
        assertFalse(sportsMayReuseQuietCompact(false, true, true, true, true, false))
        assertFalse(sportsMayReuseQuietCompact(false, true, true, true, false, true))
    }
    @Test fun onlyShowOutageWhenEveryAttemptFailedAndNoRecentSuccessRemains() {
        assertFalse(sportsScoresUnavailable(218, 1, false))
        assertFalse(sportsScoresUnavailable(1, 1, true))
        assertTrue(sportsScoresUnavailable(1, 1, false))
        assertTrue(sportsScoresUnavailable(218, 218, false))
        assertFalse(sportsScoresUnavailable(0, 0, false))
    }
}
