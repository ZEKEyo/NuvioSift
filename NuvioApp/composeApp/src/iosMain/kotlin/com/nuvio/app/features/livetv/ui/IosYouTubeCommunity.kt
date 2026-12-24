package com.nuvio.app.features.livetv.ui

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.coroutines.CancellationException
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import platform.Foundation.NSFileManager
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSURL
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fwrite

internal data class IosSponsorBlockSegment(
    val category: String,
    val startMs: Long,
    val endMs: Long,
)

internal data class IosYouTubeBranding(
    val title: String? = null,
    val thumbnailUrl: String? = null,
)

internal object IosYouTubeCommunity {
    val sponsorCategories = listOf(
        "sponsor" to "Sponsor",
        "selfpromo" to "Self-promotion",
        "interaction" to "Like and subscribe reminders",
        "intro" to "Intros",
        "outro" to "Outros and end cards",
        "preview" to "Previews and recaps",
        "music_offtopic" to "Non-music parts",
        "filler" to "Filler",
    )
    val defaultSponsorCategories = setOf("sponsor", "selfpromo", "interaction")

    private val cacheDirectory = "${NSHomeDirectory()}/Library/Caches/NuvioDeArrow"
    private val brandingCache = mutableMapOf<String, IosYouTubeBranding?>()
    private val sponsorCache = mutableMapOf<String, List<IosSponsorBlockSegment>>()
    private val client by lazy {
        HttpClient(Darwin) {
            expectSuccess = false
            install(HttpTimeout) {
                requestTimeoutMillis = 15_000
                connectTimeoutMillis = 8_000
                socketTimeoutMillis = 12_000
            }
        }
    }

    suspend fun branding(videoId: String): IosYouTubeBranding? {
        if (!videoId.matches(Regex("^[A-Za-z0-9_-]{11}$"))) return null
        if (brandingCache.containsKey(videoId)) return brandingCache[videoId]
        val url = URLBuilder("https://sponsor.ajay.app/api/branding").apply {
            parameters.append("videoID", videoId)
        }.buildString()
        val response = client.get(url)
        if (response.status.value !in 200..299) return null
        val root = try {
            Json.parseToJsonElement(response.bodyAsText()) as? JsonObject
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: return null
        val title = (root["titles"] as? JsonArray).orEmpty()
            .asSequence()
            .mapNotNull { it as? JsonObject }
            .firstOrNull { row -> row.isTrustedSubmission() && row["original"] != JsonPrimitive(true) }
            ?.string("title")
            ?.takeIf(String::isNotBlank)

        val thumbnail = (root["thumbnails"] as? JsonArray).orEmpty()
            .asSequence()
            .mapNotNull { it as? JsonObject }
            .firstOrNull { row -> row.isTrustedSubmission() && row["original"] != JsonPrimitive(true) }
            ?.number("timestamp")
            ?.takeIf { it >= 0.0 }
            ?.let { timestamp -> fetchDeArrowThumbnail(videoId, timestamp) }
        return IosYouTubeBranding(title, thumbnail).also { brandingCache[videoId] = it }
    }

    suspend fun sponsorSegments(videoId: String, categories: Set<String>): List<IosSponsorBlockSegment> {
        if (!videoId.matches(Regex("^[A-Za-z0-9_-]{11}$")) || categories.isEmpty()) return emptyList()
        val selected = categories.filter { category -> sponsorCategories.any { it.first == category } }.sorted()
        if (selected.isEmpty()) return emptyList()
        val cacheKey = "$videoId:${selected.joinToString(",")}"
        sponsorCache[cacheKey]?.let { return it }
        val url = URLBuilder("https://sponsor.ajay.app/api/skipSegments").apply {
            parameters.append("videoID", videoId)
            parameters.append("categories", JsonArray(selected.map { JsonPrimitive(it) }).toString())
        }.buildString()
        val response = client.get(url)
        if (response.status.value !in 200..299) return emptyList()
        val rows = try {
            Json.parseToJsonElement(response.bodyAsText()) as? JsonArray
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: return emptyList()
        val segments = rows.mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            val category = row.string("category")?.takeIf { it in selected } ?: return@mapNotNull null
            val action = row.string("actionType") ?: row.string("action")
            if (action != null && action != "skip") return@mapNotNull null
            val times = row["segment"] as? JsonArray ?: return@mapNotNull null
            val start = times.getOrNull(0).numberOrNull() ?: return@mapNotNull null
            val end = times.getOrNull(1).numberOrNull() ?: return@mapNotNull null
            if (start < 0.0 || end <= start) return@mapNotNull null
            IosSponsorBlockSegment(category, (start * 1_000.0).toLong(), (end * 1_000.0).toLong())
        }.sortedBy(IosSponsorBlockSegment::startMs)
        sponsorCache[cacheKey] = segments
        return segments
    }

    @OptIn(ExperimentalForeignApi::class)
    private suspend fun fetchDeArrowThumbnail(videoId: String, timestamp: Double): String? {
        val directory = cacheDirectory
        NSFileManager.defaultManager.createDirectoryAtPath(
            path = directory,
            withIntermediateDirectories = true,
            attributes = null,
            error = null,
        )
        val cached = listOf("jpg", "png", "webp")
            .map { ext -> "$directory/$videoId.$ext" }
            .firstOrNull { NSFileManager.defaultManager.fileExistsAtPath(it) }
        if (cached != null) return NSURL.fileURLWithPath(cached).absoluteString
        val url = URLBuilder("https://dearrow-thumb.ajay.app/api/v1/getThumbnail").apply {
            parameters.append("videoID", videoId)
            parameters.append("time", timestamp.toString())
        }.buildString()
        val response = client.get(url)
        if (response.status.value != 200) return null
        val contentType = response.headers[HttpHeaders.ContentType].orEmpty().lowercase()
        if (!contentType.startsWith("image/")) return null
        val bytes = try {
            response.body<ByteArray>()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return null
        }.takeIf { it.isNotEmpty() && it.size <= 8 * 1024 * 1024 } ?: return null
        val extension = when {
            "png" in contentType -> "png"
            "webp" in contentType -> "webp"
            else -> "jpg"
        }
        val path = "$directory/$videoId.$extension"
        if (!bytes.writeToFile(path)) return null
        return NSURL.fileURLWithPath(path).absoluteString
    }

    private fun JsonObject.isTrustedSubmission(): Boolean =
        this["locked"] == JsonPrimitive(true) || number("votes")?.let { it >= 0.0 } == true

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.number(key: String): Double? = this[key].numberOrNull()

    private fun kotlinx.serialization.json.JsonElement?.numberOrNull(): Double? =
        (this as? JsonPrimitive)?.content?.toDoubleOrNull()

    @OptIn(ExperimentalForeignApi::class)
    private fun ByteArray.writeToFile(path: String): Boolean {
        if (isEmpty()) return false
        val file = fopen(path, "wb") ?: return false
        return try {
            usePinned { pinned -> fwrite(pinned.addressOf(0), 1.convert(), size.convert(), file).toLong() == size.toLong() }
        } finally {
            fclose(file)
        }
    }
}

internal object IosYouTubeCommunitySettings {
    var revision by mutableIntStateOf(0)
        private set

    fun changed() {
        revision++
    }
}
