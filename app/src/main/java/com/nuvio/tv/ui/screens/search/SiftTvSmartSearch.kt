package com.nuvio.tv.ui.screens.search

import android.content.Context
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs

/**
 * Nuvio Sift Phase 4 (Android TV): Unified Smart Search + Advanced Discover engine.
 *
 * - Builds a unified "Best Match" top row combining Movies + Series ranked by exact/prefix/fuzzy
 *   relevance + IMDb rating + votes (not split into Movies vs Series immediately).
 * - Parses natural-language queries ("anime", "foreign", "90s sci-fi", "korean thriller",
 *   "shorter top rated comedy") and resolves actors/directors via TMDB `/search/person` +
 *   `combined_credits`, plus category/mood discover via TMDB `/discover/{movie|tv}`.
 * - Persists Saved Discoveries presets in local SharedPreferences.
 */
object SiftTvSmartSearch {

    private const val TMDB_BASE = "https://api.themoviedb.org/3"
    private const val TMDB_POSTER_BASE = "https://image.tmdb.org/t/p/w500"
    private const val TMDB_BACKDROP_BASE = "https://image.tmdb.org/t/p/w780"
    private const val PREFS_NAME = "sift_smart_search_prefs"
    private const val KEY_SAVED = "saved_discoveries_v1"

    data class AdvancedDiscoverFilter(
        val label: String = "",
        val naturalPrompt: String = "",
        val mediaType: String = "all", // "all", "movie", "series"
        val genreKey: String? = null,
        val language: String? = null,  // null, "foreign", "en", "ja", "ko", "es", "fr", ...
        val decade: String? = null,    // null, "2020s", "2010s", "2000s", "1990s", "1980s", "classic"
        val minYear: Int? = null,
        val maxYear: Int? = null,
        val minRating: Double? = null,
        val maxRuntimeMin: Int? = null,
        val minRuntimeMin: Int? = null,
        val hideWatched: Boolean = false,
        val animeOnly: Boolean = false,
        val sortBy: String = "popularity.desc",
    ) {
        fun isActive(): Boolean =
            naturalPrompt.isNotBlank() ||
                mediaType != "all" ||
                !genreKey.isNullOrBlank() ||
                !language.isNullOrBlank() ||
                !decade.isNullOrBlank() ||
                minYear != null ||
                maxYear != null ||
                minRating != null ||
                maxRuntimeMin != null ||
                minRuntimeMin != null ||
                hideWatched ||
                animeOnly

        fun defaultDisplayLabel(): String {
            if (label.isNotBlank()) return label
            val parts = buildList {
                if (naturalPrompt.isNotBlank()) add(naturalPrompt.trim().take(22))
                if (animeOnly) add("Anime")
                language?.let { add(LANGUAGE_LABELS[it] ?: it.uppercase()) }
                decade?.let { add(it) }
                genreKey?.let { add(GENRE_LABELS[it] ?: it.replaceFirstChar { c -> c.uppercase() }) }
                if (mediaType == "movie") add("Movies")
                else if (mediaType == "series") add("Series")
                minRating?.let { add("${it}+") }
                maxRuntimeMin?.let { add("≤${it}m") }
            }
            return parts.joinToString(" · ").ifBlank { "Custom Discovery" }
        }
    }

    data class SmartQueryIntent(
        val rawQuery: String,
        val residualTitleTerms: String,
        val filter: AdvancedDiscoverFilter,
        val isStructuredDiscovery: Boolean,
        val detectedChips: List<String>,
    )

    val GENRE_LABELS: Map<String, String> = linkedMapOf(
        "action" to "Action", "adventure" to "Adventure", "animation" to "Animation",
        "comedy" to "Comedy", "crime" to "Crime", "documentary" to "Documentary",
        "drama" to "Drama", "family" to "Family", "fantasy" to "Fantasy",
        "history" to "History", "horror" to "Horror", "music" to "Music",
        "mystery" to "Mystery", "romance" to "Romance", "sci-fi" to "Sci-Fi",
        "thriller" to "Thriller", "war" to "War", "western" to "Western",
    )

    val LANGUAGE_LABELS: Map<String, String> = linkedMapOf(
        "foreign" to "Foreign", "en" to "English", "ja" to "Japanese",
        "ko" to "Korean", "es" to "Spanish", "fr" to "French",
        "hi" to "Hindi", "de" to "German", "it" to "Italian", "zh" to "Chinese",
    )

