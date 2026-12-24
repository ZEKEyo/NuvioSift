package com.nuvio.app.features.livetv.sync

import com.nuvio.app.features.livetv.data.LiveTvBackup
import com.nuvio.app.features.livetv.data.LiveTvBackupApply
import com.nuvio.app.features.livetv.data.DeviceLocalSettingsBackup
import com.nuvio.app.features.livetv.data.LiveTvDirs
import com.nuvio.app.features.livetv.data.LiveTvFiles
import com.nuvio.app.features.livetv.data.LiveTvKeys
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.data.LiveTvRepository
import com.nuvio.app.features.livetv.data.MobileSetupSettings
import com.nuvio.app.features.livetv.data.UsenetBackupCompatibility
import com.nuvio.app.features.livetv.data.asString
import com.nuvio.app.features.livetv.data.exportForSync
import com.nuvio.app.features.livetv.data.exportForBackup
import com.nuvio.app.features.livetv.data.projectXtreamBackupHosts
import com.nuvio.app.features.livetv.data.withDeviceSettingsBackup
import com.nuvio.app.features.livetv.data.importBackupFile
import com.nuvio.app.features.livetv.data.liveTvJson
import com.nuvio.app.features.livetv.data.optJSONObject
import com.nuvio.app.features.livetv.data.optLong
import com.nuvio.app.features.livetv.data.optString
import com.nuvio.app.features.livetv.data.parseObject
import com.nuvio.app.features.livetv.data.syncHasSources
import com.nuvio.app.features.livetv.model.LiveTvClock
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.livetv_status_another_device
import nuvio.composeapp.generated.resources.livetv_status_backing_up
import nuvio.composeapp.generated.resources.livetv_status_backup_empty
import nuvio.composeapp.generated.resources.livetv_status_backup_failed
import nuvio.composeapp.generated.resources.livetv_status_drive_access_removed
import nuvio.composeapp.generated.resources.livetv_status_drive_backed_up
import nuvio.composeapp.generated.resources.livetv_status_drive_disconnected
import nuvio.composeapp.generated.resources.livetv_status_drive_no_backup
import nuvio.composeapp.generated.resources.livetv_status_drive_restored
import nuvio.composeapp.generated.resources.livetv_status_drive_unreachable
import nuvio.composeapp.generated.resources.livetv_status_google_detail
import nuvio.composeapp.generated.resources.livetv_status_google_invalid_client
import nuvio.composeapp.generated.resources.livetv_status_google_invalid_scope
import nuvio.composeapp.generated.resources.livetv_status_google_no_sign_in
import nuvio.composeapp.generated.resources.livetv_status_google_org_internal
import nuvio.composeapp.generated.resources.livetv_status_google_rate_limited
import nuvio.composeapp.generated.resources.livetv_status_google_sign_in_failed
import nuvio.composeapp.generated.resources.livetv_status_google_unauthorized_client
import nuvio.composeapp.generated.resources.livetv_status_google_unreachable
import nuvio.composeapp.generated.resources.livetv_status_network_error
import nuvio.composeapp.generated.resources.livetv_status_restore_failed
import nuvio.composeapp.generated.resources.livetv_status_restoring
import nuvio.composeapp.generated.resources.livetv_status_sign_in_code_expired
import nuvio.composeapp.generated.resources.livetv_status_sign_in_declined
import nuvio.composeapp.generated.resources.livetv_status_updated_other_device
import org.jetbrains.compose.resources.getString

/** What the settings screen shows. */
data class DriveSyncState(
    val available: Boolean = false,
    val connected: Boolean = false,
    val email: String? = null,
    val autoSync: Boolean = true,
    val busy: Boolean = false,
    val message: String? = null,
    val lastSyncMs: Long = 0L,
    /** Set while signing in: show this code and address to the user. */
    val signIn: SignInPrompt? = null,
)

/** [qrUrl] is a link with the code filled in, when Google gives one. */
data class SignInPrompt(val userCode: String, val url: String, val qrUrl: String, val expiresAtMs: Long)

/**
 * Backs up and syncs the Live TV setup through the user's own Google Drive, the TV app's way:
 * the data goes in Drive's hidden app data folder, sign-in uses Google's device-code flow
 * (a code approved in a browser), changes are backed up shortly after they happen, and a newer
 * copy from another device is merged in at start-up or on Restore. Three-way merging keeps
 * what changed here since the last sync and takes everything else from the other device.
 */
internal object LiveTvDriveSync {
    /** Resolve a string where there is no coroutine (disconnect and the token-refresh failure path). */
    internal fun text(fallback: String, provider: suspend () -> String): String =
        runCatching { runBlocking { provider() } }.getOrDefault(fallback)

    private val prefs = LiveTvPreferences
    private val repository = LiveTvRepository
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()
    private val store = LiveTvDriveHttp

    private val clientId = LiveTvDriveConfig.CLIENT_ID
    private val clientSecret = LiveTvDriveConfig.CLIENT_SECRET

    private val _state = MutableStateFlow(DriveSyncState())
    val state: StateFlow<DriveSyncState> = _state.asStateFlow()

    private var started = false
    private var signInJob: Job? = null
    // A late Drive response belongs only to the sign-in that started the operation.
    @kotlin.concurrent.Volatile private var connection = Any()
    private var accessToken: String? = null
    private var accessTokenExpiresAt = 0L
    private var applying = false
    private var appliedAtMs = 0L
    private var emptyRefused = false

    /** The copy in Google Drive: when it was saved, on which device, and whether that was this one. */
    data class BackupInfo(val savedAtMs: Long, val device: String, val fromThisDevice: Boolean)

