package com.nuvio.app.features.livetv.ui

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.URLBuilder
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class IosYouTubeMusicPlaylist(
    val id: String,
    val title: String,
    val browseId: String? = null,
    val params: String? = null,
    val reloadKey: String? = null,
)
internal data class IosYouTubeMusicShelf(
    val title: String,
    val tracks: List<IosMusicTrack>,
    val channelId: String? = null,
    val reloadKey: String? = null,
    val trackPlaylistId: String? = null,
    val browseItems: List<IosYouTubeMusicBrowseItem> = emptyList(),
)
internal data class IosYouTubeMusicBrowseItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val kind: String,
    val thumbnailUrl: String,
    val browseId: String? = null,
    val params: String? = null,
)
internal data class IosYouTubeMusicMood(
    val title: String,
    val browseId: String,
    val params: String?,
    val thumbnailUrl: String,
)
internal data class IosYouTubeMusicMoodSection(
    val title: String,
    val items: List<IosYouTubeMusicMood>,
)
internal data class IosYouTubeMusicSearchResults(
    val tracks: List<IosMusicTrack>,
    val browseItems: List<IosYouTubeMusicBrowseItem>,
)
internal data class IosYouTubeMusicHomeFeed(
    val shelves: List<IosYouTubeMusicShelf>,
    val continuation: String?,
)

private val YOUTUBE_MUSIC_HOME_SUPPLEMENTS = setOf(
    "FEmusic_new_releases",
    "FEmusic_new_releases_albums",
    "FEmusic_explore",
)

private val IOS_YOUTUBE_VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")

/** YouTube Music web client for personalized search; account tokens remain in the feature Keychain scope. */
internal class IosYouTubeMusicApi(private val accounts: IosYouTubeAccounts) {
    private val client by lazy {
        HttpClient(Darwin) {
            expectSuccess = false
            install(HttpTimeout) {
                requestTimeoutMillis = 25_000
                connectTimeoutMillis = 20_000
                socketTimeoutMillis = 25_000
            }
        }
    }
    private var apiKey: String? = null
    private var clientVersion: String? = null

    suspend fun search(rawQuery: String): List<IosMusicTrack> {
        require(rawQuery.isNotBlank()) { "Enter a music search term." }
        val body = buildJsonObject {
            put("query", rawQuery.trim().take(250))
            put("params", "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D")
        }
        return pagedTracks("search", body)
    }

    suspend fun searchResults(rawQuery: String, filter: String = "Songs"): IosYouTubeMusicSearchResults {
        require(rawQuery.isNotBlank()) { "Enter a music search term." }
        val filterParam = when (filter) {
            "Videos" -> "EgWKAQIQAWoKEAkQChAFEAMQBA=="
            "Albums" -> "EgWKAQIYAWoKEAkQChAFEAMQBA=="
            "Artists" -> "EgWKAQIgAWoKEAkQChAFEAMQBA=="
            "Playlists" -> "EgWKAQIoAWoKEAkQChAFEAMQBA=="
            else -> "EgWKAQIIAWoKEAkQChAFEAMQBA=="
        }
        val body = buildJsonObject {
            put("query", rawQuery.trim().take(250))
            put("params", filterParam)
        }
        val first = request("search", body)
        return IosYouTubeMusicSearchResults(
            tracks = pagedTracksFrom("search", body, first),
            browseItems = parseBrowseItems(first),
        )
    }

    suspend fun home(): List<IosMusicTrack> =
        pagedTracks("browse", buildJsonObject { put("browseId", "FEmusic_home") })

    suspend fun homeShelves(): List<IosYouTubeMusicShelf> = homeFeed().shelves

    suspend fun homeFeed(): IosYouTubeMusicHomeFeed = homeFeedFrom(
        request("browse", buildJsonObject { put("browseId", "FEmusic_home") }),
    )

    /** Android follows this feed's own continuation as the listener scrolls. */
    suspend fun moreHome(token: String): IosYouTubeMusicHomeFeed {
        require(token.isNotBlank()) { "YouTube Music did not return a Home continuation." }
        return homeFeedFrom(
            request("browse", buildJsonObject { put("continuation", token) }, continuationQuery(token)),
        )
    }

    /** Android requests these independently so the main personalized feed can render first. */
    suspend fun homeSupplement(browseId: String): List<IosYouTubeMusicShelf> {
        require(browseId in YOUTUBE_MUSIC_HOME_SUPPLEMENTS) { "This YouTube Music shelf is not supported." }
        return homeFeedFrom(request("browse", buildJsonObject { put("browseId", browseId) })).shelves
    }

    suspend fun moodAndGenres(): List<IosYouTubeMusicMoodSection> =
        parseMoodAndGenres(request("browse", buildJsonObject { put("browseId", "FEmusic_moods_and_genres") }))

    suspend fun moodGenreShelves(browseId: String, params: String?): List<IosYouTubeMusicShelf> {
        require(browseId.isNotBlank()) { "This YouTube Music category has no browse endpoint." }
        return homeFeedFrom(request("browse", buildJsonObject {
            put("browseId", browseId)
            params?.takeIf(String::isNotBlank)?.let { put("params", it) }
        })).shelves
    }

