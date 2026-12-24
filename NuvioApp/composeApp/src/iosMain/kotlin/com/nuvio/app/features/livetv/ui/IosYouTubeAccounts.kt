package com.nuvio.app.features.livetv.ui

import com.nuvio.app.features.servers.ServerStorage
import com.nuvio.app.features.livetv.model.LiveTvClock
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.random.Random

/** A YouTube account or channel profile, isolated by app profile and by NuTube/Music. */
internal data class IosYouTubeAccount(
    val id: String,
    val name: String,
    val email: String,
    val avatarUrl: String,
    val pageIdToken: String,
    val dataSyncId: String,
    internal val refreshToken: String,
    val selected: Boolean,
)

internal data class IosYouTubeAuth(
    val accessToken: String,
    val pageIdToken: String,
    val apiKey: String,
    val clientVersion: String,
    val dataSyncId: String,
    val visitorData: String,
)

internal data class IosYouTubeOAuthClient(
    val clientId: String,
    val clientSecret: String,
    val apiKey: String,
    val clientVersion: String,
    val visitorData: String,
)

internal data class IosYouTubeClientConfig(val apiKey: String, val clientVersion: String, val visitorData: String)

/**
 * iOS counterpart to YouTubeAccountScopes. Android's account engine is Android/JVM-only, so this
 * uses its TV device-code endpoints directly. Tokens never pass through NSUserDefaults; the
 * complete account/profile set is protected in Keychain using one key per app profile and feature.
 */