    /** This device's id in backups it writes (Drive and exported files). */
    @OptIn(ExperimentalUuidApi::class)
    val deviceId: String
        get() = store.getString(KEY_DEVICE_ID) ?: Uuid.random().toString().also { store.putString(KEY_DEVICE_ID, it) }

    private fun loadState() = DriveSyncState(
        available = clientId.isNotBlank(),
        connected = store.getString(KEY_REFRESH) != null,
        email = store.getString(KEY_EMAIL),
        autoSync = store.getBoolean(KEY_AUTO, true),
        lastSyncMs = store.getLong(KEY_LAST_SYNC)
    )

    /** Starts automatic sync: check Drive for a newer setup, then back up local changes. */
    @OptIn(FlowPreview::class)
    fun start() {
        if (started) return
        started = true
        _state.value = loadState()
        scope.launch {
            if (_state.value.connected && _state.value.autoSync) runCatching { pull(force = false) }
        }
        scope.launch {
            prefs.changes.drop(1).collect {
                val now = LiveTvClock.nowMs()
                if (!applying && now - appliedAtMs > 20_000) store.putLong(KEY_LOCAL_CHANGED_AT, now)
            }
        }
        scope.launch {
            prefs.changes.drop(1).debounce(8_000).collect {
                val s = _state.value
                if (s.connected && s.autoSync && !applying) runCatching { push(force = false) }
            }
        }
    }

    /** When this device's setup last changed here (0: not since this version). */
    fun localChangedAt(): Long = store.getLong(KEY_LOCAL_CHANGED_AT)

    /** About the saved copy, for the restore prompt (null: none, or Drive couldn't be reached). */
    suspend fun backupInfo(): BackupInfo? = runCatching {
        val token = token() ?: return@runCatching null
        val json = remoteCopy(token, fileId(token)) ?: return@runCatching null
        BackupInfo(json.optLong("savedAt"), json.optString("device").ifBlank { getString(Res.string.livetv_status_another_device) }, json.optString("deviceId") == deviceId)
    }.getOrNull()

    // ------------------------------------------------------------------ sign-in

    fun beginSignIn() {
        if (!_state.value.available) return
        signInJob?.cancel()
        signInJob = scope.launch {
            _state.value = _state.value.copy(busy = true, message = null, signIn = null)
            var codes = JsonObject(emptyMap())
            var mode = MODE_APPDATA
            for ((scopes, m) in SCOPE_ATTEMPTS) {
                codes = runCatching {
                    postJson("https://oauth2.googleapis.com/device/code", mapOf("client_id" to clientId, "scope" to scopes))
                }.getOrElse {
                    _state.value = _state.value.copy(busy = false, message = getString(Res.string.livetv_status_google_unreachable))
                    return@launch
                }
                mode = m
                if (codes.optString("error") != "invalid_scope") break
            }
            val deviceCode = codes.optString("device_code")
            val userCode = codes.optString("user_code")
            if (deviceCode.isBlank() || userCode.isBlank()) {
                _state.value = _state.value.copy(busy = false, message = googleError(codes))
                return@launch
            }
            val url = codes.optString("verification_url").ifBlank { "https://www.google.com/device" }
            val qrUrl = codes.optString("verification_uri_complete").ifBlank { url }
            val expiresAt = LiveTvClock.nowMs() + codes.optLong("expires_in", 1800) * 1000
            var interval = codes.optLong("interval", 5).coerceAtLeast(5)
            _state.value = _state.value.copy(busy = false, signIn = SignInPrompt(userCode, url, qrUrl, expiresAt))

            while (LiveTvClock.nowMs() < expiresAt) {
                delay(interval * 1000)
                val token = runCatching {
                    postJson(
                        "https://oauth2.googleapis.com/token",
                        mapOf(
                            "client_id" to clientId,
                            "client_secret" to clientSecret,
                            "device_code" to deviceCode,
                            "grant_type" to "urn:ietf:params:oauth:grant-type:device_code"
                        )
                    )
                }.getOrNull() ?: continue
                when (token.optString("error")) {
                    "" -> {
                        store.putString(KEY_MODE, mode)
                        onSignedIn(token)
                        return@launch
                    }
                    "authorization_pending" -> Unit
                    "slow_down" -> interval += 5
                    "access_denied" -> {
                        _state.value = _state.value.copy(signIn = null, message = getString(Res.string.livetv_status_sign_in_declined))
                        return@launch
                    }
                    else -> {
                        _state.value = _state.value.copy(signIn = null, message = googleError(token))
                        return@launch
                    }
                }
            }
            _state.value = _state.value.copy(signIn = null, message = getString(Res.string.livetv_status_sign_in_code_expired))
        }
    }

    fun cancelSignIn() {
        signInJob?.cancel()
        _state.value = _state.value.copy(signIn = null, busy = false)
    }

    private suspend fun onSignedIn(token: JsonObject) {
        val refresh = token.optString("refresh_token")
        if (refresh.isBlank()) {
            _state.value = _state.value.copy(signIn = null, message = getString(Res.string.livetv_status_google_no_sign_in))
            return
        }
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        resetConnection()
        val current = connection
        accessToken = token.optString("access_token")
        accessTokenExpiresAt = LiveTvClock.nowMs() + token.optLong("expires_in", 3600) * 1000
        val email = emailFromIdToken(token.optString("id_token"))
        store.putString(KEY_REFRESH, refresh)
        store.putString(KEY_EMAIL, email)
        _state.value = _state.value.copy(connected = true, email = email, signIn = null, busy = false, lastSyncMs = 0L, message = null)
        // First connection: use the Drive copy if there is one, otherwise back this device up.
        if (pull(force = true, onlyIfExists = true) == null && current === connection) push(force = true)
    }

