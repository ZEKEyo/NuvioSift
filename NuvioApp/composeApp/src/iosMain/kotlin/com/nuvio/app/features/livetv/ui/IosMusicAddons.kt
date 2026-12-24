package com.nuvio.app.features.livetv.ui

import com.nuvio.app.features.servers.ServerStorage
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.encodedPath
import io.ktor.http.parseQueryString
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

internal data class IosMusicAddonQuality(val value: String, val label: String)

internal data class IosMusicAddonConfig(
    val id: String,
    val name: String,
    val baseUrl: String,
    val enabled: Boolean,
    val quality: String?,
    val qualities: List<IosMusicAddonQuality>,
    val defaults: Map<String, String>,
    val requiresLossless: Boolean,
    val requiresBitChordAuth: Boolean,
)

internal data class IosMusicAddonSearch(
    val tracks: List<IosMusicTrack>,
    val errors: List<String>,
)

internal data class IosMusicAddonStream(
    val url: String,
    val format: String?,
    val quality: String?,
    val manifest: String?,
    val mimeType: String?,
    val sourceName: String,
    val addonId: String? = null,
) {
    val fileExtension: String?
        get() = when (mimeType?.substringBefore(';')?.lowercase()) {
            "audio/flac" -> "flac"
            "audio/mpeg" -> "mp3"
            "audio/mp4", "audio/aac" -> "m4a"
            "audio/ogg", "application/ogg" -> "ogg"
            "audio/wav", "audio/x-wav" -> "wav"
            else -> when (format?.substringBefore(';')?.lowercase()) {
                "flac" -> "flac"
                "mp3" -> "mp3"
                "m4a", "mp4", "aac", "alac" -> "m4a"
                "ogg", "opus" -> "ogg"
                "wav" -> "wav"
                else -> null
            }
        } ?: url.substringBefore('?').substringBefore('#').substringAfterLast('.', "").lowercase()
            .takeIf { it in setOf("aac", "flac", "m4a", "m4b", "mp3", "ogg", "opus", "wav") }
}

/** iOS port of the Android Music add-on protocol. Add-ons are HTTP JSON APIs; code is never loaded. */
internal class IosMusicAddons(private val profile: Int) {
    private val key get() = "ios_music_profile_${profile}_addons"
    private val client by lazy {
        HttpClient(Darwin) {
            expectSuccess = false
            followRedirects = true
            install(HttpTimeout) {
                requestTimeoutMillis = 25_000
                connectTimeoutMillis = 8_000
                socketTimeoutMillis = 20_000
            }
        }
    }
    private val directStreams = mutableMapOf<String, Pair<Long, IosMusicAddonStream>>()
    private data class CachedSubstitution(val savedAtMs: Long, val stream: IosMusicAddonStream?)
    private val substitutions = mutableMapOf<String, CachedSubstitution>()

    val configs: List<IosMusicAddonConfig>
        get() = decode(ServerStorage.read(key).orEmpty())

