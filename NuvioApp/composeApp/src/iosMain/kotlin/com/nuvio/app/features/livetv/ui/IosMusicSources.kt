package com.nuvio.app.features.livetv.ui

import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.features.plugins.cryptointerop.CC_MD5
import com.nuvio.app.features.plugins.cryptointerop.CC_MD5_DIGEST_LENGTH
import com.nuvio.app.features.servers.ServerStorage
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.contentType
import io.ktor.http.ContentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.refTo
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSURL
import platform.Security.SecRandomCopyBytes
import platform.Security.errSecSuccess
import platform.Security.kSecRandomDefault

internal data class IosMusicAlbum(val id: String, val title: String, val artist: String)
internal data class IosMusicPlaylist(val id: String, val title: String)
internal data class IosWebDavEntry(val name: String, val uri: String, val directory: Boolean)
internal data class IosMusicListing(
    val folders: List<IosMusicFolder> = emptyList(),
    val tracks: List<IosMusicTrack> = emptyList(),
    val shelves: List<IosYouTubeMusicShelf> = emptyList(),
)
internal data class IosMusicFolder(
    val title: String,
    val kind: String,
    val id: String = "",
    val browseId: String? = null,
    val browseParams: String? = null,
    val thumbnailUrl: String? = null,
)

/** Per-profile remote music accounts. Secrets live in the iOS Keychain via ServerStorage. */
internal class IosMusicSources(private val profile: Int) {
    val addons: IosMusicAddons by lazy { IosMusicAddons(profile) }
    private val client by lazy {
        HttpClient(Darwin) {
            expectSuccess = false
            followRedirects = false
            install(HttpTimeout) {
                requestTimeoutMillis = 20_000
                connectTimeoutMillis = 20_000
                socketTimeoutMillis = 20_000
            }
        }
    }
    private val defaults get() = NSUserDefaults.standardUserDefaults
    private val storageKey get() = ProfileScopedKey.of("ios_music_sources", profile)
    private val secretPrefix get() = "ios_music_profile_${profile}_"
    private val saved get() = runCatching { Json.parseToJsonElement(defaults.stringForKey(storageKey) ?: "{}") as? JsonObject }.getOrNull() ?: JsonObject(emptyMap())
    private val navUrl get() = saved.string("navUrl")
    private val navUser get() = saved.string("navUser")
    private val navSalt get() = saved.string("navSalt")
    private val navToken get() = ServerStorage.read(secretPrefix + "navToken").orEmpty()
    private val davUrl get() = saved.string("davUrl")
    private val davUser get() = saved.string("davUser")
    private val davPassword get() = ServerStorage.read(secretPrefix + "davPassword").orEmpty()
    val hasNavidrome get() = navUrl.isNotBlank() && navUser.isNotBlank() && navToken.isNotBlank() && navSalt.isNotBlank()
    val hasWebDav get() = davUrl.isNotBlank()
    val navidromeAddress get() = navUrl
    val navidromeUsername get() = navUser
    val webDavAddress get() = davUrl
    val webDavUsername get() = davUser

    @OptIn(ExperimentalForeignApi::class)
    suspend fun connectNavidrome(rawUrl: String, username: String, password: String) {
        require(username.isNotBlank() && password.isNotEmpty()) { "Enter the Navidrome username and password." }
        val base = serverBase(rawUrl)
        val saltBytes = ByteArray(8)
        check(SecRandomCopyBytes(kSecRandomDefault, saltBytes.size.toULong(), saltBytes.refTo(0)) == errSecSuccess) {
            "Secure random generation failed."
        }
        val salt = saltBytes.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
        val token = md5(password + salt)
        requestNavidrome(base, username.trim(), token, salt, "ping", emptyMap())
        saveSettings(buildJsonObject {
            put("navUrl", JsonPrimitive(base)); put("navUser", JsonPrimitive(username.trim())); put("navSalt", JsonPrimitive(salt))
            put("davUrl", JsonPrimitive(davUrl)); put("davUser", JsonPrimitive(davUser))
        })
        ServerStorage.write(secretPrefix + "navToken", token)
    }