    // Do not carry a file ID, comparison baseline or sync timestamps to another account.
    private fun resetConnection() {
        connection = Any()
        store.putBoolean(KEY_TAKE_SAVED, false)
        accessToken = null
        accessTokenExpiresAt = 0L
        store.putBoolean(KEY_BASE_VALID, false)
        listOf(KEY_REFRESH, KEY_EMAIL, KEY_FILE_ID, KEY_LAST_HASH).forEach { store.putString(it, null) }
        store.putLong(KEY_LAST_SYNC, 0L)
        store.putLong(KEY_APPLIED_AT, 0L)
        runCatching { LiveTvFiles.delete(LiveTvDirs.STATE, BASE_FILE) }
    }

    /**
     * Signing out of Nuvio cleared this device's settings. What's missing here now was not removed by
     * anybody: the next backup takes the Drive copy's values instead of saving over them.
     */
    fun localDataCleared() {
        if (store.getString(KEY_REFRESH) == null) return
        store.putBoolean(KEY_BASE_VALID, false)
        store.putString(KEY_LAST_HASH, null)
        store.putBoolean(KEY_TAKE_SAVED, true)
    }

    private suspend fun <T> withConnection(stale: T, action: suspend (Any) -> T): T {
        val current = connection
        return mutex.withLock { if (current === connection) action(current) else stale }
    }

    fun disconnect() {
        val refresh = store.getString(KEY_REFRESH)
        cancelSignIn()
        resetConnection()
        store.putString(KEY_MODE, null)
        _state.value = _state.value.copy(connected = false, email = null, busy = false, lastSyncMs = 0L, message = text("Signed out. Your backup stays in your Google Drive.") { getString(Res.string.livetv_status_drive_disconnected) })
        if (refresh != null) scope.launch {
            runCatching { store.postForm("https://oauth2.googleapis.com/revoke", mapOf("token" to refresh)) }
        }
    }

    fun setAutoSync(enabled: Boolean) {
        store.putBoolean(KEY_AUTO, enabled)
        _state.value = _state.value.copy(autoSync = enabled)
    }

    fun backUpNow() { scope.launch { runCatching { push(force = true, explicitBackup = true) } } }
    fun restoreNow() { scope.launch { runCatching { pull(force = true, explicitBackup = true) } } }

    /**
     * After a backup file was imported: when this device syncs automatically, send the new setup
     * to Drive right away so the saved copy matches it. Does nothing when signed out or sync is off.
     */
    fun backUpAfterImport() {
        val s = _state.value
        if (s.connected && s.autoSync) scope.launch { runCatching { push(force = true, replaceRemote = true) } }
    }

    // ------------------------------------------------------------------ backup / restore

    /** [replaceRemote]: the Drive copy is overwritten as is, without merging in what it has. */
    private suspend fun push(force: Boolean, replaceRemote: Boolean = false, explicitBackup: Boolean = false) = withConnection(Unit) { current ->
        val token = token() ?: return@withConnection
        if (current !== connection) return@withConnection
        emptyRefused = false
        _state.value = _state.value.copy(busy = true, message = if (force) getString(Res.string.livetv_status_backing_up) else null)
        val result = runCatching {
            var data = projectXtreamBackupHosts(prefs.exportForSync())
            val base = readBase()
            // An unchanged remote skips merge(). Suppress layout echoes on that path too.
            if (!replaceRemote) data = withoutLayoutEcho(base, data)
            var savedDeviceSettings = base
            val removedHere = prefs.removedSourceIds()
            val hash0 = store.sha256(data.toString())
            if (!force && hash0 == store.getString(KEY_LAST_HASH)) return@runCatching false
            // Another device saved since we last synced: combine its changes with ours first.
            // Resolve once. A failed read must abort the upload, never authorize a blind replacement.
            if (current !== connection) return@runCatching false
            val fileId = fileId(token)
            if (!replaceRemote) remoteCopy(token, fileId)?.let { remote ->
                val remoteData = projectXtreamBackupHosts(checkNotNull(remote.optJSONObject("data")))
                savedDeviceSettings = remoteData
                if (remoteData.toString() != base?.toString()) {
                    val merged = merge(base, local = data, remote = remoteData, localWinsWithoutBase = !store.getBoolean(KEY_TAKE_SAVED, false), removedHere = removedHere)
                    if (current !== connection) return@runCatching false
                    if (merged.toString() != data.toString()) applyLocally(merged)
                    data = merged
                }
            }
            data = if (explicitBackup) prefs.withDeviceSettingsBackup(data)
                else DeviceLocalSettingsBackup.keepSaved(data, savedDeviceSettings)
            // No playlists and no guides here: never write that over the backup.
            if (!prefs.syncHasSources(data) && !explicitBackup) {
                if (force) emptyRefused = true
                return@runCatching false
            }
            val hash = store.sha256(DeviceLocalSettingsBackup.forSync(data).toString())
            val now = LiveTvClock.nowMs()
            val body = LiveTvBackup.envelope(data, now, deviceId, LiveTvFiles.deviceName).toString()
            if (current !== connection) return@runCatching false
            if (fileId == null) {
                val meta = buildJsonObject {
                    put("name", FILE_NAME)
                    if (isAppDataMode) put("parents", buildJsonArray { add(JsonPrimitive("appDataFolder")) })
                }
                val boundary = "nuvio_livetv_boundary"
                val multipart = buildString {
                    append("--").append(boundary).append("\r\n")
                    append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
                    append(meta.toString()).append("\r\n")
                    append("--").append(boundary).append("\r\n")
                    append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
                    append(body).append("\r\n")
                    append("--").append(boundary).append("--")
                }
                val created = execute(
                    "POST",
                    "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id",
                    token,
                    contentType = "multipart/related; boundary=$boundary",
                    body = multipart
                )
                store.putString(KEY_FILE_ID, parseObject(created).optString("id"))
            } else {
                execute("PATCH", "https://www.googleapis.com/upload/drive/v3/files/$fileId?uploadType=media", token, contentType = JSON, body = body)
            }
            if (current !== connection) return@runCatching false
            store.putString(KEY_LAST_HASH, hash)
            store.putLong(KEY_LAST_SYNC, now)
            store.putLong(KEY_APPLIED_AT, now)
            store.putBoolean(KEY_TAKE_SAVED, false)
            writeBase(data)
            prefs.forgetRemovedSources(removedHere)
            true
        }
        if (current !== connection) return@withConnection
        _state.value = _state.value.copy(
            busy = false,
            lastSyncMs = store.getLong(KEY_LAST_SYNC),
            message = when {
                result.isFailure -> getString(Res.string.livetv_status_backup_failed, result.exceptionOrNull()?.message ?: getString(Res.string.livetv_status_network_error))
                emptyRefused -> getString(Res.string.livetv_status_backup_empty)
                force -> getString(Res.string.livetv_status_drive_backed_up)
                else -> _state.value.message
            }
        )
    }