    suspend fun newReleases(): List<IosYouTubeMusicShelf> =
        (homeSupplement("FEmusic_new_releases_albums") + homeSupplement("FEmusic_new_releases"))
            .distinctBy { shelf ->
                shelf.title.lowercase() to (shelf.tracks.map(IosMusicTrack::id) to shelf.browseItems.map { it.kind to it.id })
            }

    suspend fun charts(): List<IosYouTubeMusicShelf> = homeFeedFrom(
        request("browse", buildJsonObject {
            put("browseId", "FEmusic_charts")
            put("params", "sgYPRkVtdXNpY19leHBsb3Jl")
        }),
    ).shelves

    /** The personalized station YouTube Music builds around one song. */
    suspend fun radio(videoId: String): List<IosMusicTrack> {
        require(IosVideoLibrary.isVideoId(videoId)) { "This track cannot start a YouTube Music radio." }
        val response = request("next", buildJsonObject {
            put("videoId", videoId)
            put("playlistId", "RDAMVM$videoId")
            put("isAudioOnly", true)
        })
        return parseTracks(response).filterNot { it.uri == "youtube:$videoId" }.distinctBy { it.id }
    }

    /** Lyrics from YouTube Music's Lyrics tab for the exact song video. */
    suspend fun lyrics(videoId: String): List<IosLyricLine> {
        require(IOS_YOUTUBE_VIDEO_ID.matches(videoId)) { "This track has no YouTube Music lyrics id." }
        val next = request("next", buildJsonObject {
            put("videoId", videoId)
            put("playlistId", "RDAMVM$videoId")
            put("isAudioOnly", true)
        })
        val tabs = objectsNamed(next, "tabRenderer").toList()
        val tab = tabs.firstOrNull { displayText(it["title"]).equals("Lyrics", ignoreCase = true) }
            ?: tabs.drop(1).firstOrNull { findBrowseEndpoint(it) != null }
            ?: return emptyList()
        val endpoint = findBrowseEndpoint(tab) ?: return emptyList()
        val browseId = endpoint.string("browseId").takeIf(String::isNotBlank) ?: return emptyList()
        val page = request("browse", buildJsonObject {
            put("browseId", browseId)
            endpoint.string("params").takeIf(String::isNotBlank)?.let { put("params", it) }
        })
        val description = objectsNamed(page, "musicDescriptionShelfRenderer").firstOrNull()
            ?.get("description")?.let(::displayText).orEmpty()
        return description.lineSequence().map(String::trim).filter(String::isNotEmpty)
            .map { IosLyricLine(null, it) }.toList()
    }

    /** Timed captions for the exact song video, used after catalogue lyrics. */
    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    suspend fun transcript(videoId: String): List<IosLyricLine> {
        require(IOS_YOUTUBE_VIDEO_ID.matches(videoId)) { "This track has no YouTube transcript id." }
        val idBytes = videoId.encodeToByteArray()
        val params = kotlin.io.encoding.Base64.Default.encode(byteArrayOf(10, idBytes.size.toByte()) + idBytes)
        val response = request("get_transcript", buildJsonObject { put("params", params) })
        return objectsNamed(response, "transcriptCueRenderer").mapNotNull { cue ->
            val start = cue["startOffsetMs"]?.let { (it as? JsonPrimitive)?.content?.toLongOrNull() }
                ?: return@mapNotNull null
            val text = cue["cue"]?.let(::displayText)?.trim(' ', '\n', '♪').orEmpty()
            text.takeIf(String::isNotEmpty)?.let {
                val end = cue["durationMs"]?.let { duration -> (duration as? JsonPrimitive)?.content?.toLongOrNull() }?.plus(start)
                IosLyricLine(start, it, endMs = end)
            }
        }.sortedBy { it.timeMs ?: Long.MAX_VALUE }.toList()
    }

    private fun homeFeedFrom(response: JsonElement): IosYouTubeMusicHomeFeed {
        val shelves = parseHomeShelves(response).ifEmpty {
            parseTracks(response).takeIf { it.isNotEmpty() }
                ?.let { listOf(IosYouTubeMusicShelf("From YouTube Music", it)) }
                .orEmpty()
        }
        return IosYouTubeMusicHomeFeed(shelves, continuationToken(response))
    }

    suspend fun likedTracks(onFirstPage: (List<IosMusicTrack>) -> Unit = {}): List<IosMusicTrack> {
        val failures = mutableListOf<String>()
        val attempts: List<suspend () -> List<IosMusicTrack>> = listOf(
            // Android's account library requests the account playlist directly; LM becomes VLLM.
            { pagedTracks("browse", buildJsonObject { put("browseId", "VLLM") }, onFirstPage = onFirstPage) },
            { pagedTracks("browse", buildJsonObject { put("browseId", "FEmusic_liked_videos") }, onFirstPage = onFirstPage) },
            {
                val playlist = accountPlaylists().firstOrNull(::isLikedMusicPlaylist)
                if (playlist == null) emptyList() else playlistTracks(playlist, onFirstPage)
            },
            { homeShelves().firstOrNull(::isLikedMusicShelf)?.tracks.orEmpty() },
        )
        for (attempt in attempts) {
            try {
                val result = attempt()
                if (result.isNotEmpty()) return result.map { it.copy(starred = true) }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                failures += failure.message.orEmpty()
            }
        }
        val detail = failures.firstOrNull { it.isNotBlank() }
        if (detail != null) error("Couldn't load YouTube Music liked songs. $detail")
        error("YouTube Music returned no liked songs for this account.")
    }

