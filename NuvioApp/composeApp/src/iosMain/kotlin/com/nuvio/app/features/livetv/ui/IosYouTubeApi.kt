package com.nuvio.app.features.livetv.ui

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.URLBuilder
import io.ktor.http.contentType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import com.nuvio.app.features.player.PlayerSettingsStorage
import com.nuvio.app.features.streams.StreamSubtitle
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.touch_youtube_search_all
import nuvio.composeapp.generated.resources.touch_youtube_search_channels
import nuvio.composeapp.generated.resources.touch_youtube_search_live
import nuvio.composeapp.generated.resources.touch_youtube_search_shorts
import nuvio.composeapp.generated.resources.touch_youtube_search_videos
import kotlin.random.Random
import kotlin.time.Clock

internal data class IosYouTubePlaylist(val id: String, val title: String, val videoCount: String)
internal data class IosYouTubeLibrary(
    val videos: List<IosVideoClip>,
    val playlists: List<IosYouTubePlaylist>,
    val continuation: String?,
    val playlistError: String? = null,
)
internal data class IosYouTubeVideoPage(
    val videos: List<IosVideoClip>,
    val continuation: String?,
    val channelTitle: String? = null,
)
private data class IosYouTubeBadgeState(val live: Boolean, val upcoming: Boolean)
private val YOUTUBE_BADGE_ROOTS = listOf(
    "badges",
    "thumbnailOverlays",
    "topStandaloneBadge",
    "topStandaloneBadgeRenderer",
    "metadataBadgeRenderer",
    "style",
)
internal data class IosYouTubeStoryboardFrame(
    val imageUrl: String,
    val column: Int,
    val row: Int,
    val columns: Int,
    val rows: Int,
)
internal data class IosYouTubeStoryboardLevel(
    val index: Int,
    val width: Int,
    val height: Int,
    val frameCount: Int,
    val columns: Int,
    val rows: Int,
    val intervalMs: Long,
    val name: String,
    val signature: String,
)
internal data class IosYouTubeStoryboard(
    val baseTemplate: String,
    val level: IosYouTubeStoryboardLevel,
) {
    fun frameAt(positionMs: Long, durationMs: Long): IosYouTubeStoryboardFrame? {
        val perSheet = level.columns * level.rows
        if (perSheet <= 0 || level.frameCount <= 0) return null
        val interval = level.intervalMs.takeIf { it > 0L }
            ?: durationMs.takeIf { it > 0L }?.div(level.frameCount.toLong())
            ?: return null
        val frameIndex = (positionMs.coerceAtLeast(0L) / interval)
            .coerceIn(0L, (level.frameCount - 1).toLong()).toInt()
        val sheetIndex = frameIndex / perSheet
        val frameInSheet = frameIndex % perSheet
        val sheetName = level.name.replace("\$M", sheetIndex.toString())
        val urlTemplate = baseTemplate
            .replace("\$L", level.index.toString())
            .replace("\$N", sheetName)
            .replace("\$M", sheetIndex.toString())
        val imageUrl = URLBuilder(urlTemplate).apply {
            parameters.append("sigh", level.signature)
        }.buildString()
        return IosYouTubeStoryboardFrame(
            imageUrl = imageUrl,
            column = frameInSheet % level.columns,
            row = frameInSheet / level.columns,
            columns = level.columns,
            rows = level.rows,
        )
    }
}
internal data class IosYouTubeFeedChannel(val name: String, val imageUrl: String, val id: String? = null)
internal data class IosYouTubeSubscriptions(
    val videos: List<IosVideoClip>,
    val shorts: List<IosVideoClip>,
    val topChannels: List<IosVideoClip>,
    val channels: List<IosVideoClip>,
    val continuation: String?,
    val relevant: List<IosVideoClip> = emptyList(),
    val relevantTitle: String? = null,
    val feedError: String? = null,
    val feedNotice: String? = null,
)
internal enum class IosYouTubeSearchFilter(
    val label: org.jetbrains.compose.resources.StringResource,
    val innerTubeParams: String?,
) {
    ALL(Res.string.touch_youtube_search_all, null),
    VIDEOS(Res.string.touch_youtube_search_videos, "EgIQAQ=="),
    SHORTS(Res.string.touch_youtube_search_shorts, "EgIQCQ=="),
    CHANNELS(Res.string.touch_youtube_search_channels, "EgIQAg=="),
    LIVE(Res.string.touch_youtube_search_live, "EgJAAQ=="),
}
internal data class IosYouTubeComment(
    val id: String,
    val author: String,
    val text: String,
    val likes: String,
    val age: String,
    val repliesContinuation: String?,
)
internal data class IosYouTubeCommentPage(val comments: List<IosYouTubeComment>, val continuation: String?)
internal data class IosYouTubeLiveChatMessage(val id: String, val author: String, val message: String)
internal data class IosYouTubeLiveChatPage(
    val messages: List<IosYouTubeLiveChatMessage>,
    val continuation: String?,
    val timeoutMs: Long = 5_000L,
)

private data class IosYouTubeHistoryTracking(
    val eventId: String,
    val visitorMonitoringData: String,
    val ofParam: String,
    val clientPlaybackNonce: String,
    val lastPositionMs: Long? = null,
    val lastReportedAtMs: Long = 0L,
    val lastRecordAtMs: Long = 0L,
    val finishedReported: Boolean = false,
)

private const val YOUTUBE_HISTORY_REPORT_INTERVAL_MS = 20_000L
private const val YOUTUBE_HISTORY_RECORD_RENEW_MS = 30 * 60_000L
private const val YOUTUBE_HISTORY_START_THRESHOLD_MS = 3 * 60_000L

private const val IOS_YOUTUBE_TV_USER_AGENT =
    "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/25.lts.30.1034943-gold (unlike Gecko), Unknown_TV_Unknown_0/Unknown (Unknown, Unknown)"

/** Authenticated TVHTML5 InnerTube calls used by both NuTube and the YouTube Music source. */
internal class IosYouTubeApi(private val accounts: IosYouTubeAccounts, private val profile: Int? = null) {
    private val channelMetadataLock = Mutex()
    private val channelMetadataCache = linkedMapOf<String, IosYouTubeFeedChannel?>()
    private val historyReportLock = Mutex()
    private val historyTracking = mutableMapOf<String, IosYouTubeHistoryTracking>()
    private val client by lazy {
        HttpClient(Darwin) {
            expectSuccess = false
            install(HttpTimeout) {
                requestTimeoutMillis = 25_000
                connectTimeoutMillis = 20_000
                socketTimeoutMillis = 20_000
            }
        }
    }

    suspend fun search(query: String): List<IosVideoClip> {
        require(query.isNotBlank()) { "Enter a search term." }
        return videos("search", buildJsonObject { put("query", query.trim().take(250)) })
    }

    suspend fun searchPage(query: String, filter: IosYouTubeSearchFilter = IosYouTubeSearchFilter.ALL): IosYouTubeVideoPage {
        require(query.isNotBlank()) { "Enter a search term." }
        val body = buildJsonObject {
            put("query", query.trim().take(250))
            filter.innerTubeParams?.let { put("params", it) }
        }
        return videoPage("search", body, requireSignIn = true, includeChannels = filter == IosYouTubeSearchFilter.CHANNELS)
    }

    suspend fun homePage(): IosYouTubeVideoPage =
        videoPage("browse", buildJsonObject { put("browseId", "FEwhat_to_watch") }, requireSignIn = false)

    suspend fun shortsPage(): IosYouTubeVideoPage {
        val page = videoPage("browse", buildJsonObject { put("browseId", "FEshorts") }, requireSignIn = false)
        return page.copy(videos = page.videos.filterNot { it.isLive }.map { it.copy(isShort = true) })
    }

    /** Loads YouTube's signed sprite-sheet recipe for the NuTube scrub preview. */
    suspend fun storyboard(videoId: String): IosYouTubeStoryboard? {
        if (!Regex("^[A-Za-z0-9_-]{11}$").matches(videoId)) return null
        val root = request("player", buildJsonObject { put("videoId", videoId) }, requireSignIn = false)
        val spec = (root as? JsonObject)?.obj("storyboards")
            ?.obj("playerStoryboardSpecRenderer")?.string("spec")
            ?.takeIf(String::isNotBlank) ?: return null
        val parts = spec.split('|')
        val baseTemplate = parts.firstOrNull()?.takeIf(String::isNotBlank) ?: return null
        val levels = parts.drop(1).mapIndexedNotNull { index, part ->
            val fields = part.split('#')
            if (fields.size < 8) return@mapIndexedNotNull null
            val width = fields[0].toIntOrNull() ?: return@mapIndexedNotNull null
            val height = fields[1].toIntOrNull() ?: return@mapIndexedNotNull null
            val frameCount = fields[2].toIntOrNull() ?: return@mapIndexedNotNull null
            val columns = fields[3].toIntOrNull() ?: return@mapIndexedNotNull null
            val rows = fields[4].toIntOrNull() ?: return@mapIndexedNotNull null
            val intervalMs = fields[5].toLongOrNull() ?: return@mapIndexedNotNull null
            val name = fields[6].takeIf(String::isNotBlank) ?: return@mapIndexedNotNull null
            val signature = fields[7].takeIf(String::isNotBlank) ?: return@mapIndexedNotNull null
            if (width <= 0 || height <= 0 || frameCount <= 0 || columns <= 0 || rows <= 0) return@mapIndexedNotNull null
            IosYouTubeStoryboardLevel(index, width, height, frameCount, columns, rows, intervalMs, name, signature)
        }
        val level = levels.maxByOrNull { it.width.toLong() * it.height.toLong() } ?: return null
        return IosYouTubeStoryboard(baseTemplate, level)
    }