    /**
     * Applies the Drive copy if it's newer than what this device has (or always, when [force]).
     * True means applied. Only a successful listing with no file returns null.
     * A failed or skipped restore must never trigger the initial upload.
     */
    private suspend fun pull(force: Boolean, onlyIfExists: Boolean = false, explicitBackup: Boolean = false): Boolean? = withConnection<Boolean?>(false) { current ->
        val token = token() ?: return@withConnection false
        if (current !== connection) return@withConnection false
        _state.value = _state.value.copy(busy = true, message = if (force && !onlyIfExists) getString(Res.string.livetv_status_restoring) else null)
        val result = runCatching {
            val json = remoteCopy(token, fileId(token)) ?: return@runCatching null
            if (current !== connection) return@runCatching false
            val savedAt = json.optLong("savedAt")
            val fromThisDevice = json.optString("deviceId") == deviceId
            val remoteData = json.optJSONObject("data")?.let { projectXtreamBackupHosts(it) } ?: return@runCatching false
            val base = readBase()
            if (!force && (fromThisDevice || remoteData.toString() == base?.toString())) return@runCatching false
            // A saved copy with no playlists or guides: never let it empty this device.
            if (!prefs.syncHasSources(remoteData) && !explicitBackup) return@runCatching false
            val data = if (force) remoteData
            else merge(base, local = projectXtreamBackupHosts(prefs.exportForSync()), remote = remoteData, localWinsWithoutBase = false, removedHere = prefs.removedSourceIds())
            if (current !== connection) return@runCatching false
            applyLocally(data, explicitBackup)
            if (current !== connection) return@runCatching false
            store.putLong(KEY_APPLIED_AT, savedAt)
            store.putLong(KEY_LAST_SYNC, LiveTvClock.nowMs())
            store.putBoolean(KEY_TAKE_SAVED, false)
            store.putString(KEY_LAST_HASH, store.sha256(DeviceLocalSettingsBackup.forSync(remoteData).toString()))
            writeBase(remoteData)
            // Our own changes were kept on top: send the combined setup back up.
            if (data.toString() != remoteData.toString()) scope.launch { delay(2_000); if (current === connection) runCatching { push(force = false) } }
            true
        }
        if (current !== connection) return@withConnection false
        val applied = result.getOrNull() == true
        _state.value = _state.value.copy(
            busy = false,
            lastSyncMs = store.getLong(KEY_LAST_SYNC),
            message = when {
                result.isFailure -> getString(Res.string.livetv_status_restore_failed, result.exceptionOrNull()?.message ?: getString(Res.string.livetv_status_network_error))
                result.getOrNull() == null && force && !onlyIfExists -> getString(Res.string.livetv_status_drive_no_backup)
                applied && force -> getString(Res.string.livetv_status_drive_restored)
                applied -> getString(Res.string.livetv_status_updated_other_device)
                else -> _state.value.message
            }
        )
        if (result.isFailure) false else result.getOrNull()
    }

    // ------------------------------------------------------------------ merging

    internal suspend fun applyLocally(data: JsonObject, explicitBackup: Boolean = false) {
        applying = true
        appliedAtMs = LiveTvClock.nowMs()
        try {
            // The same import and reload as Import backup file (see LiveTvBackupApply).
            val playlistsBefore = prefs.currentPlaylists()
            val applied = if (explicitBackup) {
                val before = prefs.exportForBackup()
                val restored = importBackupFile(LiveTvBackup.envelope(data, 0L, "", "").toString(), prefs, repository::reloadAfterSync).getOrThrow()
                LiveTvBackupApply.Applied(LiveTvBackup.changedKeys(before, prefs.exportForBackup()), restored.changedPlaylists)
            } else LiveTvBackupApply.apply(projectXtreamBackupHosts(data, playlistsBefore), prefs, repository::reloadAfterSync)
            com.nuvio.app.features.livetv.model.PlaylistServerChanges.lines(playlistsBefore, prefs.currentPlaylists())
                .forEach { com.nuvio.app.features.livetv.model.LiveTvLoadReport.add(it) }
            com.nuvio.app.features.livetv.model.LiveTvLoadReport.add(if (applied.changedAnything) "Sync: applied a saved setup to this phone" else "Sync: the saved setup is the same as this phone's; nothing to reload")
            if (!applied.changedAnything) return
            delay(500)
        } finally {
            applying = false
            appliedAtMs = LiveTvClock.nowMs()
        }
    }

    private suspend fun remoteCopy(token: String, fileId: String?): JsonObject? =
        DriveBackupRead.read(fileId) { id ->
            execute("GET", "https://www.googleapis.com/drive/v3/files/$id?alt=media", token)
        }