    suspend fun connectWebDav(rawUrl: String, username: String, password: String) {
        val base = if (rawUrl.isBlank()) "" else serverBase(rawUrl)
        if (base.isNotEmpty()) listWebDav(base, base, username.trim(), password)
        saveSettings(buildJsonObject {
            put("navUrl", JsonPrimitive(navUrl)); put("navUser", JsonPrimitive(navUser)); put("navSalt", JsonPrimitive(navSalt))
            put("davUrl", JsonPrimitive(base)); put("davUser", JsonPrimitive(username.trim()))
        })
        ServerStorage.write(secretPrefix + "davPassword", password.takeIf { base.isNotEmpty() && username.isNotBlank() })
    }

    fun disconnectNavidrome() {
        saveSettings(buildJsonObject {
            put("davUrl", JsonPrimitive(davUrl)); put("davUser", JsonPrimitive(davUser))
        })
        ServerStorage.write(secretPrefix + "navToken", null)
    }

    fun disconnectWebDav() {
        saveSettings(buildJsonObject {
            put("navUrl", JsonPrimitive(navUrl)); put("navUser", JsonPrimitive(navUser)); put("navSalt", JsonPrimitive(navSalt))
        })
        ServerStorage.write(secretPrefix + "davPassword", null)
    }

    fun clear() {
        defaults.removeObjectForKey(storageKey)
        ServerStorage.write(secretPrefix + "navToken", null)
        ServerStorage.write(secretPrefix + "davPassword", null)
        IosMusicAddons(profile).clear()
    }

    suspend fun albums(offset: Int = 0): List<IosMusicAlbum> {
        val root = navi("getAlbumList2", mapOf("type" to "newest", "size" to "60", "offset" to offset.toString()))
        return root.arrayAt("albumList2", "album").mapNotNull { row ->
            val id = row.string("id").takeIf(String::isNotBlank) ?: return@mapNotNull null
            IosMusicAlbum(id, row.string("name").ifBlank { row.string("title") }, row.string("artist"))
        }
    }

    suspend fun playlists(): List<IosMusicPlaylist> = navi("getPlaylists").arrayAt("playlists", "playlist").mapNotNull { row ->
        val id = row.string("id").takeIf(String::isNotBlank) ?: return@mapNotNull null
        IosMusicPlaylist(id, row.string("name").ifBlank { "Playlist" })
    }

    suspend fun starredTracks(): List<IosMusicTrack> =
        tracks(navi("getStarred2").objectAt("starred2")?.array("song"))

    suspend fun search(query: String): List<IosMusicTrack> {
        require(query.isNotBlank())
        val result = navi("search3", mapOf(
            "query" to query.trim().take(200),
            "songCount" to "100",
            "albumCount" to "0",
            "artistCount" to "0",
        )).objectAt("searchResult3")
        return tracks(result?.array("song"))
    }

    suspend fun searchAddons(query: String): IosMusicAddonSearch = addons.search(query)

    suspend fun addonStream(track: IosMusicTrack): IosMusicAddonStream = addons.stream(track)

    suspend fun addonStreamUrl(track: IosMusicTrack): String = addons.streamUrl(track)

    suspend fun createPlaylist(name: String): IosMusicPlaylist {
        require(name.isNotBlank())
        val row = navi("createPlaylist", mapOf("name" to name.trim())).objectAt("playlist")
            ?: error("Navidrome did not return the new playlist.")
        val id = row.string("id").takeIf(String::isNotBlank) ?: error("Navidrome returned a playlist without an ID.")
        return IosMusicPlaylist(id, row.string("name").ifBlank { name.trim() })
    }

    suspend fun addToPlaylist(playlistId: String, track: IosMusicTrack) {
        require(track.uri.startsWith("navidrome:"))
        navi("updatePlaylist", mapOf(
            "playlistId" to playlistId,
            "songIdToAdd" to track.uri.substringAfter(':'),
        ))
    }

    suspend fun removeFromPlaylist(playlistId: String, songIndex: Int) {
        require(songIndex >= 0)
        navi("updatePlaylist", mapOf(
            "playlistId" to playlistId,
            "songIndexToRemove" to songIndex.toString(),
        ))
    }

