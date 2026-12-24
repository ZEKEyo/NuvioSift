package com.nuvio.app.features.livetv.ui

import com.nuvio.app.features.servers.ServerStorage
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readBytes
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

internal data class IosMusicDriveFile(
    val key: String,
    val uri: String,
    val fileName: String,
    val mimeType: String,
)

internal data class IosMusicDriveSignIn(
    val userCode: String,
    val verificationUrl: String,
    val expiresAtEpochMs: Long,
)

internal data class IosMusicDriveState(
    val configured: Boolean = false,
    val connected: Boolean = false,
    val email: String? = null,
    val busy: Boolean = false,
    val message: String? = null,
    val signIn: IosMusicDriveSignIn? = null,
    val uploaded: Int = 0,
    val total: Int = 0,
    val folderUrl: String? = null,
)

internal object IosMusicDriveUploaders {
    private val byProfile = mutableMapOf<Int, IosMusicDriveUploader>()
    fun forProfile(profile: Int): IosMusicDriveUploader = byProfile.getOrPut(profile) { IosMusicDriveUploader(profile) }
    fun forgetProfile(profile: Int) { byProfile.remove(profile)?.clear() }
}

/** Profile-scoped Google Drive uploader for imported and downloaded audio files. */
internal class IosMusicDriveUploader(private val profile: Int) {
    private val prefix = "ios_music_profile_${profile}_drive_"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val client by lazy {
        HttpClient(Darwin) {
            expectSuccess = false
            install(HttpTimeout) {
                requestTimeoutMillis = 45_000
                connectTimeoutMillis = 15_000
                socketTimeoutMillis = 45_000
            }
        }
    }
    private val _state = MutableStateFlow(readState())
    val state: StateFlow<IosMusicDriveState> = _state.asStateFlow()
    private var signInJob: Job? = null
    private var uploadJob: Job? = null
    private var generation = 0
    private var accessToken: String? = null
    private var accessTokenExpiresAt = 0L

    val storedClientId: String get() = secret("client_id")
    val storedClientSecret: String get() = secret("client_secret")

    fun saveClientCredentials(clientId: String, clientSecret: String) {
        val id = clientId.trim()
        val secret = clientSecret.trim()
        require(id.isNotBlank() && secret.isNotBlank()) { "Enter the Google OAuth client ID and client secret." }
        if (id != storedClientId || secret != storedClientSecret) {
            signInJob?.cancel()
            uploadJob?.cancel()
            generation++
            listOf("refresh_token", "email", "folder_id", "uploaded_files").forEach { writeSecret(it, null) }
            accessToken = null
            accessTokenExpiresAt = 0L
        }
        writeSecret("client_id", id)
        writeSecret("client_secret", secret)
        _state.value = readState().copy(message = "Google Drive client saved for this app profile.")
    }

