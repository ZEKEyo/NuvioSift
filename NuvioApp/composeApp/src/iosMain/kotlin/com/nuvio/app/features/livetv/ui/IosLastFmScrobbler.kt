package com.nuvio.app.features.livetv.ui

import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.features.servers.ServerStorage
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.min

internal data class IosLastFmAccount(
    val username: String,
    val enabled: Boolean,
    val configured: Boolean,
) {
    val signedIn: Boolean get() = username.isNotBlank() && configured
}

/** Profile-scoped Last.fm credentials and scrobble protocol, adapted from upstream MusicScrobbler. */
internal class IosLastFmScrobbler(private val profile: Int) {
    private val defaults get() = platform.Foundation.NSUserDefaults.standardUserDefaults
    private val userKey get() = ProfileScopedKey.of("ios_music_lastfm_user", profile)
    private val enabledKey get() = ProfileScopedKey.of("ios_music_lastfm_enabled", profile)
    private val secretPrefix get() = "ios_music_profile_${profile}_lastfm_"
    private val client by lazy {
        HttpClient(Darwin) {
            expectSuccess = false
            install(HttpTimeout) {
                requestTimeoutMillis = 15_000
                connectTimeoutMillis = 8_000
                socketTimeoutMillis = 15_000
            }
        }
    }
    private var observedTrackId: String? = null
    private var announcedTrackId: String? = null
    private var scrobbledTrackId: String? = null
    private var lastPositionMs = 0L

    val account: IosLastFmAccount
        get() = IosLastFmAccount(
            username = defaults.stringForKey(userKey).orEmpty(),
            enabled = defaults.stringForKey(enabledKey)?.toBooleanStrictOrNull() ?: false,
            configured = ServerStorage.read(secretPrefix + "api_key").orEmpty().isNotBlank() &&
                ServerStorage.read(secretPrefix + "api_secret").orEmpty().isNotBlank() &&
                ServerStorage.read(secretPrefix + "session").orEmpty().isNotBlank(),
        )

    val storedApiKey: String get() = ServerStorage.read(secretPrefix + "api_key").orEmpty()
    val storedApiSecret: String get() = ServerStorage.read(secretPrefix + "api_secret").orEmpty()

    suspend fun login(apiKey: String, apiSecret: String, username: String, password: String): String {
        val key = apiKey.trim()
        val secret = apiSecret.trim()
        val name = username.trim()
        require(key.isNotBlank() && secret.isNotBlank()) { "Enter your Last.fm API key and shared secret." }
        require(name.isNotBlank() && password.isNotBlank()) { "Enter your Last.fm username and password." }
        val response = request(
            mapOf(
                "method" to "auth.getMobileSession",
                "api_key" to key,
                "username" to name,
                "password" to password,
            ),
            secret,
        )
        val session = response["session"] as? JsonObject ?: error("Last.fm did not return a session.")
        val sessionKey = session.string("key").takeIf(String::isNotBlank) ?: error("Last.fm did not return a session key.")
        val signedInName = session.string("name").ifBlank { name }
        ServerStorage.write(secretPrefix + "api_key", key)
        ServerStorage.write(secretPrefix + "api_secret", secret)
        ServerStorage.write(secretPrefix + "session", sessionKey)
        defaults.setObject(signedInName, forKey = userKey)
        defaults.setObject("true", forKey = enabledKey)
        resetPlaybackState()
        return signedInName
    }

    fun setEnabled(enabled: Boolean) {
        require(!enabled || account.signedIn) { "Sign in to Last.fm first." }
        defaults.setObject(enabled.toString(), forKey = enabledKey)
        resetPlaybackState()
    }

    fun signOut() {
        defaults.removeObjectForKey(userKey)
        defaults.removeObjectForKey(enabledKey)
        ServerStorage.write(secretPrefix + "session", null)
        resetPlaybackState()
        // App key and secret are kept in Keychain for this profile so the next login need not re-enter them.
    }

    fun clear() {
        signOut()
        ServerStorage.write(secretPrefix + "api_key", null)
        ServerStorage.write(secretPrefix + "api_secret", null)
    }

    private fun resetPlaybackState() {
        observedTrackId = null
        announcedTrackId = null
        scrobbledTrackId = null
        lastPositionMs = 0L
    }