    suspend fun deletePlaylist(playlistId: String) {
        navi("deletePlaylist", mapOf("id" to playlistId))
    }

    suspend fun albumTracks(id: String): List<IosMusicTrack> = tracks(navi("getAlbum", mapOf("id" to id)).objectAt("album")?.array("song"))
    suspend fun playlistTracks(id: String): List<IosMusicTrack> = tracks(navi("getPlaylist", mapOf("id" to id)).objectAt("playlist")?.array("entry"))

    fun streamUrl(track: IosMusicTrack): String {
        require(hasNavidrome && track.uri.startsWith("navidrome:"))
        return URLBuilder("${navUrl.trimEnd('/')}/rest/stream").apply {
            parameters.append("u", navUser); parameters.append("t", navToken); parameters.append("s", navSalt)
            parameters.append("v", "1.16.1"); parameters.append("c", "NuvioPlusIPTV"); parameters.append("f", "json")
            parameters.append("id", track.uri.substringAfter(':')); parameters.append("format", "raw")
        }.buildString()
    }

    suspend fun setStarred(track: IosMusicTrack, value: Boolean) {
        require(track.uri.startsWith("navidrome:"))
        navi(if (value) "star" else "unstar", mapOf("id" to track.uri.substringAfter(':')))
    }

    suspend fun scrobble(track: IosMusicTrack, submission: Boolean) {
        require(track.uri.startsWith("navidrome:"))
        navi("scrobble", mapOf("id" to track.uri.substringAfter(':'), "submission" to submission.toString()))
    }

    suspend fun listWebDav(url: String = davUrl, base: String = davUrl, username: String = davUser, password: String = davPassword): List<IosWebDavEntry> {
        require(url.isNotBlank() && insideCollection(base, url)) { "That folder is outside the configured WebDAV library." }
        val xml = """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:"><d:prop><d:displayname/><d:resourcetype/><d:getcontentlength/></d:prop></d:propfind>"""
        val response = client.request(url) {
            method = HttpMethod("PROPFIND")
            header("Depth", "1")
            header("Accept", "application/xml, text/xml")
            if (username.isNotBlank()) header("Authorization", "Basic ${base64("$username:$password")}")
            contentType(ContentType.parse("application/xml; charset=UTF-8"))
            setBody(xml)
        }
        check(response.status.value in 200..299) { "WebDAV returned HTTP ${response.status.value}." }
        val body = response.bodyAsText()
        require(body.length <= 4 * 1024 * 1024) { "WebDAV returned an oversized directory listing." }
        val responseBlocks = Regex("(?is)<(?:[A-Za-z0-9_]+:)?response\\b[^>]*>(.*?)</(?:[A-Za-z0-9_]+:)?response\\s*>").findAll(body)
        val result = responseBlocks.mapNotNull { match ->
            val row = match.groupValues[1]
            val href = xmlValue(row, "href") ?: return@mapNotNull null
            val resolved = resolveUrl(url, href)
            if (!insideCollection(base, resolved) || resolved.trimEnd('/') == url.trimEnd('/')) return@mapNotNull null
            val directory = Regex("(?is)<(?:[A-Za-z0-9_]+:)?collection(?:\\s|/|>)").containsMatchIn(row)
            val name = xmlValue(row, "displayname")?.takeIf(String::isNotBlank) ?: decodeLastPath(resolved)
            val extension = name.substringAfterLast('.', "").lowercase()
            if (!directory && extension !in AUDIO_EXTENSIONS) return@mapNotNull null
            IosWebDavEntry(name, resolved, directory)
        }.sortedWith(compareBy<IosWebDavEntry> { !it.directory }.thenBy { it.name.lowercase() }).toList()
        return result
    }

    fun webDavHeaders(uri: String): Map<String, String> {
        if (!hasWebDav || davUser.isBlank()) return emptyMap()
        val target = Url(uri)
        val root = Url(davUrl)
        if (!insideCollection(davUrl, uri) || target.host != root.host || target.port != root.port) return emptyMap()
        return mapOf("Authorization" to "Basic ${base64("$davUser:$davPassword")}")
    }