    private val MOVIE_GENRE_IDS = mapOf(
        "action" to 28, "adventure" to 12, "animation" to 16, "comedy" to 35,
        "crime" to 80, "documentary" to 99, "drama" to 18, "family" to 10751,
        "fantasy" to 14, "history" to 36, "horror" to 27, "music" to 10402,
        "mystery" to 9648, "romance" to 10749, "sci-fi" to 878, "thriller" to 53,
        "war" to 10752, "western" to 37,
    )

    private val TV_GENRE_IDS = mapOf(
        "action" to 10759, "adventure" to 10759, "animation" to 16, "comedy" to 35,
        "crime" to 80, "documentary" to 99, "drama" to 18, "family" to 10751,
        "fantasy" to 10765, "history" to 10768, "horror" to 9648, "music" to 10402,
        "mystery" to 9648, "romance" to 18, "sci-fi" to 10765, "thriller" to 80,
        "war" to 10768, "western" to 37,
    )

    private val GENRE_SYNONYMS: List<Pair<Regex, String>> = listOf(
        Regex("\\b(sci[- ]?fi|science fiction|cyberpunk|space)\\b") to "sci-fi",
        Regex("\\b(rom[- ]?com|romance|romantic|love story)\\b") to "romance",
        Regex("\\b(action|martial arts|superhero|heist)\\b") to "action",
        Regex("\\b(comedy|comedies|funny|hilarious|sitcom)\\b") to "comedy",
        Regex("\\b(horror|scary|slasher|zombie|ghost)\\b") to "horror",
        Regex("\\b(thriller|thrillers|suspense|mind[- ]?bending|psychological)\\b") to "thriller",
        Regex("\\b(mystery|detective|whodunit)\\b") to "mystery",
        Regex("\\b(crime|gangster|mafia|noir)\\b") to "crime",
        Regex("\\b(drama|dramas|emotional|tearjerker)\\b") to "drama",
        Regex("\\b(fantasy|magic|dragons|medieval)\\b") to "fantasy",
        Regex("\\b(documentary|documentaries|docuseries|docu)\\b") to "documentary",
        Regex("\\b(animation|animated|cartoon)\\b") to "animation",
        Regex("\\b(family|kids|feel[- ]?good|wholesome)\\b") to "family",
        Regex("\\b(adventure|quest|survival)\\b") to "adventure",
        Regex("\\b(war|military|ww2)\\b") to "war",
        Regex("\\b(western|cowboy)\\b") to "western",
        Regex("\\b(history|historical|period)\\b") to "history",
        Regex("\\b(music|musical)\\b") to "music",
    )

    private val LANGUAGE_SYNONYMS: List<Pair<Regex, String>> = listOf(
        Regex("\\b(foreign|international|subtitled|non[- ]?english|world cinema)\\b") to "foreign",
        Regex("\\b(korean|k[- ]?drama|kdrama)\\b") to "ko",
        Regex("\\b(japanese|j[- ]?drama|jdrama)\\b") to "ja",
        Regex("\\b(spanish|latin|mexican)\\b") to "es",
        Regex("\\b(french)\\b") to "fr",
        Regex("\\b(indian|bollywood|hindi)\\b") to "hi",
        Regex("\\b(german)\\b") to "de",
        Regex("\\b(italian)\\b") to "it",
        Regex("\\b(chinese|cantonese|mandarin|hong kong)\\b") to "zh",
        Regex("\\b(english)\\b") to "en",
    )