    suspend fun add(rawUrl: String): IosMusicAddonConfig {
        val base = normalizeBase(rawUrl)
        val manifest = try {
            loadManifest(base)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (first: Exception) {
            // A few compatible servers implement the original two endpoint protocol without a manifest.
            try {
                get(endpoint(base, listOf("search"), mapOf("q" to "test")))
                IosMusicAddonManifest(
                    name = base.substringAfter("://").substringBefore('/'),
                    resources = emptyList(),
                    defaults = emptyMap(),
                    requiresLossless = false,
                    requiresBitChordAuth = false,
                    qualities = emptyList(),
                )
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                throw first
            }
        }
        require(!manifest.requiresBitChordAuth) {
            "This add-on requires BitChord app verification, which Nuvio on iOS cannot provide."
        }
        val id = "addon-${iosMd5(base.encodeToByteArray())}"
        val old = configs.firstOrNull { it.id == id }
        val qualityOptions = manifest.qualities
        val savedQuality = old?.quality?.takeIf { value -> qualityOptions.any { it.value == value } }
        val config = IosMusicAddonConfig(
            id = id,
            name = manifest.name.ifBlank { base.substringAfter("://").substringBefore('/') },
            baseUrl = base,
            enabled = true,
            quality = savedQuality,
            qualities = qualityOptions,
            defaults = manifest.defaults,
            requiresLossless = manifest.requiresLossless,
            requiresBitChordAuth = manifest.requiresBitChordAuth,
        )
        save(configs.filterNot { it.id == id } + config)
        directStreams.clear()
        substitutions.clear()
        return config
    }

    fun setEnabled(id: String, enabled: Boolean) {
        save(configs.map { if (it.id == id) it.copy(enabled = enabled) else it })
        substitutions.clear()
    }

    fun setQuality(id: String, quality: String?) {
        save(configs.map { config ->
            if (config.id == id) config.copy(quality = quality?.takeIf { value -> config.qualities.any { it.value == value } })
            else config
        })
        directStreams.clear()
        substitutions.clear()
    }

    fun remove(id: String) {
        save(configs.filterNot { it.id == id })
        directStreams.keys.removeAll { it.startsWith("$id:") }
        substitutions.clear()
    }

    suspend fun search(query: String): IosMusicAddonSearch {
        if (query.isBlank()) return IosMusicAddonSearch(emptyList(), emptyList())
        val enabled = configs.filter { it.enabled && !it.requiresLossless }
        val results = coroutineScope {
            enabled.map { config -> async {
                try {
                    config to Result.success(searchOne(config, query.trim().take(250)))
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    config to Result.failure<List<IosMusicTrack>>(failure)
                }
            } }.awaitAll()
        }
        val tracks = mutableListOf<IosMusicTrack>()
        val errors = mutableListOf<String>()
        for ((config, result) in results) {
            result.fold(
                onSuccess = tracks::addAll,
                onFailure = { errors += "${config.name}: ${it.message ?: "search failed"}" },
            )
        }
        return IosMusicAddonSearch(tracks.distinctBy { it.id }, errors)
    }

    suspend fun stream(track: IosMusicTrack): IosMusicAddonStream {
        val (addonId, trackId) = decodeTrackUri(track.uri)
        val config = configs.firstOrNull { it.id == addonId && it.enabled }
            ?: error("This Music add-on is no longer enabled.")
        check(!config.requiresLossless) { "This add-on requires an audio output mode iOS does not expose." }
        val cacheKey = "$addonId:$trackId"
        val cached = directStreams[cacheKey]
        if (cached != null && kotlin.time.Clock.System.now().toEpochMilliseconds() - cached.first < STREAM_TTL_MS) {
            return cached.second.copy(sourceName = config.name)
        }
        val payload = get(endpoint(config.baseUrl, listOf("stream", trackId), query(config)))
        val root = parseObject(payload, "The add-on's stream answer wasn't JSON.")
        val encrypted = root.string("encrypted")
        require(encrypted.isBlank() || encrypted.equals("false", true) || encrypted.equals("none", true)) {
            "This add-on returned a DRM-protected stream."
        }
        val stream = safeStreamUrl(root.string("url"), config.baseUrl)
            ?: error(root.string("error").ifBlank { "This add-on didn't return a secure stream URL." })
        val result = IosMusicAddonStream(
            url = stream,
            format = root.string("format").takeIf(String::isNotBlank),
            quality = root.string("quality").ifBlank { root.string("audioQuality") }.takeIf(String::isNotBlank),
            manifest = root.string("manifest").ifBlank { root.string("mediaType") }.takeIf(String::isNotBlank),
            mimeType = root.string("mimeType").takeIf(String::isNotBlank),
            sourceName = config.name,
            addonId = config.id,
        )
        if (directStreams.size > MAX_CACHED_STREAMS) directStreams.clear()
        directStreams[cacheKey] = kotlin.time.Clock.System.now().toEpochMilliseconds() to result
        return result
    }

    suspend fun streamUrl(track: IosMusicTrack): String = stream(track).url

    /** Return an add-on rendition only when its title, artist, and known runtime identify the same recording. */
    suspend fun matchingStream(track: IosMusicTrack): IosMusicAddonStream? {
        if (!track.uri.startsWith("youtube:") || track.title.isBlank() || track.artist.isBlank()) return null
        val key = listOf(track.uri, track.title, track.artist, track.duration).joinToString("|")
        val now = kotlin.time.Clock.System.now().toEpochMilliseconds()
        substitutions[key]?.let { cached ->
            val ttl = if (cached.stream == null) SUBSTITUTION_MISS_TTL_MS else SUBSTITUTION_TTL_MS
            if (now - cached.savedAtMs < ttl &&
                (cached.stream == null || configs.any { it.id == cached.stream.addonId && it.enabled && !it.requiresLossless })) {
                return cached.stream
            }
            substitutions.remove(key)
        }
        if (configs.none { it.enabled && !it.requiresLossless }) return null
        val targetTitle = track.title.musicMatchKey()
        val targetArtist = track.artist.musicMatchKey()
        val targetSeconds = durationSeconds(track.duration)
        if (targetTitle.isBlank() || targetArtist.isBlank() || targetSeconds <= 0) return null
        val queries = listOf("${track.artist} ${track.title}", track.title).distinct()
        val stream = withTimeoutOrNull(SUBSTITUTION_BUDGET_MS) {
            for (queryText in queries) {
                val candidates = search(queryText).tracks
                    .filter { candidate ->
                        candidate.title.musicMatchKey() == targetTitle &&
                            candidate.artist.musicMatchKey() == targetArtist &&
                            durationSeconds(candidate.duration).let { seconds ->
                                seconds > 0 && kotlin.math.abs(seconds - targetSeconds) <= maxOf(3, targetSeconds / 40)
                            }
                    }
                    .sortedBy { kotlin.math.abs(durationSeconds(it.duration) - targetSeconds) }
                    .take(MAX_SUBSTITUTION_CANDIDATES)
                for (candidate in candidates) {
                    try {
                        return@withTimeoutOrNull stream(candidate)
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Try another exact match before falling back to YouTube.
                    }
                }
            }
            null
        }
        if (substitutions.size > MAX_SUBSTITUTIONS) substitutions.clear()
        substitutions[key] = CachedSubstitution(
            savedAtMs = kotlin.time.Clock.System.now().toEpochMilliseconds(),
            stream = stream,
        )
        return stream
    }

    suspend fun testConnection(id: String) {
        val config = configs.firstOrNull { it.id == id } ?: error("This Music add-on is no longer configured.")
        val url = endpoint(config.baseUrl, listOf("search"), query(config) + ("q" to "nuvio"))
        parseObject(get(url), "The add-on didn't return a valid JSON response.")
    }

    fun clear() {
        ServerStorage.write(key, null)
        directStreams.clear()
        substitutions.clear()
    }

    private suspend fun searchOne(config: IosMusicAddonConfig, queryText: String): List<IosMusicTrack> {
        val root = parseObject(get(endpoint(config.baseUrl, listOf("search"), query(config) + ("q" to queryText))), "The add-on's search answer wasn't JSON.")
        val rows = root["tracks"] as? JsonArray ?: return emptyList()
        return rows.mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            val sourceId = row.string("id").takeIf(String::isNotBlank) ?: return@mapNotNull null
            val uri = "addon:${config.id}:${sourceId.encodeHex()}"
            val direct = safeStreamUrl(row.string("streamURL"), config.baseUrl)
            if (direct != null) directStreams["${config.id}:$sourceId"] =
                kotlin.time.Clock.System.now().toEpochMilliseconds() to IosMusicAddonStream(
                    url = direct,
                    format = row.string("format").takeIf(String::isNotBlank),
                    quality = row.string("audioQuality").ifBlank { row.string("quality") }.takeIf(String::isNotBlank),
                    manifest = row.string("manifest").ifBlank { row.string("mediaType") }.takeIf(String::isNotBlank),
                    mimeType = row.string("mimeType").takeIf(String::isNotBlank),
                    sourceName = config.name,
                    addonId = config.id,
                )
            IosMusicTrack(
                id = uri,
                title = row.string("title").ifBlank { "Untitled track" },
                uri = uri,
                artist = row.string("artist").ifBlank { config.name },
                albumName = row.string("album").takeIf(String::isNotBlank),
                duration = row["duration"]?.jsonPrimitiveOrNull()?.toIntOrNull()?.takeIf { it > 0 }?.let(::formatDuration).orEmpty(),
                thumbnailUrl = safeStreamUrl(row.string("artworkURL"), config.baseUrl)
                    ?: safeStreamUrl(row.string("albumArtworkURL"), config.baseUrl).orEmpty(),
                sourceName = config.name,
            )
        }.take(MAX_TRACKS_PER_ADDON)
    }