    fun startSignIn() {
        if (_state.value.busy || !hasClient()) return
        signInJob?.cancel()
        val attempt = ++generation
        signInJob = scope.launch {
            _state.value = _state.value.copy(busy = true, signIn = null, message = null)
            try {
                val code = postForm(
                    DEVICE_CODE_URL,
                    mapOf("client_id" to storedClientId, "scope" to DRIVE_SCOPE),
                )
                val deviceCode = code.string("device_code")
                val userCode = code.string("user_code")
                if (deviceCode.isBlank() || userCode.isBlank()) {
                    error(code.string("error_description").ifBlank { "Google did not start Drive sign-in." })
                }
                val url = code.string("verification_url")
                    .ifBlank { code.string("verification_uri") }
                    .ifBlank { "https://www.google.com/device" }
                var interval = code.long("interval", 5L).coerceAtLeast(2L)
                val expiry = Clock.System.now().toEpochMilliseconds() + code.long("expires_in", 1800L) * 1000L
                _state.value = _state.value.copy(
                    busy = false,
                    signIn = IosMusicDriveSignIn(userCode, url, expiry),
                )
                while (Clock.System.now().toEpochMilliseconds() < expiry) {
                    delay(interval.seconds)
                    ensureCurrent(attempt)
                    val token = try {
                        postForm(
                            TOKEN_URL,
                            mapOf(
                                "client_id" to storedClientId,
                                "client_secret" to storedClientSecret,
                                "device_code" to deviceCode,
                                "grant_type" to DEVICE_CODE_GRANT,
                            ),
                        )
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        continue
                    }
                    when (token.string("error")) {
                        "" -> {
                            val refresh = token.string("refresh_token")
                            check(refresh.isNotBlank()) { "Google approved sign-in but did not return a refresh token." }
                            writeSecret("refresh_token", refresh)
                            writeSecret("email", emailFromIdToken(token.string("id_token")).orEmpty())
                            accessToken = token.string("access_token").takeIf(String::isNotBlank)
                            accessTokenExpiresAt = Clock.System.now().toEpochMilliseconds() + token.long("expires_in", 3600L) * 1000L
                            _state.value = readState().copy(message = "Connected to Google Drive.")
                            return@launch
                        }
                        "authorization_pending" -> Unit
                        "slow_down" -> interval += 2L
                        "access_denied" -> error("Google Drive sign-in was declined.")
                        "expired_token" -> error("Google Drive sign-in code expired. Request a new code.")
                        else -> if (token.string("error").isNotBlank()) {
                            error(token.string("error_description").ifBlank { "Google Drive sign-in failed." })
                        }
                    }
                }
                error("Google Drive sign-in code expired. Request a new code.")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (attempt == generation) _state.value = readState().copy(message = failure.message ?: "Could not sign in to Google Drive.")
            } finally {
                if (attempt == generation) {
                    _state.value = _state.value.copy(busy = false, signIn = null)
                    signInJob = null
                }
            }
        }
    }

    fun cancelSignIn() {
        generation++
        signInJob?.cancel()
        signInJob = null
        _state.value = _state.value.copy(busy = false, signIn = null)
    }

    fun uploadAll(files: List<IosMusicDriveFile>) {
        if (_state.value.busy) return
        if (!isConnected()) {
            _state.value = _state.value.copy(message = "Connect Google Drive first.")
            return
        }
        if (files.isEmpty()) {
            _state.value = _state.value.copy(message = "There are no imported or downloaded music files to upload.")
            return
        }
        val attempt = ++generation
        uploadJob?.cancel()
        uploadJob = scope.launch {
            _state.value = _state.value.copy(busy = true, message = null, uploaded = 0, total = files.size)
            var completed = 0
            var skipped = 0
            var failed = 0
            try {
                val token = accessToken() ?: error("Google Drive sign-in expired. Sign in again.")
                val folderId = ensureFolder(token)
                val uploadedMap = readUploadedFiles()
                for (file in files.distinctBy(IosMusicDriveFile::key)) {
                    ensureCurrent(attempt)
                    if (uploadedMap[file.key].orEmpty().isNotBlank()) {
                        skipped++
                        completed++
                        _state.value = _state.value.copy(uploaded = completed)
                        continue
                    }
                    try {
                        val bytes = readFile(file.uri)
                        check(bytes.size.toLong() <= MAX_UPLOAD_BYTES) {
                            "${file.fileName} is larger than the 256 MB iOS upload limit."
                        }
                        val fileId = uploadFile(token, folderId, file, bytes)
                        uploadedMap[file.key] = fileId
                        writeUploadedFiles(uploadedMap)
                        completed++
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        failed++
                    }
                    _state.value = _state.value.copy(uploaded = completed)
                }
                val message = when {
                    failed > 0 -> "Uploaded $completed of ${files.size} files; $failed failed."
                    skipped > 0 -> "Uploaded $completed files; $skipped were already in Google Drive."
                    else -> "Uploaded $completed files to Google Drive."
                }
                _state.value = _state.value.copy(message = message)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _state.value = _state.value.copy(message = failure.message ?: "Could not upload music to Google Drive.")
            } finally {
                if (attempt == generation) {
                    _state.value = _state.value.copy(busy = false)
                    uploadJob = null
                }
            }
        }
    }