    fun parseSmartQuery(rawQuery: String): SmartQueryIntent {
        val trimmed = rawQuery.trim()
        var working = trimmed.lowercase()
        val chips = mutableListOf<String>()

        var mediaType = "all"
        var animeOnly = false
        var genreKey: String? = null
        var language: String? = null
        var decade: String? = null
        var minYear: Int? = null
        var maxYear: Int? = null
        var minRating: Double? = null
        var maxRuntimeMin: Int? = null
        var minRuntimeMin: Int? = null
        var sortBy = "popularity.desc"

        if (Regex("\\banime\\b").containsMatchIn(working)) {
            animeOnly = true
            genreKey = "animation"
            language = "ja"
            chips += "Anime"
            working = working.replace(Regex("\\banime\\b"), " ")
        }
        when {
            Regex("\\b(movies?|films?|flicks?)\\b").containsMatchIn(working) -> {
                mediaType = "movie"
                chips += "Movies"
                working = working.replace(Regex("\\b(movies?|films?|flicks?)\\b"), " ")
            }
            Regex("\\b(tv shows?|shows?|series|sitcoms?|miniseries)\\b").containsMatchIn(working) -> {
                mediaType = "series"
                chips += "Series"
                working = working.replace(Regex("\\b(tv shows?|shows?|series|sitcoms?|miniseries)\\b"), " ")
            }
        }
        if (language == null) {
            for ((regex, code) in LANGUAGE_SYNONYMS) {
                if (regex.containsMatchIn(working)) {
                    language = code
                    chips += (LANGUAGE_LABELS[code] ?: code.uppercase())
                    working = working.replace(regex, " ")
                    break
                }
            }
        }
        if (genreKey == null) {
            for ((regex, key) in GENRE_SYNONYMS) {
                if (regex.containsMatchIn(working)) {
                    genreKey = key
                    chips += (GENRE_LABELS[key] ?: key)
                    working = working.replace(regex, " ")
                    break
                }
            }
        }
        val decadeMatch = Regex("\\b(19)?(70|80|90)s\\b|\\b(2000|2010|2020)s\\b").find(working)
        if (decadeMatch != null) {
            val token = decadeMatch.value
            val startYear = when {
                token.endsWith("70s") -> 1970
                token.endsWith("80s") -> 1980
                token.endsWith("90s") -> 1990
                token == "2000s" -> 2000
                token == "2010s" -> 2010
                else -> 2020
            }
            decade = "${startYear}s"
            minYear = startYear
            maxYear = startYear + 9
            chips += decade
            working = working.replace(decadeMatch.value, " ")
        } else if (Regex("\\b(newer|recent|latest|new)\\b").containsMatchIn(working)) {
            minYear = 2022
            decade = "2020s"
            chips += "Newer"
            working = working.replace(Regex("\\b(newer|recent|latest|new)\\b"), " ")
        } else if (Regex("\\b(classic|old|vintage|retro)\\b").containsMatchIn(working)) {
            maxYear = 1999
            decade = "classic"
            chips += "Classic"
            working = working.replace(Regex("\\b(classic|old|vintage|retro)\\b"), " ")
        } else {
            val yearMatch = Regex("\\b(19[5-9]\\d|20[0-2]\\d)\\b").find(working)
            if (yearMatch != null) {
                val yr = yearMatch.value.toIntOrNull()
                if (yr != null) {
                    minYear = yr
                    maxYear = yr
                    chips += "$yr"
                    working = working.replace(yearMatch.value, " ")
                }
            }
        }

        if (Regex("\\b(top rated|best|highest rated|acclaimed|great|masterpiece)\\b").containsMatchIn(working)) {
            minRating = 7.5
            sortBy = "vote_average.desc"
            chips += "Top Rated"
            working = working.replace(Regex("\\b(top rated|best|highest rated|acclaimed|great|masterpiece)\\b"), " ")
        }
        if (Regex("\\b(short|shorter|quick|under 2 hours)\\b").containsMatchIn(working)) {
            maxRuntimeMin = 100
            chips += "Shorter"
            working = working.replace(Regex("\\b(short|shorter|quick|under 2 hours)\\b"), " ")
        } else if (Regex("\\b(long|epic)\\b").containsMatchIn(working)) {
            minRuntimeMin = 140
            chips += "Long"
            working = working.replace(Regex("\\b(long|epic)\\b"), " ")
        }

        val residual = working
            .replace(Regex("\\b(a|an|the|about|with|for|me|find|show|good|really|very|some|like|from|in|of|to|watch)\\b"), " ")
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        val filter = AdvancedDiscoverFilter(
            naturalPrompt = trimmed,
            mediaType = mediaType,
            genreKey = genreKey,
            language = language,
            decade = decade,
            minYear = minYear,
            maxYear = maxYear,
            minRating = minRating,
            maxRuntimeMin = maxRuntimeMin,
            minRuntimeMin = minRuntimeMin,
            animeOnly = animeOnly,
            sortBy = sortBy,
        )

        val isStructured = chips.isNotEmpty() && residual.length <= 2
        return SmartQueryIntent(
            rawQuery = trimmed,
            residualTitleTerms = residual,
            filter = filter,
            isStructuredDiscovery = isStructured,
            detectedChips = chips.distinct(),
        )
    }