    private suspend fun loadManifest(base: String): IosMusicAddonManifest {
        val manifestUrl = "$base/manifest.json"
        val root = try {
            parseObject(get(manifestUrl), "That URL did not return a Music add-on manifest.")
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (first: Exception) {
            try {
                parseObject(get(base), "That URL did not return a Music add-on manifest.")
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                throw first
            }
        }
        require(root.string("id").isNotBlank()) { "That URL did not return a Music add-on manifest." }
        val resources = (root["resources"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }
        require(resources.isEmpty() || resources.any { it.equals("search", true) }) {
            "This add-on does not offer Music search."
        }
        val settings = (root["settings"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val defaults = linkedMapOf<String, String>()
        val qualities = mutableListOf<IosMusicAddonQuality>()
        settings.forEach { setting ->
            val key = setting.string("key").takeIf(String::isNotBlank) ?: return@forEach
            setting["default"]?.let(::queryValue)?.takeIf(String::isNotBlank)?.let { defaults[key] = it }
            if (key == QUALITY_KEY) {
                (setting["options"] as? JsonArray).orEmpty().forEach optionLoop@ { optionElement ->
                    val option = optionElement as? JsonObject ?: return@optionLoop
                    val value = option["value"]?.let(::queryValue)?.takeIf(String::isNotBlank) ?: return@optionLoop
                    qualities += IosMusicAddonQuality(value, option["label"]?.let(::queryValue)?.ifBlank { value } ?: value)
                }
            }
        }
        return IosMusicAddonManifest(
            name = root.string("name").ifBlank { root.string("id") },
            resources = resources,
            defaults = defaults,
            requiresLossless = root["checkValidLossless"]?.jsonPrimitiveOrNull()?.toBooleanStrictOrNull() == true,
            requiresBitChordAuth = root["bitchordAuth"]?.let(::queryValue)?.toBooleanStrictOrNull() == true,
            qualities = qualities,
        )
    }

    private suspend fun get(url: String): String {
        val response = client.get(url) {
            header("Accept", "application/json")
            header("User-Agent", "NuvioPlusIPTV iOS")
        }
        val body = response.bodyAsText()
        require(body.length <= MAX_BODY_LENGTH) { "The Music add-on returned an oversized response." }
        check(response.status.value in 200..299) {
            when (response.status.value) {
                401, 403 -> "This add-on requires authentication, which iOS Music does not currently support."
                404 -> "This add-on does not have that track."
                429 -> "This add-on is rate limiting requests. Try again shortly."
                else -> "The Music add-on returned HTTP ${response.status.value}."
            }
        }
        return body
    }

    private fun query(config: IosMusicAddonConfig): Map<String, String> = buildMap {
        putAll(config.defaults)
        val selected = config.quality?.takeIf { value -> config.qualities.any { it.value == value } }
            ?: config.qualities.firstOrNull()?.value
            ?: "LOSSLESS"
        put(QUALITY_KEY, selected)
    }

    private fun endpoint(base: String, path: List<String>, params: Map<String, String>): String {
        val builder = URLBuilder(base)
        val prefix = builder.encodedPath.trimEnd('/')
        builder.encodedPath = prefix + path.joinToString(separator = "/", prefix = "/") { it.encodePathPart() }
        params.forEach { (name, value) -> builder.parameters.append(name, value) }
        return builder.buildString()
    }

    private fun normalizeBase(raw: String): String {
        var value = raw.trim().trimEnd('/')
        require(value.isNotBlank()) { "Enter a Music add-on URL." }
        if (!value.contains("://")) value = "https://$value"
        if (value.endsWith("/manifest.json", ignoreCase = true)) value = value.dropLast("/manifest.json".length)
        val url = runCatching { Url(value) }.getOrElse { error("Enter a valid Music add-on URL.") }
        require(url.protocol.name == "https" || (url.protocol.name == "http" && url.host.isIOSMusicLocalHost())) {
            "Use HTTPS for Music add-ons (HTTP is allowed for local network sources)."
        }
        require(url.host.isNotBlank() && url.user.isNullOrBlank() && url.password.isNullOrBlank() && url.parameters.isEmpty() && url.fragment.isNullOrBlank()) {
            "Enter an add-on address without credentials, query parameters, or a fragment."
        }
        return value
    }

    private fun safeStreamUrl(raw: String, base: String): String? {
        if (raw.isBlank()) return null
        val candidate = if (raw.startsWith("https://", true) || raw.startsWith("http://", true)) raw
        else runCatching {
            val baseUrl = Url(base)
            val builder = URLBuilder(base)
            val value = raw.trim()
            require('#' !in value) { "Music add-on stream URL contains a fragment." }
            val pathAndQuery = value.split('?', limit = 2)
            val rawPath = pathAndQuery[0]
            builder.encodedPath = if (rawPath.startsWith('/')) rawPath else baseUrl.encodedPath.trimEnd('/') + "/" + rawPath
            parseQueryString(pathAndQuery.getOrNull(1).orEmpty()).forEach { name, values ->
                values.forEach { value -> builder.parameters.append(name, value) }
            }
            builder.buildString()
        }.getOrNull() ?: return null
        val url = runCatching { Url(candidate) }.getOrNull() ?: return null
        if (url.user.isNotNullOrBlank() || url.password.isNotNullOrBlank()) return null
        if (url.fragment.isNotNullOrBlank()) return null
        if (url.protocol.name == "https") return candidate
        return candidate.takeIf { url.protocol.name == "http" && url.host.isIOSMusicLocalHost() }
    }

    private fun decodeTrackUri(uri: String): Pair<String, String> {
        val parts = uri.split(':', limit = 3)
        require(parts.size == 3 && parts[0] == "addon") { "This track is not from a Music add-on." }
        return parts[1] to parts[2].decodeHex()
    }

    private fun save(configs: List<IosMusicAddonConfig>) {
        ServerStorage.write(key, encode(configs))
    }

    private fun encode(configs: List<IosMusicAddonConfig>): String = buildJsonArray {
        configs.forEach { config -> add(buildJsonObject {
            put("id", config.id); put("name", config.name); put("baseUrl", config.baseUrl)
            put("enabled", config.enabled); put("quality", config.quality.orEmpty())
            put("requiresLossless", config.requiresLossless); put("requiresBitChordAuth", config.requiresBitChordAuth)
            putJsonArray("qualities") { config.qualities.forEach { option -> add(buildJsonObject { put("value", option.value); put("label", option.label) }) } }
            putJsonObject("defaults") { config.defaults.forEach { (name, value) -> put(name, value) } }
        }) }
    }.toString()

    private fun decode(raw: String): List<IosMusicAddonConfig> = runCatching {
        (Json.parseToJsonElement(raw) as? JsonArray).orEmpty().mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val base = normalizeBase(obj.string("baseUrl"))
            val id = obj.string("id").ifBlank { "addon-${iosMd5(base.encodeToByteArray())}" }
            val qualityRows = (obj["qualities"] as? JsonArray).orEmpty().mapNotNull { row ->
                val quality = row as? JsonObject ?: return@mapNotNull null
                IosMusicAddonQuality(quality.string("value"), quality.string("label"))
            }
            val defaultRows = obj["defaults"] as? JsonObject
            IosMusicAddonConfig(
                id = id,
                name = obj.string("name").ifBlank { base },
                baseUrl = base,
                enabled = obj.boolean("enabled", true),
                quality = obj.string("quality").takeIf(String::isNotBlank),
                qualities = qualityRows,
                defaults = defaultRows?.mapNotNull { (name, value) -> value.jsonPrimitiveOrNull()?.let { name to it } }?.toMap().orEmpty(),
                requiresLossless = obj.boolean("requiresLossless", false),
                requiresBitChordAuth = obj.boolean("requiresBitChordAuth", false),
            )
        }
    }.getOrDefault(emptyList())

    private fun formatDuration(seconds: Int): String {
        val minutes = seconds / 60
        return "$minutes:${(seconds % 60).toString().padStart(2, '0')}"
    }

    private companion object {
        const val QUALITY_KEY = "quality"
        const val MAX_BODY_LENGTH = 6 * 1024 * 1024
        const val MAX_TRACKS_PER_ADDON = 30
        const val MAX_CACHED_STREAMS = 512
        const val STREAM_TTL_MS = 4 * 60 * 1000L
        const val SUBSTITUTION_TTL_MS = 4 * 60 * 1000L
        const val SUBSTITUTION_MISS_TTL_MS = 2 * 60 * 1000L
        const val SUBSTITUTION_BUDGET_MS = 2_500L
        const val MAX_SUBSTITUTION_CANDIDATES = 4
        const val MAX_SUBSTITUTIONS = 256
    }
}

private data class IosMusicAddonManifest(
    val name: String,
    val resources: List<String>,
    val defaults: Map<String, String>,
    val requiresLossless: Boolean,
    val requiresBitChordAuth: Boolean,
    val qualities: List<IosMusicAddonQuality>,
)

private fun parseObject(body: String, message: String): JsonObject =
    runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: error(message)

private fun JsonObject.string(key: String): String = this[key].jsonPrimitiveOrNull().orEmpty()
private fun JsonObject.boolean(key: String, default: Boolean): Boolean = this[key].jsonPrimitiveOrNull()?.toBooleanStrictOrNull() ?: default
private fun JsonElement?.jsonPrimitiveOrNull(): String? = (this as? JsonPrimitive)?.content
private fun queryValue(value: JsonElement): String? = when (value) {
    is JsonPrimitive -> value.content
    is JsonObject -> value["value"].jsonPrimitiveOrNull() ?: value["default"].jsonPrimitiveOrNull()
    else -> null
}
private fun JsonArray?.orEmpty(): List<JsonElement> = this?.toList().orEmpty()
private fun String?.isNotNullOrBlank(): Boolean = !this.isNullOrBlank()
internal fun String.isIOSMusicLocalHost(): Boolean {
    val host = lowercase().removePrefix("[").removeSuffix("]")
    if (host == "localhost" || host.endsWith(".local")) return true
    if (':' in host) return host == "::1" || host.startsWith("fc") || host.startsWith("fd") || host.startsWith("fe80:")
    val address = host.split('.').map { it.toIntOrNull() ?: return false }
    if (address.size != 4 || address.any { it !in 0..255 }) return false
    val (first, second) = address
    return first == 10 || first == 127 || (first == 192 && second == 168) ||
        (first == 172 && second in 16..31) || (first == 169 && second == 254)
}

private fun String.encodeHex(): String = encodeToByteArray().joinToString("") { byte ->
    (byte.toInt() and 0xff).toString(16).padStart(2, '0')
}

private fun String.decodeHex(): String {
    require(length % 2 == 0 && all { it.digitToIntOrNull(16) != null }) { "The Music add-on track id is invalid." }
    return ByteArray(length / 2) { index -> substring(index * 2, index * 2 + 2).toInt(16).toByte() }.decodeToString()
}

private fun String.musicMatchKey(): String = lowercase().filter(Char::isLetterOrDigit)

private fun durationSeconds(value: String): Int {
    val parts = value.trim().split(':').mapNotNull(String::toIntOrNull)
    if (parts.isEmpty() || parts.size > 3) return 0
    return parts.fold(0) { total, part ->
        if (part !in 0..59 && parts.size > 1) return 0
        total * 60 + part
    }
}

private fun String.encodePathPart(): String = buildString {
    val allowed = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
    encodeToByteArray().forEach { byte ->
        val value = byte.toInt() and 0xff
        val char = value.toChar()
        if (value < 128 && char in allowed) append(char)
        else append('%').append(value.toString(16).uppercase().padStart(2, '0'))
    }
}