    suspend fun onPlayback(track: IosMusicTrack, positionMs: Long, durationMs: Long, isPlaying: Boolean) {
        val account = account
        if (!account.enabled || !account.configured) return
        val key = ServerStorage.read(secretPrefix + "api_key").orEmpty()
        val secret = ServerStorage.read(secretPrefix + "api_secret").orEmpty()
        val session = ServerStorage.read(secretPrefix + "session").orEmpty()
        if (key.isBlank() || secret.isBlank() || session.isBlank()) return
        val currentId = track.id
        if (observedTrackId != currentId) {
            observedTrackId = currentId
            announcedTrackId = null
            scrobbledTrackId = null
            lastPositionMs = 0L
        } else if (positionMs + 5_000L < lastPositionMs) {
            announcedTrackId = null
            scrobbledTrackId = null
        }
        lastPositionMs = positionMs
        if (isPlaying && announcedTrackId != currentId) {
            val params = trackParams("track.updateNowPlaying", key, session, track)
            request(params, secret)
            announcedTrackId = currentId
            scrobbledTrackId = null
        }
        if (!isPlaying || durationMs < MIN_SCROBBLE_DURATION_MS || scrobbledTrackId == currentId) return
        if (positionMs >= min(durationMs / 2L, MAX_SCROBBLE_THRESHOLD_MS)) {
            val params = trackParams("track.scrobble", key, session, track) + mapOf(
                "timestamp" to (kotlin.time.Clock.System.now().toEpochMilliseconds() / 1000L).toString(),
                "duration" to (durationMs / 1000L).coerceAtLeast(1L).toString(),
            )
            request(params, secret)
            scrobbledTrackId = currentId
        }
    }

    private fun trackParams(method: String, apiKey: String, session: String, track: IosMusicTrack): Map<String, String> = buildMap {
        put("method", method)
        put("api_key", apiKey)
        put("sk", session)
        put("artist", track.artist.ifBlank { "Unknown Artist" })
        put("track", track.title)
        track.albumName?.takeIf(String::isNotBlank)?.let { put("album", it) }
    }

    private suspend fun request(params: Map<String, String>, secret: String): JsonObject {
        val signed = params + ("api_sig" to signature(params, secret))
        val body = (signed + ("format" to "json")).entries.joinToString("&") { (name, value) ->
            "${name.formEncode()}=${value.formEncode()}"
        }
        val response = client.post(ENDPOINT) {
            header("User-Agent", "NuvioPlusIPTV iOS")
            contentType(ContentType.Application.FormUrlEncoded)
            setBody(body)
        }
        val text = response.bodyAsText()
        require(text.length <= MAX_RESPONSE_LENGTH) { "Last.fm returned an oversized response." }
        val root = runCatching { Json.parseToJsonElement(text).jsonObject }
            .getOrElse { error("Last.fm returned unreadable data.") }
        val error = root["message"]?.jsonPrimitive?.contentOrNull
            ?: root["error"]?.jsonPrimitive?.contentOrNull
        check(response.status.value in 200..299 && error.isNullOrBlank()) {
            error?.takeIf(String::isNotBlank) ?: "Last.fm returned HTTP ${response.status.value}."
        }
        return root
    }

    private fun signature(params: Map<String, String>, secret: String): String =
        iosMd5((params.entries.sortedBy { it.key }.joinToString("") { (name, value) -> name + value } + secret).encodeToByteArray())

    private fun String.formEncode(): String = buildString {
        encodeToByteArray().forEach { byte ->
            val value = byte.toInt() and 0xff
            val char = value.toChar()
            when {
                char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char in "*-._" -> append(char)
                char == ' ' -> append('+')
                else -> append('%').append(value.toString(16).uppercase().padStart(2, '0'))
            }
        }
    }

    private companion object {
        const val ENDPOINT = "https://ws.audioscrobbler.com/2.0/"
        const val MAX_RESPONSE_LENGTH = 512 * 1024
        const val MIN_SCROBBLE_DURATION_MS = 30_000L
        const val MAX_SCROBBLE_THRESHOLD_MS = 4 * 60_000L
    }
}

private fun JsonObject.string(key: String): String = this[key]?.jsonPrimitive?.contentOrNull.orEmpty()