    suspend fun librarySongs(): List<IosMusicTrack> =
        pagedTracks("browse", buildJsonObject { put("browseId", "FEmusic_liked_videos") })

    suspend fun history(): List<IosMusicTrack> =
        pagedTracks("browse", buildJsonObject { put("browseId", "FEmusic_history") })

    suspend fun playlists(): List<IosYouTubeMusicPlaylist> =
        accountPlaylists().filterNot(::isLikedMusicPlaylist)

    private suspend fun accountPlaylists(): List<IosYouTubeMusicPlaylist> =
        pagedPlaylists(buildJsonObject { put("browseId", "FEmusic_liked_playlists") })

    suspend fun playlistTracks(id: String, onFirstPage: (List<IosMusicTrack>) -> Unit = {}): List<IosMusicTrack> =
        pagedTracks("browse", buildJsonObject { put("browseId", "VL${id.removePrefix("VL")}") }, onFirstPage = onFirstPage)

    suspend fun playlistTracks(
        id: String,
        browseId: String?,
        params: String?,
        onFirstPage: (List<IosMusicTrack>) -> Unit = {},
    ): List<IosMusicTrack> = pagedTracks(
        "browse",
        buildJsonObject {
            put("browseId", browseId?.takeIf(String::isNotBlank) ?: "VL${id.removePrefix("VL")}")
            params?.takeIf(String::isNotBlank)?.let { put("params", it) }
        },
        onFirstPage = onFirstPage,
    )

    private suspend fun playlistTracks(
        playlist: IosYouTubeMusicPlaylist,
        onFirstPage: (List<IosMusicTrack>) -> Unit,
    ): List<IosMusicTrack> = pagedTracks(
        "browse",
        buildJsonObject {
            put("browseId", playlist.browseId?.takeIf(String::isNotBlank) ?: "VL${playlist.id.removePrefix("VL")}")
            playlist.params?.takeIf(String::isNotBlank)?.let { put("params", it) }
        },
        onFirstPage = onFirstPage,
    )

    suspend fun albumTracks(id: String): List<IosMusicTrack> =
        pagedTracks("browse", buildJsonObject { put("browseId", id) })

    suspend fun artistTracks(id: String): List<IosMusicTrack> =
        pagedTracks("browse", buildJsonObject { put("browseId", id) })

    /** Download All follows the playlist cursor to its end instead of the display-page limit. */
    suspend fun playlistTracksForDownload(id: String): List<IosMusicTrack> =
        pagedTracks(
            "browse",
            buildJsonObject { put("browseId", "VL${id.removePrefix("VL")}") },
            continueAll = true,
        )

    suspend fun playlistTracksForDownload(id: String, browseId: String?, params: String?): List<IosMusicTrack> =
        pagedTracks(
            "browse",
            buildJsonObject {
                put("browseId", browseId?.takeIf(String::isNotBlank) ?: "VL${id.removePrefix("VL")}")
                params?.takeIf(String::isNotBlank)?.let { put("params", it) }
            },
            continueAll = true,
        )

    suspend fun setLiked(videoId: String, liked: Boolean) {
        val response = request(
            if (liked) "like/like" else "like/removelike",
            buildJsonObject { putJsonObject("target") { put("videoId", videoId.removePrefix("youtube:")) } },
        ) as? JsonObject ?: return
        val refusal = response["error"] as? JsonObject ?: return
        error("YouTube Music refused the rating: ${displayText(refusal["message"]).ifBlank { "request rejected" }}")
    }

    suspend fun createPlaylist(title: String, videoId: String): IosYouTubeMusicPlaylist {
        require(title.isNotBlank()) { "Enter a playlist name." }
        val response = request(
            "playlist/create",
            buildJsonObject {
                put("title", title.trim().take(100))
                put("description", "")
                put("privacyStatus", "PRIVATE")
                putJsonArray("videoIds") { add(JsonPrimitive(videoId.removePrefix("youtube:"))) }
            },
        ) as? JsonObject ?: error("YouTube Music did not return the new playlist.")
        val id = (response["playlistId"] as? JsonPrimitive)?.content
            ?: findText(response, "playlistId")
        require(id.isNotBlank()) { "YouTube Music created the playlist without returning its id." }
        return IosYouTubeMusicPlaylist(id.removePrefix("VL"), title.trim())
    }

    suspend fun addToPlaylist(playlistId: String, videoId: String) {
        editPlaylist(playlistId) {
            addJsonObject {
                put("action", "ACTION_ADD_VIDEO")
                put("addedVideoId", videoId.removePrefix("youtube:"))
            }
        }
    }

