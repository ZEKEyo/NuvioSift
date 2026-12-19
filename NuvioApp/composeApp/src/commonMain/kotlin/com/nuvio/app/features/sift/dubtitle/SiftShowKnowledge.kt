package com.nuvio.app.features.sift.dubtitle

import com.nuvio.app.core.network.createApiHttpClient
import com.nuvio.app.features.sift.SiftDiagnostics
import com.nuvio.app.features.sift.SiftPreferencesRepository
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlin.math.abs
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Per-show anime context & self-improving dubtitle learner (100% free, zero API keys):
 *
 * 1. **AniList Cast Glossary:** One lightweight GraphQL query per show (`graphql.anilist.co`)
 *    fetches the main character names & aliases and caches them locally so AI Auto-Dubtitle
 *    spells names like Killua, Gon, Netero, Hisoka accurately even with zero subtitles.
 * 2. **90–100% Dubtitle Self-Learner:** Whenever Sift locks onto a 90–100% matching dubtitle,
 *    aligns heard ASR words against the real dubtitle to mine recurring `(misheard -> trueWord)`
 *    corrections for that show (e.g. "kelua" -> "Killua", "natural" -> "Netero") and logs a
 *    real Word Accuracy % benchmark in Diagnostics.
 */
internal object SiftShowKnowledge {
    private const val ANILIST_ENDPOINT = "https://graphql.anilist.co"
    private const val STORE_KEY = "sift_show_knowledge_v1"
    private const val MAX_SHOWS = 40
    private const val MAX_CAST_PER_SHOW = 60
    private const val MAX_CORRECTIONS_PER_SHOW = 120

    @Serializable
    private data class ShowEntry(
        val cast: List<String> = emptyList(),
        val corrections: Map<String, String> = emptyMap(),
        val lastAccuracyPct: Int = -1,
    )

    @Serializable
    private data class StoreBlob(
        val shows: Map<String, ShowEntry> = emptyMap(),
    )

    private val lock = SynchronizedObject()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val http by lazy { createApiHttpClient() }
    private var loaded = false
    private val shows = LinkedHashMap<String, ShowEntry>()
    private val attemptedAnilist = HashSet<String>()

    private fun ensureLoadedLocked() {
        if (loaded) return
        loaded = true
        val raw = SiftPreferencesRepository.readString(STORE_KEY) ?: return
        runCatching {
            val parsed = json.decodeFromString<StoreBlob>(raw)
            shows.clear()
            shows.putAll(parsed.shows)
        }
    }

    private fun saveLocked() {
        while (shows.size > MAX_SHOWS) {
            val oldest = shows.keys.firstOrNull() ?: break
            shows.remove(oldest)
        }
        val encoded = runCatching { json.encodeToString(StoreBlob(LinkedHashMap(shows))) }.getOrNull() ?: return
        SiftPreferencesRepository.writeString(STORE_KEY, encoded)
    }

    /** Returns `(showCount, totalEntries, approxBytes)` for the Sift Storage & Cache screen. */
    fun storageStats(): Triple<Int, Int, Long> = synchronized(lock) {
        ensureLoadedLocked()
        val rawLen = SiftPreferencesRepository.readString(STORE_KEY)?.length?.toLong() ?: 0L
        val entries = shows.values.sumOf { it.cast.size + it.corrections.size }
        Triple(shows.size, entries, rawLen)
    }

    /** Clears all cached AniList cast glossaries & learned dubtitle corrections. */
    fun clearAll() {
        synchronized(lock) {
            shows.clear()
            attemptedAnilist.clear()
            loaded = true
            SiftPreferencesRepository.writeString(STORE_KEY, "")
        }
        AutoDubtitle.setLearnedCorrections(emptyMap())
        SiftDiagnostics.record("Knowledge", "cleared cached cast glossaries & learned corrections")
    }