    /**
     * Combines two setups setting by setting: whatever this device changed since the last sync
     * ([base]) is kept, everything else comes from the other device. Without a base,
     * [localWinsWithoutBase] decides, but playlists and guides from both are kept.
     */
    internal fun merge(
        base: JsonObject?,
        local: JsonObject,
        remote: JsonObject,
        localWinsWithoutBase: Boolean,
        removedHere: Set<String>,
    ): JsonObject = DeviceLocalSettingsBackup.forSync(mergePortable(
        base?.let(DeviceLocalSettingsBackup::forSync), DeviceLocalSettingsBackup.forSync(withoutLayoutEcho(base, local)),
        DeviceLocalSettingsBackup.forSync(remote), localWinsWithoutBase, removedHere,
    ))

    /**
     * A saved phone layout is applied after importing the common settings. If that exact
     * copy still explains the difference, compare against the last shared value. This
     * keeps the phone layout without publishing it as a fresh edit. An actual edit
     * updates the alias (or removes it for badges). Each profile has its own slot.
     */
    internal fun withoutLayoutEcho(base: JsonObject?, local: JsonObject): JsonObject {
        if (base == null) return local
        var corrected: MutableMap<String, JsonElement>? = null
        for ((alias, prior) in base) {
            if (!alias.startsWith(MobileSetupSettings.LAYOUT) || prior != local[alias]) continue
            val key = alias.removePrefix(MobileSetupSettings.LAYOUT)
            val shared = base[key] as? JsonObject ?: continue
            if (shared == prior || prior != local[key] || prior !is JsonObject) continue
            val name = key.replace(PROFILE_SUFFIX, "")
            if (name != LiveTvKeys.showQualityBadges && !MobileSetupSettings.isLocalLayout(key, prefs.settingDefaults)) continue
            if (shared["t"] != prior["t"] || !MobileSetupSettings.validEntry(alias, shared) ||
                !MobileSetupSettings.validEntry(alias, prior)
            ) continue
            if (corrected == null) corrected = local.toMutableMap()
            corrected[key] = shared
        }
        return corrected?.let(::JsonObject) ?: local
    }

    private fun mergePortable(
        base: JsonObject?,
        local: JsonObject,
        remote: JsonObject,
        localWinsWithoutBase: Boolean,
        removedHere: Set<String>,
    ): JsonObject {
        if (base == null) {
            val (first, second) = if (localWinsWithoutBase) local to remote else remote to local
            val out = first.toMutableMap()
            // A device that lacks TV source settings (it can't open its copy, or never had them)
            // must not erase the copy the other side holds on the first combine.
            second.forEach { (key, value) ->
                if ((UsenetBackupCompatibility.isKey(key) || MobileSetupSettings.isPortableKey(key)) && key !in out)
                    out[key] = value
            }
            for (k in SOURCE_LISTS) {
                val a = first.optJSONObject(k)
                val b = second.optJSONObject(k)
                val shell = a ?: b ?: continue
                runCatching { unionSources(a?.optString("v") ?: "[]", b?.optString("v") ?: "[]", removedHere, local.optJSONObject(k)?.optString("v")) }.getOrNull()
                    ?.let { out[k] = withValue(shell, it) }
            }
            // Favorites, your own groups, copies and hidden lists are combined item by item, never
            // one side's list replacing the other's: signing in on a device that already had groups
            // used to lose them (or the saved copy's) on the first sync.
            (local.keys + remote.keys).forEach { k ->
                if (k.replace(PROFILE_SUFFIX, "") !in ITEM_KEYS) return@forEach
                val l = local.optJSONObject(k); val r = remote.optJSONObject(k)
                if (l == null || r == null) { (l ?: r)?.let { out[k] = it }; return@forEach }
                runCatching { mergeItems(k, null, l, r) }.getOrNull()?.let { out[k] = it }
            }
            return JsonObject(out)
        }
        val out = remote.toMutableMap()
        val keys = (local.keys + base.keys).toSet()
        keys.forEach { k ->
            if (UsenetBackupCompatibility.isKey(k) || MobileSetupSettings.isPortableKey(k)) {
                // As on the TV: absence alone is never a deletion (the phone only carries these, and
                // may have lost the key to its copy). An explicit empty configuration still resets them.
                if (!local.containsKey(k)) return@forEach
                if (!remote.containsKey(k)) { out[k] = local.getValue(k); return@forEach }
            }
            // Favorites, your own groups, copies and hidden lists: a list missing on one side is
            // never "everything was removed". Only items someone actually removed go (a profile's
            // whole list missing from one device's copy used to wipe it on every device).
            if (k.replace(PROFILE_SUFFIX, "") in ITEM_KEYS) {
                if (!local.containsKey(k) && base.containsKey(k)) return@forEach
                if (!remote.containsKey(k) && local.containsKey(k)) { out[k] = local.getValue(k); return@forEach }
            }
            val l = local[k]?.toString()
            val b = base[k]?.toString()
            // A legacy peer can omit the lineup even when this device made no edits.
            val reconcileLineup = k == "playlists" && k in local && k in remote && l != remote[k]?.toString()
            if (l != b || reconcileLineup) {
                val listMerged = if (k in SOURCE_LISTS && (local.containsKey(k) || remote.containsKey(k))) {
                    runCatching {
                        mergeSources(
                            base.optJSONObject(k)?.optString("v"),
                            local.optJSONObject(k)?.optString("v") ?: "[]",
                            remote.optJSONObject(k)?.optString("v") ?: "[]",
                            removedHere
                        )
                    }.getOrNull()
                } else null
                val shell = local.optJSONObject(k) ?: remote.optJSONObject(k)
                // Favorites, hidden channels and groups, your own groups: combined item by item, so
                // a favorite added on the phone and another added on a TV are both kept.
                val itemsMerged = if (listMerged == null) runCatching {
                    mergeItems(k, base.optJSONObject(k), local.optJSONObject(k), remote.optJSONObject(k))
                }.getOrNull() else null
                when {
                    itemsMerged != null -> out[k] = itemsMerged
                    listMerged != null && shell != null -> out[k] = withValue(shell, listMerged)
                    local.containsKey(k) -> out[k] = local.getValue(k)
                    else -> out.remove(k)
                }
            }
        }
        return JsonObject(out)
    }