    suspend fun removeFromPlaylist(playlistId: String, setVideoId: String, videoId: String) {
        editPlaylist(playlistId) {
            addJsonObject {
                put("action", "ACTION_REMOVE_VIDEO")
                put("setVideoId", setVideoId)
                put("removedVideoId", videoId.removePrefix("youtube:"))
            }
        }
    }

    suspend fun deletePlaylist(playlistId: String) {
        val response = request("playlist/delete", buildJsonObject { put("playlistId", playlistId.removePrefix("VL")) }) as? JsonObject
        val refusal = response?.get("error") as? JsonObject
        if (refusal != null) error("YouTube Music refused to delete the playlist: ${displayText(refusal["message"]).ifBlank { "request rejected" }}")
    }

    private suspend fun editPlaylist(playlistId: String, action: kotlinx.serialization.json.JsonArrayBuilder.() -> Unit) {
        val response = request(
            "browse/edit_playlist",
            buildJsonObject {
                put("playlistId", playlistId.removePrefix("VL"))
                putJsonArray("actions", action)
            },
        ) as? JsonObject ?: return
        val status = (response["status"] as? JsonPrimitive)?.content.orEmpty()
        check(status.isBlank() || status == "STATUS_SUCCEEDED") { "YouTube Music refused the playlist change ($status)." }
        val refusal = response["error"] as? JsonObject
        if (refusal != null) error("YouTube Music refused the playlist change: ${displayText(refusal["message"]).ifBlank { "request rejected" }}")
    }