    fun disconnect() {
        generation++
        signInJob?.cancel()
        uploadJob?.cancel()
        signInJob = null
        uploadJob = null
        val refresh = secret("refresh_token")
        listOf("refresh_token", "email", "folder_id", "uploaded_files").forEach { writeSecret(it, null) }
        accessToken = null
        accessTokenExpiresAt = 0L
        _state.value = readState().copy(message = "Disconnected. Existing Drive copies were left in your account.")
        if (refresh.isNotBlank()) scope.launch { runCatching { postForm(REVOKE_URL, mapOf("token" to refresh)) } }
    }

    fun clear() {
        disconnect()
        listOf("client_id", "client_secret").forEach { writeSecret(it, null) }
        _state.value = IosMusicDriveState()
    }

    private suspend fun ensureFolder(token: String): String {
        secret("folder_id").takeIf(String::isNotBlank)?.let { return it }
        val response = requestJson(
            url = "https://www.googleapis.com/drive/v3/files?fields=id",
            token = token,
            body = """{"name":"Nuvio Music","mimeType":"application/vnd.google-apps.folder"}""",
        )
        val folderId = response.string("id")
        check(folderId.isNotBlank()) { "Google Drive did not create the Nuvio Music folder." }
        writeSecret("folder_id", folderId)
        _state.value = _state.value.copy(folderUrl = "https://drive.google.com/drive/folders/$folderId")
        return folderId
    }