    private fun withValue(shell: JsonObject, v: String): JsonObject = JsonObject(shell.toMutableMap().apply { this["v"] = JsonPrimitive(v) })

    /**
     * Three-way merge of two source lists (JSON arrays of objects with an "id"): sources added
     * or removed on either device are added or removed, and within a source each setting changed
     * here since the last sync is kept, everything else comes from the other device.
     */
    internal fun mergeSources(baseRaw: String?, localRaw: String, remoteRaw: String, removedHere: Set<String>): String {
        val base = readSources(baseRaw)
        val local = readSources(localRaw)
        val remote = readSources(remoteRaw)
        val result = ArrayList<JsonElement>()
        for ((id, r) in remote) {
            val l = local[id]
            val b = base[id]
            when {
                l == null && id in removedHere -> continue
                l == null -> result += r
                b == null -> result += keepLegacyLineup(r, l)
                else -> {
                    val merged = r.toMutableMap()
                    l.forEach { (f, v) -> if (v.toString() != b[f]?.toString()) merged[f] = v }
                    // A setting cleared on this device since the last sync. Some are only saved while
                    // they're set (a playlist's switched-off guides: turning the last one back on
                    // leaves nothing saved), so the other device's old value kept coming back.
                    b.keys.forEach { f -> if (f !in l && f != "lineupM3uUrl") merged.remove(f) }
                    result += keepLegacyLineup(JsonObject(merged), l)
                }
            }
        }
        for ((id, l) in local) {
            if (id !in remote && id !in base) result += l
        }
        // Moved on this device since the last sync: that order is kept (it used to be dropped, so
        // a reorder came back undone and was never saved). Sources only the other device has follow after.
        val baseOrder = base.keys.filter { it in local }
        val localOrder = local.keys.filter { it in base }
        if (baseOrder != localOrder) {
            val byId = LinkedHashMap<String, JsonElement>()
            result.forEach { e -> byId[(e as JsonObject).optString("id")] = e }
            val ordered = ArrayList<JsonElement>()
            local.keys.forEach { id -> byId.remove(id)?.let { ordered += it } }
            ordered += byId.values
            return JsonArray(ordered).toString()
        }
        return JsonArray(result).toString()
    }

    /** An older client omits the setting. An explicit empty string still clears it. */
    private fun keepLegacyLineup(incoming: JsonObject, local: JsonObject): JsonObject {
        if ("lineupM3uUrl" in incoming) return incoming
        val saved = local["lineupM3uUrl"] ?: return incoming
        if (local.optString("xtreamServer").isBlank() || local["xtreamServer"] != incoming["xtreamServer"] ||
            local["xtreamUsername"] != incoming["xtreamUsername"] || local["xtreamPassword"] != incoming["xtreamPassword"]
        ) return incoming
        return JsonObject(incoming + ("lineupM3uUrl" to saved))
    }