    private suspend fun request(
        endpoint: String,
        payload: JsonObject,
        query: Map<String, String> = emptyMap(),
        retryUnauthorized: Boolean = true,
    ): JsonElement {
        val auth = accounts.auth() ?: error("Sign in to YouTube Music to browse this account.")
        loadClientConfig()
        val key = apiKey?.takeIf(String::isNotBlank) ?: error("YouTube Music did not provide its API key.")
        val version = clientVersion?.takeIf(String::isNotBlank) ?: error("YouTube Music did not provide its client version.")
        val url = URLBuilder("https://music.youtube.com/youtubei/v1/" + endpoint).apply {
            parameters.append("key", key)
            parameters.append("prettyPrint", "false")
            query.forEach { (name, value) -> parameters.append(name, value) }
        }.buildString()
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB_REMIX")
                    put("clientVersion", version)
                    put("hl", "en")
                    put("gl", "US")
                }
                if (auth.dataSyncId.isNotBlank()) {
                    putJsonObject("user") { put("onBehalfOfUser", auth.dataSyncId) }
                }
            }
            payload.forEach { (name, value) -> put(name, value) }
        }
        val response = client.post(url) {
            header("Authorization", "Bearer " + auth.accessToken)
            header("X-YouTube-Client-Name", "67")
            header("X-YouTube-Client-Version", version)
            header("X-Goog-AuthUser", "0")
            if (auth.pageIdToken.isNotBlank()) header("X-Goog-PageId", auth.pageIdToken)
            header("Origin", "https://music.youtube.com")
            header("Accept-Language", "en-US,en;q=0.9")
            contentType(ContentType.Application.Json)
            setBody(body.toString())
        }
        val raw = response.bodyAsText()
        require(raw.length <= 12 * 1024 * 1024) { "YouTube Music returned an oversized response." }
        if (response.status.value == 401 && retryUnauthorized) {
            accounts.invalidateAccessToken(auth.accessToken)
            return request(endpoint, payload, query, retryUnauthorized = false)
        }
        check(response.status.value in 200..299) { "YouTube Music request returned HTTP " + response.status.value + "." }
        return runCatching { Json.parseToJsonElement(raw) }
            .getOrElse { error("YouTube Music returned unreadable account data.") }
    }

    private suspend fun pagedTracks(
        endpoint: String,
        payload: JsonObject,
        continueAll: Boolean = false,
        onFirstPage: ((List<IosMusicTrack>) -> Unit)? = null,
    ): List<IosMusicTrack> = pagedTracksFrom(endpoint, payload, request(endpoint, payload), continueAll, onFirstPage)

    private suspend fun pagedTracksFrom(
        endpoint: String,
        payload: JsonObject,
        initial: JsonElement,
        continueAll: Boolean = false,
        onFirstPage: ((List<IosMusicTrack>) -> Unit)? = null,
    ): List<IosMusicTrack> {
        val rows = linkedMapOf<String, IosMusicTrack>()
        var response = initial
        val seenTokens = mutableSetOf<String>()
        var isFirstPage = true
        fun appendPage(value: JsonElement) {
            val pageTracks = parseTracks(value)
            pageTracks.forEach { if (it.id !in rows) rows[it.id] = it }
            if (isFirstPage && pageTracks.isNotEmpty()) {
                isFirstPage = false
                onFirstPage?.invoke(pageTracks)
            }
        }
        if (continueAll) {
            while (true) {
                currentCoroutineContext().ensureActive()
                appendPage(response)
                val token = continuationToken(response)?.takeIf(seenTokens::add) ?: return rows.values.toList()
                response = request("browse", buildJsonObject { put("continuation", token) }, continuationQuery(token))
            }
        }
        repeat(MAX_PAGES) { pageIndex ->
            appendPage(response)
            if (pageIndex == MAX_PAGES - 1) return rows.values.toList()
            val token = continuationToken(response)?.takeIf(seenTokens::add) ?: return rows.values.toList()
            response = request("browse", buildJsonObject { put("continuation", token) }, continuationQuery(token))
        }
        return rows.values.toList()
    }

    private fun parseBrowseItems(root: JsonElement): List<IosYouTubeMusicBrowseItem> {
        val rows = linkedMapOf<String, IosYouTubeMusicBrowseItem>()
        fun visit(value: JsonElement, depth: Int) {
            if (depth > 32 || rows.size >= 80) return
            when (value) {
                is JsonArray -> value.forEach { visit(it, depth + 1) }
                is JsonObject -> {
                    val renderer = value["musicTwoRowItemRenderer"] as? JsonObject
                    if (renderer != null) {
                        val browseEndpoint = findBrowseEndpoint(renderer)
                        val endpointBrowseId = browseEndpoint?.string("browseId").orEmpty()
                        val id = endpointBrowseId.ifBlank {
                            findText(renderer, "browseId").ifBlank { findText(renderer, "playlistId") }
                        }
                        val title = displayText(renderer["title"])
                        if (id.isNotBlank() && title.isNotBlank()) {
                            val normalizedId = id.removePrefix("VL")
                            val kind = when {
                                id.startsWith("UC") -> "artist"
                                id.startsWith("MPRE") || id.startsWith("OLAK") -> "album"
                                id.startsWith("VL") || id.startsWith("PL") || id.startsWith("LM") -> "playlist"
                                else -> ""
                            }
                            if (kind.isNotBlank()) {
                                rows["$kind:$normalizedId"] = IosYouTubeMusicBrowseItem(
                                    id = normalizedId,
                                    title = title,
                                    subtitle = displayText(renderer["subtitle"]),
                                    kind = kind,
                                    thumbnailUrl = findThumbnailUrl(renderer).orEmpty(),
                                    browseId = endpointBrowseId.takeIf(String::isNotBlank) ?: id,
                                    params = browseEndpoint?.string("params")?.takeIf(String::isNotBlank),
                                )
                            }
                        }
                    } else value.values.forEach { visit(it, depth + 1) }
                }
                else -> Unit
            }
        }
        visit(root, 0)
        return rows.values.toList()
    }

    private suspend fun pagedPlaylists(payload: JsonObject): List<IosYouTubeMusicPlaylist> {
        val rows = linkedMapOf<String, IosYouTubeMusicPlaylist>()
        var response = request("browse", payload)
        val seenTokens = mutableSetOf<String>()
        repeat(MAX_PAGES) { pageIndex ->
            parsePlaylists(response).forEach { if (it.id !in rows) rows[it.id] = it }
            if (pageIndex == MAX_PAGES - 1) return rows.values.toList()
            val token = continuationToken(response)?.takeIf(seenTokens::add) ?: return rows.values.toList()
            response = request("browse", buildJsonObject { put("continuation", token) }, continuationQuery(token))
        }
        return rows.values.toList()
    }

    private fun continuationQuery(token: String) = mapOf(
        "ctoken" to token,
        "continuation" to token,
        "type" to "next",
    )

    private fun continuationToken(root: JsonElement): String? {
        var token: String? = null
        fun visit(value: JsonElement, depth: Int) {
            if (token != null || depth > 32) return
            when (value) {
                is JsonArray -> value.forEach { visit(it, depth + 1) }
                is JsonObject -> {
                    val item = value["continuationItemRenderer"] as? JsonObject
                    if (item != null) {
                        val endpoint = item["continuationEndpoint"] as? JsonObject
                        val command = endpoint?.get("continuationCommand") as? JsonObject
                        val nested = endpoint?.get("commandExecutorCommand") as? JsonObject
                        val commands = (nested?.get("commands") as? JsonArray).orEmpty()
                        token = (command?.get("token") as? JsonPrimitive)?.content
                            ?: commands.firstNotNullOfOrNull { row ->
                                (((row as? JsonObject)?.get("continuationCommand") as? JsonObject)
                                    ?.get("token") as? JsonPrimitive)?.content
                            }
                    }
                    if (token == null) {
                        val next = value["nextContinuationData"] as? JsonObject
                        token = (next?.get("continuation") as? JsonPrimitive)?.content
                    }
                    if (token == null) value.values.forEach { visit(it, depth + 1) }
                }
                else -> Unit
            }
        }
        visit(root, 0)
        return token?.takeIf(String::isNotBlank)
    }

    private companion object {
        const val MAX_PAGES = 10
    }

    private suspend fun loadClientConfig() {
        if (!apiKey.isNullOrBlank() && !clientVersion.isNullOrBlank()) return
        val response = client.get("https://music.youtube.com/") {
            header("User-Agent", "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1")
            header("Accept-Language", "en-US,en;q=0.9")
        }
        check(response.status.value in 200..299) {
            "YouTube Music returned HTTP " + response.status.value + "."
        }
        val html = response.bodyAsText()
        require(html.length <= 8 * 1024 * 1024) { "YouTube Music configuration was too large." }
        apiKey = Regex(""""INNERTUBE_API_KEY":"([^"]+)"""").find(html)?.groupValues?.get(1)
        clientVersion = Regex(""""INNERTUBE_CLIENT_VERSION":"([^"]+)"""").find(html)?.groupValues?.get(1)
    }

    private fun parseTracks(root: JsonElement): List<IosMusicTrack> {
        val result = linkedMapOf<String, IosMusicTrack>()
        fun visit(value: JsonElement, depth: Int) {
            if (depth > 32 || result.size >= 150) return
            when (value) {
                is JsonArray -> value.forEach { visit(it, depth + 1) }
                is JsonObject -> {
                    val renderer = value["musicResponsiveListItemRenderer"] as? JsonObject
                    if (renderer != null) {
                        val videoId = findText(renderer, "videoId").takeIf(IosVideoLibrary::isVideoId)
                        if (videoId != null) {
                            val columns = (renderer["flexColumns"] as? JsonArray).orEmpty().mapNotNull { column ->
                                (column as? JsonObject)?.get("musicResponsiveListItemFlexColumnRenderer") as? JsonObject
                            }
                            val title = columns.firstOrNull()?.let { displayText(it["text"]) }.orEmpty()
                            val artist = columns.getOrNull(1)?.let { displayText(it["text"]) }.orEmpty()
                            val album = columns.getOrNull(2)?.let { displayText(it["text"]) }.orEmpty()
                            val fixed = (renderer["fixedColumns"] as? JsonArray)?.firstOrNull()
                                ?.let { it as? JsonObject }
                                ?.get("musicResponsiveListItemFixedColumnRenderer") as? JsonObject
                            val duration = fixed?.let { displayText(it["text"]) }.orEmpty()
                            val track = IosMusicTrack(
                                id = "youtube:" + videoId,
                                title = title.ifBlank { "YouTube Music track" },
                                uri = "youtube:" + videoId,
                                artist = artist.ifBlank { "YouTube Music" },
                                artistBrowseId = columns.getOrNull(1)?.get("text")?.let(::linkedArtistBrowseId),
                                albumBrowseId = columns.getOrNull(2)?.get("text")?.let(::linkedAlbumBrowseId),
                                albumName = album.takeIf(String::isNotBlank),
                                duration = duration,
                                thumbnailUrl = findThumbnailUrl(renderer).orEmpty(),
                                playlistEntryId = findText(renderer, "playlistSetVideoId").takeIf(String::isNotBlank),
                                sourceName = "YouTube Music",
                                isVideo = artist.contains("views", ignoreCase = true) ||
                                    findText(renderer, "rowType").equals("video", ignoreCase = true),
                            )
                            result[track.id] = track
                        }
                    } else {
                        val panel = value["playlistPanelVideoRenderer"] as? JsonObject
                        if (panel != null) {
                            val videoId = panel.string("videoId").takeIf(IosVideoLibrary::isVideoId)
                            if (videoId != null) {
                                val title = displayText(panel["title"])
                                val byline = displayText(panel["longBylineText"])
                                    .ifBlank { displayText(panel["shortBylineText"]) }
                                val artist = byline.substringBefore(" · ").ifBlank { "YouTube Music" }
                                val track = IosMusicTrack(
                                    id = "youtube:$videoId",
                                    title = title.ifBlank { "YouTube Music track" },
                                    uri = "youtube:$videoId",
                                    artist = artist,
                                    artistBrowseId = linkedArtistBrowseId(panel["longBylineText"])
                                        ?: linkedArtistBrowseId(panel["shortBylineText"]),
                                    albumBrowseId = linkedAlbumBrowseId(panel["longBylineText"])
                                        ?: linkedAlbumBrowseId(panel["shortBylineText"]),
                                    duration = displayText(panel["lengthText"]),
                                    thumbnailUrl = findThumbnailUrl(panel).orEmpty(),
                                    sourceName = "YouTube Music",
                                    isVideo = byline.contains("views", ignoreCase = true),
                                )
                                result[track.id] = track
                            }
                        } else value.values.forEach { visit(it, depth + 1) }
                    }
                }
                else -> Unit
            }
        }
        visit(root, 0)
        return result.values.toList()
    }

    private fun parseHomeShelves(root: JsonElement): List<IosYouTubeMusicShelf> {
        val result = mutableListOf<IosYouTubeMusicShelf>()
        fun visit(value: JsonElement, depth: Int) {
            if (depth > 32 || result.size >= 40) return
            when (value) {
                is JsonArray -> value.forEach { visit(it, depth + 1) }
                is JsonObject -> {
                    val renderer = (value["musicShelfRenderer"] as? JsonObject)
                        ?: (value["musicCarouselShelfRenderer"] as? JsonObject)
                    if (renderer != null) {
                        val title = displayText(renderer["title"]).ifBlank {
                            displayText(renderer["header"])
                        }
                        val content = renderer["contents"] ?: renderer["content"]
                        val tracks = content?.let(::parseTracks).orEmpty()
                        val browseItems = content?.let(::parseBrowseItems).orEmpty()
                        if (title.isNotBlank() && (tracks.isNotEmpty() || browseItems.isNotEmpty())) {
                            result += IosYouTubeMusicShelf(
                                title = title,
                                tracks = tracks,
                                channelId = findText(renderer, "channelId").takeIf(String::isNotBlank),
                                reloadKey = findText(renderer, "reloadKey").takeIf(String::isNotBlank),
                                trackPlaylistId = content?.let { findText(it, "playlistId") }?.takeIf(String::isNotBlank),
                                browseItems = browseItems,
                            )
                        }
                        content?.let { visit(it, depth + 1) }
                    } else value.values.forEach { visit(it, depth + 1) }
                }
                else -> Unit
            }
        }
        visit(root, 0)
        return result.distinctBy { shelf ->
            shelf.title.lowercase() to (shelf.tracks.map(IosMusicTrack::id) to shelf.browseItems.map { it.kind to it.id })
        }
    }

    private fun parseMoodAndGenres(root: JsonElement): List<IosYouTubeMusicMoodSection> {
        val rootObject = root as? JsonObject ?: return emptyList()
        val tabs = rootObject.obj("contents")?.obj("singleColumnBrowseResultsRenderer")?.get("tabs") as? JsonArray
        val sections = (((tabs?.firstOrNull() as? JsonObject)?.obj("tabRenderer")
            ?.obj("content")?.obj("sectionListRenderer")?.get("contents")) as? JsonArray).orEmpty()
        val parsed = sections.mapNotNull { section ->
            val grid = (section as? JsonObject)?.obj("gridRenderer") ?: return@mapNotNull null
            val title = displayText(grid.obj("header")?.obj("gridHeaderRenderer")?.get("title"))
            val items = (grid["items"] as? JsonArray).orEmpty().mapNotNull { item ->
                val button = (item as? JsonObject)?.obj("musicNavigationButtonRenderer") ?: return@mapNotNull null
                val endpoint = button.obj("clickCommand")?.obj("browseEndpoint")
                    ?: button.obj("navigationEndpoint")?.obj("browseEndpoint")
                    ?: findBrowseEndpoint(button)
                    ?: return@mapNotNull null
                val browseId = endpoint.string("browseId").takeIf(String::isNotBlank) ?: return@mapNotNull null
                val label = displayText(button["buttonText"]).takeIf(String::isNotBlank) ?: return@mapNotNull null
                IosYouTubeMusicMood(
                    title = label,
                    browseId = browseId,
                    params = endpoint.string("params").takeIf(String::isNotBlank),
                    thumbnailUrl = findThumbnailUrl(button).orEmpty(),
                )
            }
            if (title.isBlank() || items.isEmpty()) null else IosYouTubeMusicMoodSection(title, items)
        }
        return parsed.filterIndexed { index, section ->
            if (section.title.equals("For you", ignoreCase = true)) return@filterIndexed false
            val later = parsed.drop(index + 1).flatMapTo(mutableSetOf()) { laterSection ->
                laterSection.items.map { it.browseId to it.params }
            }
            section.items.none { (it.browseId to it.params) in later }
        }
    }

    private fun findThumbnailUrl(root: JsonElement): String? {
        fun visit(value: JsonElement, depth: Int): String? {
            if (depth > 24) return null
            return when (value) {
                is JsonArray -> value.firstNotNullOfOrNull { visit(it, depth + 1) }
                is JsonObject -> {
                    val thumbnails = value["thumbnails"] as? JsonArray
                    val found = thumbnails?.mapNotNull { item ->
                        (item as? JsonObject)?.get("url")?.let { it as? JsonPrimitive }?.content
                    }?.lastOrNull()
                    found ?: value.values.firstNotNullOfOrNull { visit(it, depth + 1) }
                }
                else -> null
            }
        }
        return visit(root, 0)
    }

    private fun parsePlaylists(root: JsonElement): List<IosYouTubeMusicPlaylist> {
        val result = linkedMapOf<String, IosYouTubeMusicPlaylist>()
        fun visit(value: JsonElement, depth: Int) {
            if (depth > 32 || result.size >= 100) return
            when (value) {
                is JsonArray -> value.forEach { visit(it, depth + 1) }
                is JsonObject -> {
                    val renderer = value["musicTwoRowItemRenderer"] as? JsonObject
                    if (renderer != null) {
                        val browseEndpoint = findBrowseEndpoint(renderer)
                        val endpointBrowseId = browseEndpoint?.string("browseId").orEmpty()
                        val reloadKey = findText(renderer, "reloadKey")
                        val channelId = findText(renderer, "channelId")
                        val playlistId = findText(renderer, "playlistId")
                        val id = playlistId.ifBlank {
                            listOf(endpointBrowseId, reloadKey, channelId, findText(renderer, "browseId"))
                                .firstOrNull { it.startsWith("VL") && it.length > 2 }
                                .orEmpty()
                        }
                        val title = displayText(renderer["title"])
                        if (id.isNotBlank() && title.isNotBlank()) {
                            val normalizedId = id.removePrefix("VL")
                            result[normalizedId] = IosYouTubeMusicPlaylist(
                                id = normalizedId,
                                title = title,
                                browseId = endpointBrowseId.takeIf(String::isNotBlank)
                                    ?: id.takeIf { it.startsWith("VL") },
                                params = browseEndpoint?.string("params")?.takeIf(String::isNotBlank),
                                reloadKey = reloadKey.takeIf(String::isNotBlank),
                            )
                        }
                    } else value.values.forEach { visit(it, depth + 1) }
                }
                else -> Unit
            }
        }
        visit(root, 0)
        return result.values.toList()
    }

    private fun findBrowseEndpoint(root: JsonElement): JsonObject? {
        fun visit(value: JsonElement, depth: Int): JsonObject? {
            if (depth > 28) return null
            return when (value) {
                is JsonArray -> value.firstNotNullOfOrNull { visit(it, depth + 1) }
                is JsonObject -> {
                    (value["browseEndpoint"] as? JsonObject)
                        ?: ((value["navigationEndpoint"] as? JsonObject)?.get("browseEndpoint") as? JsonObject)
                        ?: value.values.firstNotNullOfOrNull { visit(it, depth + 1) }
                }
                else -> null
            }
        }
        return visit(root, 0)
    }

    private fun isLikedMusicPlaylist(playlist: IosYouTubeMusicPlaylist): Boolean =
        playlist.id.removePrefix("VL") == "LM" || playlist.browseId == "VLLM"

    private fun isLikedMusicShelf(shelf: IosYouTubeMusicShelf): Boolean {
        val ids = listOfNotNull(shelf.channelId, shelf.reloadKey)
        if (ids.any { it == "VLLM" || it == "LM" || it == "FEmusic_liked_videos" }) return true
        if (ids.any { it.startsWith("VL") }) return false
        if (!shelf.trackPlaylistId.isNullOrBlank()) return shelf.trackPlaylistId.removePrefix("VL") == "LM"
        return shelf.title.trim().lowercase() in setOf("liked music", "liked songs", "your likes")
    }

    private fun findText(root: JsonElement, key: String): String {
        var found = ""
        fun visit(value: JsonElement, depth: Int) {
            if (found.isNotBlank() || depth > 24) return
            when (value) {
                is JsonArray -> value.forEach { visit(it, depth + 1) }
                is JsonObject -> {
                    val candidate = value[key] as? JsonPrimitive
                    if (candidate != null && candidate.content.isNotBlank()) found = candidate.content
                    else value.values.forEach { visit(it, depth + 1) }
                }
                else -> Unit
            }
        }
        visit(root, 0)
        return found
    }

    private fun displayText(value: JsonElement?): String {
        if (value is JsonPrimitive) return value.content
        val obj = value as? JsonObject ?: return ""
        (obj["simpleText"] as? JsonPrimitive)?.content?.let { return it }
        val runs = obj["runs"] as? JsonArray ?: return ""
        return runs.mapNotNull { (it as? JsonObject)?.get("text") as? JsonPrimitive }
            .joinToString("") { it.content }
    }

    private fun objectsNamed(root: JsonElement, name: String): Sequence<JsonObject> {
        val matches = mutableListOf<JsonObject>()
        fun visit(value: JsonElement, depth: Int) {
            if (depth > 32) return
            when (value) {
                is JsonArray -> value.forEach { visit(it, depth + 1) }
                is JsonObject -> {
                    (value[name] as? JsonObject)?.let(matches::add)
                    value.values.forEach { visit(it, depth + 1) }
                }
                else -> Unit
            }
        }
        visit(root, 0)
        return matches.asSequence()
    }

    private fun linkedArtistBrowseId(value: JsonElement?): String? {
        return linkedMusicBrowseId(value, "ARTIST", listOf("UC"))
    }

    private fun linkedAlbumBrowseId(value: JsonElement?): String? {
        return linkedMusicBrowseId(value, "ALBUM", listOf("MPRE", "OLAK"))
    }

    private fun linkedMusicBrowseId(value: JsonElement?, pageType: String, prefixes: List<String>): String? {
        val runs = ((value as? JsonObject)?.get("runs") as? JsonArray).orEmpty()
        return runs.firstNotNullOfOrNull { element ->
            val run = element as? JsonObject ?: return@firstNotNullOfOrNull null
            val endpoint = run.obj("navigationEndpoint")?.obj("browseEndpoint") ?: return@firstNotNullOfOrNull null
            val browseId = endpoint.string("browseId").takeIf(String::isNotBlank) ?: return@firstNotNullOfOrNull null
            val endpointPageType = endpoint.obj("browseEndpointContextSupportedConfigs")
                ?.obj("browseEndpointContextMusicConfig")?.string("pageType").orEmpty()
            browseId.takeIf { pageType in endpointPageType || prefixes.any { prefix -> browseId.startsWith(prefix) } }
        }
    }

    private fun JsonObject.string(key: String): String =
        (this[key] as? JsonPrimitive)?.content.orEmpty()

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonArray?.orEmpty(): List<JsonElement> = this?.toList().orEmpty()
}