    fun buildUnifiedBestMatchRow(
        query: String,
        addonRows: List<CatalogRow>,
        extraSmartRows: List<CatalogRow> = emptyList(),
        maxItems: Int = 24,
    ): CatalogRow? {
        val normalizedQuery = normalizeText(query)
        if (normalizedQuery.isBlank()) return null

        val intent = parseSmartQuery(query)
        val seenKeys = hashSetOf<String>()
        val candidates = mutableListOf<Pair<MetaPreview, Double>>()

        if (intent.isStructuredDiscovery && extraSmartRows.any { it.items.isNotEmpty() }) {
            val pureItems = mutableListOf<MetaPreview>()
            extraSmartRows.forEach { row ->
                row.items.forEach { item ->
                    if (item.name.isBlank() || item.id.startsWith("__placeholder_")) return@forEach
                    val cType = canonicalType(item.apiType)
                    val dedupKey = "$cType:${item.id.lowercase()}"
                    val titleKey = "$cType:${normalizeText(item.name)}:${extractYear(item) ?: 0}"
                    if (seenKeys.add(dedupKey) && seenKeys.add(titleKey)) {
                        pureItems += item
                    }
                }
            }
            if (pureItems.isNotEmpty()) {
                val categoryTitle = intent.detectedChips.joinToString(" · ").ifBlank { "Best Match" }
                return CatalogRow(
                    addonId = "sift_smart_search",
                    addonName = "Sift Smart Search",
                    addonBaseUrl = "",
                    catalogId = "sift_best_match",
                    catalogName = "Best Match · $categoryTitle",
                    type = ContentType.MOVIE,
                    rawType = "movie",
                    items = pureItems.take(maxItems),
                    isLoading = false,
                    hasMore = false,
                )
            }
        }

        fun consider(item: MetaPreview, boost: Double) {
            if (item.name.isBlank() || item.id.startsWith("__placeholder_")) return
            val cType = canonicalType(item.apiType)
            val dedupKey = "$cType:${item.id.lowercase()}"
            val titleKey = "$cType:${normalizeText(item.name)}:${extractYear(item) ?: 0}"
            if (!seenKeys.add(dedupKey) || !seenKeys.add(titleKey)) return
            val score = scoreMatch(item, normalizedQuery) + boost
            candidates += item to score
        }

        extraSmartRows.forEach { row ->
            row.items.forEachIndexed { idx, item ->
                consider(item, boost = 18.0 - (idx * 0.4).coerceAtMost(12.0))
            }
        }
        addonRows.forEach { row ->
            if (row.isLoading && row.items.firstOrNull()?.id?.startsWith("__placeholder_") == true) return@forEach
            row.items.forEachIndexed { idx, item ->
                consider(item, boost = (6.0 - idx * 0.25).coerceAtLeast(0.0))
            }
        }

        if (candidates.isEmpty()) return null
        val ranked = candidates
            .sortedByDescending { it.second }
            .take(maxItems)
            .map { it.first }

        return CatalogRow(
            addonId = "sift_smart_search",
            addonName = "Sift Smart Search",
            addonBaseUrl = "",
            catalogId = "sift_best_match",
            catalogName = "Best Match",
            type = ContentType.MOVIE,
            rawType = "movie",
            items = ranked,
            isLoading = false,
            hasMore = false,
        )
    }

    internal fun scoreMatch(item: MetaPreview, normalizedQuery: String): Double {
        val title = normalizeText(item.name)
        val queryTokens = normalizedQuery.split(' ').filter { it.length >= 2 }
        val titleTokens = title.split(' ').filter { it.isNotBlank() }

        var score = 0.0
        when {
            title == normalizedQuery -> score += 120.0
            title.startsWith("$normalizedQuery ") || title.startsWith("$normalizedQuery:") -> score += 92.0
            title.startsWith(normalizedQuery) -> score += 84.0
            title.contains(" $normalizedQuery ") || title.endsWith(" $normalizedQuery") -> score += 70.0
            title.contains(normalizedQuery) -> score += 55.0
            queryTokens.isNotEmpty() -> {
                val matched = queryTokens.count { qt ->
                    titleTokens.any { tt -> tt == qt || tt.startsWith(qt) }
                }
                score += (matched.toDouble() / queryTokens.size.toDouble()) * 52.0
            }
        }
        if (score >= 55.0) {
            score -= abs(title.length - normalizedQuery.length).coerceAtMost(40) * 0.25
        }
        val rating = (item.imdbRating ?: 0f).toDouble()
        score += rating.coerceIn(0.0, 10.0) * 1.4
        val votes = item.voteCount ?: 0
        if (votes >= 500) score += 6.0 else if (votes >= 100) score += 3.0
        if (!item.poster.isNullOrBlank()) score += 4.0
        return score
    }