    /**
     * Three-way merge of one of the item lists in [ITEM_KEYS] (per profile too, "favorites_p2"):
     * items added or removed on this device since the last sync are added or removed, everything
     * else comes from the other device. Null (whole-value rules apply) for any other key, or when
     * the other device has no value for it.
     */
    private fun mergeItems(k: String, b: JsonObject?, l: JsonObject?, r: JsonObject?): JsonObject? {
        val name = k.replace(PROFILE_SUFFIX, "")
        if (name !in ITEM_KEYS || r == null) return null
        val shell = (l ?: r).toMutableMap()
        fun strArray(list: List<String>) = JsonArray(list.map { JsonPrimitive(it) })
        fun arr(e: JsonElement?): List<String> = (e as? JsonArray)?.map { it.asString() }.orEmpty()
        fun parsed(e: JsonObject?): JsonElement? = e?.optString("v")?.takeIf { it.isNotBlank() }?.let { liveTvJson.parseToJsonElement(it) }
        when (name) {
            in SET_ITEM_KEYS -> {
                shell["t"] = JsonPrimitive("s")
                shell["v"] = strArray(mergeList(arr(b?.get("v")), arr(l?.get("v")), arr(r["v"])))
            }
            "favorites" -> shell["v"] = JsonPrimitive(strArray(mergeList(arr(parsed(b)), arr(parsed(l)), arr(parsed(r)))).toString())
            "channel_copies" -> {
                fun map(e: JsonObject?): Map<String, List<String>> =
                    (parsed(e) as? JsonObject)?.mapValues { (_, v) -> arr(v) }.orEmpty()
                val bm = map(b); val lm = map(l); val rm = map(r)
                val out = LinkedHashMap<String, JsonElement>()
                mergeList(bm.keys.toList(), lm.keys.toList(), rm.keys.toList()).forEach { g ->
                    val v = mergeList(bm[g].orEmpty(), lm[g].orEmpty(), rm[g].orEmpty())
                    if (v.isNotEmpty()) out[g] = strArray(v)
                }
                shell["v"] = JsonPrimitive(JsonObject(out).toString())
            }
            "custom_groups" -> {
                fun groups(e: JsonObject?) = readSources(e?.optString("v"))
                fun keys(o: JsonObject?) = arr(o?.get("keys"))
                val bg = groups(b); val lg = groups(l); val rg = groups(r)
                val out = ArrayList<JsonElement>()
                mergeList(bg.keys.toList(), lg.keys.toList(), rg.keys.toList()).forEach { id ->
                    val lo = lg[id]; val bo = bg[id]; val ro = rg[id]
                    val g = (ro ?: lo)!!.toMutableMap()
                    if (lo != null && ro != null) {
                        // A group on both sides: channels combined (with nothing synced before, both
                        // sides' channels are kept).
                        if (bo != null && lo.optString("name") != bo.optString("name")) g["name"] = JsonPrimitive(lo.optString("name"))
                        g["keys"] = strArray(mergeList(keys(bo), keys(lo), keys(ro)))
                    }
                    out += JsonObject(g)
                }
                shell["v"] = JsonPrimitive(JsonArray(out).toString())
            }
            // What you follow in Sports: teams, leagues, names and reminders combined one by one (SportsFollowsSync).
            SportsFollowsSync.KEY -> {
                val merged = SportsFollowsSync.merge(b?.optString("v"), l?.optString("v"), r.optString("v")) ?: return null
                shell["v"] = JsonPrimitive(merged)
            }
            "recording_watched" -> {
                // Where you'd got to in each recording: per recording, whichever side changed it last
                // wins (each entry ends with the time it changed; see RecordingResume).
                fun map(e: JsonObject?): JsonObject = runCatching {
                    liveTvJson.parseToJsonElement(e?.optString("v").orEmpty().ifBlank { "{}" }) as? JsonObject
                }.getOrNull() ?: JsonObject(emptyMap())
                fun text(o: JsonObject, id: String): String = (o[id] as? JsonPrimitive)?.content.orEmpty()
                fun stamp(v: String): Long {
                    val p = v.split(',')
                    val needed = if (p[0] == "W" || p[0] == "X") 2 else 3
                    return if (p.size >= needed) p[needed - 1].toLongOrNull() ?: 0L else 0L
                }
                val lm = map(l); val rm = map(r)
                val out = LinkedHashMap<String, JsonElement>()
                (lm.keys + rm.keys).toSet().forEach { id ->
                    val lv = text(lm, id); val rv = text(rm, id)
                    out[id] = JsonPrimitive(if (rv.isBlank() || (lv.isNotBlank() && stamp(lv) > stamp(rv))) lv else rv)
                }
                shell["v"] = JsonPrimitive(JsonObject(out).toString())
            }
            else -> return null
        }
        return JsonObject(shell)
    }

    /**
     * [remote] without what this device removed since [base], plus what it added. If this device
     * also reordered the items, its order is kept (the other device's additions go after).
     */
    internal fun mergeList(base: List<String>, local: List<String>, remote: List<String>): List<String> {
        val baseSet = base.toHashSet(); val localSet = local.toHashSet()
        val removedHere = base.filterTo(HashSet()) { it !in localSet }
        val kept = LinkedHashSet<String>()
        remote.forEach { if (it !in removedHere) kept += it }
        local.forEach { if (it !in baseSet) kept += it }
        val movedHere = base.filter { it in localSet } != local.filter { it in baseSet }
        if (!movedHere) return kept.toList()
        val out = LinkedHashSet<String>()
        local.forEach { if (it in kept) out += it }
        out += kept
        return out.toList()
    }

    private fun readSources(raw: String?): LinkedHashMap<String, JsonObject> {
        val out = LinkedHashMap<String, JsonObject>()
        if (raw.isNullOrBlank()) return out
        val arr = liveTvJson.parseToJsonElement(raw) as? JsonArray ?: return out
        arr.forEach { e ->
            val o = e as? JsonObject ?: return@forEach
            val id = o.optString("id")
            if (id.isNotBlank()) out[id] = o
        }
        return out
    }

    private fun unionSources(firstRaw: String, secondRaw: String, removedHere: Set<String>, localRaw: String?): String {
        val first = readSources(firstRaw)
        val second = readSources(secondRaw)
        val presentHere = readSources(localRaw).keys
        val result = ArrayList<JsonElement>()
        // A missing baseline must not resurrect an explicit removal when the remote side
        // wins settings. A source already re-added locally still wins its stale tombstone.
        first.forEach { (id, source) ->
            if (id !in removedHere || id in presentHere) {
                result += second[id]?.let { keepLegacyLineup(source, it) } ?: source
            }
        }
        for ((id, o) in second) {
            if (id !in first && (id !in removedHere || id in presentHere)) result += o
        }
        return JsonArray(result).toString()
    }

    private fun readBase(): JsonObject? {
        if (!store.getBoolean(KEY_BASE_VALID, true)) return null
        return runCatching {
            LiveTvFiles.readSmall(LiveTvDirs.STATE, BASE_FILE)?.let { parseObject(it) }
        }.getOrNull()
    }

    private fun writeBase(data: JsonObject) {
        // A failed seal/write must not leave an older cache eligible for the next merge,
        // even if storage also refuses its deletion. Existing caches remain valid by default.
        store.putBoolean(KEY_BASE_VALID, false)
        val written = runCatching { LiveTvFiles.writeSmall(LiveTvDirs.STATE, BASE_FILE, data.toString()) }.isSuccess
        store.putBoolean(KEY_BASE_VALID, written)
        if (!written) runCatching { LiveTvFiles.delete(LiveTvDirs.STATE, BASE_FILE) }
    }

    // ------------------------------------------------------------------ Google plumbing

