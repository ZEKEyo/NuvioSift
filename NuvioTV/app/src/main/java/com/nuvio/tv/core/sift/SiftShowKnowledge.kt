package com.nuvio.tv.core.sift

import android.content.Context
import com.nuvio.tv.ui.screens.player.dubtitle.AutoDubtitle
import com.nuvio.tv.ui.screens.player.dubtitle.DubtitleScorer
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Per-show anime context & self-improving dubtitle learner (100% free, zero API keys).
 * Mirrors NuvioMobile-Sift's SiftShowKnowledge for 100% TV/iOS parity.
 */
object SiftShowKnowledge {
    private const val ANILIST_ENDPOINT = "https://graphql.anilist.co"
    private const val PREFS = "sift_show_knowledge_v1"
    private const val KEY_BLOB = "blob"
    private const val MAX_SHOWS = 40
    private const val MAX_CAST_PER_SHOW = 60
    private const val MAX_CORRECTIONS_PER_SHOW = 120

    private data class ShowEntry(
        val cast: List<String> = emptyList(),
        val corrections: Map<String, String> = emptyMap(),
        val lastAccuracyPct: Int = -1,
    )

    private val lock = Any()
    private var loaded = false
    private val shows = LinkedHashMap<String, ShowEntry>()
    private val attemptedAnilist = HashSet<String>()