    suspend fun fetchSmartRows(query: String): List<CatalogRow> = withContext(Dispatchers.IO) {
        val apiKey = BuildConfig.TMDB_API_KEY
        if (apiKey.isBlank()) return@withContext emptyList()
        val intent = parseSmartQuery(query)
        val rows = mutableListOf<CatalogRow>()

        if (intent.isStructuredDiscovery || intent.detectedChips.size >= 2) {
            val items = discoverWithFilter(intent.filter, apiKey = apiKey, limit = 24)
            if (items.isNotEmpty()) {
                val label = intent.detectedChips.joinToString(" · ").ifBlank { intent.rawQuery }
                rows += CatalogRow(
                    addonId = "sift_smart_discover",
                    addonName = "TMDB Smart Discover",
                    addonBaseUrl = "",
                    catalogId = "sift_smart_discover",
                    catalogName = "Smart Matches ($label)",
                    type = if (intent.filter.mediaType == "series") ContentType.SERIES else ContentType.MOVIE,
                    rawType = if (intent.filter.mediaType == "series") "series" else "movie",
                    items = items,
                )
            }
        }

        val words = intent.rawQuery.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (!intent.isStructuredDiscovery && words.size in 1..4 && intent.rawQuery.length >= 3) {
            val person = searchPersonFilmography(intent.rawQuery, apiKey)
            if (person != null && person.second.isNotEmpty()) {
                rows += CatalogRow(
                    addonId = "sift_smart_person",
                    addonName = "TMDB Credits",
                    addonBaseUrl = "",
                    catalogId = "sift_person_${person.first.lowercase()}",
                    catalogName = "${person.first} — Credits",
                    type = ContentType.MOVIE,
                    rawType = "movie",
                    items = person.second,
                )
            }
        }
        rows
    }

    suspend fun discoverWithFilter(
        rawFilter: AdvancedDiscoverFilter,
        watchedMovieIds: Set<String> = emptySet(),
        watchedSeriesIds: Set<String> = emptySet(),
        apiKey: String = BuildConfig.TMDB_API_KEY,
        limit: Int = 36,
    ): List<MetaPreview> = coroutineScope {
        if (apiKey.isBlank()) return@coroutineScope emptyList()
        val filter = mergeNaturalPrompt(rawFilter)
        val wantMovies = filter.mediaType == "all" || filter.mediaType == "movie"
        val wantSeries = filter.mediaType == "all" || filter.mediaType == "series"

        // TMDB discover has no "exclude language/country" filter, so "foreign" drops English titles
        // after the fetch. Read three pages so enough non-English titles are left.
        val pages = if (filter.language == "foreign") listOf(1, 2, 3) else listOf(1)
        val movieDef = if (wantMovies) async(Dispatchers.IO) {
            pages.map { page -> async(Dispatchers.IO) { fetchTmdbDiscover(false, filter, apiKey, page) } }
                .flatMap { it.await() }
                .distinctBy { "${it.apiType}:${it.id}" }
        } else null
        val tvDef = if (wantSeries) async(Dispatchers.IO) {
            pages.map { page -> async(Dispatchers.IO) { fetchTmdbDiscover(true, filter, apiKey, page) } }
                .flatMap { it.await() }
                .distinctBy { "${it.apiType}:${it.id}" }
        } else null

        (movieDef?.await().orEmpty() + tvDef?.await().orEmpty())
            .distinctBy { "${it.apiType}:${it.id}" }
            .filter { item ->
                if (!filter.hideWatched) true
                else {
                    val isSeries = canonicalType(item.apiType) == "series"
                    if (isSeries) item.id !in watchedSeriesIds else item.id !in watchedMovieIds
                }
            }
            .sortedByDescending { item ->
                if (filter.sortBy == "vote_average.desc") {
                    (item.imdbRating ?: 0f).toDouble() * 100.0 + (item.voteCount ?: 0) * 0.01
                } else {
                    (item.voteCount ?: 0).toDouble() + (item.imdbRating ?: 0f).toDouble() * 10.0
                }
            }
            .take(limit)
    }

