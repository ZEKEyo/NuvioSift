package com.nuvio.app.features.livetv.sports

/** Invalid league requests should not be retried every live-score poll; manual refresh can retry. */
internal fun sportsScoreRetryDelayMs(error: String): Long =
    if (Regex("""(?:^|\s)HTTP (?:400|404)\b""").containsMatchIn(error)) 15 * 60_000L else 60_000L

/** One failed league does not mean a service-wide outage while other scores are usable. */
internal fun sportsScoresUnavailable(attempted: Int, failed: Int, hasRecentSuccessfulScores: Boolean): Boolean =
    attempted > 0 && failed == attempted && !hasRecentSuccessfulScores

/** Only established, quiet rows may prefer a fresh compact cache over direct ESPN. */
internal fun sportsMayReuseQuietCompact(
    force: Boolean, viewing: Boolean, shown: Boolean, hasGoodData: Boolean,
    nearNowOrLive: Boolean, priority: Boolean,
): Boolean = !force && viewing && shown && hasGoodData && !nearNowOrLive && !priority