    private fun ensureLoadedLocked(context: Context) {
        if (loaded) return
        loaded = true
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_BLOB, null) ?: return
        runCatching {
            val root = JSONObject(raw)
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val obj = root.optJSONObject(k) ?: continue
                val castArr = obj.optJSONArray("cast")
                val cast = ArrayList<String>()
                if (castArr != null) {
                    for (i in 0 until castArr.length()) {
                        castArr.optString(i)?.takeIf { it.isNotBlank() }?.let(cast::add)
                    }
                }
                val corrObj = obj.optJSONObject("corrections")
                val corr = LinkedHashMap<String, String>()
                if (corrObj != null) {
                    val ck = corrObj.keys()
                    while (ck.hasNext()) {
                        val mk = ck.next()
                        corrObj.optString(mk)?.takeIf { it.isNotBlank() }?.let { corr[mk] = it }
                    }
                }
                shows[k] = ShowEntry(cast, corr, obj.optInt("acc", -1))
            }
        }
    }

    private fun saveLocked(context: Context) {
        while (shows.size > MAX_SHOWS) {
            val oldest = shows.keys.firstOrNull() ?: break
            shows.remove(oldest)
        }
        val root = JSONObject()
        for ((k, v) in shows) {
            val obj = JSONObject()
            obj.put("cast", JSONArray(v.cast))
            val corr = JSONObject()
            for ((ck, cv) in v.corrections) corr.put(ck, cv)
            obj.put("corrections", corr)
            obj.put("acc", v.lastAccuracyPct)
            root.put(k, obj)
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_BLOB, root.toString())
            .apply()
    }

    fun storageStats(context: Context): Triple<Int, Int, Long> = synchronized(lock) {
        ensureLoadedLocked(context)
        val rawLen = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_BLOB, null)?.length?.toLong() ?: 0L
        val entries = shows.values.sumOf { it.cast.size + it.corrections.size }
        Triple(shows.size, entries, rawLen)
    }

    fun clearAll(context: Context) {
        synchronized(lock) {
            shows.clear()
            attemptedAnilist.clear()
            loaded = true
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        }
        AutoDubtitle.setLearnedCorrections(emptyMap())
        SiftDiagnostics.record("Knowledge", "cleared cached cast glossaries & learned corrections")
    }

    fun prepareForShow(
        context: Context,
        scope: CoroutineScope,
        showKey: String?,
        showTitle: String?,
        isAnime: Boolean,
    ) {
        val key = showKey?.trim()?.takeIf { it.isNotBlank() } ?: return
        val appCtx = context.applicationContext
        var needFetch = false
        var cachedEntry: ShowEntry? = null
        synchronized(lock) {
            ensureLoadedLocked(appCtx)
            cachedEntry = shows[key]
            if (isAnime && !showTitle.isNullOrBlank() && cachedEntry?.cast.isNullOrEmpty() && key !in attemptedAnilist) {
                attemptedAnilist.add(key)
                needFetch = true
            }
        }
        cachedEntry?.let { entry ->
            if (entry.cast.isNotEmpty()) AutoDubtitle.setShowGlossary(entry.cast)
            if (entry.corrections.isNotEmpty()) AutoDubtitle.setLearnedCorrections(entry.corrections)
        }
        if (!isAnime && !showTitle.isNullOrBlank()) {
            val titleTerms = extractTitleGlossaryTerms(showTitle)
            if (titleTerms.isNotEmpty()) {
                val merged = ((cachedEntry?.cast ?: emptyList()) + titleTerms).distinct()
                AutoDubtitle.setShowGlossary(merged)
            }
        }
        if (needFetch && !showTitle.isNullOrBlank()) {
            scope.launch(Dispatchers.IO) {
                val names = fetchAniListCast(showTitle)
                if (names.isNotEmpty()) {
                    synchronized(lock) {
                        ensureLoadedLocked(appCtx)
                        val prev = shows[key] ?: ShowEntry()
                        val merged = (prev.cast + names).distinct().take(MAX_CAST_PER_SHOW)
                        shows[key] = prev.copy(cast = merged)
                        saveLocked(appCtx)
                    }
                    AutoDubtitle.setShowGlossary(names)
                    SiftDiagnostics.record(
                        "Knowledge",
                        "AniList cast loaded for \"$showTitle\": ${names.size} names (${names.take(6).joinToString(", ")})",
                    )
                }
            }
        }
    }

    fun learnFromHighMatch(
        context: Context,
        showKey: String?,
        heardWords: List<DubtitleScorer.Word>,
        dubWords: List<DubtitleScorer.Word>,
        offsetMs: Long,
        matchPercent: Int,
    ): Int {
        if (matchPercent < 90 || heardWords.size < 14 || dubWords.size < 20) return 0
        val key = showKey?.trim()?.takeIf { it.isNotBlank() } ?: return 0
        val appCtx = context.applicationContext

        val heardSorted = heardWords.sortedBy { it.ms }
        val dubSorted = dubWords.map { it.ms + offsetMs to it.text }.sortedBy { it.first }
        var matchedCount = 0
        val learnedPairs = LinkedHashMap<String, String>()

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
                if (heard.length >= 3 && truth.length >= 3 && heard != truth) {
                    learnedPairs[heard] = truth.replaceFirstChar { it.uppercaseChar() }
                }
            }
        }

        val accuracyPct = (matchedCount * 100) / heardSorted.size.coerceAtLeast(1)
        val updatedCorrections: Map<String, String> = synchronized(lock) {
            ensureLoadedLocked(appCtx)
            val prev = shows[key] ?: ShowEntry()
            val merged = LinkedHashMap(prev.corrections)
            for ((k, v) in learnedPairs) {
                if (merged.size < MAX_CORRECTIONS_PER_SHOW) merged[k] = v
            }
            shows[key] = prev.copy(corrections = merged, lastAccuracyPct = accuracyPct)
            saveLocked(appCtx)
            merged
        }
        if (updatedCorrections.isNotEmpty()) {
            AutoDubtitle.setLearnedCorrections(updatedCorrections)
        }
        SiftDiagnostics.record(
            "Learner",
            "benchmarked $key against ${matchPercent}% dubtitle: wordAcc=${accuracyPct}%, learned=${learnedPairs.size} new (total=${updatedCorrections.size})",
        )
        return learnedPairs.size
    }

    private fun fetchAniListCast(rawTitle: String): List<String> {
        val cleanTitle = rawTitle.replace(Regex("\\s*\\(\\d{4}\\)\\s*$"), "").trim()
        if (cleanTitle.length < 2) return emptyList()
        val query = "query (\$search: String) { Media(search: \$search, type: ANIME) { characters(sort: [ROLE, FAVOURITES_DESC], perPage: 35) { nodes { name { full first last } } } } }"
        val payload = JSONObject()
            .put("query", query)
            .put("variables", JSONObject().put("search", cleanTitle))
            .toString()
        val body = runCatching {
            val conn = (URL(ANILIST_ENDPOINT).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 5_000
                readTimeout = 8_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            try {
                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                if (conn.responseCode !in 200..299) return emptyList()
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                conn.disconnect()
            }
        }.getOrNull() ?: return emptyList()

        return runCatching {
            val nodes = JSONObject(body)
                .optJSONObject("data")
                ?.optJSONObject("Media")
                ?.optJSONObject("characters")
                ?.optJSONArray("nodes") ?: return emptyList()
            val out = LinkedHashSet<String>()
            for (i in 0 until nodes.length()) {
                val name = nodes.optJSONObject(i)?.optJSONObject("name") ?: continue
                val first = name.optString("first", "").trim()
                val last = name.optString("last", "").trim()
                val full = name.optString("full", "").trim()
                if (first.length >= 3 && first != "null") out.add(first)
                if (last.length >= 3 && last != "null") out.add(last)
                if (full.length >= 3 && full != "null" && !full.contains(' ')) out.add(full)
            }
            out.toList()
        }.getOrDefault(emptyList())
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
            if (lower in TITLE_COMMON_WORDS) continue
            out.add(token)
        }
        return out.take(12).toList()
    }

    private val TITLE_COMMON_WORDS = setOf(
        "this", "that", "they", "them", "their", "there", "these", "those", "what", "when", "where",
        "which", "while", "will", "would", "could", "should", "have", "been", "were", "your", "about",
        "just", "more", "only", "some", "such", "than", "then", "very", "also", "back", "even", "here",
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