    fun filterItemsLocally(
        items: List<MetaPreview>,
        rawFilter: AdvancedDiscoverFilter,
        watchedMovieIds: Set<String> = emptySet(),
        watchedSeriesIds: Set<String> = emptySet(),
    ): List<MetaPreview> {
        val filter = mergeNaturalPrompt(rawFilter)
        return items.filter { item ->
            val isSeries = canonicalType(item.apiType) == "series"
            if (filter.mediaType == "movie" && isSeries) return@filter false
            if (filter.mediaType == "series" && !isSeries) return@filter false
            if (filter.hideWatched) {
                if (isSeries && item.id in watchedSeriesIds) return@filter false
                if (!isSeries && item.id in watchedMovieIds) return@filter false
            }
            filter.genreKey?.let { gk ->
                val wanted = GENRE_LABELS[gk] ?: gk
                if (item.genres.isNotEmpty() && item.genres.none { it.contains(wanted, ignoreCase = true) }) {
                    return@filter false
                }
            }
            val yr = extractYear(item)
            if (filter.minYear != null && yr != null && yr < filter.minYear) return@filter false
            if (filter.maxYear != null && yr != null && yr > filter.maxYear) return@filter false
            val rating = item.imdbRating?.toDouble()
            if (filter.minRating != null && rating != null && rating < filter.minRating) return@filter false
            if (filter.language == "foreign") {
                val lang = item.language?.lowercase()
                if (lang == "en" || lang == "english") return@filter false
            } else if (!filter.language.isNullOrBlank()) {
                val lang = item.language?.lowercase()
                if (lang != null && !lang.startsWith(filter.language.lowercase())) return@filter false
            }
            true
        }
    }

    internal fun mergeNaturalPrompt(raw: AdvancedDiscoverFilter): AdvancedDiscoverFilter {
        if (raw.naturalPrompt.isBlank()) return raw
        val parsed = parseSmartQuery(raw.naturalPrompt).filter
        return raw.copy(
            mediaType = if (raw.mediaType != "all") raw.mediaType else parsed.mediaType,
            genreKey = raw.genreKey ?: parsed.genreKey,
            language = raw.language ?: parsed.language,
            decade = raw.decade ?: parsed.decade,
            minYear = raw.minYear ?: parsed.minYear,
            maxYear = raw.maxYear ?: parsed.maxYear,
            minRating = raw.minRating ?: parsed.minRating,
            maxRuntimeMin = raw.maxRuntimeMin ?: parsed.maxRuntimeMin,
            minRuntimeMin = raw.minRuntimeMin ?: parsed.minRuntimeMin,
            animeOnly = raw.animeOnly || parsed.animeOnly,
            sortBy = if (raw.sortBy != "popularity.desc") raw.sortBy else parsed.sortBy,
        )
    }

    private fun fetchTmdbDiscover(
        isSeries: Boolean,
        filter: AdvancedDiscoverFilter,
        apiKey: String,
        page: Int = 1,
    ): List<MetaPreview> {
        val path = if (isSeries) "discover/tv" else "discover/movie"
        val params = linkedMapOf(
            "api_key" to apiKey,
            "include_adult" to "false",
            "sort_by" to filter.sortBy,
            "page" to page.toString(),
        )
        val genreIds = mutableListOf<Int>()
        if (filter.animeOnly) genreIds += 16
        filter.genreKey?.let { key ->
            val id = if (isSeries) TV_GENRE_IDS[key] else MOVIE_GENRE_IDS[key]
            if (id != null && id !in genreIds) genreIds += id
        }
        if (genreIds.isNotEmpty()) params["with_genres"] = genreIds.joinToString(",")
        when (val lang = filter.language) {
            null, "" -> Unit
            "foreign" -> {
                // Not a documented TMDB filter (it may be ignored); English titles are also
                // dropped after the fetch (excludeEnglish below), which is what guarantees it.
                params["without_original_language"] = "en"
                params["vote_count.gte"] = "50"
            }
            else -> params["with_original_language"] = lang
        }
        val (minY, maxY) = resolveYearBounds(filter)
        if (minY != null) params[if (isSeries) "first_air_date.gte" else "primary_release_date.gte"] = "$minY-01-01"
        if (maxY != null) params[if (isSeries) "first_air_date.lte" else "primary_release_date.lte"] = "$maxY-12-31"
        filter.minRating?.let {
            params["vote_average.gte"] = it.toString()
            params["vote_count.gte"] = "120"
        }
        filter.maxRuntimeMin?.let { params["with_runtime.lte"] = it.toString() }
        filter.minRuntimeMin?.let { params["with_runtime.gte"] = it.toString() }

        val body = httpGet(buildUrl("$TMDB_BASE/$path", params)) ?: return emptyList()
        val arr = runCatching { JSONObject(body).optJSONArray("results") }.getOrNull() ?: return emptyList()
        return parseTmdbArray(arr, defaultSeries = isSeries, excludeEnglish = filter.language == "foreign")
    }