    suspend fun browseWebDav(path: String = ""): IosMusicListing {
        val base = davUrl.trimEnd('/') + "/"
        val folderUrl = if (path.isBlank()) base else resolveUrl(base, path)
        val entries = listWebDav(folderUrl)
        return IosMusicListing(
            folders = entries.filter { it.directory }.map { IosMusicFolder(it.name, "dav", it.uri) },
            tracks = entries.filterNot { it.directory }.map { entry ->
                val id = "webdav:${entry.uri}"
                IosMusicTrack(
                    id,
                    entry.name.substringBeforeLast('.', entry.name),
                    id,
                    artist = "WebDAV",
                    sourceName = "WebDAV",
                    fileExtension = entry.name.substringAfterLast('.', "").lowercase().takeIf { it in AUDIO_EXTENSIONS },
                )
            },
        )
    }

    private suspend fun navi(endpoint: String, params: Map<String, String> = emptyMap()): JsonObject {
        check(hasNavidrome) { "Connect a Navidrome server first." }
        return requestNavidrome(navUrl, navUser, navToken, navSalt, endpoint, params)
    }

    private suspend fun requestNavidrome(base: String, user: String, token: String, salt: String, endpoint: String, params: Map<String, String>): JsonObject {
        val url = URLBuilder("${base.trimEnd('/')}/rest/$endpoint").apply {
            parameters.append("u", user); parameters.append("t", token); parameters.append("s", salt)
            parameters.append("v", "1.16.1"); parameters.append("c", "NuvioPlusIPTV"); parameters.append("f", "json")
            params.forEach { (key, value) -> parameters.append(key, value) }
        }.buildString()
        val response = client.get(url) { header("User-Agent", "NuvioPlusIPTV") }
        check(response.status.value in 200..299) { "Navidrome returned HTTP ${response.status.value}." }
        val text = response.bodyAsText()
        require(text.length <= 4 * 1024 * 1024) { "Navidrome returned an oversized response." }
        val root = runCatching { Json.parseToJsonElement(text).jsonObject["subsonic-response"]?.jsonObject }.getOrNull()
            ?: error("Navidrome returned an unexpected response.")
        if (root["status"]?.jsonPrimitive?.content != "ok") {
            error(root["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content ?: "Navidrome rejected the request.")
        }
        return root
    }

    private fun tracks(rows: JsonArray?): List<IosMusicTrack> = rows.orEmpty().mapNotNull { element ->
        val row = element as? JsonObject ?: return@mapNotNull null
        val id = row.string("id").takeIf(String::isNotBlank) ?: return@mapNotNull null
        val seconds = row["duration"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
        IosMusicTrack(
            id = "navidrome:$id",
            title = row.string("title").ifBlank { "Unknown track" },
            uri = "navidrome:$id",
            artist = row.string("artist").ifBlank { "Navidrome" },
            albumName = row.string("album").takeIf(String::isNotBlank),
            duration = formatTrackDuration(seconds),
            starred = row["starred"]?.takeUnless { it == JsonNull }?.let {
                (it as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: true
            },
            sourceName = "Navidrome",
            fileExtension = row.string("suffix").lowercase().takeIf { it in AUDIO_EXTENSIONS },
        )
    }

    private fun saveSettings(payload: JsonObject) { defaults.setObject(payload.toString(), forKey = storageKey) }

    private fun serverBase(raw: String): String {
        val uri = NSURL(string = raw.trim()) ?: error("Enter a valid server address.")
        val scheme = uri.scheme?.lowercase()
        val host = uri.host?.lowercase().orEmpty()
        require(scheme == "https" || (scheme == "http" && host.isIOSMusicLocalHost())) {
            "Use HTTPS for your music server (HTTP is allowed on your local network)."
        }
        require(uri.user == null && uri.password == null && uri.query == null && uri.fragment == null) {
            "Enter the server address without credentials, query parameters or a fragment."
        }
        require(host.isNotBlank()) { "Enter a valid server address." }
        return raw.trim().trimEnd('/') + "/"
    }

    private fun insideCollection(base: String, candidate: String): Boolean = runCatching {
        val root = Url(base)
        val target = Url(candidate)
        root.protocol == target.protocol && root.host == target.host && root.port == target.port &&
            target.user.isNullOrBlank() && target.password.isNullOrBlank() &&
            (target.encodedPath.trimEnd('/') == root.encodedPath.trimEnd('/') ||
                target.encodedPath.startsWith(root.encodedPath.trimEnd('/') + "/")) &&
            target.pathSegments.none { it == ".." || '/' in it || '\\' in it }
    }.getOrDefault(false)

    private fun resolveUrl(base: String, relative: String): String = runCatching {
        val baseUrl = NSURL(string = base)
        NSURL(string = relative, relativeToURL = baseUrl)?.absoluteURL?.absoluteString
    }.getOrNull() ?: error("WebDAV returned an invalid path.")

    private fun xmlValue(row: String, localName: String): String? {
        val pattern = Regex("(?is)<(?:[A-Za-z0-9_]+:)?${Regex.escape(localName)}(?:\\s[^>]*)?>(.*?)</(?:[A-Za-z0-9_]+:)?${Regex.escape(localName)}\\s*>")
        return pattern.find(row)?.groupValues?.getOrNull(1)?.replace(Regex("(?is)<[^>]+>"), "")?.trim()?.let(::xmlUnescape)
    }

    private fun decodeLastPath(value: String): String = value.trimEnd('/').substringAfterLast('/').replace("%20", " ")
    private fun xmlUnescape(value: String): String = value
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&apos;", "'")

    private fun md5(value: String): String {
        val source = value.encodeToByteArray()
        // Navidrome's Subsonic token is MD5(password + salt), provided by CommonCrypto on iOS.
        return iosMd5(source)
    }

    private fun formatTrackDuration(seconds: Int): String {
        if (seconds <= 0) return ""
        val hours = seconds / 3600
        val minutes = seconds / 60 % 60
        val remainder = seconds % 60
        return if (hours > 0) "$hours:${minutes.toString().padStart(2, '0')}:${remainder.toString().padStart(2, '0')}"
        else "${seconds / 60}:${remainder.toString().padStart(2, '0')}"
    }

    private companion object {
        val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "aac", "flac", "ogg", "oga", "opus", "wav", "wma", "m4b")
    }
}

private fun JsonObject.string(key: String): String = (this[key] as? JsonPrimitive)?.content.orEmpty()
private fun JsonObject.objectAt(key: String): JsonObject? = this[key] as? JsonObject
private fun JsonObject.array(key: String): JsonArray? = this[key] as? JsonArray
private fun JsonObject.arrayAt(parent: String, child: String): List<JsonObject> = objectAt(parent)?.array(child).orEmpty().mapNotNull { it as? JsonObject }
private fun JsonArray?.orEmpty(): List<JsonElement> = this?.toList().orEmpty()

private fun base64(value: String): String {
    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    val bytes = value.encodeToByteArray()
    return buildString((bytes.size + 2) / 3 * 4) {
        var i = 0
        while (i < bytes.size) {
            val a = bytes[i++].toInt() and 0xff
            val b = if (i < bytes.size) bytes[i++].toInt() and 0xff else -1
            val c = if (i < bytes.size) bytes[i++].toInt() and 0xff else -1
            append(alphabet[a shr 2])
            append(alphabet[((a and 3) shl 4) or if (b >= 0) b shr 4 else 0])
            append(if (b >= 0) alphabet[((b and 15) shl 2) or if (c >= 0) c shr 6 else 0] else '=')
            append(if (c >= 0) alphabet[c and 63] else '=')
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
internal fun iosMd5(data: ByteArray): String {
    val digest = UByteArray(CC_MD5_DIGEST_LENGTH.toInt())
    CC_MD5(data.refTo(0), data.size.toUInt(), digest.refTo(0))
    return digest.joinToString("") { it.toString(16).padStart(2, '0') }
}