    /** Resolve one YouTube caption track in the user's preferred subtitle language. */
    suspend fun preferredCaptionTrack(videoId: String): StreamSubtitle? {
        if (!Regex("^[A-Za-z0-9_-]{11}$").matches(videoId)) return null
        val player = request("player", buildJsonObject { put("videoId", videoId) }, requireSignIn = false) as? JsonObject
            ?: return null
        val rows = player.obj("captions")?.obj("playerCaptionsTracklistRenderer")
            ?.get("captionTracks") as? JsonArray ?: return null
        data class Candidate(val language: String, val name: String, val kind: String, val url: String)
        val candidates = rows.mapNotNull { item ->
            val row = item as? JsonObject ?: return@mapNotNull null
            val baseUrl = row.string("baseUrl").takeIf { it.startsWith("https://", ignoreCase = true) }
                ?: return@mapNotNull null
            val language = row.string("languageCode").trim().lowercase().takeIf(String::isNotBlank)
                ?: return@mapNotNull null
            val url = URLBuilder(baseUrl).apply { parameters.append("fmt", "vtt") }.buildString()
            Candidate(language, row.label("name").ifBlank { language }, row.string("kind"), url)
        }
        if (candidates.isEmpty()) return null
        val languages = listOf(
            PlayerSettingsStorage.loadPreferredSubtitleLanguage(),
            PlayerSettingsStorage.loadSecondaryPreferredSubtitleLanguage(),
        ).mapNotNull { raw ->
            raw?.trim()?.lowercase()?.substringBefore('-')?.substringBefore('_')
                ?.takeIf { it.isNotBlank() && it !in setOf("none", "device", "forced") }
        }
        val selected = languages.firstNotNullOfOrNull { preferred ->
            candidates.firstOrNull { it.language.substringBefore('-') == preferred }
        } ?: candidates.firstOrNull { it.kind != "asr" }
            ?: candidates.firstOrNull { it.language == "en" }
            ?: candidates.first()
        return StreamSubtitle(selected.url, selected.language, selected.name)
    }

    /**
     * Mirrors Android's signed-in watch-history update. The local iOS progress store remains the
     * source of truth for Continue Watching; these YouTube stats calls are best effort because
     * the endpoint and its player metadata are private and can change without notice.
     */
    suspend fun reportHistoryPosition(accountId: String, videoId: String, positionMs: Long, durationMs: Long) {
        if (!Regex("^[A-Za-z0-9_-]{11}$").matches(videoId) || positionMs < 1_000L || durationMs <= 0L) return
        historyReportLock.withLock {
            if (accounts.selected()?.id != accountId) return@withLock
            val key = "$accountId:$videoId"
            val now = Clock.System.now().toEpochMilliseconds()
            if (historyTracking[key] == null) {
                val player = request("player", buildJsonObject { put("videoId", videoId) }, requireSignIn = true)
                if (accounts.selected()?.id != accountId) return@withLock
                val watchTimeUrl = (player as? JsonObject)
                    ?.obj("playbackTracking")
                    ?.obj("videostatsWatchtimeUrl")
                    ?.string("baseUrl")
                    ?.takeIf(String::isNotBlank)
                    ?: return@withLock
                val parameters = URLBuilder(watchTimeUrl).parameters
                val newTracking = IosYouTubeHistoryTracking(
                    eventId = parameters["ei"].orEmpty(),
                    visitorMonitoringData = parameters["vm"].orEmpty(),
                    ofParam = parameters["of"].orEmpty(),
                    clientPlaybackNonce = newClientPlaybackNonce(),
                )
                if (newTracking.eventId.isBlank() || newTracking.visitorMonitoringData.isBlank() || newTracking.ofParam.isBlank()) {
                    return@withLock
                }
                historyTracking[key] = newTracking
            }

            val almostFinished = durationMs - positionMs < durationMs * 5L / 100L
            val previous = historyTracking[key] ?: return@withLock
            if (!almostFinished && now - previous.lastReportedAtMs < YOUTUBE_HISTORY_REPORT_INTERVAL_MS) return@withLock
            val auth = accounts.auth() ?: return@withLock
            if (accounts.selected()?.id != accountId) return@withLock
            val positionSeconds = positionMs / 1_000f
            val durationSeconds = durationMs / 1_000f
            val oldPositionSeconds = previous.lastPositionMs?.div(1_000f)
                ?: if (positionMs < YOUTUBE_HISTORY_START_THRESHOLD_MS) 0f else positionSeconds

            if (almostFinished) {
                if (!previous.finishedReported) {
                    sendHistoryStats(
                        "https://www.youtube.com/api/stats/playback?ns=yt&ver=2",
                        auth,
                        listOf("final" to "1", "docid" to videoId,
                            "cpn" to previous.clientPlaybackNonce, "ei" to previous.eventId,
                            "vm" to previous.visitorMonitoringData, "of" to previous.ofParam),
                    )
                    sendHistoryStats(
                        "https://www.youtube.com/api/stats/watchtime?ns=yt&ver=2&final=1",
                        auth,
                        listOf("docid" to videoId, "st" to durationSeconds.toString(),
                            "et" to durationSeconds.toString(), "cmt" to durationSeconds.toString(),
                            "cpn" to previous.clientPlaybackNonce, "ei" to previous.eventId,
                            "vm" to previous.visitorMonitoringData, "of" to previous.ofParam),
                    )
                }
                historyTracking[key] = previous.copy(
                    lastPositionMs = positionMs,
                    lastReportedAtMs = now,
                    lastRecordAtMs = now,
                    finishedReported = true,
                )
                return@withLock
            }

            if (previous.lastRecordAtMs == 0L || now - previous.lastRecordAtMs >= YOUTUBE_HISTORY_RECORD_RENEW_MS) {
                sendHistoryStats(
                    "https://www.youtube.com/api/stats/playback?ns=yt&ver=2",
                    auth,
                    listOf("docid" to videoId,
                        "len" to durationSeconds.toString(), "cmt" to oldPositionSeconds.toString(),
                        "cpn" to previous.clientPlaybackNonce, "ei" to previous.eventId,
                        "vm" to previous.visitorMonitoringData, "of" to previous.ofParam),
                )
            }
            sendHistoryStats(
                "https://www.youtube.com/api/stats/watchtime?ns=yt&ver=2",
                auth,
                listOf("docid" to videoId, "len" to durationSeconds.toString(),
                    "st" to oldPositionSeconds.toString(), "et" to positionSeconds.toString(),
                    "cmt" to positionSeconds.toString(), "cpn" to previous.clientPlaybackNonce,
                    "ei" to previous.eventId, "vm" to previous.visitorMonitoringData, "of" to previous.ofParam),
            )
            historyTracking[key] = previous.copy(
                lastPositionMs = positionMs,
                lastReportedAtMs = now,
                lastRecordAtMs = if (previous.lastRecordAtMs == 0L || now - previous.lastRecordAtMs >= YOUTUBE_HISTORY_RECORD_RENEW_MS) now else previous.lastRecordAtMs,
            )
        }
    }

    private suspend fun sendHistoryStats(baseUrl: String, auth: IosYouTubeAuth, params: List<Pair<String, String>>) {
        val url = URLBuilder(baseUrl).apply {
            params.forEach { (name, value) -> parameters.append(name, value) }
        }.buildString()
        val response = client.get(url) {
            header("Authorization", "Bearer ${auth.accessToken}")
            header("User-Agent", IOS_YOUTUBE_TV_USER_AGENT)
            header("Referer", "https://www.youtube.com/tv")
            header("X-YouTube-Client-Name", "7")
            header("X-YouTube-Client-Version", auth.clientVersion)
            auth.pageIdToken.takeIf(String::isNotBlank)?.let { header("X-Goog-PageId", it) }
        }
        if (response.status.value == 401) accounts.invalidateAccessToken(auth.accessToken)
        check(response.status.value in 200..299) {
            "YouTube playback history request returned HTTP ${response.status.value}."
        }
    }

    private fun newClientPlaybackNonce(): String {
        val hex = "0123456789abcdef"
        return Random.nextBytes(12).joinToString("") { byte ->
            val value = byte.toInt() and 0xff
            "${hex[value shr 4]}${hex[value and 0x0f]}"
        }
    }

    suspend fun categoryPage(browseId: String): IosYouTubeVideoPage =
        videoPage("browse", buildJsonObject { put("browseId", browseId) }, requireSignIn = false)