    private fun searchPersonFilmography(query: String, apiKey: String): Pair<String, List<MetaPreview>>? {
        val body = httpGet(
            buildUrl("$TMDB_BASE/search/person", mapOf("api_key" to apiKey, "query" to query, "include_adult" to "false")),
        ) ?: return null
        val results = runCatching { JSONObject(body).optJSONArray("results") }.getOrNull() ?: return null
        val normQuery = normalizeText(query)
        var matchedPerson: JSONObject? = null
        for (i in 0 until results.length()) {
            val obj = results.optJSONObject(i) ?: continue
            val normName = normalizeText(obj.optString("name"))
            if (normName == normQuery || normName.contains(normQuery) || normQuery.contains(normName)) {
                matchedPerson = obj
                break
            }
        }
        val person = matchedPerson ?: return null
        val personId = person.optInt("id", 0)
        val personName = person.optString("name").trim()
        if (personId <= 0 || personName.isBlank()) return null

        val creditsBody = httpGet(buildUrl("$TMDB_BASE/person/$personId/combined_credits", mapOf("api_key" to apiKey)))
        val rawItems = mutableListOf<JSONObject>()
        if (creditsBody != null) {
            runCatching {
                val root = JSONObject(creditsBody)
                val cast = root.optJSONArray("cast")
                if (cast != null) for (i in 0 until cast.length()) cast.optJSONObject(i)?.let(rawItems::add)
                val crew = root.optJSONArray("crew")
                if (crew != null) {
                    for (i in 0 until crew.length()) {
                        val obj = crew.optJSONObject(i) ?: continue
                        val job = obj.optString("job")
                        if (job.equals("Director", true) || job.equals("Creator", true) || job.equals("Writer", true)) {
                            rawItems += obj
                        }
                    }
                }
            }
        } else {
            val knownFor = person.optJSONArray("known_for")
            if (knownFor != null) for (i in 0 until knownFor.length()) knownFor.optJSONObject(i)?.let(rawItems::add)
        }

        val items = rawItems
            .filter {
                val mt = it.optString("media_type")
                mt == "movie" || mt == "tv"
            }
            .sortedByDescending { it.optDouble("popularity", 0.0) + it.optInt("vote_count", 0) * 0.01 }
            .mapNotNull { jsonToMeta(it, isSeries = it.optString("media_type") == "tv") }
            .distinctBy { "${it.apiType}:${it.id}" }
            .take(20)

        return personName to items
    }