    /** Applies any cached cast glossary + learned corrections for [showKey], and fetches AniList cast if anime. */
    fun prepareForShow(
        scope: CoroutineScope,
        showKey: String?,
        showTitle: String?,
        isAnime: Boolean,
    ) {
        val key = showKey?.trim()?.takeIf { it.isNotBlank() } ?: return
        var needFetch = false
        var cachedEntry: ShowEntry? = null
        synchronized(lock) {
            ensureLoadedLocked()
            cachedEntry = shows[key]
            if (cachedEntry?.cast.isNullOrEmpty() && key !in attemptedAnilist) {
                if (isAnime && !showTitle.isNullOrBlank()) {
                    attemptedAnilist.add(key)
                    needFetch = true
                } else if (!isAnime && key.startsWith("tt")) {
                    attemptedAnilist.add(key)
                    needFetch = true
                }
            }
        }
        cachedEntry?.let { entry ->
            if (entry.cast.isNotEmpty()) AutoDubtitle.setShowGlossary(entry.cast)
            if (entry.corrections.isNotEmpty()) AutoDubtitle.setLearnedCorrections(entry.corrections)
            if (entry.cast.isNotEmpty() || entry.corrections.isNotEmpty()) {
                SiftDiagnostics.record(
                    "Knowledge",
                    "loaded $key: ${entry.cast.size} cast names, ${entry.corrections.size} learned fixes",
                )
            }
        }
        if (!isAnime && !showTitle.isNullOrBlank()) {
            val titleTerms = extractTitleGlossaryTerms(showTitle)
            if (titleTerms.isNotEmpty()) {
                val merged = ((cachedEntry?.cast ?: emptyList()) + titleTerms).distinct()
                AutoDubtitle.setShowGlossary(merged)
            }
        }
        if (needFetch) {
            scope.launch(Dispatchers.Default) {
                val names = if (isAnime && !showTitle.isNullOrBlank()) {
                    fetchAniListCast(showTitle)
                } else if (!isAnime && key.startsWith("tt")) {
                    fetchCinemetaGlossary(key, showTitle)
                } else {
                    emptyList()
                }
                if (names.isNotEmpty()) {
                    synchronized(lock) {
                        ensureLoadedLocked()
                        val prev = shows[key] ?: ShowEntry()
                        val mergedCast = (prev.cast + names).distinct().take(MAX_CAST_PER_SHOW)
                        shows[key] = prev.copy(cast = mergedCast)
                        saveLocked()
                    }
                    AutoDubtitle.setShowGlossary(names)
                    SiftDiagnostics.record(
                        "Knowledge",
                        "Glossary loaded for \"${showTitle ?: key}\": ${names.size} terms (${names.take(6).joinToString(", ")})",
                    )
                }
            }
        }
    }

    /**
     * Learns `(misheard -> trueWord)` ASR corrections and computes a real Word Accuracy % benchmark
     * whenever Sift locks onto a 90–100% matching dubtitle!
     */
    fun learnFromHighMatch(
        showKey: String?,
        heardWords: List<DubtitleScorer.Word>,
        dubWords: List<DubtitleScorer.Word>,
        offsetMs: Long,
        matchPercent: Int,
    ): Int {
        if (matchPercent < 90 || heardWords.size < 14 || dubWords.size < 20) return 0
        val key = showKey?.trim()?.takeIf { it.isNotBlank() } ?: return 0

        val heardSorted = heardWords.sortedBy { it.ms }
        val dubSorted = dubWords.map { it.ms + offsetMs to it.text }.sortedBy { it.first }
        var matchedCount = 0
        val learnedPairs = LinkedHashMap<String, String>()

        // Walk heard words; when word i-1 and i+1 align with dub words j-1 and j+1 (within 1.5s),
        // any single differing word in between is a high-confidence ASR substitution!
        fun findDubIndexNear(ms: Long, text: String): Int {
            var lo = 0
            var hi = dubSorted.size - 1
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (dubSorted[mid].first < ms - 1_500L) lo = mid + 1 else hi = mid
            }
            var bestIdx = -1
            var bestDiff = Long.MAX_VALUE
            var idx = lo
            while (idx < dubSorted.size && dubSorted[idx].first <= ms + 1_500L) {
                if (dubSorted[idx].second == text) {
                    val d = abs(dubSorted[idx].first - ms)
                    if (d < bestDiff) {
                        bestDiff = d
                        bestIdx = idx
                    }
                }
                idx++
            }
            return bestIdx
        }