    private suspend fun token(): String? {
        val current = connection
        val refresh = store.getString(KEY_REFRESH) ?: return null
        accessToken?.let { if (LiveTvClock.nowMs() < accessTokenExpiresAt - 60_000) return it }
        val res = runCatching {
            postJson(
                "https://oauth2.googleapis.com/token",
                mapOf("client_id" to clientId, "client_secret" to clientSecret, "refresh_token" to refresh, "grant_type" to "refresh_token")
            )
        }.getOrElse { e ->
            if (current !== connection) return null
            com.nuvio.app.features.livetv.model.LiveTvLoadReport.add("Google Drive: couldn't renew the sign-in (${e.message?.take(100) ?: "network error"})")
            _state.value = _state.value.copy(message = text("Couldn't reach Google Drive (${e.message ?: "network error"}).") { getString(Res.string.livetv_status_drive_unreachable, e.message ?: getString(Res.string.livetv_status_network_error)) })
            return null
        }
        if (current !== connection) return null
        if (res.optString("error") == "invalid_grant") {
            resetConnection()
            com.nuvio.app.features.livetv.model.LiveTvLoadReport.add("Google Drive: access was removed; signed out")
            _state.value = _state.value.copy(connected = false, email = null, busy = false, lastSyncMs = 0L, message = text("Google Drive access was removed. Sign in again to keep syncing.") { getString(Res.string.livetv_status_drive_access_removed) })
            return null
        }
        val access = res.optString("access_token").ifBlank { return null }
        accessToken = access
        accessTokenExpiresAt = LiveTvClock.nowMs() + res.optLong("expires_in", 3600) * 1000
        return access
    }

    private suspend fun fileId(token: String): String? {
        store.getString(KEY_FILE_ID)?.takeIf { it.isNotBlank() }?.let { return it }
        val q = "name='$FILE_NAME' and trashed=false".encodeURLParameter()
        val text = execute(
            "GET",
            "https://www.googleapis.com/drive/v3/files?spaces=${if (isAppDataMode) "appDataFolder" else "drive"}&q=$q&fields=files(id)",
            token
        )
        val id = DriveBackupRead.fileId(text) ?: return null
        store.putString(KEY_FILE_ID, id)
        return id
    }

    private suspend fun postJson(url: String, fields: Map<String, String>): JsonObject {
        val r = store.postForm(url, fields)
        return runCatching { parseObject(r.body) }.getOrElse { buildJsonObject { put("error", "http_${r.code}") } }
    }

    private suspend fun execute(method: String, url: String, token: String, contentType: String? = null, body: String? = null): String {
        val current = connection
        val r = store.request(method, url, token, contentType, body)
        check(current === connection) { "Drive account changed" }
        if (r.code == 404) store.putString(KEY_FILE_ID, null)
        if (!r.isSuccessful) error("HTTP ${r.code}")
        return r.body
    }

    private val isAppDataMode: Boolean get() = (store.getString(KEY_MODE) ?: MODE_APPDATA) == MODE_APPDATA

    private suspend fun googleError(json: JsonObject): String {
        val e = json.optString("error").ifBlank { json.optString("error_code") }
        val detail = json.optString("error_description").takeIf { it.isNotBlank() }?.let { getString(Res.string.livetv_status_google_detail, it) }.orEmpty()
        return when (e) {
            "invalid_client" -> getString(Res.string.livetv_status_google_invalid_client, detail)
            "unauthorized_client" -> getString(Res.string.livetv_status_google_unauthorized_client, detail)
            "invalid_scope" -> getString(Res.string.livetv_status_google_invalid_scope, detail)
            "org_internal" -> getString(Res.string.livetv_status_google_org_internal, detail)
            "rate_limit_exceeded" -> getString(Res.string.livetv_status_google_rate_limited)
            else -> getString(Res.string.livetv_status_google_sign_in_failed, e, detail)
        }
    }

    private fun emailFromIdToken(idToken: String): String? = runCatching {
        val payload = idToken.split('.').getOrNull(1) ?: return null
        val json = store.decodeBase64Url(payload) ?: return null
        parseObject(json).optString("email").ifBlank { null }
    }.getOrNull()

    private const val MODE_APPDATA = "appdata"
    private const val MODE_FILE = "file"
    private val SOURCE_LISTS = setOf("playlists", "epg_sources")
    private val SET_ITEM_KEYS = setOf("hidden_channels", "hidden_groups", "vod_hidden_categories", "favorite_groups", "own_order_lists", "hidden_playlists")
    private val ITEM_KEYS = SET_ITEM_KEYS + setOf("favorites", "custom_groups", "channel_copies", "recording_watched", SportsFollowsSync.KEY)
    private val PROFILE_SUFFIX = Regex("""_p\d+$""")
    private val SCOPE_ATTEMPTS = listOf(
        "openid email https://www.googleapis.com/auth/drive.appdata" to MODE_APPDATA,
        "https://www.googleapis.com/auth/drive.appdata" to MODE_APPDATA,
        "https://www.googleapis.com/auth/drive.file" to MODE_FILE
    )
    private const val FILE_NAME = "Nuvio Live TV backup.json"
    private const val BASE_FILE = "drive_base.json"
    private const val JSON = "application/json; charset=UTF-8"
    private const val KEY_REFRESH = "refresh_token"
    private const val KEY_EMAIL = "email"
    private const val KEY_AUTO = "auto_sync"
    private const val KEY_FILE_ID = "file_id"
    private const val KEY_LAST_HASH = "last_hash"
    private const val KEY_BASE_VALID = "base_valid"
    /** Set after this device's settings were cleared, until a sync with Drive worked (see [localDataCleared]). */
    private const val KEY_TAKE_SAVED = "take_saved"
    private const val KEY_LAST_SYNC = "last_sync"
    private const val KEY_APPLIED_AT = "applied_at"
    private const val KEY_LOCAL_CHANGED_AT = "local_changed_at"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_MODE = "mode"
}