    private fun parseTmdbArray(arr: JSONArray, defaultSeries: Boolean, excludeEnglish: Boolean): List<MetaPreview> {
        val out = mutableListOf<MetaPreview>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            if (excludeEnglish && obj.optString("original_language").equals("en", true)) continue
            jsonToMeta(obj, isSeries = defaultSeries)?.let(out::add)
        }
        return out
    }

    private fun jsonToMeta(obj: JSONObject, isSeries: Boolean): MetaPreview? {
        val id = obj.optInt("id", 0)
        val title = (if (isSeries) obj.optString("name").ifBlank { obj.optString("title") } else obj.optString("title").ifBlank { obj.optString("name") }).trim()
        if (id <= 0 || title.isBlank()) return null
        val posterPath = obj.optString("poster_path").takeIf { it.isNotBlank() && it != "null" }
        val backdropPath = obj.optString("backdrop_path").takeIf { it.isNotBlank() && it != "null" }
        val date = (if (isSeries) obj.optString("first_air_date") else obj.optString("release_date")).takeIf { it.isNotBlank() && it != "null" }
        val voteAvg = obj.optDouble("vote_average", 0.0).takeIf { it > 0.0 }?.toFloat()
        val voteCount = obj.optInt("vote_count", 0).takeIf { it > 0 }
        return MetaPreview(
            id = "tmdb:$id",
            type = if (isSeries) ContentType.SERIES else ContentType.MOVIE,
            rawType = if (isSeries) "series" else "movie",
            name = title,
            poster = posterPath?.let { "$TMDB_POSTER_BASE$it" },
            posterShape = PosterShape.POSTER,
            background = backdropPath?.let { "$TMDB_BACKDROP_BASE$it" },
            logo = null,
            description = obj.optString("overview").takeIf { it.isNotBlank() && it != "null" },
            releaseInfo = date?.take(4),
            imdbRating = voteAvg,
            genres = emptyList(),
            language = obj.optString("original_language").takeIf { it.isNotBlank() && it != "null" },
            released = date,
            voteCount = voteCount,
        )
    }

    // ---- Saved Discoveries persistence ----

    fun loadSavedDiscoveries(context: Context): List<AdvancedDiscoverFilter> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_SAVED, null)
            ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { idx ->
                val o = arr.optJSONObject(idx) ?: return@mapNotNull null
                AdvancedDiscoverFilter(
                    label = o.optString("label"),
                    naturalPrompt = o.optString("naturalPrompt"),
                    mediaType = o.optString("mediaType", "all"),
                    genreKey = o.optString("genreKey").ifBlank { null },
                    language = o.optString("language").ifBlank { null },
                    decade = o.optString("decade").ifBlank { null },
                    minRating = if (o.has("minRating")) o.optDouble("minRating") else null,
                    maxRuntimeMin = if (o.has("maxRuntimeMin")) o.optInt("maxRuntimeMin") else null,
                    hideWatched = o.optBoolean("hideWatched", false),
                    animeOnly = o.optBoolean("animeOnly", false),
                    sortBy = o.optString("sortBy", "popularity.desc"),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun saveDiscovery(context: Context, filter: AdvancedDiscoverFilter): List<AdvancedDiscoverFilter> {
        val labeled = if (filter.label.isBlank()) filter.copy(label = filter.defaultDisplayLabel()) else filter
        val updated = (listOf(labeled) + loadSavedDiscoveries(context).filterNot { it.label == labeled.label }).take(10)
        persistSaved(context, updated)
        return updated
    }

    fun removeSavedDiscovery(context: Context, label: String): List<AdvancedDiscoverFilter> {
        val updated = loadSavedDiscoveries(context).filterNot { it.label == label }
        persistSaved(context, updated)
        return updated
    }

    private fun persistSaved(context: Context, list: List<AdvancedDiscoverFilter>) {
        val arr = JSONArray()
        list.forEach { f ->
            arr.put(JSONObject().apply {
                put("label", f.label)
                put("naturalPrompt", f.naturalPrompt)
                put("mediaType", f.mediaType)
                if (f.genreKey != null) put("genreKey", f.genreKey)
                if (f.language != null) put("language", f.language)
                if (f.decade != null) put("decade", f.decade)
                if (f.minRating != null) put("minRating", f.minRating)
                if (f.maxRuntimeMin != null) put("maxRuntimeMin", f.maxRuntimeMin)
                put("hideWatched", f.hideWatched)
                put("animeOnly", f.animeOnly)
                put("sortBy", f.sortBy)
            })
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SAVED, arr.toString())
            .apply()
    }

    private fun resolveYearBounds(filter: AdvancedDiscoverFilter): Pair<Int?, Int?> {
        if (filter.minYear != null || filter.maxYear != null) return filter.minYear to filter.maxYear
        return when (filter.decade) {
            "2020s" -> 2020 to 2029
            "2010s" -> 2010 to 2019
            "2000s" -> 2000 to 2009
            "1990s" -> 1990 to 1999
            "1980s" -> 1980 to 1989
            "classic" -> null to 1999
            else -> null to null
        }
    }

    private fun canonicalType(type: String): String =
        if (type.equals("tv", true) || type.equals("series", true)) "series" else "movie"

    private fun normalizeText(text: String): String =
        text.lowercase().replace(Regex("[^\\p{L}\\p{N}\\s]"), " ").replace(Regex("\\s+"), " ").trim()

    private fun extractYear(item: MetaPreview): Int? {
        val src = item.released ?: item.releaseInfo ?: return null
        return Regex("(19\\d{2}|20\\d{2})").find(src)?.value?.toIntOrNull()
    }

    private fun buildUrl(base: String, params: Map<String, String>): String =
        base + "?" + params.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }

    private fun httpGet(url: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5_000
                readTimeout = 7_000
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else null
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}