        val alignedDubIdx = IntArray(heardSorted.size) { -1 }
        for (i in heardSorted.indices) {
            val idx = findDubIndexNear(heardSorted[i].ms, heardSorted[i].text)
            alignedDubIdx[i] = idx
            if (idx >= 0) matchedCount++
        }

        for (i in 1 until heardSorted.lastIndex) {
            if (alignedDubIdx[i] >= 0) continue
            val prevDub = alignedDubIdx[i - 1]
            val nextDub = alignedDubIdx[i + 1]
            if (prevDub >= 0 && nextDub == prevDub + 2) {
                val heard = heardSorted[i].text
                val truth = dubSorted[prevDub + 1].second
                if (
                    heard.length >= 3 &&
                    truth.length >= 3 &&
                    heard != truth &&
                    heard !in DubtitleScorer.STOP &&
                    truth !in DubtitleScorer.STOP
                ) {
                    val formattedTruth = truth.replaceFirstChar { it.uppercaseChar() }
                    learnedPairs[heard] = formattedTruth
                }
            }
        }

        val accuracyPct = (matchedCount * 100) / heardSorted.size.coerceAtLeast(1)
        val updatedCorrections: Map<String, String> = synchronized(lock) {
            ensureLoadedLocked()
            val prev = shows[key] ?: ShowEntry()
            val merged = LinkedHashMap(prev.corrections)
            for ((k, v) in learnedPairs) {
                if (merged.size < MAX_CORRECTIONS_PER_SHOW) merged[k] = v
            }
            shows[key] = prev.copy(corrections = merged, lastAccuracyPct = accuracyPct)
            saveLocked()
            merged
        }
        if (updatedCorrections.isNotEmpty()) {
            AutoDubtitle.setLearnedCorrections(updatedCorrections)
        }
        val samplePairs = learnedPairs.entries.take(4).joinToString(", ") { "${it.key}→${it.value}" }
        SiftDiagnostics.record(
            "Learner",
            "benchmarked $key against ${matchPercent}% dubtitle: wordAcc=${accuracyPct}%, learned=${learnedPairs.size} new (total=${updatedCorrections.size})${if (samplePairs.isNotEmpty()) " [$samplePairs]" else ""}",
        )
        return learnedPairs.size
    }

    private suspend fun fetchAniListCast(rawTitle: String): List<String> {
        val cleanTitle = rawTitle.replace(Regex("\\s*\\(\\d{4}\\)\\s*$"), "").trim()
        if (cleanTitle.length < 2) return emptyList()
        val query = """
            query (${'$'}search: String) {
              Media(search: ${'$'}search, type: ANIME) {
                characters(sort: [ROLE, FAVOURITES_DESC], perPage: 35) {
                  nodes { name { full first last } }
                }
              }
            }
        """.trimIndent()
        val payload = """{"query":${json.encodeToString(query)},"variables":{"search":${json.encodeToString(cleanTitle)}}}"""
        val body = runCatching {
            http.post(ANILIST_ENDPOINT) {
                contentType(ContentType.Application.Json)
                setBody(payload)
            }.bodyAsText()
        }.getOrNull() ?: return emptyList()

        return runCatching {
            val root = json.parseToJsonElement(body).jsonObject
            val nodes = root["data"]?.jsonObject
                ?.get("Media")?.jsonObject
                ?.get("characters")?.jsonObject
                ?.get("nodes")?.jsonArray ?: return emptyList()
            val out = LinkedHashSet<String>()
            for (el in nodes) {
                val nameObj: JsonObject = el.jsonObject["name"]?.jsonObject ?: continue
                val first = nameObj["first"]?.jsonPrimitive?.content?.trim().orEmpty()
                val last = nameObj["last"]?.jsonPrimitive?.content?.trim().orEmpty()
                val full = nameObj["full"]?.jsonPrimitive?.content?.trim().orEmpty()
                if (first.length >= 3 && first != "null") out.add(first)
                if (last.length >= 3 && last != "null") out.add(last)
                if (full.length >= 3 && full != "null" && !full.contains(' ')) out.add(full)
            }
            out.toList()
        }.getOrDefault(emptyList())
    }

    /**
     * Zero-key Cinemeta proper-noun & cast glossary for non-anime Movies & TV shows so Parakeet Pro
     * hotwords accurately spell character/place/company names (e.g., Belfort, Stratton, Oakmont).
     */
    private suspend fun fetchCinemetaGlossary(imdbId: String, showTitle: String?): List<String> {
        val cleanId = imdbId.substringBefore(':').trim()
        if (!cleanId.startsWith("tt")) return emptyList()
        val urls = listOf(
            "https://v3-cinemeta.strem.io/meta/movie/$cleanId.json",
            "https://v3-cinemeta.strem.io/meta/series/$cleanId.json",
        )
        for (url in urls) {
            val body = runCatching { http.get(url).bodyAsText() }.getOrNull() ?: continue
            val meta = runCatching {
                json.parseToJsonElement(body).jsonObject["meta"]?.jsonObject
            }.getOrNull() ?: continue
            val out = LinkedHashSet<String>()
            showTitle?.let { out.addAll(extractTitleGlossaryTerms(it)) }
            meta["description"]?.jsonPrimitive?.content?.let { desc ->
                val regex = Regex("""(?<!^)(?<!\. )([A-Z][a-z]{2,18}(?: [A-Z][a-z]{2,18})?)""")
                regex.findAll(desc).forEach { m ->
                    val term = m.groupValues[1].trim()
                    if (term.length in 3..26 && term.lowercase() !in TITLE_COMMON_WORDS) {
                        out.add(term)
                    }
                }
            }
            meta["cast"]?.jsonArray?.take(10)?.forEach { el ->
                val name = runCatching { el.jsonPrimitive.content.trim() }.getOrNull().orEmpty()
                if (name.length in 3..28) out.add(name)
            }
            if (out.isNotEmpty()) return out.take(36)
        }
        return emptyList()
    }

    /** Extracts distinctive proper-noun-like terms from a non-anime movie/TV title for Parakeet hotwords. */
    internal fun extractTitleGlossaryTerms(showTitle: String): List<String> {
        val cleaned = showTitle
            .replace(Regex("\\(\\d{4}\\)"), " ")
            .replace(Regex("[^\\p{L}'\\-\\s]"), " ")
        val out = LinkedHashSet<String>()
        for (raw in cleaned.split(Regex("\\s+"))) {
            val token = raw.trim('\'', '-')
            if (token.length < 4) continue
            if (!token[0].isUpperCase()) continue
            val lower = token.lowercase()
            if (lower in DubtitleScorer.STOP || lower in TITLE_COMMON_WORDS) continue
            out.add(token)
        }
        return out.take(12).toList()
    }

    private val TITLE_COMMON_WORDS = setOf(
        "part", "season", "episode", "movie", "film", "series", "show", "volume", "chapter",
        "story", "tales", "chronicles", "legend", "legends", "world", "earth", "city", "town",
        "house", "home", "room", "night", "day", "days", "year", "years", "time", "life", "love",
        "dead", "death", "blood", "fire", "dark", "light", "black", "white", "blue", "red", "green",
        "gold", "silver", "last", "first", "final", "next", "new", "old", "young", "little", "big",
        "great", "good", "bad", "true", "real", "secret", "lost", "found", "rise", "fall", "return",
        "revenge", "war", "wars", "battle", "game", "games", "king", "queen", "prince", "princess",
        "man", "men", "woman", "women", "girl", "girls", "boy", "boys", "family", "friends", "brothers",
        "sisters", "father", "mother", "son", "daughter", "doctor", "agent", "captain", "master",
        "super", "ultra", "mega", "beyond", "inside", "outside", "under", "over", "into", "from",
        "with", "without", "after", "before", "forever", "never", "always", "everything", "nothing",
    )
}