internal class IosYouTubeAccounts(
    private val profile: Int,
    private val feature: String,
) {
    private val accessTokenMutex = Mutex()
    private var cachedAccessRefreshToken: String? = null
    private var cachedAccessToken: String? = null
    private var cachedAccessExpiresAtMs = 0L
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
    private val key = "ios_youtube_${feature}_profile_$profile"

    fun accounts(): List<IosYouTubeAccount> = decode(ServerStorage.read(key))

    fun selected(): IosYouTubeAccount? = accounts().firstOrNull { it.selected }

    fun clear() {
        ServerStorage.write(key, null)
        cachedAccessRefreshToken = null
        cachedAccessToken = null
        cachedAccessExpiresAtMs = 0L
    }

    fun select(id: String) {
        val current = accounts()
        if (current.none { it.id == id }) return
        persist(current.map { it.copy(selected = it.id == id) })
    }

    /** Rechecks the selected Google login and refreshes its channel/profile names and avatars. */
    suspend fun refresh(): List<IosYouTubeAccount> {
        val current = accounts()
        val token = current.firstOrNull { it.selected }?.refreshToken ?: return current
        val profiles = loadProfiles(token, refreshAccess(token))
        val previousSelected = current.firstOrNull { it.selected }?.id
        val updated = mergeProfiles(current, profiles, previousSelected)
        persist(updated)
        return updated
    }

    /**
     * Starts the same TV sign-in as Android. [showCode] runs as soon as YouTube returns a code;
     * polling stays cancellable with the caller's coroutine.
     */
    var signInStage = "Loading YouTube configuration"
        private set

    suspend fun addAccount(showCode: (code: String, activationLink: String) -> Unit): List<IosYouTubeAccount> {
        val oauth = youtubeOAuthClient()
        val deviceId = Random.nextBytes(16).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
        val request = buildJsonObject {
            put("client_id", oauth.clientId)
            put("device_id", deviceId)
            put("model_name", "ytlr::")
            put("scope", "http://gdata.youtube.com https://www.googleapis.com/auth/youtube-paid-content")
        }
        signInStage = "Requesting an activation code"
        val codeResponse = postJson("https://www.youtube.com/o/oauth2/device/code", request.toString())
        val deviceCode = codeResponse.string("device_code")
            .ifBlank { error(codeResponse.string("error_description", "error").ifBlank { "YouTube did not provide a sign-in code." }) }
        val userCode = codeResponse.string("user_code").ifBlank { error("YouTube returned an empty sign-in code.") }
        val activation = codeResponse.string("verification_url", "verificationUrl").ifBlank { "https://www.youtube.com/activate" }
        val activationLink = "$activation?user_code=${userCode.replace(" ", "-")}"
        signInStage = "Checking YouTube approval"
        showCode(userCode, activationLink)

        val lifetime = codeResponse.int("expires_in").takeIf { it > 0 } ?: 300
        val deadline = LiveTvClock.nowMs() + lifetime.coerceAtMost(1800) * 1_000L
        var intervalSeconds = codeResponse.int("interval").takeIf { it > 0 } ?: 5
        var retrySeconds = intervalSeconds
        val payload = buildJsonObject {
            put("code", deviceCode)
            put("client_id", oauth.clientId)
            put("client_secret", oauth.clientSecret)
            put("grant_type", "http://oauth.net/grant_type/device/1.0")
        }.toString()
        var approvedAccess = ""
        var refreshToken: String? = null
        while (true) {
            val remaining = deadline - LiveTvClock.nowMs()
            if (remaining <= 0) break
            delay(minOf(remaining, retrySeconds * 1_000L))
            if (LiveTvClock.nowMs() >= deadline) break
            val tokenResponse = try {
                postJson("https://www.youtube.com/o/oauth2/token", payload)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                if (!failure.isTemporaryConnectionFailure()) throw failure
                retrySeconds = maxOf(intervalSeconds, minOf(30L, retrySeconds * 2L).toInt())
                continue
            }
            retrySeconds = intervalSeconds
            refreshToken = tokenResponse.string("refresh_token").takeIf(String::isNotBlank)
            if (refreshToken != null) {
                approvedAccess = tokenResponse.string("access_token")
                break
            }
            when (tokenResponse.string("error")) {
                "authorization_pending" -> Unit
                "slow_down" -> {
                    intervalSeconds = intervalSeconds.coerceAtMost(1800) + 5
                    retrySeconds = intervalSeconds
                }
                "access_denied" -> error("YouTube sign-in was declined.")
                "expired_token" -> break
                "" -> if (tokenResponse.string("access_token").isNotBlank()) {
                    error("YouTube approved sign-in but did not return a refresh token.")
                }
                else -> error("YouTube could not complete sign-in. Try a new code.")
            }
        }
        val token = refreshToken ?: error("YouTube sign-in timed out. Try again with a new code.")
        signInStage = "Obtaining YouTube access"
        val access = approvedAccess.ifBlank { retryAccountConnection { refreshAccess(token) } }
        // OAuth establishes the default identity independently of channel enumeration.
        val next = try {
            retryAccountConnection { loadProfiles(token, access) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            listOf(IosYouTubeAccount(
                id = "${token.hashCode().toString(16)}_default",
                name = "YouTube account", email = "", avatarUrl = "",
                pageIdToken = "", dataSyncId = "", refreshToken = token, selected = true,
            ))
        }
        signInStage = "Saving the account in iOS Keychain"
        currentCoroutineContext().ensureActive()
        val current = accounts()
        val merged = mergeProfiles(current, next, next.firstOrNull { it.selected }?.id ?: next.firstOrNull()?.id)
        persist(merged)
        check(selected()?.refreshToken == token)
        return merged
    }

    /** Signs out the selected Google login, including its channel profiles, like Android does. */
    fun signOut() {
        val current = accounts()
        val token = current.firstOrNull { it.selected }?.refreshToken ?: return
        val remaining = current.filterNot { it.refreshToken == token }
        persist(remaining.mapIndexed { index, account -> account.copy(selected = index == 0) })
        if (cachedAccessRefreshToken == token) {
            cachedAccessRefreshToken = null
            cachedAccessToken = null
            cachedAccessExpiresAtMs = 0L
        }
    }

    /** Gets a short-lived access token and the selected channel token for YouTube InnerTube calls. */
    suspend fun auth(): IosYouTubeAuth? {
        val selected = selected() ?: return null
        val oauth = youtubeOAuthClient()
        val access = refreshAccess(selected.refreshToken)
        return IosYouTubeAuth(access, selected.pageIdToken, oauth.apiKey, oauth.clientVersion, selected.dataSyncId, oauth.visitorData)
    }

    suspend fun invalidateAccessToken(accessToken: String) {
        accessTokenMutex.withLock {
            if (cachedAccessToken == accessToken) {
                cachedAccessRefreshToken = null
                cachedAccessToken = null
                cachedAccessExpiresAtMs = 0L
            }
        }
    }

    suspend fun apiConfiguration(): IosYouTubeClientConfig = youtubeOAuthClient().let {
        IosYouTubeClientConfig(it.apiKey, it.clientVersion, it.visitorData)
    }

    private suspend fun refreshAccess(refreshToken: String): String {
        return accessTokenMutex.withLock {
            val now = LiveTvClock.nowMs()
            cachedAccessToken?.takeIf {
                cachedAccessRefreshToken == refreshToken && cachedAccessExpiresAtMs > now + 60_000L
            }?.let { return@withLock it }

            val oauth = youtubeOAuthClient()
            val tokenResponse = postJson(
                "https://www.youtube.com/o/oauth2/token",
                buildJsonObject {
                    put("refresh_token", refreshToken)
                    put("client_id", oauth.clientId)
                    put("client_secret", oauth.clientSecret)
                    put("grant_type", "refresh_token")
                }.toString(),
            )
            val access = tokenResponse.string("access_token")
            check(access.isNotBlank()) {
                tokenResponse.string("error_description", "error").ifBlank { "YouTube could not refresh this account." }
            }
            val expiresIn = tokenResponse.int("expires_in").takeIf { it > 0 } ?: 3600
            cachedAccessRefreshToken = refreshToken
            cachedAccessToken = access
            cachedAccessExpiresAtMs = LiveTvClock.nowMs() + expiresIn.coerceIn(60, 86_400) * 1000L
            access
        }
    }

    private suspend fun loadProfiles(refreshToken: String, access: String): List<IosYouTubeAccount> {
        val oauth = youtubeOAuthClient()
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "TVHTML5")
                    put("clientVersion", oauth.clientVersion)
                    put("hl", "en")
                    put("gl", "US")
                }
            }
        }
        val response = client.post("https://www.youtube.com/youtubei/v1/account/accounts_list") {
            if (oauth.apiKey.isNotBlank()) url.parameters.append("key", oauth.apiKey)
            header("User-Agent", TV_USER_AGENT)
            header("Authorization", "Bearer $access")
            header("X-YouTube-Client-Name", "7")
            header("X-YouTube-Client-Version", oauth.clientVersion)
            header("Origin", "https://www.youtube.com")
            contentType(ContentType.Application.Json)
            setBody(body.toString())
        }
        val raw = response.bodyAsText()
        check(response.status.value in 200..299) { "YouTube account refresh returned HTTP ${response.status.value}." }
        val root = runCatching { Json.parseToJsonElement(raw) }.getOrElse { error("YouTube returned unreadable account data.") }
        val found = linkedMapOf<String, IosYouTubeAccount>()
        fun visit(value: JsonElement, depth: Int) {
            if (depth > 24 || found.size >= 50) return
            when (value) {
                is JsonArray -> value.forEach { visit(it, depth + 1) }
                is JsonObject -> {
                    val item = value["accountItem"] as? JsonObject
                    if (item != null) {
                        val name = item.label("accountName")
                        val pageId = item.findString("pageId")
                        val dataSyncId = normalizeDataSyncId(item.findString("datasyncIdToken"))
                        if (name.isNotBlank() && (pageId != null || dataSyncId != null)) {
                            val identity = pageId ?: requireNotNull(dataSyncId)
                            val id = "${refreshToken.hashCode().toString(16)}_${identity.hashCode().toString(16)}"
                            found[id] = IosYouTubeAccount(
                                id = id,
                                name = name,
                                email = item.label("channelHandle").ifBlank { item.label("accountByline") },
                                avatarUrl = item.avatarUrl(),
                                pageIdToken = pageId.orEmpty(),
                                dataSyncId = dataSyncId.orEmpty(),
                                refreshToken = refreshToken,
                                selected = item.boolean("isSelected"),
                            )
                        }
                    }
                    value.values.forEach { visit(it, depth + 1) }
                }
                else -> Unit
            }
        }
        visit(root, 0)
        val profiles = found.values.toList()
        check(profiles.isNotEmpty()) { "YouTube did not return any channel profiles for this account." }
        return profiles
    }

    private suspend fun youtubeOAuthClient(): IosYouTubeOAuthClient {
        cachedOAuthClient?.let { cached ->
            if (LiveTvClock.nowMs() - cachedAt < 6 * 60 * 60 * 1000L) return cached
        }
        val page = getText("https://www.youtube.com/tv", TV_USER_AGENT)
        require(page.length <= 8 * 1024 * 1024) { "YouTube TV configuration was too large." }
        val pageText = page.replace("\\/", "/").replace("\\u0026", "&")
        val basePath = Regex("id=\\\"base-js\\\" src=\\\"([^\\\"]+)\\\"").find(pageText)?.groupValues?.get(1)
            ?: Regex("\\.src = '(.*?m=base)'").find(pageText)?.groupValues?.get(1)
            ?: error("YouTube did not provide its TV sign-in configuration.")
        val scriptUrl = when {
            basePath.startsWith("https://") || basePath.startsWith("http://") -> basePath
            basePath.startsWith("//") -> "https:$basePath"
            else -> "https://www.youtube.com${if (basePath.startsWith('/')) "" else "/"}$basePath"
        }
        val script = getText(scriptUrl, TV_USER_AGENT)
        require(script.length <= 12 * 1024 * 1024) { "YouTube TV sign-in configuration was too large." }
        val match = Regex("""clientId:"([^"]+\.apps\.googleusercontent\.com)",\s*[^:"]+:"([^"]+)"""").find(script)
            ?: error("YouTube did not provide a TV sign-in client.")
        val apiKey = Regex("\\\"INNERTUBE_API_KEY\\\":\\\"([^\\\"]+)\\\"").find(pageText)?.groupValues?.get(1).orEmpty()
        val visitorData = Regex("\\\"VISITOR_DATA\\\":\\\"([^\\\"]+)\\\"").find(pageText)?.groupValues?.get(1).orEmpty()
        val clientVersion = Regex("\\\"INNERTUBE_CLIENT_VERSION\\\":\\\"([^\\\"]+)\\\"").find(pageText)?.groupValues?.get(1)
            ?: Regex("\\\"clientVersion\\\":\\\"(7\\.[^\\\"]+)\\\"").find(pageText)?.groupValues?.get(1)
            ?: "7.20251215.00.00"
        return IosYouTubeOAuthClient(match.groupValues[1], match.groupValues[2], apiKey, clientVersion, visitorData).also {
            cachedOAuthClient = it
            cachedAt = LiveTvClock.nowMs()
        }
    }

    private suspend fun getText(url: String, userAgent: String? = null): String {
        val response = client.get(url) {
            userAgent?.let { header("User-Agent", it) }
            header("Accept-Language", "en-US,en;q=0.9")
        }
        check(response.status.value in 200..299) { "YouTube returned HTTP ${response.status.value}." }
        return response.bodyAsText()
    }

    private suspend fun postJson(url: String, body: String): JsonObject {
        val response = client.post(url) {
            header("User-Agent", TV_USER_AGENT)
            header("Origin", "https://www.youtube.com")
            contentType(ContentType.Application.Json)
            setBody(body)
        }
        val text = response.bodyAsText()
        if (response.status.value in 500..599 || response.status.value == 408) {
            throw IOException("YouTube is temporarily unavailable.")
        }
        return runCatching { Json.parseToJsonElement(text).jsonObject }
            .getOrElse { error("YouTube returned unreadable sign-in data (HTTP ${response.status.value}).") }
    }

    private fun persist(accounts: List<IosYouTubeAccount>) {
        if (accounts.isEmpty()) {
            ServerStorage.write(key, null)
            return
        }
        val payload = kotlinx.serialization.json.buildJsonArray {
            accounts.forEach { account ->
                add(buildJsonObject {
                    put("id", account.id)
                    put("name", account.name)
                    put("email", account.email)
                    put("avatarUrl", account.avatarUrl)
                    put("pageIdToken", account.pageIdToken)
                    put("dataSyncId", account.dataSyncId)
                    put("refreshToken", account.refreshToken)
                    put("selected", account.selected)
                })
            }
        }
        ServerStorage.write(key, payload.toString())
    }

    private fun decode(raw: String?): List<IosYouTubeAccount> {
        if (raw.isNullOrBlank()) return emptyList()
        val rows = runCatching { Json.parseToJsonElement(raw) as? JsonArray }.getOrNull() ?: return emptyList()
        return rows.mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            val token = row.string("refreshToken")
            val pageId = row.string("pageIdToken")
            val dataSyncId = normalizeDataSyncId(row.string("dataSyncId"))
            if (token.isBlank() || (pageId.isBlank() && dataSyncId == null && row.string("id") != "${token.hashCode().toString(16)}_default")) return@mapNotNull null
            IosYouTubeAccount(
                id = row.string("id").ifBlank { "${token.hashCode()}_${pageId.hashCode()}" },
                name = row.string("name").ifBlank { "YouTube account" },
                email = row.string("email"),
                avatarUrl = row.string("avatarUrl"),
                pageIdToken = pageId,
                dataSyncId = dataSyncId.orEmpty(),
                refreshToken = token,
                selected = row.boolean("selected"),
            )
        }.let { list ->
            if (list.isNotEmpty() && list.none { it.selected }) list.mapIndexed { index, value -> value.copy(selected = index == 0) }
            else list
        }
    }

    private fun mergeProfiles(
        old: List<IosYouTubeAccount>,
        fresh: List<IosYouTubeAccount>,
        preferredId: String?,
    ): List<IosYouTubeAccount> {
        val combined = (old.filterNot { it.refreshToken == fresh.firstOrNull()?.refreshToken } + fresh).distinctBy { it.id }
        val selectedId = preferredId?.takeIf { id -> combined.any { it.id == id } }
            ?: old.firstOrNull { it.selected }?.id?.takeIf { id -> combined.any { it.id == id } }
            ?: fresh.firstOrNull()?.id
        return combined.map { it.copy(selected = it.id == selectedId) }
    }

    private fun JsonObject.string(vararg keys: String): String = keys.firstNotNullOfOrNull { key ->
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
    }.orEmpty()

    private fun JsonObject.label(key: String): String {
        val value = this[key] as? JsonObject ?: return string(key)
        (value["simpleText"] as? JsonPrimitive)?.content?.let { return it }
        val runs = value["runs"] as? JsonArray ?: return ""
        return runs.mapNotNull { (it as? JsonObject)?.get("text") as? JsonPrimitive }
            .joinToString("") { it.content }
    }

    private fun JsonObject.findString(target: String): String? {
        var found: String? = null
        fun visit(value: JsonElement, depth: Int) {
            if (found != null || depth > 16) return
            when (value) {
                is JsonArray -> value.forEach { visit(it, depth + 1) }
                is JsonObject -> value.forEach { (key, child) ->
                    if (key.equals(target, ignoreCase = true) && child is JsonPrimitive && child.isString && child.content.isNotBlank()) {
                        found = child.content
                    } else visit(child, depth + 1)
                }
                else -> Unit
            }
        }
        visit(this, 0)
        return found
    }

    private fun JsonObject.avatarUrl(): String {
        val photo = this["accountPhoto"] as? JsonObject ?: return ""
        val thumbs = photo["thumbnails"] as? JsonArray ?: return ""
        return thumbs.mapNotNull { row -> (row as? JsonObject)?.get("url") as? JsonPrimitive }
            .lastOrNull()?.content.orEmpty()
    }

    private fun normalizeDataSyncId(raw: String?): String? {
        val value = raw?.takeIf(String::isNotBlank) ?: return null
        if (!value.contains("||")) return value
        return value.substringAfter("||").takeIf(String::isNotBlank)
            ?: value.substringBefore("||").takeIf(String::isNotBlank)
    }

    private fun JsonObject.int(key: String): Int = (this[key] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0

    private fun JsonObject.boolean(vararg keys: String): Boolean = keys.firstNotNullOfOrNull { key ->
        when (val value = this[key]) {
            is JsonPrimitive -> value.content.toBooleanStrictOrNull()
            else -> null
        }
    } ?: false

    companion object {
        private const val TV_USER_AGENT = "Mozilla/5.0 (Linux; Android 14; Chromecast HD) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36"
        private var cachedOAuthClient: IosYouTubeOAuthClient? = null
        private var cachedAt = 0L

        fun clearProfile(profile: Int) {
            listOf("nutube", "music").forEach { ServerStorage.write("ios_youtube_${it}_profile_$profile", null) }
        }
    }
}

private fun Throwable.isTemporaryConnectionFailure(): Boolean =
    generateSequence(this) { it.cause }.take(5).any {
        it is IOException || it.message.orEmpty().contains("NSURLErrorDomain Code=-1005")
    }

private suspend fun <T> retryAccountConnection(request: suspend () -> T): T {
    for (attempt in 1..2) {
        try {
            return request()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (!failure.isTemporaryConnectionFailure()) throw failure
            delay(attempt * 2_000L)
        }
    }
    return request()
}
