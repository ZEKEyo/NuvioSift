package com.nuvio.tv.ui.screens.player.dubtitle

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Nuvio Sift dubtitles: how well each English subtitle (by url) matches the words heard in the
 * playing audio. Filled by the audio sync controller, read by the subtitle list.
 */
internal object DubtitleStatus {
    /** At or above this, a subtitle is labelled a dubtitle (it follows the dub's wording). */
    const val DUBTITLE_PERCENT = 60

    /** At or above this, with enough words heard, the player may switch to it on its own. */
    const val AUTO_SWITCH_PERCENT = 80

    /** Words heard before a score is trusted enough to stop sampling or switch. */
    const val CONFIDENT_WORDS = 40

    /** Points ahead of every other subtitle that make a match sure before [CONFIDENT_WORDS]. */
    const val CLEAR_LEAD = 20

    /** Very high match threshold that locks conclusively even faster (e.g. 92-100% on 14+ words). */
    const val INSTANT_LOCK_PERCENT = 92
    const val INSTANT_LOCK_WORDS = 14

    /** Scores of subtitle tracks inside the video file are keyed by this plus the track number. */
    const val EMBEDDED_PREFIX = "embedded:"

    /** The score key of a built-in track, from its player track id (e.g. "3" or "0:3"). */
    fun embeddedKey(trackId: String?): String? =
        trackId?.substringAfterLast(':')?.takeIf { it.isNotBlank() }?.let { EMBEDDED_PREFIX + it }

    @Volatile var enabled: Boolean = true
    @Volatile var autoSwitch: Boolean = true

    /**
     * Words Sift's profanity listener has already transcribed (media ms, text). Scored alongside
     * Audio sync's own, so the two speech models' work adds up instead of being done twice.
     */
    @Volatile var extraHeard: (() -> List<Pair<Long, String>>)? = null

    /** Words needed before a first, provisional score is shown. */
    const val FIRST_LOOK_WORDS = 12

    /** Words needed before a match may switch subtitles. */
    const val SWITCH_WORDS = 18

    @Volatile var siftListening: Boolean = false

    /** The playing file's name and episode number, to try subtitles made for it first. */
    @Volatile var sourceName: String? = null
    @Volatile var showTitle: String? = null
    @Volatile var season: Int? = null
    @Volatile var episode: Int? = null
    @Volatile var isAnimeContent: Boolean = false

    private val NUMBER = Regex("\\d+")
    private val TOKEN = Regex("[a-z0-9]{3,}")

    /**
     * How likely a subtitle (by its name) was made for the playing file: its episode number, words
     * shared with the file name (release group, resolution, show name), and dub hints.
     */
    fun nameMatch(subtitleName: String): Int {
        val name = subtitleName.lowercase()
        var points = DubtitleScorer.nameBonus(name, sourceName)
        episode?.let { ep ->
            if (NUMBER.findAll(name).any { it.value.toIntOrNull() == ep }) points += 4
        }
        val source = sourceName?.lowercase()
        if (source != null) {
            val sourceTokens = TOKEN.findAll(source).map { it.value }.toSet()
            points += TOKEN.findAll(name).map { it.value }.toSet().count { it in sourceTokens }.coerceAtMost(5)
        }
        return points
    }

    /**
     * Still looking for the dubtitle (the first half-minute or so of a video). Meanwhile Sift's
     * extra work ("Listen to everything", "Double-check mutes") pauses so the search gets the
     * processor; muting the swears the subtitles show carries on as usual.
     */
    var hunting: Boolean
        get() = huntingFlag && android.os.SystemClock.elapsedRealtime() - huntingSetAtMs < HUNT_FRESH_MS &&
            android.os.SystemClock.elapsedRealtime() - huntingSinceMs < HUNT_MAX_MS
        set(value) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (value && !huntingFlag) huntingSinceMs = now
            huntingFlag = value
            huntingSetAtMs = now
        }
    @Volatile private var huntingFlag = false
    @Volatile private var huntingSetAtMs = 0L
    @Volatile private var huntingSinceMs = 0L

    /** Not refreshed by the search for this long (it stopped): Sift's extras resume. */
    private const val HUNT_FRESH_MS = 3_000L

    /** Sift's extras are never held back longer than this per video. */
    private const val HUNT_MAX_MS = 90_000L

    private val progressState = MutableStateFlow<String?>(null)
    /** One line for the subtitle list: what the dubtitle search is doing. */
    val progress: StateFlow<String?> = progressState.asStateFlow()

    fun publishProgress(text: String?) {
        progressState.value = text
    }

    /** Explicit coverage confirmation across all subtitles in the list. */
    data class Coverage(
        val checked: Int,
        val totalEnglish: Int,
        val duplicates: Int,
        val failed: Int,
        val totalAll: Int,
        val done: Boolean,
    )

    private val coverageState = MutableStateFlow<Coverage?>(null)
    val coverage: StateFlow<Coverage?> = coverageState.asStateFlow()

    fun publishCoverage(next: Coverage?) {
        coverageState.value = next
    }

    private val state = MutableStateFlow<Map<String, DubtitleScorer.Score>>(emptyMap())
    val scores: StateFlow<Map<String, DubtitleScorer.Score>> = state.asStateFlow()

    fun publish(scores: Map<String, DubtitleScorer.Score>) {
        state.value = scores
    }

    /** The player's corner meter: how far the search is, or its result once [done]. */
    data class Meter(val fraction: Float, val text: String, val done: Boolean)

    private val meterState = MutableStateFlow<Meter?>(null)
    val meter: StateFlow<Meter?> = meterState.asStateFlow()

    /** Once a result is shown it stays (until the next video), so the meter never reappears. */
    fun publishMeter(next: Meter?) {
        val previous = meterState.value
        if (previous?.done == true && next != null && !next.done) return
        if (previous?.done == true && next?.done == true && previous.text == next.text) return
        meterState.value = next
    }

    fun clear() {
        meterState.value = null
        huntingFlag = false
        state.value = emptyMap()
        progressState.value = null
        coverageState.value = null
    }

    /** The url of the best-matching subtitle, if it counts as a dubtitle. */
    fun bestDubtitleUrl(scores: Map<String, DubtitleScorer.Score>): String? =
        scores.entries.filter { it.value.percent >= DUBTITLE_PERCENT }.maxByOrNull { it.value.percent }?.key
}
