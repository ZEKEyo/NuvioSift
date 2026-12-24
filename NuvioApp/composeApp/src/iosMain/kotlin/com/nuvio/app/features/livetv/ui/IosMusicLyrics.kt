package com.nuvio.app.features.livetv.ui

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.URLBuilder
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.async
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.abs
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_retry
import nuvio.composeapp.generated.resources.touch_music_ui_lyrics
import nuvio.composeapp.generated.resources.touch_music_ui_lyrics_aren_t_time_synced_for_this_track
import nuvio.composeapp.generated.resources.touch_music_ui_no_results
import org.jetbrains.compose.resources.stringResource

internal data class IosLyricWord(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val syllables: List<IosLyricSyllable> = emptyList(),
)

internal data class IosLyricSyllable(
    val startMs: Long,
    val endMs: Long,
    val startChar: Int,
    val endChar: Int,
)

internal enum class IosLyricAlignment { Start, End }

internal data class IosLyricLine(
    val timeMs: Long?,
    val text: String,
    val words: List<IosLyricWord> = emptyList(),
    val endMs: Long? = null,
    val background: IosLyricLine? = null,
    val alignment: IosLyricAlignment = IosLyricAlignment.Start,
)

internal data class IosLyrics(val source: String, val lines: List<IosLyricLine>)

/** iOS counterpart of Android's ordered, concurrent Music lyrics providers. */
internal object IosMusicLyricsRepository {
    private const val MAX_RESPONSE_CHARS = 512 * 1024
    private const val PROVIDER_TIMEOUT_MS = 5_000L
    private const val YOUTUBE_TIMEOUT_MS = 4_000L

    private val client by lazy {
        HttpClient(Darwin) {
            expectSuccess = false
            followRedirects = true
            install(HttpTimeout) {
                requestTimeoutMillis = PROVIDER_TIMEOUT_MS
                connectTimeoutMillis = PROVIDER_TIMEOUT_MS
                socketTimeoutMillis = PROVIDER_TIMEOUT_MS
            }
        }
    }
    private val cache = mutableMapOf<String, IosLyrics>()

