package com.nuvio.app.features.livetv.ui

import com.nuvio.app.features.livetv.data.LiveTvRepository
import com.nuvio.app.features.livetv.data.TitleMatchFixes
import com.nuvio.app.features.livetv.model.EpgProgram
import com.nuvio.app.features.livetv.model.descriptionText
import com.nuvio.app.features.livetv.record.RecordingRules

/**
 * "Find in Nuvio" from a show in the guide (like the TV app): the movie or series it clearly is
 * on TMDB, so its page opens straight away. With no clear match, a list of likely titles to pick from.
 */
internal object NuvioTitleFind {
    private val EPISODE_CODE = Regex("""(?i)\bs\d{1,3}\s*[.\- ]?\s*e\d{1,4}\b|\b\d{1,2}x\d{1,3}\b""")
    private val TRAILING_YEAR = Regex("""\s*[(\[]\s*((?:19|20)\d{2})\s*[)\]]\s*$""")
    private val LEADING_TAG = Regex("""^\s*(new|live|premiere|repeat|re-?run|encore|movie|film)\s*[:!\-–]\s*""", RegexOption.IGNORE_CASE)
    private val SHOW_SPLIT = Regex("""\s+[-–:|]\s+""")
    private val MOVIE_WORDS = Regex("""\b(movie|movies|film|films|cinema|feature)\b""", RegexOption.IGNORE_CASE)
    private val SERIES_WORDS = Regex("""\b(series|sitcom|episode|episodes|soap|talk show|reality|news|game show)\b""", RegexOption.IGNORE_CASE)
    private val SPORTS_CHANNEL = Regex("""(?i)sport|espn|dazn|bein|\bnfl\b|\bnba\b|\bnhl\b|\bmlb\b|\bufc\b|\bf1\b|ppv""")
    private val GAME_TITLE = Regex("""(?i)\s(vs?\.?|@)\s""")

    /** Games and other sports events have no movie or series page. */
    fun canLookUp(program: EpgProgram, channelName: String?): Boolean =
        !LiveTvRepository.isPlaceholderTitle(program.title) &&
            !GAME_TITLE.containsMatchIn(program.title) &&
            !(channelName != null && SPORTS_CHANNEL.containsMatchIn(channelName))

    /** Show (true), movie (false) or can't tell (null), from the episode number, category and length. */
    fun seriesHint(program: EpgProgram): Boolean? {
        if (!program.episode.isNullOrBlank()) return true
        program.category?.let { c ->
            if (MOVIE_WORDS.containsMatchIn(c)) return false
            if (SERIES_WORDS.containsMatchIn(c)) return true
        }
        val minutes = (program.stopMs - program.startMs) / 60_000
        return when {
            minutes in 1..65 -> true
            minutes >= 80 -> false
            else -> null
        }
    }

    /** The year in the title ("Heat (1995)"), else the guide's own year for a movie. */
    fun yearOf(program: EpgProgram, series: Boolean?): Int? =
        TRAILING_YEAR.find(program.title)?.groupValues?.get(1)?.toIntOrNull() ?: program.year.takeIf { series == false }

    /** What to look up: the title without NEW/LIVE marks, year and episode code; for a show, the show's name. */
    fun queryOf(program: EpgProgram, series: Boolean?): String {
        var t = RecordingRules.cleanTitle(program.title)
        t = LEADING_TAG.replace(t, "").replace(TRAILING_YEAR, "").replace(EPISODE_CODE, " ")
            .replace(Regex("""\s+"""), " ").trim()
        // "Show - Episode name": the show.
        if (series == true) SHOW_SPLIT.split(t, limit = 2).firstOrNull()?.trim()?.takeIf { it.length >= 2 }?.let { t = it }
        return t.trim(' ', '-', ':', '|').ifBlank { program.title.trim() }
    }

    private fun norm(s: String): String = s.lowercase().replace("&", "and").filter { it.isLetterOrDigit() }

    /** The title picked with Fix match for this show's name (the same pick as Recordings use), if any. */
    fun fixedPick(program: EpgProgram): TitleMatchFixes.Candidate? {
        val p = TitleMatchFixes.get(TitleMatchFixes.recordingKey(program.title)) ?: return null
        val id = p.tmdbId?.toIntOrNull() ?: return null
        return TitleMatchFixes.Candidate(id, p.series, p.name, p.year, p.poster, p.backdrop, null, emptyList(), 0)
    }

    /**
     * The one title with this exact name, or null when it isn't clear: the one picked with Fix
     * match; else the one the guide's description clearly tells of (two films called "Halloween":
     * the one the listing describes, not just the more famous one); else the best known, when one
     * is far better known than the rest.
     */
    suspend fun clearMatch(program: EpgProgram): TitleMatchFixes.Candidate? {
        fixedPick(program)?.let { return it }
        val series = seriesHint(program)
        val query = queryOf(program, series)
        if (query.length < 2) return null
        val year = yearOf(program, series)
        val results = runCatching { TitleMatchFixes.search(query, series, year) }.getOrDefault(emptyList())
        val wanted = norm(query)
        val exact = results.filter { norm(it.name) == wanted }
            .filter { year == null || it.year == null || kotlin.math.abs(it.year - year) <= 1 }
            .sortedByDescending { it.votes }
        val best = exact.firstOrNull() ?: return null
        val next = exact.getOrNull(1) ?: return best
        described(program.descriptionText, exact)?.let { return it }
        return best.takeIf { it.votes >= 50 && it.votes >= next.votes * 3 }
    }

    private val STOP_WORDS = setOf(
        "the", "a", "an", "and", "or", "of", "to", "in", "on", "for", "with", "his", "her", "their", "is",
        "are", "was", "who", "that", "this", "from", "by", "as", "at", "into", "after", "when", "while"
    )
    private val NON_WORD = Regex("""[^a-z0-9]+""")

    private fun words(text: String?): Set<String> =
        text.orEmpty().lowercase().split(NON_WORD).filter { it.length > 3 && it !in STOP_WORDS }.toSet()

    /**
     * Of several same-named titles, the one whose TMDB summary clearly shares the guide
     * description's names and words (clearly more than any other does); null when none clearly does.
     */
    private fun described(description: String?, candidates: List<TitleMatchFixes.Candidate>): TitleMatchFixes.Candidate? {
        val a = words(description)
        if (a.size < 4) return null
        val scored = candidates.mapNotNull { c ->
            val b = words(c.overview)
            if (b.isEmpty()) return@mapNotNull null
            val shared = a.intersect(b).size
            Triple(c, shared, shared.toDouble() / minOf(a.size, b.size))
        }.sortedWith(compareByDescending<Triple<TitleMatchFixes.Candidate, Int, Double>> { it.second }.thenByDescending { it.third })
        val top = scored.firstOrNull() ?: return null
        if (top.second < 3 || top.third < 0.2) return null
        val second = scored.getOrNull(1)
        if (second != null && top.second < second.second + 2 && top.third < second.third * 1.5) return null
        return top.first
    }
}