    suspend fun channelPage(
        channelId: String,
        sourceBrowseId: String? = null,
        sourceBrowseParams: String? = null,
    ): IosYouTubeVideoPage {
        require(channelId.startsWith("UC") && channelId.length > 2) { "This channel cannot be opened." }
        val candidatePages = mutableListOf<JsonElement>()
        // Match MediaServiceCore's BrowseApiHelper.getChannelVideosQuery(clientTV, channelId).
        // A plain channel browse returns the channel shell; the Videos tab needs its fixed params.
        val videosParams = "EgZ2aWRlb3PyBgQKAjoA"
        // Preserve the exact browse endpoint from the Android TabMediaItem. Some channel tabs
        // use a playlist-style id; the canonical UC id remains the fallback for the Videos tab.
        val browseId = sourceBrowseId?.takeIf(String::isNotBlank) ?: channelId
        val requireAccountContext = accounts.selected() != null
        var videoQuerySucceeded = false
        var lastVideoQueryFailure: Exception? = null
        suspend fun tryBrowse(body: JsonObject, videosQuery: Boolean = false): JsonElement? = try {
            request("browse", body, requireSignIn = requireAccountContext).also {
                if (videosQuery) videoQuerySucceeded = true
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (videosQuery) lastVideoQueryFailure = failure
            null
        }

        val sourceParams = sourceBrowseParams?.takeIf(String::isNotBlank) ?: videosParams
        tryBrowse(buildJsonObject {
            put("browseId", browseId)
            put("params", sourceParams)
        }, videosQuery = true)?.let(candidatePages::add)
        if (browseId != channelId || sourceParams != videosParams) {
            tryBrowse(buildJsonObject {
                put("browseId", channelId)
                put("params", videosParams)
            }, videosQuery = true)?.let(candidatePages::add)
        }

        // The channel shell is useful for its display title and any endpoint-specific params, but
        // it is optional: the Videos-tab query above should still work if the shell request fails.
        val root = tryBrowse(buildJsonObject { put("browseId", channelId) })
        val tabEndpoint = root?.let(::findChannelVideosEndpoint)
        if (candidatePages.none { parseVideos(it).isNotEmpty() } && tabEndpoint != null &&
            (tabEndpoint.first != channelId || tabEndpoint.second != videosParams)
        ) {
            tryBrowse(buildJsonObject {
                put("browseId", tabEndpoint.first)
                tabEndpoint.second.takeIf(String::isNotBlank)?.let { put("params", it) }
            }, videosQuery = true)?.let(candidatePages::add)
        }
        // YouTube's stable uploads playlist is UC… -> UU…. InnerTube browse uses playlist ids
        // with a VL prefix; bare UU… can return a successful but empty channel shell.
        if (candidatePages.none { parseVideos(it).isNotEmpty() }) {
            tryBrowse(buildJsonObject {
                put("browseId", "VL" + "UU" + channelId.removePrefix("UC"))
            }, videosQuery = true)?.let(candidatePages::add)
        }
        if (!videoQuerySucceeded) {
            error(lastVideoQueryFailure?.message ?: "YouTube could not load this channel's videos.")
        }
        root?.let(candidatePages::add)
        // A channel's Videos tab can return an empty shell with a continuation token. Prefer a
        // page that actually contains uploads so that shell doesn't hide the stable UU… feed.
        val uploadsPage = candidatePages.firstOrNull { parseVideos(it).isNotEmpty() }
            ?: candidatePages.firstOrNull { continuation(it) != null }
            ?: candidatePages.firstOrNull()
            ?: error("YouTube could not load this channel's videos.")
        val channelTitle = root?.let(::parseFeedChannel)?.name?.takeIf(String::isNotBlank)
        return IosYouTubeVideoPage(parseVideos(uploadsPage), continuation(uploadsPage), channelTitle)
    }

    /** Resolve channel byline and artwork for feed cards, including cards that omit channel IDs. */
    suspend fun feedChannel(channelId: String, videoId: String = ""): IosYouTubeFeedChannel? = channelMetadataLock.withLock {
        val knownChannelId = channelId.takeIf { it.startsWith("UC") && it.length > 2 }
        val videoKey = videoId.takeIf(String::isNotBlank)?.let { "video:$it" }
        val initialKey = knownChannelId?.let { "channel:$it" } ?: videoKey ?: return null
        // Match the upstream FeedChannels cache: a failed or incomplete lookup is not a
        // permanent answer. YouTube sometimes returns an empty channel shell before the
        // account-scoped feed has finished settling; later cards should be allowed to retry.
        channelMetadataCache[initialKey]?.let { return it }

        var resolvedId = knownChannelId
        var fallbackName = ""
        var fallbackImage = ""
        if (resolvedId == null && !videoId.isNullOrBlank()) {
            val details = try {
                val player = request("player", buildJsonObject { put("videoId", videoId) }, requireSignIn = false)
                findVideoDetails(player)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            resolvedId = details?.channelId?.takeIf { it.startsWith("UC") && it.length > 2 }
            fallbackName = details?.author.orEmpty()
            fallbackImage = details?.imageUrl.orEmpty()
        }

        val channelKey = resolvedId?.let { "channel:$it" }
        if (channelKey != null) {
            val cached = channelMetadataCache[channelKey]
            if (cached != null) {
                channelMetadataCache[initialKey] = cached
                return cached
            }
        }
        val channel = if (resolvedId != null) {
            try {
                val page = request("browse", buildJsonObject { put("browseId", resolvedId) }, requireSignIn = false)
                parseFeedChannel(page)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        } else null
        val details = when {
            channel != null -> channel.copy(
                name = channel.name.ifBlank { fallbackName },
                imageUrl = channel.imageUrl.ifBlank { fallbackImage },
                id = resolvedId,
            )
            fallbackName.isNotBlank() || fallbackImage.isNotBlank() -> IosYouTubeFeedChannel(fallbackName, fallbackImage, resolvedId)
            else -> null
        }
        if (details != null && (details.name.isNotBlank() || details.imageUrl.isNotBlank())) {
            channelMetadataCache[initialKey] = details
            if (channelKey != null) channelMetadataCache[channelKey] = details
        }
        while (channelMetadataCache.size > 256) channelMetadataCache.entries.iterator().run { next(); remove() }
        details
    }

    private data class IosYouTubeVideoAuthor(val channelId: String?, val author: String, val imageUrl: String)

    private fun findVideoDetails(root: JsonElement): IosYouTubeVideoAuthor? {
        var found: IosYouTubeVideoAuthor? = null
        fun visit(value: JsonElement, depth: Int) {
            if (found != null || depth > 28) return
            when (value) {
                is JsonArray -> value.forEach { visit(it, depth + 1) }
                is JsonObject -> {
                    val details = value["videoDetails"] as? JsonObject
                    if (details != null) {
                        found = IosYouTubeVideoAuthor(
                            channelId = details.string("channelId").takeIf(String::isNotBlank),
                            author = details.string("author"),
                            imageUrl = details.obj("authorThumbnail")?.let(::bestThumbnail).orEmpty(),
                        )
                    } else value.values.forEach { visit(it, depth + 1) }
                }
                else -> Unit
            }
        }
        visit(root, 0)
        return found
    }

    suspend fun continuationPage(
        token: String,
        requireSignIn: Boolean = true,
        filter: IosYouTubeSearchFilter = IosYouTubeSearchFilter.ALL,
    ): IosYouTubeVideoPage = videoPage(
        "browse",
        buildJsonObject { put("continuation", token) },
        requireSignIn = requireSignIn,
        includeChannels = filter == IosYouTubeSearchFilter.CHANNELS,
    )

    suspend fun subscriptionsPage(): IosYouTubeVideoPage =
        videoPage("browse", buildJsonObject { put("browseId", "FEsubscriptions") }, requireSignIn = true)

    suspend fun subscriptionsData(): IosYouTubeSubscriptions {
        var lastFailure: Exception? = null
        var lastEmpty: IosYouTubeSubscriptions? = null
        repeat(3) { attempt ->
            try {
                val root = request("browse", buildJsonObject { put("browseId", "FEsubscriptions") }, requireSignIn = true)
                val parsed = try {
                    parseSubscriptions(root)
                } catch (failure: Exception) {
                    val fallbackVideos = parseVideos(root)
                    if (fallbackVideos.isEmpty()) throw failure
                    IosYouTubeSubscriptions(
                        videos = fallbackVideos,
                        shorts = emptyList(),
                        topChannels = emptyList(),
                        channels = emptyList(),
                        continuation = continuation(root),
                    )
                }
                // Android's BrowseService2.continueIfNeededTV eagerly follows up to ten
                // continuations while its first subscriptions page has 60 or fewer items.
                // The first TV response often carries channel tabs and shelves but leaves the
                // newest-video grid behind a continuation, so mirror that initial fill here.
                val combinedVideos = parsed.videos.toMutableList()
                val seenContinuations = mutableSetOf<String>()
                var continuationToken = parsed.continuation
                var continuationFailure: Exception? = null
                var continuationPages = 0
                while (continuationPages < 10) {
                    val token = continuationToken?.takeIf(String::isNotBlank) ?: break
                    if (combinedVideos.size > 60 || !seenContinuations.add(token)) break
                    continuationPages++
                    try {
                        val next = continuationPage(token, requireSignIn = true)
                        combinedVideos += next.videos
                        continuationToken = next.continuation?.takeIf { it !in seenContinuations }
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        continuationFailure = failure
                        continuationToken = null
                    }
                    if (continuationFailure != null) break
                }
                val filled = parsed.copy(
                    videos = combinedVideos.distinctBy { it.id },
                    continuation = continuationToken,
                    feedError = continuationFailure?.message?.takeIf(String::isNotBlank),
                )
                if (filled.videos.isNotEmpty() || filled.shorts.isNotEmpty() || filled.relevant.isNotEmpty()) return filled

                // The TV renderer parser deliberately keeps the selected All tab and its shelves
                // separate. If YouTube moves its videos into another nested renderer, retain the
                // channel data and use the same recursive renderer walk as the ordinary feed.
                val nonLatestIds = (parsed.shorts + parsed.relevant).mapTo(mutableSetOf()) { it.id }
                val fallbackVideos = parseVideos(root).filterNot { it.id in nonLatestIds }
                if (fallbackVideos.isNotEmpty()) return filled.copy(
                    videos = fallbackVideos,
                    continuation = continuationToken ?: continuation(root),
                )
                lastEmpty = filled
                if (attempt < 2) kotlinx.coroutines.delay(300L * (attempt + 1))
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                lastFailure = failure
                if (attempt < 2) kotlinx.coroutines.delay(300L * (attempt + 1))
            }
        }
        val emptyFeed = lastEmpty ?: throw lastFailure ?: IllegalStateException("Could not load YouTube subscriptions.")
        val channelUploads = fallbackSubscriptionVideos(emptyFeed.topChannels + emptyFeed.channels)
        if (channelUploads.isNotEmpty()) {
            return emptyFeed.copy(
                videos = channelUploads,
                continuation = null,
                feedNotice = "Showing recent uploads from up to four subscribed channels because YouTube returned an empty combined feed.",
            )
        }
        return emptyFeed.copy(
            feedError = emptyFeed.feedError ?: lastFailure?.message?.takeIf(String::isNotBlank)
                ?: if (emptyFeed.channels.isNotEmpty() || emptyFeed.topChannels.isNotEmpty()) {
                    "YouTube returned your subscribed channels but no recent uploads from the subscription feed. Refresh or open a channel to retry."
                } else {
                    "YouTube returned no channels or videos for the authenticated Subscriptions feed. Refresh or switch accounts to retry."
                },
        )
    }

    /**
     * TV's combined FEsubscriptions response occasionally omits its video grid while retaining
     * the account's channel tabs. Match Android's channel uploads request for a small fallback
     * set so a valid account feed does not become a silent empty page.
     */
    private suspend fun fallbackSubscriptionVideos(channels: List<IosVideoClip>): List<IosVideoClip> {
        val targets = channels.filter { it.channelId.startsWith("UC") }
            .distinctBy(IosVideoClip::channelId)
            .take(4)
        if (targets.isEmpty()) return emptyList()
        return supervisorScope {
            targets.map { channel ->
                async {
                    try {
                        channelPage(channel.channelId, channel.sourceBrowseId, channel.sourceBrowseParams)
                            .videos
                            .map { video ->
                                video.copy(
                                    channel = video.channel.ifBlank { channel.title },
                                    channelId = video.channelId.ifBlank { channel.channelId },
                                )
                            }
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
            }.awaitAll().flatten().distinctBy(IosVideoClip::id)
        }
    }

    suspend fun historyPage(): IosYouTubeVideoPage =
        videoPage("browse", buildJsonObject { put("browseId", "FEhistory") }, requireSignIn = true)

    suspend fun watchLaterPage(): IosYouTubeVideoPage =
        videoPage("browse", buildJsonObject { put("browseId", "VLWL") }, requireSignIn = true)

    suspend fun subscriptions(): List<IosVideoClip> =
        videos("browse", buildJsonObject { put("browseId", "FEsubscriptions") })

    suspend fun history(): List<IosVideoClip> =
        videos("browse", buildJsonObject { put("browseId", "FEhistory") })

    suspend fun watchLater(): List<IosVideoClip> =
        videos("browse", buildJsonObject { put("browseId", "VLWL") })

    suspend fun library(): IosYouTubeLibrary {
        val root = request("browse", buildJsonObject { put("browseId", "FElibrary") })
        val library = parseLibrary(root)
        val playlistResult = try {
            parseLibrary(request("browse", buildJsonObject { put("browseId", "FEplaylist_aggregation") }, requireSignIn = true))
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            return library.copy(playlistError = failure.message ?: "Could not load YouTube playlists.")
        }
        return library.copy(
            playlists = (playlistResult.playlists + library.playlists).distinctBy { it.id },
        )
    }

    suspend fun playlistPage(playlistId: String): IosYouTubeVideoPage =
        videoPage("browse", buildJsonObject { put("browseId", "VL${playlistId.removePrefix("VL")}") })

    suspend fun commentsPage(videoId: String, token: String? = null): IosYouTubeCommentPage {
        val body = buildJsonObject {
            if (token == null) put("videoId", videoId) else put("continuation", token)
        }
        val root = request("next", body, requireSignIn = false)
        return IosYouTubeCommentPage(parseComments(root), continuation(root))
    }

    /** Loads the TV watch-page chat key, then polls the same InnerTube continuation Android uses. */
    suspend fun liveChatPage(videoId: String, token: String? = null): IosYouTubeLiveChatPage {
        require(Regex("^[A-Za-z0-9_-]{11}$").matches(videoId)) { "This video has no live chat." }
        val root = if (token.isNullOrBlank()) {
            request("next", buildJsonObject { put("videoId", videoId) }, requireSignIn = false)
        } else {
            request("live_chat/get_live_chat", buildJsonObject {
                put("continuation", token)
                putJsonObject("webClientInfo") { put("isDocumentHidden", false) }
            }, requireSignIn = false)
        }
        val chat = if (token.isNullOrBlank()) {
            findLiveChatRenderer(root)
        } else {
            (root as? JsonObject)?.obj("continuationContents")?.obj("liveChatContinuation")
                ?: findObject(root, "liveChatContinuation")
        } ?: return IosYouTubeLiveChatPage(emptyList(), null)
        if (token.isNullOrBlank()) {
            return IosYouTubeLiveChatPage(emptyList(), chatContinuation(chat), timeoutMs = 2_000L)
        }
        val messages = (chat["actions"] as? JsonArray).orEmpty().mapNotNull { actionElement ->
            val action = actionElement as? JsonObject ?: return@mapNotNull null
            val item = action.obj("addChatItemAction")?.obj("item") ?: return@mapNotNull null
            val renderer = sequenceOf(
                "liveChatTextMessageRenderer",
                "liveChatPaidMessageRenderer",
                "liveChatPaidStickerRenderer",
                "liveChatMembershipItemRenderer",
            ).firstNotNullOfOrNull { item[it] as? JsonObject } ?: return@mapNotNull null
            val id = renderer.string("id").takeIf(String::isNotBlank) ?: return@mapNotNull null
            val author = renderer["authorName"]?.readText().orEmpty().ifBlank { "YouTube user" }
            val message = renderer["message"]?.readText().orEmpty()
                .ifBlank { renderer["purchaseAmountText"]?.readText().orEmpty() }
            message.takeIf(String::isNotBlank)?.let { IosYouTubeLiveChatMessage(id, author, it) }
        }
        return IosYouTubeLiveChatPage(
            messages = messages,
            continuation = chatContinuation(chat),
            timeoutMs = chatTimeoutMs(chat),
        )
    }

    private fun chatContinuation(value: JsonObject): String? =
        (value["continuations"] as? JsonArray).orEmpty().firstNotNullOfOrNull { element ->
            val row = element as? JsonObject ?: return@firstNotNullOfOrNull null
            sequenceOf("timedContinuationData", "invalidationContinuationData", "reloadContinuationData")
                .firstNotNullOfOrNull { row.obj(it)?.string("continuation")?.takeIf(String::isNotBlank) }
        }

    private fun chatTimeoutMs(value: JsonObject): Long =
        (value["continuations"] as? JsonArray).orEmpty().firstNotNullOfOrNull { element ->
            val row = element as? JsonObject ?: return@firstNotNullOfOrNull null
            sequenceOf("timedContinuationData", "invalidationContinuationData")
                .firstNotNullOfOrNull { row.obj(it)?.string("timeoutMs")?.toLongOrNull() }
        }?.coerceIn(1_000L, 30_000L) ?: 5_000L

    private fun findLiveChatRenderer(root: JsonElement): JsonObject? =
        (root as? JsonObject)?.obj("contents")?.obj("twoColumnWatchNextResults")
            ?.obj("conversationBar")?.obj("liveChatRenderer")
            ?: findObject(root, "liveChatRenderer")

    private fun findObject(root: JsonElement, key: String, depth: Int = 0): JsonObject? {
        if (depth > 40) return null
        return when (root) {
            is JsonArray -> root.firstNotNullOfOrNull { findObject(it, key, depth + 1) }
            is JsonObject -> (root[key] as? JsonObject)
                ?: root.values.firstNotNullOfOrNull { findObject(it, key, depth + 1) }
            else -> null
        }
    }

    suspend fun setVideoRating(videoId: String, rating: String) {
        require(rating in setOf("like", "dislike", "remove"))
        val endpoint = when (rating) {
            "like" -> "like/like"
            "dislike" -> "like/dislike"
            else -> "like/removelike"
        }
        request(endpoint, buildJsonObject { putJsonObject("target") { put("videoId", videoId) } })
    }

    suspend fun setCommentRating(commentId: String, rating: String) {
        require(commentId.isNotBlank() && rating in setOf("like", "remove"))
        request(
            if (rating == "like") "like/like" else "like/removelike",
            buildJsonObject { putJsonObject("target") { put("commentId", commentId) } },
        )
    }

    suspend fun setChannelSubscription(channelId: String, subscribed: Boolean) {
        require(channelId.startsWith("UC") && channelId.length > 2) { "This channel cannot be subscribed to." }
        val endpoint = if (subscribed) "subscription/subscribe" else "subscription/unsubscribe"
        request(endpoint, buildJsonObject {
            put("channelIds", kotlinx.serialization.json.buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive(channelId)) })
        })
    }

    suspend fun addVideoToPlaylist(playlistId: String, videoId: String) {
        require(playlistId.isNotBlank() && IosVideoLibrary.isVideoId(videoId))
        request("playlist/edit", buildJsonObject {
            put("playlistId", playlistId.removePrefix("VL"))
            put("actions", kotlinx.serialization.json.buildJsonArray {
                add(buildJsonObject {
                    put("action", "ACTION_ADD_VIDEO")
                    put("addedVideoId", videoId)
                })
            })
        })
    }

    private suspend fun videos(endpoint: String, body: JsonObject): List<IosVideoClip> =
        parseVideos(request(endpoint, body))

    private suspend fun videoPage(
        endpoint: String,
        body: JsonObject,
        requireSignIn: Boolean = true,
        includeChannels: Boolean = false,
    ): IosYouTubeVideoPage {
        val root = request(endpoint, body, requireSignIn)
        return withContext(Dispatchers.Default) {
            IosYouTubeVideoPage(parseVideos(root, includeChannels), continuation(root))
        }
    }

    private suspend fun request(
        endpoint: String,
        body: JsonObject,
        requireSignIn: Boolean = true,
        retryUnauthorized: Boolean = true,
    ): JsonElement {
        val auth = try {
            accounts.auth()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (requireSignIn) throw failure else null
        }
        if (requireSignIn && auth == null) error("Sign in to YouTube to browse this account library.")
        val publicConfig = if (auth == null) accounts.apiConfiguration() else null
        val apiKey = auth?.apiKey ?: publicConfig?.apiKey.orEmpty()
        val version = auth?.clientVersion ?: publicConfig?.clientVersion.orEmpty()
        val visitorData = auth?.visitorData ?: publicConfig?.visitorData.orEmpty()
        val region = profile?.let {
            IosMediaStorage.readStringPreference(it, "nutube", "content_region", "")
        }.orEmpty().trim().uppercase().takeIf { it.matches(Regex("^[A-Z]{2}$")) }
        require(apiKey.isNotBlank()) { "YouTube did not provide its InnerTube API key." }
        val url = URLBuilder("https://www.youtube.com/youtubei/v1/" + endpoint).apply {
            parameters.append("key", apiKey)
            parameters.append("prettyPrint", "false")
        }.buildString()
        val contextualBody = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "TVHTML5")
                    put("clientVersion", version)
                    put("clientScreen", "WATCH")
                    put("userAgent", IOS_YOUTUBE_TV_USER_AGENT)
                    put("hl", "en")
                    put("acceptLanguage", "en-US,en")
                    region?.let {
                        put("gl", it)
                        put("acceptRegion", it)
                    }
                    put("utcOffsetMinutes", "0")
                    visitorData.takeIf(String::isNotBlank)?.let { put("visitorData", it) }
                    putJsonObject("tvAppInfo") {
                        put("appQuality", "TV_APP_QUALITY_FULL_ANIMATION")
                        put("zylonLeftNav", true)
                    }
                    put("webpSupport", false)
                    put("animatedWebpSupport", true)
                }
                putJsonObject("request") { put("useSsl", true) }
                putJsonObject("user") {
                    put("enableSafetyMode", false)
                    put("lockedSafetyMode", false)
                }
            }
            put("racyCheckOk", true)
            put("contentCheckOk", true)
            body.forEach { (key, value) -> put(key, value) }
        }
        val response = client.post(url) {
            auth?.let { header("Authorization", "Bearer " + it.accessToken) }
            header("User-Agent", IOS_YOUTUBE_TV_USER_AGENT)
            header("Referer", "https://www.youtube.com/tv")
            header("X-YouTube-Client-Name", "7")
            header("X-YouTube-Client-Version", version)
            if (auth != null) {
                auth.pageIdToken.takeIf(String::isNotBlank)?.let { pageId -> header("X-Goog-PageId", pageId) }
            }
            header("Origin", "https://www.youtube.com")
            header("Accept-Language", "en-US,en;q=0.9")
            contentType(ContentType.Application.Json)
            setBody(contextualBody.toString())
        }
        val raw = response.bodyAsText()
        require(raw.length <= 12 * 1024 * 1024) { "YouTube returned an oversized account library." }
        if (response.status.value == 401 && auth != null && retryUnauthorized) {
            accounts.invalidateAccessToken(auth.accessToken)
            return request(endpoint, body, requireSignIn, retryUnauthorized = false)
        }
        check(response.status.value in 200..299) { "YouTube $endpoint request returned HTTP " + response.status.value + "." }
        return withContext(Dispatchers.Default) {
            runCatching { Json.parseToJsonElement(raw) }
                .getOrElse { error("YouTube returned unreadable account data.") }
        }
    }

    private fun parseVideos(root: JsonElement, includeChannels: Boolean = false): List<IosVideoClip> {
        val found = linkedMapOf<String, IosVideoClip>()
        fun visit(value: JsonElement, depth: Int) {
            if (depth > 32 || found.size >= 250) return
            when (value) {
                is JsonArray -> value.forEach { visit(it, depth + 1) }
                is JsonObject -> {
                    val channelRenderer = if (includeChannels) sequenceOf(
                        "channelRenderer",
                        "gridChannelRenderer",
                        "compactChannelRenderer",
                    ).firstNotNullOfOrNull { value[it] as? JsonObject } else null
                    val renderer = sequenceOf(
                        "videoRenderer",
                        "gridVideoRenderer",
                        "compactVideoRenderer",
                        "pivotVideoRenderer",
                        "tvMusicVideoRenderer",
                        "playlistVideoRenderer",
                        "playlistPanelVideoRenderer",
                        "reelItemRenderer",
                    ).firstNotNullOfOrNull { value[it] as? JsonObject }
                    val shortsRenderer = value["shortsLockupViewModel"] as? JsonObject
                    val tileRenderer = value["tileRenderer"] as? JsonObject
                    val lockupRenderer = value["lockupViewModel"] as? JsonObject
                    when {
                        channelRenderer != null -> {
                            val id = channelRenderer.string("channelId").ifBlank { channelRenderer.browseChannelId() }
                            if (id.startsWith("UC") && id.length > 2) {
                                found[id] = IosVideoClip(
                                    id = id,
                                    title = channelRenderer.label("title")
                                        .ifBlank { channelRenderer.findText("title").orEmpty() }
                                        .ifBlank { "YouTube channel" },
                                    channel = channelRenderer.label("subscriberCountText"),
                                    channelId = id,
                                    thumbnailUrl = channelRenderer.thumbnailUrl(),
                                    isChannel = true,
                                    channelHandle = channelRenderer.label("channelHandleText").ifBlank { channelRenderer.findChannelHandle() },
                                    sourceBrowseId = channelRenderer.endpointBrowseId().takeIf(String::isNotBlank),
                                    sourceBrowseParams = channelRenderer.endpointBrowseParams().takeIf(String::isNotBlank),
                                )
                            }
                        }
                        shortsRenderer != null -> {
                            val id = shortsRenderer.findString("videoId").orEmpty().takeIf(IosVideoLibrary::isVideoId)
                            if (id != null) {
                                val metadata = shortsRenderer.obj("overlayMetadata")
                                found[id] = IosVideoClip(
                                    id = id,
                                    title = metadata?.label("primaryText").orEmpty().ifBlank { id },
                                    channel = metadata?.label("secondaryText").orEmpty(),
                                    isShort = true,
                                    thumbnailUrl = shortsRenderer.thumbnailUrl(),
                                )
                            }
                            shortsRenderer.values.forEach { visit(it, depth + 1) }
                        }
                        tileRenderer != null || lockupRenderer != null -> {
                            val modernRenderer = tileRenderer ?: lockupRenderer ?: return
                            val id = modernRenderer.findString("videoId").orEmpty().takeIf(IosVideoLibrary::isVideoId)
                            if (id != null) {
                                val badges = modernRenderer.badgeState()
                                val contentType = modernRenderer.findString("contentType").orEmpty()
                                val title = modernRenderer.findText("title").orEmpty().ifBlank { id }
                                val subtitle = modernRenderer.findText("subtitle").orEmpty()
                                val isShort = contentType.contains("SHORT", ignoreCase = true) ||
                                    modernRenderer.findString("style").orEmpty().contains("SHORTS", ignoreCase = true)
                                found[id] = IosVideoClip(
                                    id = id,
                                    title = title,
                                    channel = subtitle,
                                    duration = modernRenderer.findText("lengthText").orEmpty(),
                                    channelId = modernRenderer.findString("channelId")
                                        ?.takeIf { it.startsWith("UC") }
                                        ?: modernRenderer.findString("browseId")?.takeIf { it.startsWith("UC") }
                                        ?: modernRenderer.ownerChannelId(),
                                    isShort = isShort,
                                    isLive = badges.live && !badges.upcoming,
                                    thumbnailUrl = modernRenderer.thumbnailUrl(),
                                    percentWatched = modernRenderer.findInt("percentDurationWatched")
                                        ?: modernRenderer.findInt("startPercent")
                                        ?: 0,
                                    isUpcoming = badges.upcoming,
                                )
                            }
                            modernRenderer.values.forEach { visit(it, depth + 1) }
                        }
                        renderer != null -> {
                            val id = renderer.string("videoId").takeIf(IosVideoLibrary::isVideoId)
                                ?: renderer.findString("videoId")?.takeIf(IosVideoLibrary::isVideoId)
                            if (id != null) {
                                val badges = renderer.badgeState()
                                found[id] = IosVideoClip(
                                    id = id,
                                    title = renderer.label("title").ifBlank { renderer.label("primaryText") }.ifBlank { id },
                                    channel = renderer.label("ownerText")
                                        .ifBlank { renderer.label("shortBylineText") }
                                        .ifBlank { renderer.label("longBylineText") },
                                    duration = renderer.label("lengthText")
                                        .ifBlank { renderer.label("lengthSeconds") },
                                    channelId = renderer.ownerChannelId(),
                                    isShort = value.containsKey("reelItemRenderer") || value.containsKey("tvMusicVideoRenderer") &&
                                        renderer.label("badges").contains("short", ignoreCase = true),
                                    isLive = !badges.upcoming &&
                                        (badges.live || renderer.label("lengthText").equals("LIVE", ignoreCase = true)),
                                    thumbnailUrl = renderer.thumbnailUrl(),
                                    hasNew = renderer.hasNewContent(),
                                    percentWatched = renderer.findInt("percentDurationWatched")
                                        ?: renderer.findInt("percentWatched")
                                        ?: 0,
                                    isUpcoming = badges.upcoming,
                                )
                            }
                        }
                        else -> value.values.forEach { visit(it, depth + 1) }
                    }
                }
                else -> Unit
            }
        }
        visit(root, 0)
        return found.values.toList()
    }

    private fun parseFeedChannel(root: JsonElement): IosYouTubeFeedChannel? {
        var found: IosYouTubeFeedChannel? = null
        fun visit(value: JsonElement, depth: Int) {
            if (depth > 36 || found != null) return
            when (value) {
                is JsonArray -> value.forEach { visit(it, depth + 1) }
                is JsonObject -> {
                    val renderer = sequenceOf(
                        "channelMetadataRenderer",
                        "c4TabbedHeaderRenderer",
                        "channelHeaderRenderer",
                        "tvChannelHeaderRenderer",
                    ).firstNotNullOfOrNull { value[it] as? JsonObject }
                    if (renderer != null) {
                        val name = renderer.label("title")
                            .ifBlank { renderer.label("titleText") }
                            .ifBlank { renderer.label("channelName") }
                        val avatar = renderer.obj("avatar")?.let(::bestThumbnail)
                            ?: renderer.obj("thumbnail")?.let(::bestThumbnail)
                        if (name.isNotBlank() || !avatar.isNullOrBlank()) {
                            found = IosYouTubeFeedChannel(name, avatar.orEmpty())
                        }
                    } else value.values.forEach { visit(it, depth + 1) }
                }
                else -> Unit
            }
        }
        visit(root, 0)
        return found
    }

    private fun findChannelVideosEndpoint(root: JsonElement): Pair<String, String>? {
        var found: Pair<String, String>? = null
        fun visit(value: JsonElement, depth: Int) {
            if (depth > 36 || found != null) return
            when (value) {
                is JsonArray -> value.forEach { visit(it, depth + 1) }
                is JsonObject -> {
                    val tab = value["tabRenderer"] as? JsonObject
                    if (tab != null && tab.label("title").equals("Videos", ignoreCase = true)) {
                        val endpoint = tab.obj("endpoint")?.obj("browseEndpoint")
                            ?: tab.obj("navigationEndpoint")?.obj("browseEndpoint")
                        val browseId = endpoint?.string("browseId").orEmpty()
                        if (browseId.startsWith("UC")) {
                            found = browseId to endpoint?.string("params").orEmpty()
                            return
                        }
                    }
                    value.values.forEach { visit(it, depth + 1) }
                }
                else -> Unit
            }
        }
        visit(root, 0)
        return found
    }

    private fun bestThumbnail(value: JsonObject): String? =
        (value["thumbnails"] as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .mapNotNull { thumbnail ->
                val url = thumbnail.string("url")
                val size = (thumbnail["width"] as? JsonPrimitive)?.content?.toIntOrNull()?.let { width ->
                    width * ((thumbnail["height"] as? JsonPrimitive)?.content?.toIntOrNull() ?: width)
                } ?: 0
                url.takeIf { it.startsWith("https://", ignoreCase = true) }?.let { size to it }
            }
            .maxByOrNull { it.first }
            ?.second

    private fun parseLibrary(root: JsonElement): IosYouTubeLibrary {
        val videos = parseVideos(root)
        val playlists = linkedMapOf<String, IosYouTubePlaylist>()
        fun visit(value: JsonElement, depth: Int) {
            if (depth > 32 || playlists.size >= 100) return
            when (value) {
                is JsonArray -> value.forEach { visit(it, depth + 1) }
                is JsonObject -> {
                    val renderer = sequenceOf("playlistRenderer", "gridPlaylistRenderer", "compactPlaylistRenderer")
                        .firstNotNullOfOrNull { value[it] as? JsonObject }
                    if (renderer != null) {
                        val id = renderer.string("playlistId").ifBlank { renderer.string("browseId") }
                        val title = renderer.label("title")
                        if (id.isNotBlank() && title.isNotBlank()) {
                            playlists[id] = IosYouTubePlaylist(id, title, renderer.label("videoCount"))
                        }
                    } else value.values.forEach { visit(it, depth + 1) }
                }
                else -> Unit
            }
        }
        visit(root, 0)
        return IosYouTubeLibrary(videos, playlists.values.toList(), continuation(root))
    }

    private fun parseSubscriptions(root: JsonElement): IosYouTubeSubscriptions {
        val page = root as? JsonObject
        val contents = page?.obj("contents")
        val browseResults = contents?.obj("twoColumnBrowseResultsRenderer")
            ?: contents?.obj("singleColumnBrowseResultsRenderer")
        val resultTabs = (browseResults?.get("tabs") as? JsonArray).orEmpty().mapNotNull { wrapper ->
            val item = wrapper as? JsonObject ?: return@mapNotNull null
            item.obj("tabRenderer") ?: item.obj("expandableTabRenderer")
        }
        val tvBrowse = contents?.obj("tvBrowseRenderer")
        val tvBrowseContent = tvBrowse?.obj("content")
        val rootContent = tvBrowseContent?.obj("tvSurfaceContentRenderer")?.obj("content")
        // The pinned Android BrowseResultTV helper reads tabs from the first TV secondary-nav
        // section. Prefer that exact collection; standard browse tabs are only a compatibility
        // fallback for older or differently-shaped responses.
        val navSections = tvBrowseContent?.obj("tvSecondaryNavRenderer")?.get("sections") as? JsonArray
        val firstSection = (navSections?.firstOrNull() as? JsonObject)?.let { section ->
            section.obj("tvSecondaryNavSectionRenderer")
                ?: section.obj("secondaryNavSectionRenderer")
                ?: section
        }
        val secondaryTabs = (firstSection?.get("tabs") as? JsonArray)?.mapNotNull { wrapper ->
                val item = wrapper as? JsonObject ?: return@mapNotNull null
                item.obj("tabRenderer") ?: item.obj("expandableTabRenderer")
            }.orEmpty()
        val allTabs = secondaryTabs.ifEmpty { resultTabs }
        val subscriptionsTab = secondaryTabs.firstOrNull { it.endpointBrowseId() == "FEsubscriptions" }
            ?: resultTabs.firstOrNull { it.endpointBrowseId() == "FEsubscriptions" }
            ?: secondaryTabs.firstOrNull()
            ?: resultTabs.firstOrNull()
        // BrowseHelper.getTabs() keeps every tab, then SubscriptionsPage treats tabs with both a
        // thumbnail and browse ID as channels. Mirror that filter so feed and channel identity
        // come from the same response collection and preserve YouTube's top-channel ordering.
        val channelTabs = secondaryTabs.filter { tab ->
            tab.endpointBrowseId().isNotBlank() && tab.obj("thumbnail") != null
        }.ifEmpty {
            resultTabs.filter { tab ->
                tab.endpointBrowseId().isNotBlank() && tab.obj("thumbnail") != null
            }
        }
        val selectedContent = subscriptionsTab?.obj("content")
        val selectedTvContent = selectedContent?.obj("tvSurfaceContentRenderer")?.obj("content")
        // BrowseHelper's getTVListRenderer() resolves to the TV tab's sectionListRenderer. The
        // generated model name is misleading: looking for a JSON tvListRenderer here misses the
        // authenticated feed while still finding the secondary channel tabs.
        val selectedTvSectionItems = selectedTvContent?.obj("sectionListRenderer")?.get("contents")
        val selectedTvListItems = selectedTvContent?.obj("tvListRenderer")?.get("contents")
            ?: selectedContent?.obj("tvListRenderer")?.get("contents")
        val rootGridItems = rootContent?.obj("gridRenderer")?.get("items")
        val rootTvSectionItems = rootContent?.obj("sectionListRenderer")?.get("contents")
        val rootTvListItems = rootContent?.obj("tvListRenderer")?.get("contents")
        val rootPlaylistItems = rootContent?.obj("twoColumnRenderer")?.obj("rightColumn")
            ?.obj("playlistVideoListRenderer")?.get("contents")
        val rootSectionItems = rootContent?.obj("sectionListRenderer")?.get("contents") as? JsonArray
        val rootShelfItems = rootSectionItems?.firstOrNull { item ->
            (item as? JsonObject)?.containsKey("shelfRenderer") == true
        }
        // Prefer the selected FEsubscriptions tab. Some TV responses include an empty root grid
        // for the channel navigation alongside the real feed under the selected tab; choosing the
        // first non-null container makes that empty grid look like a successful empty feed.
        // Mirror BrowseResultTV.getItems() from the pinned Android engine: root grid, right-column
        // playlist, the selected FEsubscriptions tab's list/grid, then the first root shelf. Keep
        // additional renderer variants after those exact choices for newer or older YouTube shapes.
        val feedCandidates = listOfNotNull(
            rootGridItems,
            rootPlaylistItems,
            selectedContent?.obj("sectionListRenderer")?.get("contents"),
            selectedContent?.obj("richGridRenderer")?.get("contents"),
            selectedTvContent?.obj("gridRenderer")?.get("items"),
            selectedTvSectionItems,
            selectedTvListItems,
            selectedContent?.obj("tvListRenderer")?.get("contents"),
            selectedTvContent?.obj("richGridRenderer")?.get("contents"),
            selectedTvContent?.obj("twoColumnRenderer")?.obj("rightColumn")
                ?.obj("playlistVideoListRenderer")?.get("contents"),
            rootShelfItems,
            rootTvSectionItems,
            rootTvListItems,
            selectedContent?.obj("gridRenderer")?.get("items"),
            rootSectionItems,
        )
        val feedItems = feedCandidates.firstOrNull { candidate -> parseVideos(candidate).isNotEmpty() }
        val feedRoot = (subscriptionsTab ?: rootContent) ?: root
        val hasRecognizedLayout = allTabs.isNotEmpty() || rootGridItems != null || rootPlaylistItems != null ||
            selectedTvSectionItems != null || selectedTvListItems != null || rootTvSectionItems != null ||
            rootTvListItems != null || feedCandidates.isNotEmpty() ||
            rootContent?.obj("sectionListRenderer") != null
        check(hasRecognizedLayout) {
            "YouTube returned an unsupported Subscriptions layout. Refresh the page or try again later."
        }
        data class Shelf(val title: String, val videos: List<IosVideoClip>, val isShorts: Boolean)
        val shelves = mutableListOf<Shelf>()
        fun collectShelves(value: JsonElement, depth: Int) {
            if (depth > 32) return
            when (value) {
                is JsonArray -> value.forEach { collectShelves(it, depth + 1) }
                is JsonObject -> {
                    val renderer = (value["shelfRenderer"] as? JsonObject)
                        ?: (value["richShelfRenderer"] as? JsonObject)
                        ?: (value["gridRenderer"] as? JsonObject)
                        ?: (value["playlistVideoListRenderer"] as? JsonObject)
                    if (renderer != null) {
                        val videos = parseVideos(renderer)
                        val title = renderer.label("title")
                        val isShorts = title.contains("short", ignoreCase = true) ||
                            renderer.string("tvhtml5ShelfRendererType") == "TVHTML5_SHELF_RENDERER_TYPE_SHORTS" ||
                            (videos.isNotEmpty() && videos.all { it.isShort })
                        if (videos.isNotEmpty()) shelves += Shelf(title, videos, isShorts)
                    } else value.values.forEach { collectShelves(it, depth + 1) }
                }
                else -> Unit
            }
        }
        collectShelves(feedRoot, 0)
        // Keep the specific rows when available, but walk the selected FEsubscriptions tab as a
        // fallback. YouTube has moved the feed between sectionListRenderer, richGridRenderer, and
        // the TV surface wrapper without changing the browse endpoint.
        val allVideos = feedItems?.let { parseVideos(it) }
            ?.takeIf { it.isNotEmpty() }
            ?: subscriptionsTab?.let { parseVideos(it) }.orEmpty()
        val hasTripletRows = shelves.any { !it.isShorts && it.videos.size == 3 }
        val relevantShelf = if (hasTripletRows) {
            shelves.firstOrNull { !it.isShorts && it.videos.size != 3 }
        } else {
            null
        }
        val relevant = relevantShelf?.videos.orEmpty().distinctBy { it.id }
        val latest = if (hasTripletRows) {
            shelves.filter { !it.isShorts && it.videos.size == 3 }.flatMap { it.videos }
        } else allVideos.filterNot { it.isShort }
        val uniqueLatest = latest.distinctBy { it.id }
        val shorts = (shelves.filter { it.isShorts }.flatMap { it.videos } + allVideos.filter { it.isShort })
            .map { it.copy(isShort = true) }
            .distinctBy { it.id }
        val hasUnparsedFeedEntries = feedItems == null && feedCandidates.any { candidate ->
            when (candidate) {
                is JsonArray -> candidate.isNotEmpty()
                is JsonObject -> candidate.isNotEmpty()
                else -> false
            }
        }
        val subscriptionContinuation = listOfNotNull(
            selectedContent?.obj("sectionListRenderer"),
            selectedContent?.obj("richGridRenderer"),
            selectedTvContent?.obj("gridRenderer"),
            selectedTvContent?.obj("sectionListRenderer"),
            selectedTvContent?.obj("tvGridRenderer"),
            selectedTvContent?.obj("tvListRenderer"),
            rootContent?.obj("twoColumnRenderer")?.obj("rightColumn")?.obj("playlistVideoListRenderer"),
            rootContent?.obj("sectionListRenderer"),
            rootShelfItems,
            rootContent?.obj("gridRenderer"),
        ).firstNotNullOfOrNull(::continuationFromContainer)
        check(!hasUnparsedFeedEntries || allVideos.isNotEmpty() || shorts.isNotEmpty() || subscriptionContinuation != null) {
            "YouTube returned subscription entries in a format this iOS version could not display. Refresh the page or try again later."
        }

        val channelClips = channelTabs.mapNotNull { tab ->
            val browseId = tab.endpointBrowseId().takeIf(String::isNotBlank) ?: return@mapNotNull null
            val id = browseId.takeIf { it.startsWith("UC") } ?: return@mapNotNull null
            val handle = tab.label("channelHandleText").ifBlank { tab.findChannelHandle() }
            val title = tab.label("title").ifBlank { tab.findText("title").orEmpty() }
                .trim().ifBlank { handle.ifBlank { "YouTube channel" } }
            val artwork = tab.thumbnailUrl()
            if (artwork.isBlank() && tab.obj("thumbnail") == null) return@mapNotNull null
            IosVideoClip(
                id = id,
                title = title,
                channelId = id,
                thumbnailUrl = artwork,
                isChannel = true,
                channelHandle = handle,
                hasNew = tab.obj("presentationStyle")?.string("style") == "NEW_CONTENT",
                sourceBrowseId = browseId,
                sourceBrowseParams = tab.endpointBrowseParams().takeIf(String::isNotBlank),
            )
        }
        val distinctCount = channelClips.map { it.channelId }.distinct().size
        val split = (channelClips.size - distinctCount).coerceAtLeast(0)
        val topChannels = channelClips.take(split).distinctBy { it.channelId }
        var channels = channelClips.drop(split).distinctBy { it.channelId }
        var top = topChannels
        if (channels.size != distinctCount) {
            top = emptyList()
            channels = channelClips.distinctBy { it.channelId }
        }
        channels = channels.sortedBy { it.title.lowercase() }
        return IosYouTubeSubscriptions(
            videos = uniqueLatest,
            shorts = shorts,
            topChannels = top,
            channels = channels,
            continuation = subscriptionContinuation ?: continuation(feedRoot) ?: continuation(root),
            relevant = relevant,
            relevantTitle = relevantShelf?.title?.takeIf(String::isNotBlank),
        )
    }

    private fun parseComments(root: JsonElement): List<IosYouTubeComment> {
        val found = linkedMapOf<String, IosYouTubeComment>()
        fun visit(value: JsonElement, depth: Int) {
            if (depth > 36 || found.size >= 200) return
            when (value) {
                is JsonArray -> value.forEach { visit(it, depth + 1) }
                is JsonObject -> {
                    val thread = value["commentThreadRenderer"] as? JsonObject
                    val renderer = thread?.obj("comment")?.obj("commentRenderer") ?: value["commentRenderer"] as? JsonObject
                    if (renderer != null) {
                        val id = renderer.string("commentId")
                        val text = renderer.label("contentText")
                        if (id.isNotBlank() && text.isNotBlank()) {
                            found[id] = IosYouTubeComment(
                                id = id,
                                author = renderer.label("authorText").ifBlank { "YouTube user" },
                                text = text,
                                likes = renderer.label("voteCount"),
                                age = renderer.label("publishedTimeText"),
                                repliesContinuation = thread?.obj("replies")?.let(::continuation),
                            )
                        }
                    } else value.values.forEach { visit(it, depth + 1) }
                }
                else -> Unit
            }
        }
        visit(root, 0)
        return found.values.toList()
    }

    private fun JsonObject.string(key: String): String =
        (this[key] as? JsonPrimitive)?.content.orEmpty()

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.thumbnailUrl(): String {
        fun visit(value: JsonElement, depth: Int): String? {
            if (depth > 24) return null
            return when (value) {
                is JsonArray -> value.firstNotNullOfOrNull { visit(it, depth + 1) }
                is JsonObject -> {
                    val thumbnails = (value["thumbnails"] as? JsonArray) ?: (value["sources"] as? JsonArray)
                    val url = thumbnails?.mapNotNull { (it as? JsonObject)?.string("url") }?.lastOrNull()
                    url ?: value.values.firstNotNullOfOrNull { visit(it, depth + 1) }
                }
                else -> null
            }
        }
        return visit(this, 0).orEmpty()
    }

    private fun JsonObject.label(key: String): String {
        return this[key]?.readText().orEmpty().ifBlank { string(key) }
    }

    private fun JsonObject.endpointBrowseId(): String =
        obj("endpoint")?.obj("browseEndpoint")?.string("browseId")
            ?.takeIf(String::isNotBlank)
            ?: obj("navigationEndpoint")?.obj("browseEndpoint")?.string("browseId")
                ?.takeIf(String::isNotBlank)
            ?: string("browseId")

    private fun JsonObject.endpointBrowseParams(): String =
        obj("endpoint")?.obj("browseEndpoint")?.string("params")
            ?.takeIf(String::isNotBlank)
            ?: obj("navigationEndpoint")?.obj("browseEndpoint")?.string("params")
                ?.takeIf(String::isNotBlank)
            .orEmpty()

    private fun JsonObject.findText(key: String, depth: Int = 0): String? {
        if (depth > 24) return null
        this[key]?.readText()?.takeIf(String::isNotBlank)?.let { return it }
        return values.firstNotNullOfOrNull { value ->
            when (value) {
                is JsonArray -> value.firstNotNullOfOrNull { (it as? JsonObject)?.findText(key, depth + 1) }
                is JsonObject -> value.findText(key, depth + 1)
                else -> null
            }
        }
    }

    private fun JsonElement.readText(depth: Int = 0): String? {
        if (depth > 16) return null
        return when (this) {
            is JsonPrimitive -> if (isString) content.takeIf(String::isNotBlank) else null
            is JsonArray -> mapNotNull { it.readText(depth + 1) }.joinToString("").takeIf(String::isNotBlank)
            is JsonObject -> {
                sequenceOf("simpleText", "content", "text")
                    .firstNotNullOfOrNull { key -> (this[key] as? JsonPrimitive)?.content?.takeIf(String::isNotBlank) }
                    ?: (this["runs"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.get("text")?.readText(depth + 1) }
                        ?.joinToString("")?.takeIf(String::isNotBlank)
                    ?: (this["accessibilityData"] as? JsonObject)?.string("label")?.takeIf(String::isNotBlank)
                    ?: (this["accessibility"] as? JsonObject)?.obj("accessibilityData")?.string("label")
                        ?.takeIf(String::isNotBlank)
            }
        }
    }

    private fun JsonObject.badgeState(): IosYouTubeBadgeState {
        // Scan badge fields directly; serializing the full renderer allocates a large string per card.
        var live = false
        var upcoming = containsKey("upcomingEventData")

        fun visit(value: JsonElement, depth: Int) {
            if (depth > 12 || (live && upcoming)) return
            when (value) {
                is JsonPrimitive -> if (value.isString) {
                    val marker = value.content
                    live = live || marker.contains("LIVE", ignoreCase = true)
                    upcoming = upcoming || marker.contains("UPCOMING", ignoreCase = true) ||
                        marker.contains("PREMIERE", ignoreCase = true)
                }
                is JsonArray -> value.forEach { visit(it, depth + 1) }
                is JsonObject -> value.forEach { (key, child) ->
                    live = live || key.contains("LIVE", ignoreCase = true)
                    upcoming = upcoming || key.contains("UPCOMING", ignoreCase = true) ||
                        key.contains("PREMIERE", ignoreCase = true)
                    if (!(live && upcoming)) visit(child, depth + 1)
                }
            }
        }

        for (key in YOUTUBE_BADGE_ROOTS) {
            this[key]?.let { visit(it, 0) }
        }
        return IosYouTubeBadgeState(live, upcoming)
    }

    private fun JsonObject.ownerChannelId(): String {
        val owner = this["ownerText"] ?: this["shortBylineText"] ?: this["longBylineText"] ?: return ""
        fun find(value: JsonElement, depth: Int): String? {
            if (depth > 12) return null
            return when (value) {
                is JsonArray -> value.firstNotNullOfOrNull { find(it, depth + 1) }
                is JsonObject -> {
                    val navigation = value["navigationEndpoint"] as? JsonObject
                    val browse = navigation?.get("browseEndpoint") as? JsonObject
                    val id = (browse?.get("browseId") as? JsonPrimitive)?.content
                    id?.takeIf { it.startsWith("UC") } ?: value.values.firstNotNullOfOrNull { find(it, depth + 1) }
                }
                else -> null
            }
        }
        return find(owner, 0).orEmpty()
    }

    private fun JsonObject.browseChannelId(): String {
        fun find(value: JsonElement, depth: Int): String? {
            if (depth > 16) return null
            return when (value) {
                is JsonArray -> value.firstNotNullOfOrNull { find(it, depth + 1) }
                is JsonObject -> {
                    val browseId = (value["browseId"] as? JsonPrimitive)?.content
                    browseId?.takeIf { it.startsWith("UC") }
                        ?: value.values.firstNotNullOfOrNull { find(it, depth + 1) }
                }
                else -> null
            }
        }
        return find(this, 0).orEmpty()
    }

    private fun JsonObject.findString(key: String, depth: Int = 0): String? {
        if (depth > 24) return null
        (this[key] as? JsonPrimitive)?.content?.takeIf(String::isNotBlank)?.let { return it }
        return values.firstNotNullOfOrNull { value ->
            when (value) {
                is JsonArray -> value.firstNotNullOfOrNull { element ->
                    (element as? JsonObject)?.findString(key, depth + 1)
                }
                is JsonObject -> value.findString(key, depth + 1)
                else -> null
            }
        }
    }

    private fun JsonObject.findChannelHandle(): String {
        fun find(value: JsonElement, depth: Int): String? {
            if (depth > 24) return null
            return when (value) {
                is JsonArray -> value.firstNotNullOfOrNull { find(it, depth + 1) }
                is JsonObject -> value.values.firstNotNullOfOrNull { find(it, depth + 1) }
                is JsonPrimitive -> Regex("@[\\w.\\-]+").find(value.content)?.value
                else -> null
            }
        }
        return find(this, 0).orEmpty()
    }

    private fun JsonObject.findInt(key: String, depth: Int = 0): Int? {
        if (depth > 24) return null
        (this[key] as? JsonPrimitive)?.content?.toIntOrNull()?.let { return it.coerceIn(0, 100) }
        return values.firstNotNullOfOrNull { value ->
            when (value) {
                is JsonArray -> value.firstNotNullOfOrNull { (it as? JsonObject)?.findInt(key, depth + 1) }
                is JsonObject -> value.findInt(key, depth + 1)
                else -> null
            }
        }
    }

    private fun JsonObject.hasNewContent(): Boolean {
        fun find(value: JsonElement, depth: Int): Boolean {
            if (depth > 24) return false
            return when (value) {
                is JsonArray -> value.any { find(it, depth + 1) }
                is JsonObject -> value.any { (key, item) ->
                    val normalized = key.lowercase()
                    if ("new" in normalized || "unseen" in normalized) {
                        when (item) {
                            is JsonPrimitive -> item.content.equals("true", true) ||
                                (item.content.toIntOrNull() ?: 0) > 0 || item.content.contains("new", true)
                            else -> true
                        }
                    } else find(item, depth + 1)
                }
                else -> false
            }
        }
        return find(this, 0)
    }

    private fun continuation(root: JsonElement): String? = continuationFromContainer(root)

    /** Reads all continuation shapes used by YouTube browse grids, sections, shelves, and tabs. */
    private fun continuationFromContainer(root: JsonElement?): String? {
        if (root == null) return null
        fun find(value: JsonElement, depth: Int): String? {
            if (depth > 32) return null
            return when (value) {
                is JsonArray -> value.firstNotNullOfOrNull { find(it, depth + 1) }
                is JsonObject -> {
                    val renderer = value["continuationItemRenderer"] as? JsonObject
                    val direct = sequenceOf(
                        renderer?.obj("continuationEndpoint")?.obj("continuationCommand")?.string("token"),
                        value.obj("continuationEndpoint")?.obj("continuationCommand")?.string("token"),
                        value.obj("continuationCommand")?.string("token"),
                        value.obj("nextContinuationData")?.string("continuation"),
                        value.obj("reloadContinuationData")?.string("continuation"),
                        value.obj("timedContinuationData")?.string("continuation"),
                        value.string("continuation"),
                    ).firstOrNull { !it.isNullOrBlank() }
                    direct ?: value.values.firstNotNullOfOrNull { find(it, depth + 1) }
                }
                else -> null
            }
        }
        return find(root, 0)
    }
}