    suspend fun lyrics(track: IosMusicTrack, youtubeMusic: IosYouTubeMusicApi): IosLyrics? {
        val key = listOf(track.id, track.title, track.artist, track.albumName.orEmpty(), track.duration).joinToString("|")
        cache[key]?.let { return it }

        val title = lyricsSearchTitle(track.title)
        val artist = track.artist.removeSuffix(" - Topic").trim().ifBlank { track.artist.trim() }
        val durationMs = musicDurationMs(track.duration)
        val album = track.albumName?.takeIf(String::isNotBlank)
        val videoId = track.uri.removePrefix("youtube:").takeIf {
            track.uri.startsWith("youtube:") && YOUTUBE_ID.matches(it)
        }

        return coroutineScope {
            val bini = async {
                withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
                    provider { biniLyrics(title, artist, durationMs, album) }
                }
            }
            val better = async {
                withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
                    provider { betterLyrics(title, artist, durationMs, album) }
                }
            }
            val lrclib = async {
                withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
                    provider { lrclibLyrics(title, artist, durationMs) }
                }
            }
            val catalogue = async {
                if (videoId == null) null else withTimeoutOrNull(YOUTUBE_TIMEOUT_MS) {
                    provider { youtubeMusic.lyrics(videoId) }
                }
            }
            val captions = async {
                if (videoId == null) null else withTimeoutOrNull(YOUTUBE_TIMEOUT_MS) {
                    provider { youtubeMusic.transcript(videoId) }
                }
            }

            val biniLines = bini.await()
            if (biniLines?.any { it.words.isNotEmpty() } == true) {
                return@coroutineScope found("Apple Music · BiniLyrics", biniLines, key)
            }
            val betterLines = better.await()
            if (betterLines?.any { it.words.isNotEmpty() } == true) {
                return@coroutineScope found("BetterLyrics", betterLines, key)
            }
            found("Apple Music · BiniLyrics", biniLines.orEmpty(), key)?.let { return@coroutineScope it }
            found("BetterLyrics", betterLines.orEmpty(), key)?.let { return@coroutineScope it }
            found("LRCLIB", lrclib.await().orEmpty(), key)?.let { return@coroutineScope it }
            found("Captions", captions.await().orEmpty(), key)?.let { return@coroutineScope it }
            found("Music catalogue", catalogue.await().orEmpty(), key)
        }
    }

    private fun found(source: String, lines: List<IosLyricLine>, key: String): IosLyrics? {
        val useful = lines.filter { it.text.isNotBlank() }.takeIf { it.isNotEmpty() } ?: return null
        return IosLyrics(source, useful).also { cache[key] = it }
    }

    private suspend fun <T> provider(block: suspend () -> T): T? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private suspend fun biniLyrics(title: String, artist: String, durationMs: Long, album: String?): List<IosLyricLine>? {
        if (title.isBlank() || artist.isBlank()) return null
        val searchUrl = URLBuilder("https://lyrics-api.binimum.org/").apply {
            parameters.append("track", title)
            parameters.append("artist", artist)
            album?.let { parameters.append("album", it) }
            if (durationMs > 0L) parameters.append("duration", (durationMs / 1_000L).toString())
        }.buildString()
        val search = get(searchUrl) ?: return null
        val root = runCatching { Json.parseToJsonElement(search) as? JsonObject }.getOrNull() ?: return null
        val hits = (root["results"] as? JsonArray).orEmpty()
        val url = hits.firstNotNullOfOrNull { (it as? JsonObject)?.string("lyricsUrl")?.takeIf(String::isNotBlank) }
            ?: hits.firstNotNullOfOrNull { (it as? JsonObject)?.string("lyrics_url")?.takeIf(String::isNotBlank) }
            ?: return null
        val safeUrl = lyricsDocumentUrl(url) ?: return null
        return get(safeUrl)?.let(::parseProviderLyrics)
    }

    private suspend fun betterLyrics(title: String, artist: String, durationMs: Long, album: String?): List<IosLyricLine>? {
        if (title.isBlank() || artist.isBlank()) return null
        val url = URLBuilder("https://lyrics-api.boidu.dev/getLyrics").apply {
            parameters.append("s", title)
            parameters.append("a", artist)
            album?.let { parameters.append("al", it) }
            if (durationMs > 0L) parameters.append("d", (durationMs / 1_000L).toString())
        }.buildString()
        return get(url)?.let(::parseProviderLyrics)
    }

    private suspend fun lrclibLyrics(title: String, artist: String, durationMs: Long): List<IosLyricLine>? {
        if (title.isBlank()) return null
        val queryTitle = lrclibTitle(title)
        val seconds = (durationMs / 1_000L).toInt()
        val exactUrl = URLBuilder("https://lrclib.net/api/get").apply {
            parameters.append("track_name", queryTitle)
            if (artist.isNotBlank()) parameters.append("artist_name", artist)
            if (seconds > 0) parameters.append("duration", seconds.toString())
        }.buildString()
        val exactResponse = response(exactUrl)
        val exactSynced = if (exactResponse?.first == 200) {
            runCatching { (Json.parseToJsonElement(exactResponse.second) as? JsonObject)?.string("syncedLyrics") }.getOrNull()
        } else null
        exactSynced?.takeIf(String::isNotBlank)?.let(::parseLrc)?.takeIf { it.isNotEmpty() }?.let { return it }

        val searchUrl = URLBuilder("https://lrclib.net/api/search").apply {
            parameters.append("track_name", queryTitle)
            if (artist.isNotBlank()) parameters.append("artist_name", artist)
        }.buildString()
        val search = get(searchUrl) ?: return null
        val rows = runCatching { Json.parseToJsonElement(search) as? JsonArray }.getOrNull().orEmpty()
        val best = rows.mapNotNull { it as? JsonObject }
            .filter { it.string("syncedLyrics").isNotBlank() }
            .minByOrNull { row -> abs((row.number("duration") ?: 0.0) - seconds.toDouble()) }
        return best?.string("syncedLyrics")?.let(::parseLrc)
    }

    private suspend fun get(url: String): String? = response(url)?.let { (status, body) ->
        body.takeIf { status in 200..299 }
    }

    private suspend fun response(url: String): Pair<Int, String>? = try {
        val response = client.get(url) { header("User-Agent", "NuvioPlusIPTV-iOS/1.0 (Music lyrics)") }
        val body = response.bodyAsText()
        require(body.length <= MAX_RESPONSE_CHARS) { "Lyrics response was too large." }
        response.status.value to body
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private fun lyricsDocumentUrl(value: String): String? = runCatching {
        val url = URLBuilder(value)
        url.takeIf {
            it.protocol.name == "https" && it.host.isNotBlank() && it.user.isNullOrBlank() && it.password.isNullOrBlank()
        }?.buildString()
    }.getOrNull()

    private fun parseProviderLyrics(raw: String): List<IosLyricLine>? {
        val content = extractProviderText(raw)?.let(::unescapeTtml)?.trim()?.takeIf(String::isNotBlank) ?: return null
        val lines = when {
            Regex("<tt(?:\\s|>)", RegexOption.IGNORE_CASE).containsMatchIn(content) ||
                content.contains("http://www.w3.org/ns/ttml", ignoreCase = true) -> parseTtml(content)
            looksLikeKaraokeLrc(content) -> parseKaraokeLrc(content)
            content.trimStart().startsWith("<") -> emptyList()
            else -> parseEnhancedLrc(content).ifEmpty { parseLrc(content) }.ifEmpty { plainLines(content) }
        }
        return lines.takeIf { list -> list.any { it.text.isNotBlank() } }
    }

    private fun extractProviderText(raw: String): String? {
        var trimmed = raw.replace("\uFEFF", "").trim()
        if (trimmed.isBlank()) return null
        if (trimmed.startsWith("```")) {
            val rows = trimmed.lineSequence().drop(1).toList()
            trimmed = (if (rows.lastOrNull()?.trim() == "```") rows.dropLast(1) else rows).joinToString("\n").trim()
        }
        val element = runCatching { Json.parseToJsonElement(trimmed) }.getOrNull() ?: return trimmed
        fun extract(value: JsonElement, depth: Int): String? {
            if (depth > 8) return null
            return when (value) {
                JsonNull -> null
                is JsonPrimitive -> if (value.isString) {
                    val text = value.content.trim()
                    val nested = runCatching { Json.parseToJsonElement(text) }.getOrNull()
                    if (nested != null && nested !is JsonPrimitive) extract(nested, depth + 1) else text
                } else null
                is JsonArray -> value.mapNotNull { extract(it, depth + 1) }.joinToString("\n").takeIf(String::isNotBlank)
                is JsonObject -> {
                    if (value["isError"].toString() == "true" || value["ok"].toString() == "false" ||
                        value["error"]?.let { it !is JsonNull && it.toString() !in setOf("false", "\"\"") } == true
                    ) return null
                    val keys = listOf("ttml", "ttmlContent", "lyrics", "lrc", "content", "text", "plainLyrics", "syncedLyrics", "line", "lines", "lyric", "data", "result", "response")
                    keys.firstNotNullOfOrNull { key -> value[key]?.let { extract(it, depth + 1) } }
                        ?: (value["metadata"] as? JsonObject)?.let { extract(it, depth + 1) }
                        ?: value["words"]?.let { extract(it, depth + 1) }
                }
            }
        }
        return extract(element, 0)
    }

    private fun parseTtml(value: String): List<IosLyricLine> {
        val paragraphPattern = Regex("<((?:[A-Za-z0-9_.-]+:)?p)\\b([^>]*)>(.*?)</\\1\\s*>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val agentPattern = Regex("<(?:[A-Za-z0-9_.-]+:)?agent\\b([^>]*)/?>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val agentTypes = agentPattern.findAll(value).mapNotNull { match ->
            val attrs = attributes(match.groupValues[1])
            val id = attrs.entries.firstOrNull { it.key.endsWith(":id") || it.key == "id" }?.value.orEmpty()
            val type = attrs["type"]?.lowercase().orEmpty()
            if (id.isBlank() || type.isBlank()) null else id to type
        }.toMap()
        val rows = paragraphPattern.findAll(value).mapNotNull { match ->
            val paragraphAttributes = attributes(match.groupValues[2])
            val start = timeMs(paragraphAttributes["begin"])
            val end = timeMs(paragraphAttributes["end"])
            val pieces = mutableListOf<TtmlPiece>()
            val backingPieces = mutableListOf<TtmlPiece>()
            val stack = mutableListOf<TtmlFrame>()
            val tokens = Regex("<[^>]+>|[^<]+", RegexOption.DOT_MATCHES_ALL)
            for (tokenMatch in tokens.findAll(match.groupValues[3])) {
                val token = tokenMatch.value
                if (!token.startsWith("<")) {
                    if (stack.any { it.skip }) continue
                    val frame = stack.lastOrNull { it.name == "span" && (it.startMs != null || it.endMs != null) }
                    val text = decodeXml(token)
                    val target = if (stack.any { it.background }) backingPieces else pieces
                    if (text.isNotEmpty()) target += TtmlPiece(text, frame?.startMs, frame?.endMs)
                    continue
                }
                if (token.startsWith("<!--") || token.startsWith("<!") || token.startsWith("<?")) continue
                val close = token.startsWith("</")
                val rawTag = token.removePrefix("<").removePrefix("/").substringBefore('>').trim().removeSuffix("/").trim()
                val tagName = rawTag.takeWhile { !it.isWhitespace() }
                val name = tagName.substringAfterLast(':').lowercase()
                if (close) {
                    val index = stack.indexOfLast { it.name == name }
                    if (index >= 0) while (stack.size > index) stack.removeAt(stack.lastIndex)
                    continue
                }
                if (name.isBlank()) continue
                val rawAttributes = rawTag.removePrefix(tagName).trim().removeSuffix("/")
                val attrs = attributes(rawAttributes)
                val role = attrs.entries.firstOrNull { it.key.endsWith(":role") || it.key == "role" }?.value.orEmpty()
                val skip = stack.any { it.skip } || role in setOf("x-translation", "x-roman")
                val parentFrame = stack.lastOrNull { it.startMs != null || it.endMs != null }
                val frame = TtmlFrame(
                    name = name,
                    skip = skip,
                    startMs = timeMs(attrs["begin"]) ?: parentFrame?.startMs,
                    endMs = timeMs(attrs["end"]) ?: parentFrame?.endMs,
                    background = role == "x-bg" || stack.any { it.background },
                )
                if (name == "br") {
                    val target = if (frame.background) backingPieces else pieces
                    target += TtmlPiece(" ", null, null)
                }
                if (!token.trimEnd().endsWith("/>")) stack += frame
            }

            val words = wordsFromTtml(pieces, start, end)
            val backingWords = wordsFromTtml(backingPieces, start, end)
            val background = backingWords.takeIf { it.isNotEmpty() }?.let { wordsForLine(it, null) }
            val singer = paragraphAttributes.entries.firstOrNull { it.key.endsWith(":agent") || it.key == "agent" }?.value
            if (words.isNotEmpty()) {
                wordsForLine(words, start, end, background) to singer
            } else {
                val text = (pieces + backingPieces).joinToString("") { it.text }.replace(Regex("\\s+"), " ").trim()
                if (text.isBlank() || start == null) null else IosLyricLine(start, text, endMs = end, background = background) to singer
            }
        }.sortedBy { it.first.timeMs ?: Long.MAX_VALUE }.toList()
        val lines = rows.map { it.first }
        val sides = lineAlignments(rows.map { it.second }, agentTypes)
        return lines.mapIndexed { index, line -> line.copy(alignment = sides[index]) }.withInstrumentalGaps()
    }

    private fun wordsForLine(
        words: List<IosLyricWord>,
        lineStart: Long?,
        lineEnd: Long? = null,
        background: IosLyricLine? = null,
    ): IosLyricLine = IosLyricLine(
        timeMs = lineStart ?: words.first().startMs,
        text = words.joinToString(" ") { it.text },
        words = words,
        endMs = lineEnd ?: words.lastOrNull()?.endMs,
        background = background,
    )

    private fun lineAlignments(singers: List<String?>, types: Map<String, String>): List<IosLyricAlignment> {
        var left = true
        var lastVoice: String? = null
        var rightward = 0
        var placed = 0
        val sides = singers.map { singer ->
            if (singer.isNullOrEmpty()) return@map IosLyricAlignment.Start
            val type = types[singer] ?: when (singer) {
                "v1000" -> "group"
                "v2000" -> "other"
                else -> "person"
            }
            placed++
            if (type == "group") return@map IosLyricAlignment.Start
            when {
                lastVoice == null -> left = type != "other"
                singer != lastVoice -> left = !left
            }
            lastVoice = singer
            if (!left) rightward++
            if (left) IosLyricAlignment.Start else IosLyricAlignment.End
        }
        if (placed == 0 || rightward.toFloat() / placed < 0.85f) return sides
        return sides.map { if (it == IosLyricAlignment.Start) IosLyricAlignment.End else IosLyricAlignment.Start }
    }

    private data class TtmlPiece(val text: String, val startMs: Long?, val endMs: Long?)
    private data class TtmlFrame(
        val name: String,
        val skip: Boolean,
        val startMs: Long?,
        val endMs: Long?,
        val background: Boolean,
    )

    private fun wordsFromTtml(pieces: List<TtmlPiece>, lineStart: Long?, lineEnd: Long?): List<IosLyricWord> {
        val output = mutableListOf<IosLyricWord>()
        val segment = LYRIC_SEGMENTS
        var text = StringBuilder()
        var first: Long? = null
        var last: Long? = null
        val syllables = mutableListOf<IosLyricSyllable>()
        fun flush() {
            val value = text.toString().trim()
            if (value.isNotBlank() && first != null) {
                val wordStart = first!!
                val wordEnd = (last ?: first!!).coerceAtLeast(first!!)
                val normalizedSyllables = syllables.map { part ->
                    part.copy(startChar = part.startChar.coerceAtMost(value.length), endChar = part.endChar.coerceAtMost(value.length))
                }.filter { it.endChar > it.startChar }.takeIf { it.size > 1 }.orEmpty()
                output += IosLyricWord(wordStart, wordEnd, value, normalizedSyllables)
            }
            text = StringBuilder()
            first = null
            last = null
            syllables.clear()
        }
        for (piece in pieces) {
            if (piece.startMs == null && piece.endMs == null) {
                if (piece.text.isBlank()) flush()
                else if (text.isNotEmpty()) text.append(piece.text)
                continue
            }
            for (part in segment.findAll(piece.text).map { it.value }) {
                if (part.all(Char::isWhitespace)) {
                    flush()
                } else {
                    if (text.isEmpty()) {
                        first = piece.startMs ?: lineStart
                        last = piece.endMs ?: piece.startMs
                    } else {
                        if (piece.startMs != null && (last == null || piece.startMs <= last!! + 200L)) last = maxOf(last ?: piece.startMs, piece.endMs ?: piece.startMs)
                        else if (piece.startMs != null) {
                            flush()
                            first = piece.startMs
                            last = piece.endMs
                        }
                    }
                    val from = text.length
                    text.append(part)
                    val start = piece.startMs ?: lineStart
                    val end = piece.endMs ?: start
                    if (start != null && end != null) syllables += IosLyricSyllable(start, end, from, text.length)
                }
            }
        }
        flush()
        return output.mapIndexed { index, word ->
            val nextStart = output.getOrNull(index + 1)?.startMs
            val end = word.endMs.takeIf { it > word.startMs } ?: nextStart ?: lineEnd ?: word.startMs
            word.copy(endMs = end.coerceAtLeast(word.startMs))
        }
    }

    private fun attributes(value: String): Map<String, String> = Regex("([A-Za-z_][A-Za-z0-9_.:-]*)\\s*=\\s*(['\"])(.*?)\\2", RegexOption.DOT_MATCHES_ALL)
        .findAll(value).associate { it.groupValues[1] to decodeXml(it.groupValues[3]) }

    private fun timeMs(value: String?): Long? {
        val raw = value?.trim()?.takeIf(String::isNotBlank) ?: return null
        if (raw.endsWith("ms", ignoreCase = true)) {
            return raw.dropLast(2).toDoubleOrNull()?.toLong()?.coerceAtLeast(0L)
        }
        val secondsSuffix = raw.endsWith("s", ignoreCase = true)
        val text = raw.removeSuffix("s").removeSuffix("S")
        if (secondsSuffix || ':' !in text) return text.toDoubleOrNull()?.let { (it * 1_000.0).toLong().coerceAtLeast(0L) }
        val parts = text.split(':')
        if (parts.size !in 2..3) return null
        val seconds = parts.last().toDoubleOrNull() ?: return null
        val minutes = parts[parts.lastIndex - 1].toLongOrNull() ?: return null
        val hours = parts.getOrNull(parts.lastIndex - 2)?.toLongOrNull() ?: 0L
        return ((hours * 3_600 + minutes * 60) * 1_000L + (seconds * 1_000).toLong()).coerceAtLeast(0L)
    }

    private fun decodeXml(value: String): String = Regex("&(#x[0-9a-fA-F]+|#\\d+|amp|lt|gt|quot|apos|nbsp|#39);", RegexOption.IGNORE_CASE)
        .replace(value) { match ->
            val entity = match.groupValues[1]
            when (entity.lowercase()) {
                "amp" -> "&"
                "lt" -> "<"
                "gt" -> ">"
                "quot" -> "\""
                "apos", "#39" -> "'"
                "nbsp" -> " "
                else -> {
                    val code = if (entity.startsWith("#x", true)) entity.drop(2).toIntOrNull(16) else entity.removePrefix("#").toIntOrNull()
                    if (code == null || code !in 0..0x10FFFF) "" else if (code <= 0xFFFF) code.toChar().toString() else {
                        val scalar = code - 0x10000
                        "${(0xD800 + (scalar shr 10)).toChar()}${(0xDC00 + (scalar and 0x3FF)).toChar()}"
                    }
                }
            }
        }

    private fun unescapeTtml(value: String): String = if (value.contains("&lt;tt", ignoreCase = true)) {
        value.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
            .replace("&#39;", "'").replace("&apos;", "'").replace("&amp;", "&")
    } else value

    private data class LrcRow(val timeMs: Long, val body: String, val alignment: IosLyricAlignment)
    private data class TimedRun(val startMs: Long, val endMs: Long, val raw: String)
    private data class TimedWords(val words: List<IosLyricWord>, val endMs: Long?)

    private fun lrcRows(value: String): List<LrcRow> {
        val stamp = Regex("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?]")
        return value.lineSequence().flatMap { line ->
            val stamps = stamp.findAll(line).mapNotNull { match ->
                val minutes = match.groupValues[1].toLongOrNull() ?: return@mapNotNull null
                val seconds = match.groupValues[2].toLongOrNull() ?: return@mapNotNull null
                val fraction = match.groupValues[3]
                val fractionMs = when (fraction.length) {
                    1 -> fraction.toLongOrNull()?.times(100L)
                    2 -> fraction.toLongOrNull()?.times(10L)
                    3 -> fraction.toLongOrNull()
                    else -> 0L
                } ?: 0L
                minutes * 60_000L + seconds * 1_000L + fractionMs
            }.toList()
            if (stamps.isEmpty()) return@flatMap emptySequence()
            var body = line.replace(stamp, "").trim()
            val alignment = if (body.startsWith("<R>")) {
                body = body.removePrefix("<R>")
                IosLyricAlignment.End
            } else IosLyricAlignment.Start
            stamps.asSequence().map { LrcRow(it, body, alignment) }
        }.sortedBy { it.timeMs }.toList()
    }

    private fun parseEnhancedLrc(value: String): List<IosLyricLine> {
        val rows = lrcRows(value)
        if (rows.none { WORD_STAMP.containsMatchIn(it.body) }) return emptyList()
        return parseLrcRows(rows, addIntroGap = true)
    }

    private fun parseLrc(value: String): List<IosLyricLine> = parseLrcRows(lrcRows(value), addIntroGap = true)

    private fun parseLrcRows(rows: List<LrcRow>, addIntroGap: Boolean): List<IosLyricLine> {
        if (rows.isEmpty()) return emptyList()
        val lines = rows.mapIndexed { index, row ->
            val nextLineTime = rows.getOrNull(index + 1)?.timeMs
            val timedWords = parseStampedWords(row.body, nextLineTime)
            val text = decodeXml(row.body.replace(WORD_STAMP, "")).trim()
            IosLyricLine(
                timeMs = minOf(row.timeMs, timedWords.words.firstOrNull()?.startMs ?: row.timeMs),
                text = text,
                words = timedWords.words,
                endMs = timedWords.endMs,
                alignment = row.alignment,
            )
        }
        val kept = lines.filterIndexed { index, line ->
            if (line.text.isNotEmpty()) return@filterIndexed true
            val next = lines.getOrNull(index + 1) ?: return@filterIndexed true
            (next.timeMs ?: line.timeMs ?: 0L) - (line.timeMs ?: 0L) >= MIN_LYRIC_GAP_MS
        }
        if (!addIntroGap) return kept
        val first = kept.firstOrNull() ?: return kept
        return if (first.text.isNotEmpty() && (first.timeMs ?: 0L) >= MIN_LYRIC_GAP_MS) {
            listOf(IosLyricLine(0L, "")) + kept
        } else kept
    }

    private fun parseStampedWords(body: String, nextLineTime: Long?): TimedWords {
        val marks = WORD_STAMP.findAll(body).toList()
        if (marks.isEmpty()) return TimedWords(emptyList(), null)
        val markTimes = marks.map { mark ->
            lyricTime(mark.groupValues[1], mark.groupValues[2], mark.groupValues[3])
        }
        val runs = marks.mapIndexedNotNull { index, mark ->
            val start = markTimes.getOrNull(index) ?: return@mapIndexedNotNull null
            val nextMarkIndex = index + 1
            val until = marks.getOrNull(nextMarkIndex)?.range?.first ?: body.length
            val raw = body.substring(mark.range.last + 1, until)
            if (raw.isBlank()) return@mapIndexedNotNull null
            val end = markTimes.getOrNull(nextMarkIndex)
                ?: nextLineTime?.takeIf { it > start }
                ?: (start + LYRIC_WORD_TAIL_MS)
            TimedRun(start, maxOf(start, end), raw)
        }
        return TimedWords(wordsFromRuns(runs), runs.lastOrNull()?.endMs)
    }

    private fun wordsFromRuns(runs: List<TimedRun>): List<IosLyricWord> {
        if (runs.isEmpty()) return emptyList()
        val hasSpacing = runs.any { run -> run.raw.any(Char::isWhitespace) }
        val words = mutableListOf<IosLyricWord>()
        val current = StringBuilder()
        val syllables = mutableListOf<IosLyricSyllable>()
        var startMs = 0L
        var endMs = 0L

        fun flush() {
            if (current.isNotEmpty()) {
                val text = current.toString()
                words += IosLyricWord(
                    startMs = startMs,
                    endMs = maxOf(startMs, endMs),
                    text = text,
                    syllables = syllables.toList().takeIf { it.size > 1 }.orEmpty(),
                )
            }
            current.setLength(0)
            syllables.clear()
            startMs = 0L
            endMs = 0L
        }

        for (run in runs) {
            val raw = decodeXml(run.raw)
            if (!hasSpacing && raw.isNotBlank()) {
                flush()
                val text = raw.trim()
                if (text.isNotEmpty()) {
                    words += IosLyricWord(run.startMs, maxOf(run.startMs, run.endMs), text)
                }
                continue
            }
            for (part in LYRIC_SEGMENTS.findAll(raw).map { it.value }) {
                if (part.all(Char::isWhitespace)) {
                    flush()
                } else {
                    if (current.isEmpty()) startMs = run.startMs
                    val from = current.length
                    current.append(part)
                    syllables += IosLyricSyllable(run.startMs, maxOf(run.startMs, run.endMs), from, current.length)
                    endMs = maxOf(endMs, run.endMs)
                }
            }
        }
        flush()
        return words
    }

    private fun looksLikeKaraokeLrc(value: String): Boolean = karaokeContent(value).lineSequence().any { line ->
        val body = KARAOKE_LINE.matchEntire(line.trim())?.groupValues?.get(3) ?: return@any false
        KARAOKE_PREFIX_WORD.containsMatchIn(body) || KARAOKE_SUFFIX_WORD.containsMatchIn(body)
    }

    private fun parseKaraokeLrc(value: String): List<IosLyricLine> = karaokeContent(value).lineSequence().mapNotNull { line ->
        val match = KARAOKE_LINE.matchEntire(line.trim()) ?: return@mapNotNull null
        val lineStart = match.groupValues[1].toLongOrNull() ?: return@mapNotNull null
        val lineDuration = match.groupValues[2].toLongOrNull() ?: return@mapNotNull null
        val body = match.groupValues[3]
        val prefixed = KARAOKE_PREFIX_WORD.findAll(body).map { word ->
            val start = word.groupValues[1].toLong()
            val duration = word.groupValues[2].toLong()
            TimedRun(start, start + duration, word.groupValues[3])
        }.toList()
        val suffixed = KARAOKE_SUFFIX_WORD.findAll(body).map { word ->
            val start = word.groupValues[2].toLong()
            val duration = word.groupValues[3].toLong()
            TimedRun(start, start + duration, word.groupValues[1])
        }.toList()
        val runs = if (prefixed.sumOf { it.raw.length } >= suffixed.sumOf { it.raw.length }) prefixed else suffixed
        val text = decodeXml(body.replace(KARAOKE_WORD_TIME, "")).trim()
        val words = wordsFromRuns(runs)
        if (text.isBlank() || words.isEmpty()) null else IosLyricLine(
            timeMs = minOf(lineStart, words.first().startMs),
            text = text,
            words = words,
            endMs = (lineStart + lineDuration).takeIf { lineDuration > 0L },
        )
    }.sortedBy { it.timeMs }.toList().withInstrumentalGaps()

    private fun lyricTime(minutes: String, seconds: String, fraction: String): Long? {
        val fractionMs = when (fraction.length) {
            1 -> fraction.toLongOrNull()?.times(100L)
            2 -> fraction.toLongOrNull()?.times(10L)
            3 -> fraction.toLongOrNull()
            else -> null
        } ?: return null
        return (minutes.toLongOrNull() ?: return null) * 60_000L +
            (seconds.toLongOrNull() ?: return null) * 1_000L + fractionMs
    }

    private fun List<IosLyricLine>.withInstrumentalGaps(): List<IosLyricLine> {
        if (isEmpty()) return this
        val output = ArrayList<IosLyricLine>(size + 4)
        if ((first().timeMs ?: 0L) >= MIN_LYRIC_GAP_MS) output += IosLyricLine(0L, "")
        forEachIndexed { index, line ->
            output += line
            val next = getOrNull(index + 1) ?: return@forEachIndexed
            val end = line.endMs ?: return@forEachIndexed
            if ((next.timeMs?.minus(end) ?: 0L) >= MIN_LYRIC_GAP_MS && end > (line.timeMs ?: 0L)) {
                output += IosLyricLine(end, "")
            }
        }
        return output
    }

    private fun plainLines(value: String): List<IosLyricLine> {
        if (value.contains(Regex("(?i)\\b(?:lyrics? (?:not found|unavailable)|error)\\b"))) return emptyList()
        return value.lineSequence().map(String::trim).filter(String::isNotEmpty)
            .filterNot { it.matches(Regex("\\[[A-Za-z]+:.*]")) }
            .map { IosLyricLine(0L, decodeXml(it)) }.toList()
    }

    private fun lyricsSearchTitle(value: String): String {
        var name = value
        val cleanups = listOf(
            Regex("\\s*[(\\[]\\s*(feat|ft|featuring|with)\\b[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE),
            Regex("\\s+(feat|ft|featuring)\\.?\\s+.*$", RegexOption.IGNORE_CASE),
            Regex("\\s*[(\\[]\\s*(official\\s*)?(music\\s*)?(video|audio|visuali[sz]er|lyrics?\\s*video|lyrics?|m/?v|hd|hq|4k|full\\s*song)\\s*[)\\]]", RegexOption.IGNORE_CASE),
            Regex("\\s*[(\\[]\\s*official\\s*[)\\]]", RegexOption.IGNORE_CASE),
        )
        cleanups.forEach { name = it.replace(name, " ") }
        return name.replace(Regex("\\s+"), " ").trim().trimEnd(',', '-', '–', '—').trim().ifBlank { value.trim() }
    }

    private fun lrclibTitle(value: String): String = value
        .replace(Regex("\\((?:from|feat\\.?|official|lyrical|video|audio|remix)[^)]*\\)|\\[[^]]*]", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("\\b(?:official (?:video|audio|music video)|lyrical|full song|4k video)\\b", RegexOption.IGNORE_CASE), " ")
        .substringBefore(" | ").replace(Regex("\\s+"), " ").trim().ifBlank { value }

    private fun karaokeContent(raw: String): String = KARAOKE_CONTENT.find(raw)?.groupValues?.get(1)
        ?.replace("&quot;", "\"")?.replace("&apos;", "'")?.replace("&lt;", "<")
        ?.replace("&gt;", ">")?.replace("&amp;", "&") ?: raw

    private fun JsonObject.string(key: String): String = (this[key] as? JsonPrimitive)?.content.orEmpty()
    private fun JsonObject.number(key: String): Double? = (this[key] as? JsonPrimitive)?.content?.toDoubleOrNull()

    private val YOUTUBE_ID = Regex("[A-Za-z0-9_-]{11}")
    private val WORD_STAMP = Regex("<(\\d{1,3}):(\\d{2})[.:](\\d{2,3})>")
    private val LYRIC_SEGMENTS = Regex("\\s+|[^\\s]+")
    private val MIN_LYRIC_GAP_MS = 4_000L
    private val LYRIC_WORD_TAIL_MS = 800L
    private val KARAOKE_LINE = Regex("^\\[(\\d{1,8}),(\\d{1,8})](.*)$")
    private val KARAOKE_CONTENT = Regex("LyricContent\\s*=\\s*\"([^\"]*)\"", RegexOption.IGNORE_CASE)
    private val KARAOKE_PREFIX_WORD = Regex("\\((\\d{1,8}),(\\d{1,8})(?:,\\d{1,8})?\\)([^()]*)")
    private val KARAOKE_SUFFIX_WORD = Regex("([^()]*)\\((\\d{1,8}),(\\d{1,8})(?:,\\d{1,8})?\\)")
    private val KARAOKE_WORD_TIME = Regex("\\(\\d{1,8},\\d{1,8}(?:,\\d{1,8})?\\)")
}

@Composable
internal fun IosMusicLyricsPanel(
    lyrics: IosLyrics?,
    loading: Boolean,
    error: String?,
    positionMs: Long,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when {
        loading -> Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        error != null -> Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(error, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = onRetry) { Text(stringResource(Res.string.action_retry)) }
        }
        lyrics == null -> Box(modifier.padding(16.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(Res.string.touch_music_ui_no_results), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        else -> {
            val timed = lyrics.lines.any { (it.timeMs ?: 0L) > 0L }
            val activeLine = if (timed) lyrics.lines.indexOfLast { (it.timeMs ?: Long.MAX_VALUE) <= positionMs }.coerceAtLeast(0) else -1
            val listState = rememberLazyListState()
            LaunchedEffect(activeLine, lyrics.lines.size) {
                if (activeLine >= 0) {
                    val viewport = listState.layoutInfo.viewportSize.height
                    val offset = if (viewport > 0) -(viewport / 2 - 48) else 0
                    listState.animateScrollToItem(activeLine, offset)
                }
            }
            Column(modifier.padding(16.dp)) {
                Text("${stringResource(Res.string.touch_music_ui_lyrics)} · ${lyrics.source}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!timed) Text(stringResource(Res.string.touch_music_ui_lyrics_aren_t_time_synced_for_this_track), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    state = listState,
                    contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(lyrics.lines) { index, line ->
                        val accent = MaterialTheme.colorScheme.primary
                        if (line.text.isBlank()) {
                            Spacer(Modifier.height(16.dp))
                            return@itemsIndexed
                        }
                        val isActive = index == activeLine
                        val nextLineTime = lyrics.lines.getOrNull(index + 1)?.timeMs
                        val baseColor = if (isActive) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.48f)
                        val wordRanges = remember(line) {
                            var cursor = 0
                            line.words.mapNotNull { word ->
                                val start = line.text.indexOf(word.text, cursor)
                                if (start < 0) null else {
                                    cursor = start + word.text.length
                                    (start until cursor) to word
                                }
                            }
                        }
                        val text = remember(line, positionMs, index, activeLine, accent) {
                            buildAnnotatedString {
                                var lineEnd = line.endMs ?: nextLineTime ?: ((line.timeMs ?: 0L) + 4_000L)
                                if (lineEnd <= (line.timeMs ?: 0L)) lineEnd = (line.timeMs ?: 0L) + 1L
                                val lineFraction = ((positionMs - (line.timeMs ?: 0L)).toFloat() /
                                    (lineEnd - (line.timeMs ?: 0L)).coerceAtLeast(1L)).coerceIn(0f, 1f)
                                val lineRevealed = (lineFraction * line.text.length).toInt()
                                line.text.forEachIndexed { charIndex, char ->
                                    val match = wordRanges.firstOrNull { charIndex in it.first }
                                    val sung = if (match == null) {
                                        index == activeLine && line.words.isEmpty() && charIndex < lineRevealed
                                    } else {
                                        val range = match.first
                                        val word = match.second
                                        val offset = charIndex - range.first
                                        val syllable = word.syllables.firstOrNull { offset in it.startChar until it.endChar }
                                        if (syllable != null) {
                                            if (positionMs >= syllable.endMs) true
                                            else if (positionMs < syllable.startMs) false
                                            else {
                                                val fraction = (positionMs - syllable.startMs).toFloat() /
                                                    (syllable.endMs - syllable.startMs).coerceAtLeast(1L)
                                                offset < syllable.startChar + fraction * (syllable.endChar - syllable.startChar)
                                            }
                                        } else if (positionMs >= word.endMs) true
                                        else if (positionMs <= word.startMs) false
                                        else {
                                            val fraction = (positionMs - word.startMs).toFloat() /
                                                (word.endMs - word.startMs).coerceAtLeast(1L)
                                            offset < fraction * word.text.length
                                        }
                                    }
                                    if (sung) withStyle(SpanStyle(color = accent, fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal)) {
                                        append(char)
                                    } else append(char)
                                }
                            }
                        }
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = if (line.alignment == IosLyricAlignment.End) Alignment.End else Alignment.Start) {
                            Text(
                                text,
                                color = baseColor,
                                textAlign = if (line.alignment == IosLyricAlignment.End) TextAlign.End else TextAlign.Start,
                                style = if (isActive) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            line.background?.takeIf { it.text.isNotBlank() }?.let { backing ->
                                Text(
                                    backing.text,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                    style = MaterialTheme.typography.bodySmall,
                                    textAlign = if (line.alignment == IosLyricAlignment.End) TextAlign.End else TextAlign.Start,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