    private suspend fun uploadFile(token: String, folderId: String, file: IosMusicDriveFile, bytes: ByteArray): String {
        val metadata = JsonObject(mapOf(
            "name" to kotlinx.serialization.json.JsonPrimitive(file.fileName),
            "mimeType" to kotlinx.serialization.json.JsonPrimitive(file.mimeType),
            "parents" to kotlinx.serialization.json.buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive(folderId)) },
        )).toString()
        val initiate = client.post("https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable&fields=id") {
            header(HttpHeaders.Authorization, "Bearer $token")
            header("X-Upload-Content-Type", file.mimeType)
            header("X-Upload-Content-Length", bytes.size.toString())
            contentType(ContentType.Application.Json)
            setBody(metadata)
        }
        check(initiate.status.value in 200..299) { "Google Drive rejected the upload (${initiate.status.value})." }
        val uploadUrl = initiate.headers["Location"]?.takeIf(String::isNotBlank)
            ?: error("Google Drive did not return a resumable upload URL.")
        val uploaded = client.put(uploadUrl) {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.parse(file.mimeType))
            setBody(bytes)
        }
        val response = uploaded.bodyAsText().takeIf(String::isNotBlank)?.let(::parseJson) ?: JsonObject(emptyMap())
        check(uploaded.status.value in 200..299) { "Google Drive upload failed (${uploaded.status.value})." }
        return response.string("id").takeIf(String::isNotBlank)
            ?: error("Google Drive did not confirm the uploaded file.")
    }

    private suspend fun accessToken(): String? {
        val refresh = secret("refresh_token").takeIf(String::isNotBlank) ?: return null
        val now = Clock.System.now().toEpochMilliseconds()
        accessToken?.takeIf { now < accessTokenExpiresAt - 60_000L }?.let { return it }
        val token = postForm(
            TOKEN_URL,
            mapOf(
                "client_id" to storedClientId,
                "client_secret" to storedClientSecret,
                "refresh_token" to refresh,
                "grant_type" to "refresh_token",
            ),
        )
        if (token.string("error") == "invalid_grant") {
            listOf("refresh_token", "email", "folder_id", "uploaded_files").forEach { writeSecret(it, null) }
            _state.value = readState().copy(message = "Google Drive access expired. Sign in again.")
            return null
        }
        val current = token.string("access_token").takeIf(String::isNotBlank) ?: return null
        accessToken = current
        accessTokenExpiresAt = now + token.long("expires_in", 3600L) * 1000L
        return current
    }

    private suspend fun requestJson(url: String, token: String, body: String): JsonObject {
        val response = client.post(url) {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(body)
        }
        val text = response.bodyAsText()
        check(response.status.value in 200..299) { "Google Drive request failed (${response.status.value})." }
        return parseJson(text)
    }

    private suspend fun postForm(url: String, fields: Map<String, String>): JsonObject {
        val body = fields.entries.joinToString("&") { (key, value) -> "${key.formEncode()}=${value.formEncode()}" }
        val response = client.post(url) {
            contentType(ContentType.Application.FormUrlEncoded)
            setBody(body)
        }
        return parseJson(response.bodyAsText())
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun readFile(uri: String): ByteArray {
        val url = NSURL.URLWithString(uri) ?: error("The local music file URL is invalid.")
        val path = url.path ?: error("The local music file path is unavailable.")
        val attributes = NSFileManager.defaultManager.attributesOfItemAtPath(path, error = null)
        val sizeValue = attributes?.get("NSFileSize")
        val fileSize = when (sizeValue) {
            is Long -> sizeValue
            is Number -> sizeValue.toLong()
            else -> null
        }
            ?: error("Could not determine the size of ${path.substringAfterLast('/')}.")
        check(fileSize <= MAX_UPLOAD_BYTES) { "${path.substringAfterLast('/')} is larger than the 256 MB iOS upload limit." }
        val data = NSFileManager.defaultManager.contentsAtPath(path) ?: error("Could not read ${path.substringAfterLast('/')}.")
        check(data.length.toLong() == fileSize) { "The local music file changed while it was being read." }
        return data.bytes?.readBytes(data.length.toInt()) ?: error("Could not read the local music file.")
    }

    private fun readUploadedFiles(): MutableMap<String, String> = runCatching {
        Json.parseToJsonElement(secret("uploaded_files")).jsonObject.entries.mapNotNull { (key, value) ->
            value.jsonPrimitive.contentOrNull?.takeIf(String::isNotBlank)?.let { key to it }
        }.toMap().toMutableMap()
    }.getOrDefault(mutableMapOf())

    private fun writeUploadedFiles(files: Map<String, String>) {
        val json = kotlinx.serialization.json.buildJsonObject {
            files.forEach { (key, fileId) -> put(key, kotlinx.serialization.json.JsonPrimitive(fileId)) }
        }
        writeSecret("uploaded_files", json.toString())
    }

    private fun readState(): IosMusicDriveState {
        val folder = secret("folder_id")
        return IosMusicDriveState(
            configured = hasClient(),
            connected = secret("refresh_token").isNotBlank(),
            email = secret("email").takeIf(String::isNotBlank),
            folderUrl = folder.takeIf(String::isNotBlank)?.let { "https://drive.google.com/drive/folders/$it" },
        )
    }

    private fun hasClient() = storedClientId.isNotBlank() && storedClientSecret.isNotBlank()
    private fun isConnected() = hasClient() && secret("refresh_token").isNotBlank()
    private fun secret(key: String): String = ServerStorage.read(prefix + key).orEmpty()
    private fun writeSecret(key: String, value: String?) = ServerStorage.write(prefix + key, value?.takeIf(String::isNotBlank))
    private fun ensureCurrent(attempt: Int) { if (attempt != generation) throw CancellationException("Google Drive operation was cancelled.") }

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

    private fun parseJson(text: String): JsonObject = runCatching { Json.parseToJsonElement(text).jsonObject }
        .getOrElse { JsonObject(emptyMap()) }

    private fun JsonObject.string(key: String): String = this[key]?.jsonPrimitive?.contentOrNull.orEmpty()
    private fun JsonObject.long(key: String, default: Long): Long = this[key]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: default

    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    private fun emailFromIdToken(idToken: String): String? = runCatching {
        val encoded = idToken.split('.').getOrNull(1)?.replace('-', '+')?.replace('_', '/') ?: return null
        val padded = encoded + "=".repeat((4 - encoded.length % 4) % 4)
        val bytes = kotlin.io.encoding.Base64.Default.decode(padded)
        parseJson(bytes.decodeToString()).string("email").takeIf(String::isNotBlank)
    }.getOrNull()

    private companion object {
        const val DRIVE_SCOPE = "openid email https://www.googleapis.com/auth/drive.file"
        const val DEVICE_CODE_GRANT = "urn:ietf:params:oauth:grant-type:device_code"
        const val DEVICE_CODE_URL = "https://oauth2.googleapis.com/device/code"
        const val TOKEN_URL = "https://oauth2.googleapis.com/token"
        const val REVOKE_URL = "https://oauth2.googleapis.com/revoke"
        const val MAX_UPLOAD_BYTES = 256L * 1024L * 1024L
    }
}
