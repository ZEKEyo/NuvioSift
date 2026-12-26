package com.nuvio.app.features.livetv.sync

import com.nuvio.app.features.sharing.AccountSwitches
import com.nuvio.app.features.sharing.SharingPolicy
import com.nuvio.app.core.sync.AppForegroundMonitor
import com.nuvio.app.core.sync.AppVisibility
import com.nuvio.sift.core.SeenSetup
import com.nuvio.sift.core.SiftRecent
import com.nuvio.sift.core.SiftSetupSync
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.build.AppVersionConfig
import com.nuvio.app.features.livetv.data.LiveTvAutoBackups
import com.nuvio.app.features.livetv.data.LiveTvDirs
import com.nuvio.app.features.livetv.data.LiveTvFiles
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.data.exportForSync
import com.nuvio.app.features.livetv.data.optInt
import com.nuvio.app.features.livetv.data.optJSONObject
import com.nuvio.app.features.livetv.data.optString
import com.nuvio.app.features.livetv.data.parseObject
import com.nuvio.app.features.livetv.data.syncHasSources
import com.nuvio.app.features.livetv.model.LiveTvClock
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.livetv_status_sync_combined
import nuvio.composeapp.generated.resources.livetv_status_sync_conflict
import nuvio.composeapp.generated.resources.livetv_status_sync_deleted
import nuvio.composeapp.generated.resources.livetv_status_sync_incomplete
import nuvio.composeapp.generated.resources.livetv_status_sync_limit
import nuvio.composeapp.generated.resources.livetv_status_sync_local_settings
import nuvio.composeapp.generated.resources.livetv_status_sync_no_earlier_copy
import nuvio.composeapp.generated.resources.livetv_status_sync_off
import nuvio.composeapp.generated.resources.livetv_status_sync_restored
import nuvio.composeapp.generated.resources.livetv_status_sync_restored_earlier_copy
import nuvio.composeapp.generated.resources.livetv_status_sync_saved
import nuvio.composeapp.generated.resources.livetv_status_sync_saved_unreachable
import nuvio.composeapp.generated.resources.livetv_status_sync_sign_in_again
import nuvio.composeapp.generated.resources.livetv_status_sync_too_big
import nuvio.composeapp.generated.resources.livetv_status_sync_unreachable
import nuvio.composeapp.generated.resources.livetv_status_sync_up_to_date
import nuvio.composeapp.generated.resources.livetv_status_sync_using_saved
import nuvio.composeapp.generated.resources.livetv_status_updated_other_device
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jetbrains.compose.resources.getString

/** What the settings card and the first-time questions show for Setup Sync. */
data class CloudSyncState(
    /** Only on the official Nuvio server: that is the sign-in the sync service checks. */
    val available: Boolean = false,
    val signedIn: Boolean = false,
    val email: String? = null,
    val enabled: Boolean = false,
    val busy: Boolean = false,
    val message: String? = null,
    val lastSyncMs: Long = 0L,
    /** A question waiting for the person (shown by [LiveTvCloudSyncPrompts]). */
    val prompt: CloudPrompt? = null,
)

enum class CloudPrompt {
    /** Nothing saved for this account yet, and this device has a setup. */
    BackUp,

    /** This account already has a saved setup, and this device has a different one. */
    Choose,
}

enum class CloudChoice { UseSaved, Combine, Later }

internal fun mergeCloudSetup(
    base: JsonObject?,
    local: JsonObject,
    remote: JsonObject,
    removedHere: Set<String>,
    localWinsWithoutBase: Boolean = false,
): JsonObject {
    val localHasSources = LiveTvPreferences.syncHasSources(local)
    val remoteHasSources = LiveTvPreferences.syncHasSources(remote)
    if (localHasSources && remoteHasSources) {
        return LiveTvDriveSync.merge(base, local, remote, localWinsWithoutBase = false, removedHere = removedHere)
    }
    val withSources = when {
        localHasSources -> local
        remoteHasSources -> remote
        else -> JsonObject(emptyMap())
    }
    val localPatch = if (localHasSources) local else CloudPreferencePatch.onlyExplicitChoices(local)
    val left = if (localHasSources) local else CloudPreferencePatch.overlay(withSources, localPatch)
    val right = if (remoteHasSources) remote else CloudPreferencePatch.overlay(withSources, remote)
    return LiveTvDriveSync.merge(base, left, right, localWinsWithoutBase, removedHere)
}

internal fun sourceFreeLocalHasPreferenceEdits(local: JsonObject): Boolean =
    !LiveTvPreferences.syncHasSources(local) && CloudPreferencePatch.hasChoices(local, false)

/**
 * Keeps the setup (Live TV, app settings and Sift's own settings) the same on every device signed in to
 * the same Nuvio account. The TV app does the same, with the same saved copy.
 *
 * It uses the Nuvio sign-in this app already has: the access token is sent to Sift's own small service
 * (sift-addon/lib/setup.js), which checks whose token it is and keeps one encrypted copy per account.
 * Nothing is written to Nuvio's servers, and the token is never stored here.
 *
 * What is synced is exactly what the Google Drive backup syncs ([exportForSync]), combined the same
 * way ([LiveTvDriveSync.merge]): setting by setting against what both sides agreed on last time,
 * playlists and guides source by source. A device never overwrites a copy it hasn't seen: the
 * service refuses a save made from an out-of-date copy, and the next round combines. The service's
 * answers can be a minute old, so the newest copy this device saw is kept too (see [SiftSetupSync]).
 *
 * When it asks, by situation:
 *  - signed in on a device with no setup, and a saved copy exists: restored, no question;
 *  - an account with no saved copy and a device with a setup: asks once whether to back it up;
 *  - an account with a saved copy and a device with a different setup: asks once what to do;
 *  - after that: syncs by itself (shortly after a setting changes, when the app opens or somebody comes
 *    back to it, and now and then while it is open);
 *  - when another account signs in here: changes over to that account's saved copy, or asks. One
 *    account's setup is never combined into another's without asking.
 */
internal object LiveTvCloudSync {
    private val prefs = LiveTvPreferences
    private val drive = LiveTvDriveSync
    private val store = LiveTvDriveHttp
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()

    internal var service: AccountSyncService = NuvioAccountSync

    private val _state = MutableStateFlow(CloudSyncState())
    val state: StateFlow<CloudSyncState> = _state.asStateFlow()

    private var started = false
    @Volatile private var userId: String? = null

    /** True while a saved setup is being written here, so it isn't saved straight back. */
    @Volatile private var applying = false
    @Volatile private var inForeground = true
    /** Something changed here since the last look at whether it needs saving. */
    @Volatile private var changedHere = false
    @Volatile private var lastLookMs = 0L
    private val partChanges = MutableStateFlow(0)

    // ------------------------------------------------------------------ start

    /** Starts watching the Nuvio sign-in. Called once when the app opens. */
    @OptIn(FlowPreview::class)
    fun start() {
        if (started) return
        started = true
        val available = NuvioAccountSync.isOfficialServer()
        _state.value = CloudSyncState(available = available, lastSyncMs = store.getLong(KEY_LAST_SYNC))
        if (!available) return
        // A sign-in during this session, or an account that was already signed in when the app opened.
        scope.launch { AuthRepository.state.collect { onAuthState(it) } }
        // A setting changed: sync a little after the last change (not for per-device things like the
        // last channel watched, which aren't part of the setup).
        scope.launch {
            prefs.changes.drop(1)
                .onEach { if (!applying) changedHere = true }
                .debounce(SiftSetupSync.SAVE_AFTER_MS)
                .collect { if (!applying && isOn()) syncIfChanged() }
        }
        scope.launch { partChanges.drop(1).debounce(3_000).collect { if (isOn()) syncIfChanged() } }
        scope.launch {
            AppForegroundMonitor.events().collect { visibility ->
                inForeground = visibility == AppVisibility.Foreground
                when {
                    !isOn() -> Unit
                    // Leaving the app: a phone may not get another chance to save the change.
                    !inForeground -> if (changedHere) syncIfChanged()
                    LiveTvClock.nowMs() - lastLookMs > SiftSetupSync.LOOK_AGAIN_AFTER_MS -> look()
                }
            }
        }
        scope.launch {
            while (isActive) {
                delay(SiftSetupSync.LOOK_EVERY_MS)
                if (inForeground && isOn()) look()
            }
        }
    }

    /** Takes over what other devices saved, and saves what changed here. */
    internal suspend fun look() {
        val uid = userId ?: return
        mutex.withLock { if (isEnabled(uid)) reconcileAndReport(uid) }
    }

    private suspend fun onAuthState(authState: AuthState) {
        when (authState) {
            is AuthState.Authenticated -> {
                // A guest (anonymous) session has no Nuvio account to save under.
                if (authState.isAnonymous) {
                    userId = null
                    _state.value = _state.value.copy(signedIn = false, email = null, enabled = false, prompt = null, busy = false, message = null)
                    return
                }
                // Let the app finish opening before the first round.
                delay(5_000)
                signedIn(authState.userId, authState.email)
            }
            AuthState.Unauthenticated -> signedOut()
            AuthState.Loading -> Unit
        }
    }

    internal suspend fun signedIn(uid: String, email: String?) {
        if (tokenFor(uid) == null) return
        val switched = userId != uid
        userId = uid
        val on = isEnabled(uid)
        if (switched) _state.value = _state.value.copy(busy = false, prompt = null, message = null)
        _state.value = _state.value.copy(signedIn = true, email = email, enabled = on)
        mutex.withLock { if (on) reconcileAndReport(uid) else decideFirstTime(uid, explicit = false) }
    }

    /** This device keeps its setup; it just stops syncing until someone signs in again. */
    internal fun signedOut() {
        userId = null
        _state.value = _state.value.copy(signedIn = false, email = null, enabled = false, prompt = null, busy = false, message = null)
    }

    // ------------------------------------------------------------------ what the settings card does

    fun syncNow() {
        val uid = userId ?: return
        scope.launch {
            mutex.withLock {
                if (tokenFor(uid) == null) return@withLock
                if (isEnabled(uid)) reconcileAndReport(uid, doneMessage = drive.text("Up to date.") { getString(Res.string.livetv_status_sync_up_to_date) })
            }
        }
    }

    /** "Turn On" in settings: the same as accepting the question. */
    fun turnOn() {
        val uid = userId ?: return
        scope.launch {
            mutex.withLock {
                if (tokenFor(uid) == null) return@withLock
                store.putBoolean(KEY_DECLINED + uid, false)
                _state.value = _state.value.copy(prompt = null, busy = true, message = null)
                decideFirstTime(uid, explicit = true)
                if (tokenFor(uid) == null) return@withLock
                _state.value = _state.value.copy(busy = false)
            }
        }
    }

    /** Stops syncing on this device. The saved copy stays in the account. */
    fun turnOff() {
        val uid = userId ?: return
        if (tokenFor(uid) == null) return
        setEnabled(uid, false)
        store.putBoolean(KEY_DECLINED + uid, true)
        _state.value = _state.value.copy(enabled = false, prompt = null, message = drive.text("Off. Your saved copy stays saved.") { getString(Res.string.livetv_status_sync_off) })
    }

    /** Removes the saved copy from the cloud and stops syncing here. This device keeps its setup. */
    fun deleteCloudCopy() {
        val uid = userId ?: return
        scope.launch {
            mutex.withLock {
                if (tokenFor(uid) == null) return@withLock
                _state.value = _state.value.copy(busy = true, message = null)
                val message = runCatching {
                    val reply = call(uid, "DELETE", SiftSetupSync.PATH)
                    if (reply.code == 200) {
                        setEnabled(uid, false)
                        store.putBoolean(KEY_DECLINED + uid, true)
                        LiveTvFiles.delete(LiveTvDirs.STATE, BASE_FILE)
                        forgetSeenCopy()
                        getString(Res.string.livetv_status_sync_deleted)
                    } else failText(reply.code)
                }.getOrElse(::failureText)
                if (tokenFor(uid) == null) return@withLock
                _state.value = _state.value.copy(busy = false, enabled = isEnabled(uid), message = message)
            }
        }
    }

    /** Brings back the copy from before the last save (a safety net if a sync went wrong). */
    fun restorePrevious() {
        val uid = userId ?: return
        scope.launch {
            mutex.withLock {
                if (tokenFor(uid) == null) return@withLock
                _state.value = _state.value.copy(busy = true, message = null)
                val message = runCatching {
                    val reply = call(uid, "GET", SiftSetupSync.PREVIOUS_PATH)
                    val data = reply.json?.optJSONObject("data")?.let(CloudSpotTags::toLocal)
                    val revision = reply.json?.optInt("currentRevision") ?: 0
                    when {
                        reply.code == 404 -> getString(Res.string.livetv_status_sync_no_earlier_copy)
                        reply.code != 200 || data == null -> failText(reply.code)
                        // Saved from here moments ago, and the answer is still from before that.
                        revision < (seenCopy(uid)?.revision ?: 0) -> putText(Put.Conflict)
                        else -> {
                            val restored = if (prefs.syncHasSources(data)) data else when (val latest = fetch(uid)) {
                                is Remote.Found -> CloudPreferencePatch.overlay(latest.data, data)
                                is Remote.Failed -> return@runCatching failText(latest.code)
                                Remote.None -> CloudPreferencePatch.onlyChoices(data)
                            }
                            when (val outcome = putSetup(uid, revision, restored)) {
                                is Put.Saved -> {
                                    safetyBackup("restoring the earlier copy")
                                    applyShared(uid, data)
                                    saved(uid, restored, emptySet(), outcome.revision, localHash())
                                    getString(Res.string.livetv_status_sync_restored_earlier_copy)
                                }
                                else -> putText(outcome)
                            }
                        }
                    }
                }.getOrElse(::failureText)
                if (tokenFor(uid) == null) return@withLock
                _state.value = _state.value.copy(busy = false, lastSyncMs = store.getLong(KEY_LAST_SYNC), message = message)
            }
        }
    }

    // ------------------------------------------------------------------ answers to the questions

    fun answerBackUp(yes: Boolean) {
        val uid = userId ?: return
        scope.launch {
            mutex.withLock {
                if (tokenFor(uid) == null) return@withLock
                _state.value = _state.value.copy(prompt = null)
                if (!yes) {
                    store.putBoolean(KEY_DECLINED + uid, true)
                    return@withLock
                }
                _state.value = _state.value.copy(busy = true, message = null)
                decideFirstTime(uid, explicit = true)
                if (tokenFor(uid) == null) return@withLock
                _state.value = _state.value.copy(busy = false)
            }
        }
    }

    fun answerChoose(choice: CloudChoice) {
        val uid = userId ?: return
        scope.launch {
            mutex.withLock {
                if (tokenFor(uid) == null) return@withLock
                _state.value = _state.value.copy(prompt = null)
                if (choice == CloudChoice.Later) {
                    store.putBoolean(KEY_DECLINED + uid, true)
                    return@withLock
                }
                _state.value = _state.value.copy(busy = true, message = null)
                val message = runCatching {
                    val remote = fetch(uid) as? Remote.Found ?: return@runCatching getString(Res.string.livetv_status_sync_saved_unreachable)
                    val removedHere = prefs.removedSourceIds()
                    receiveSwitches(uid, remote.data)
                    if (choice == CloudChoice.UseSaved) {
                        safetyBackup("using the saved setup")
                        applyShared(uid, remote.data)
                        saved(uid, remote.data, emptySet(), remote.revision, localHash())
                        setEnabled(uid, true)
                        getString(Res.string.livetv_status_sync_using_saved)
                    } else {
                        val local = localView()
                        val remoteView = initialUpload(SyncParts.strip(remote.data))
                        val merged = withEnabledValues(mergeSetups(null, local, remoteView, removedHere), local, remoteView)
                        if (merged != local) {
                            safetyBackup("combining with the saved setup")
                            applyShared(uid, merged)
                        }
                        val agreedHash = if (merged != local) localHash() else setupHash(local)
                        if (merged == remoteView) {
                            saved(uid, remote.data, emptySet(), remote.revision, agreedHash)
                            setEnabled(uid, true)
                            getString(Res.string.livetv_status_sync_combined)
                        } else when (val result = putSetup(uid, remote.revision, SyncParts.keep(merged, remote.data))) {
                            is Put.Saved -> {
                                saved(uid, merged, removedHere, result.revision, agreedHash)
                                setEnabled(uid, true)
                                getString(Res.string.livetv_status_sync_combined)
                            }
                            else -> putText(result)
                        }
                    }
                }.getOrElse(::failureText)
                if (tokenFor(uid) == null) return@withLock
                _state.value = _state.value.copy(
                    busy = false,
                    enabled = isEnabled(uid),
                    lastSyncMs = store.getLong(KEY_LAST_SYNC),
                    message = message,
                )
            }
        }
    }

    // ------------------------------------------------------------------ deciding and syncing

    private fun isEnabled(uid: String) = store.getBoolean(KEY_ENABLED + uid, false)

    private fun isOn(): Boolean = userId?.let { isEnabled(it) } == true

    private fun setEnabled(uid: String, on: Boolean) {
        if (tokenFor(uid) == null) return
        store.putBoolean(KEY_ENABLED + uid, on)
        if (userId == uid) _state.value = _state.value.copy(enabled = on)
    }

    /**
     * An account this device hasn't synced with yet. Looks at the saved copy and this device's setup
     * and either does the obvious thing, or sets the question to ask. With [explicit] (the person
     * said yes, or turned it on in settings) it goes ahead instead of asking again.
     * Must be called with the lock held.
     */
    private suspend fun decideFirstTime(uid: String, explicit: Boolean) {
        if (tokenFor(uid) == null || (!explicit && store.getBoolean(KEY_DECLINED + uid, false))) return
        runCatching {
            val local = prefs.exportForSync()
            val hasLocal = prefs.syncHasSources(local) || CloudPreferencePatch.hasChoices(SyncParts.strip(local), explicit)
            val remote = fetch(uid)
            when {
                remote is Remote.Failed -> {
                    if (explicit && tokenFor(uid) != null) _state.value = _state.value.copy(message = failText(remote.code))
                }
                remote is Remote.Found && usable(remote.data) -> {
                    if (!prefs.syncHasSources(local) && !CloudPreferencePatch.hasChoices(SyncParts.strip(local), false)) {
                        // A device with nothing set up, signing in to an account that has a setup.
                        receiveSwitches(uid, remote.data)
                        applyShared(uid, remote.data)
                        saved(uid, remote.data, emptySet(), remote.revision, localHash())
                        setEnabled(uid, true)
                        _state.value = _state.value.copy(
                            lastSyncMs = store.getLong(KEY_LAST_SYNC),
                            message = getString(Res.string.livetv_status_sync_restored),
                        )
                    } else {
                        _state.value = _state.value.copy(prompt = CloudPrompt.Choose)
                    }
                }
                else -> {
                    // A source-free setup can start with just the preferences the person has chosen.
                    val savedRevision = (remote as? Remote.Found)?.revision ?: 0
                    when {
                        !hasLocal -> if (explicit) setEnabled(uid, true)
                        explicit -> backUpFirst(uid, savedRevision, withSwitches(initialUpload(SyncParts.strip(local))))
                        else -> _state.value = _state.value.copy(prompt = CloudPrompt.BackUp)
                    }
                }
            }
            Unit
        }.onFailure {
            if (explicit && tokenFor(uid) != null) _state.value = _state.value.copy(message = failureText(it))
        }
    }

    private suspend fun backUpFirst(uid: String, baseRevision: Int, local: JsonObject) {
        val removedHere = prefs.removedSourceIds()
        when (val result = putSetup(uid, baseRevision, local)) {
            is Put.Saved -> {
                saved(uid, local, removedHere, result.revision, setupHash(local))
                setEnabled(uid, true)
                _state.value = _state.value.copy(
                    lastSyncMs = store.getLong(KEY_LAST_SYNC),
                    message = getString(Res.string.livetv_status_sync_saved),
                )
            }
            else -> _state.value = _state.value.copy(message = putText(result))
        }
    }

    internal suspend fun syncIfChanged() {
        changedHere = false
        val hash = runCatching { localHash() }.getOrElse {
            _state.value = _state.value.copy(message = getString(Res.string.livetv_status_sync_local_settings))
            return
        }
        if (hash == store.getString(KEY_LOCAL_HASH) && SharingPolicy.current.switches.values.none { it.startsWith("L") }) return
        mutex.withLock {
            val uid = userId ?: return@withLock
            if (isEnabled(uid)) reconcileAndReport(uid)
        }
    }

    private suspend fun reconcileAndReport(uid: String, doneMessage: String? = null) {
        if (tokenFor(uid) == null) return
        _state.value = _state.value.copy(busy = true)
        val result = runCatching { if (belongsToAnother(uid)) changeOver(uid) else reconcile(uid) }
        if (tokenFor(uid) == null) return
        result.exceptionOrNull()?.let { com.nuvio.app.features.livetv.model.LiveTvLoadReport.add("Sync failed: ${it.message?.take(120) ?: it::class.simpleName}") }
        _state.value = _state.value.copy(
            busy = false,
            lastSyncMs = store.getLong(KEY_LAST_SYNC),
            message = result.fold(onSuccess = { it ?: doneMessage }, onFailure = ::failureText),
        )
    }

    /** The setup on this device was last synced with another account (somebody else signed in since). */
    private fun belongsToAnother(uid: String): Boolean = store.getString(KEY_OWNER).let { it != null && it != uid }

    /**
     * This account synced here before, but the setup on this device is another account's by now.
     * Combining would copy that account's logins into this one. When the other account has everything
     * that's here in its own saved copy, this device changes over to this account's copy. If not, sync
     * turns off for this account and the usual question decides.
     */
    private suspend fun changeOver(uid: String): String? {
        val owner = store.getString(KEY_OWNER).orEmpty()
        val local = localView()
        // A restored playlist can acquire missing default fields on this device. Compare with
        // the local snapshot taken when the owner last synced, before allowing a changeover.
        val agreed = store.getString(KEY_LOCAL_HASH)
        if (isEnabled(owner) && agreed != null && setupHash(local) == agreed && readBase(owner) != null) {
            val remote = fetch(uid)
            if (remote is Remote.Failed) return failText(remote.code)
            if (remote is Remote.Found && (prefs.syncHasSources(remote.data) || !prefs.syncHasSources(local))) {
                safetyBackup("changing to another account")
                requireAccount(uid)
                if (localHash() == agreed) {
                    receiveSwitches(uid, remote.data)
                    applyShared(uid, remote.data)
                    saved(uid, remote.data, emptySet(), remote.revision, localHash())
                    return getString(Res.string.livetv_status_sync_restored)
                }
            }
        }
        setEnabled(uid, false)
        store.putBoolean(KEY_DECLINED + uid, false)
        decideFirstTime(uid, explicit = false)
        return null
    }

    /** The saved copy is the one this device already agreed on, and nothing changed here since. */
    private fun nothingNew(uid: String, remote: Remote): Boolean =
        remote is Remote.Found && remote.revision.toLong() == store.getLong(KEY_AGREED_REVISION) &&
            store.getString(KEY_BASE_USER) == uid && SharingPolicy.current.switches.values.all { it.startsWith("A") } &&
            localHash() == store.getString(KEY_LOCAL_HASH)

    /**
     * One round: take the saved copy, combine it with this device's changes, apply what's new here
     * and save what's new there. Tries again if another device saved in between. Returns a message
     * to show, or null when there is nothing to say.
     */
    private suspend fun reconcile(uid: String): String? {
        var conflicts = 0
        repeat(MAX_ROUNDS) { round ->
            val remote = fetch(uid)
            if (round == 0 && nothingNew(uid, remote)) {
                store.putLong(KEY_LAST_SYNC, LiveTvClock.nowMs())
                return null
            }
            if (remote is Remote.Found) receiveSwitches(uid, remote.data)
            // A setting can change while the export or safety backup is running.
            // Never pair a new switch with the previous snapshot's values.
            val switches = SharingPolicy.current.switches
            val localFull = prefs.exportForSync()
            val local = withSwitches(initialUpload(SyncParts.strip(localFull)))
            val removedHere = prefs.removedSourceIds()
            if (switches != SharingPolicy.current.switches) return@repeat
            when {
                remote is Remote.Failed -> {
                    com.nuvio.app.features.livetv.model.LiveTvLoadReport.add("Sync: couldn't read the saved setup (HTTP ${remote.code})")
                    return failText(remote.code)
                }
                remote is Remote.Found && usable(remote.data) -> {
                    val remoteView = initialUpload(SyncParts.strip(remote.data))
                    val merged = withEnabledValues(
                        mergeCloudSetup(
                            base = readBase(uid),
                            local = SyncParts.freshen(local, remoteView),
                            remote = remoteView,
                            removedHere = removedHere,
                            localWinsWithoutBase = sourceFreeLocalHasPreferenceEdits(local),
                        ),
                        local, remoteView
                    )
                    val changesHere = merged != local
                    if (changesHere) {
                        val keys = (merged.keys + local.keys).filter { merged[it] != local[it] }
                        com.nuvio.app.features.livetv.model.LiveTvLoadReport.add("Sync: applied changes from your other devices (${keys.take(6).joinToString()}${if (keys.size > 6) "…" else ""})")
                        when {
                            losesItems(local, merged) -> safetyBackup("a sync that takes out groups or favorites")
                            store.getString(KEY_BACKUP_VERSION) != AppVersionConfig.VERSION_NAME ->
                                safetyBackup("the first sync after an update")
                        }
                        if (switches != SharingPolicy.current.switches) return@repeat
                        applyShared(uid, merged, localFull)
                    }
                    // What this device has now is what gets saved. A change made while that happens isn't part of it.
                    val agreedHash = if (changesHere) localHash() else setupHash(local)
                    val news = if (changesHere) getString(Res.string.livetv_status_updated_other_device) else null
                    val mergedFull = SyncParts.keep(merged, remote.data)
                    if (switches != SharingPolicy.current.switches) return@repeat
                    if (merged == remoteView || !usable(mergedFull)) {
                        saved(uid, remote.data, emptySet(), remote.revision, agreedHash)
                        return news
                    }
                    when (val result = putSetup(uid, remote.revision, mergedFull)) {
                        is Put.Saved -> {
                            saved(uid, merged, removedHere, result.revision, agreedHash)
                            com.nuvio.app.features.livetv.model.LiveTvLoadReport.add("Sync: this device's changes saved to your account")
                            return news
                        }
                        // Another device saved first: look again, once the answer can have its copy.
                        Put.Conflict -> delay(SiftSetupSync.CONFLICT_WAITS_MS.getOrNull(conflicts++) ?: return putText(result))
                        else -> return putText(result)
                    }
                }
                else -> {
                    // Nothing usable saved: never let that empty this device; save its setup if it has one.
                    if (!prefs.syncHasSources(localFull) && !CloudPreferencePatch.hasChoices(local)) return null
                    val savedRevision = (remote as? Remote.Found)?.revision ?: 0
                    if (switches != SharingPolicy.current.switches) return@repeat
                    val upload = initialUpload(local)
                    when (val result = putSetup(uid, savedRevision, upload)) {
                        is Put.Saved -> { saved(uid, upload, removedHere, result.revision, setupHash(local)); return null }
                        Put.Conflict -> delay(SiftSetupSync.CONFLICT_WAITS_MS.getOrNull(conflicts++) ?: return putText(result))
                        else -> return putText(result)
                    }
                }
            }
        }
        return getString(Res.string.livetv_status_sync_incomplete)
    }

    // Process the control record before filtering either device's values. It is never a user setting.
    private fun receiveSwitches(uid: String, data: JsonObject) {
        requireAccount(uid)
        val before = SharingPolicy.current
        val next = AccountSwitches.receive(before, readSwitches(data))
        if (next !== before) SharingPolicy.saveNow(next, before.revision)
    }

    private fun withSwitches(data: JsonObject): JsonObject {
        val rules = SharingPolicy.current
        if (rules.switches.isEmpty()) return data
        val raw = AccountSwitches.encode(rules)
        return JsonObject(data + (AccountSwitches.KEY to buildJsonObject {
            put("t", JsonPrimitive("str"))
            put("v", JsonPrimitive(raw))
        }))
    }

    private fun readSwitches(data: JsonObject) = AccountSwitches.read(
        ((data[AccountSwitches.KEY] as? JsonObject)?.get("v") as? JsonPrimitive)?.content
    )

    private fun withEnabledValues(merged: JsonObject, local: JsonObject, remote: JsonObject): JsonObject {
        val rules = SharingPolicy.current
        if (rules.switches.values.none { it.startsWith("L1") || it.startsWith("R1") }) return withSwitches(merged)
        return withSwitches(AccountSwitches.enabledValues(rules, merged, local, remote) { SyncParts.partOf(it)?.name })
    }

    private fun initialUpload(local: JsonObject): JsonObject =
        if (prefs.syncHasSources(local)) local else CloudPreferencePatch.onlyChoices(local)

    private fun mergeSetups(base: JsonObject?, local: JsonObject, remote: JsonObject, removed: Set<String>): JsonObject {
        return mergeCloudSetup(base, local, remote, removed, localWinsWithoutBase = sourceFreeLocalHasPreferenceEdits(local))
    }

    /** This device's setup without the parts Setup Sync is switched off for. */
    private fun localView(): JsonObject = withSwitches(initialUpload(SyncParts.strip(prefs.exportForSync())))

    /** Local preparation failures can happen before a request or while recording its success. */
    private fun localHash(): String = try {
        setupHash(localView())
    } catch (_: Exception) {
        // Do not expose source settings or key errors in the status/report message.
        throw LocalSettingsFailure()
    }

    /** Of the settings alone, in a fixed order: taking over a saved setup can change the order they are stored in. */
    private fun setupHash(setup: JsonObject): String =
        store.sha256((setup - AccountSwitches.KEY).entries.sortedBy { it.key }.joinToString("\n") { (key, value) -> "$key $value" })

    private class LocalSettingsFailure : IllegalStateException(LOCAL_SETTINGS_TEXT)

    private fun failureText(failure: Throwable): String =
        if (failure is LocalSettingsFailure) drive.text(LOCAL_SETTINGS_TEXT) { getString(Res.string.livetv_status_sync_local_settings) } else drive.text(NETWORK_TEXT) { getString(Res.string.livetv_status_sync_unreachable) }

    /**
     * A saved setup counts when it has a playlist or guide. When this device leaves playlists out,
     * any saved setup counts: another device's copy may be the only one that has them.
     */
    private fun usable(data: JsonObject): Boolean =
        prefs.syncHasSources(data) || CloudPreferencePatch.hasChoices(data) ||
            (SyncParts.isOff(SyncPart.LOGINS) && data.isNotEmpty())

    /** Writes a saved setup into this device, leaving the parts switched off as they are here. */
    private suspend fun applyShared(uid: String, data: JsonObject) = applyShared(uid, data, prefs.exportForSync())

    /**
     * Saves an automatic backup of this device's setup before sync changes it in a way that
     * could lose something (restored from Profiles & Sync › Backups; only the newest few are kept).
     */
    private suspend fun safetyBackup(reason: String) {
        val ok = withContext(Dispatchers.Default) { LiveTvAutoBackups.save(reason) }
        if (ok) store.putString(KEY_BACKUP_VERSION, AppVersionConfig.VERSION_NAME)
    }

    /**
     * True when [after] has fewer of your own groups, channels in them or favorites than [before]
     * in any profile (a list missing counts as empty).
     */
    private fun losesItems(before: JsonObject, after: JsonObject): Boolean {
        fun count(data: JsonObject, key: String): Int = runCatching {
            val raw = data.optJSONObject(key)?.optString("v").orEmpty()
            if (raw.isBlank()) return@runCatching 0
            val arr = kotlinx.serialization.json.Json.parseToJsonElement(raw) as? kotlinx.serialization.json.JsonArray
                ?: return@runCatching 0
            if (key.replace(PROFILE_TAIL, "") == "favorites") arr.size
            else arr.sumOf { 1 + (((it as? JsonObject)?.get("keys") as? kotlinx.serialization.json.JsonArray)?.size ?: 0) }
        }.getOrDefault(0)
        return before.keys
            .filter { it.replace(PROFILE_TAIL, "") in setOf("favorites", "custom_groups") }
            .any { count(after, it) < count(before, it) }
    }

    private suspend fun applyShared(uid: String, data: JsonObject, current: JsonObject) {
        val incoming = if (prefs.syncHasSources(data)) data else CloudPreferencePatch.overlay(current, data)
        apply(uid, SyncParts.keep(SyncParts.strip(incoming), current))
    }

    /** Send changed account switches soon, a few flipped in a row together. */
    fun partsChanged() = partChanges.update { it + 1 }

    /**
     * Signing out cleared this device's settings. What's missing here now was not removed by anybody,
     * so the next round takes the saved copy's values instead of comparing with what both sides had.
     */
    fun localDataCleared() {
        store.putString(KEY_BASE_USER, null)
        store.putString(KEY_LOCAL_HASH, null)
    }

    /** Writes a saved setup into this device, without it being saved straight back. */
    private suspend fun apply(uid: String, data: JsonObject) {
        requireAccount(uid)
        applying = true
        try {
            drive.applyLocally(JsonObject(data - AccountSwitches.KEY))
        } finally {
            applying = false
        }
    }

    /**
     * Remembers what both sides now agree on ([revision]): the starting point for the next combine.
     * [agreedHash] is this device's setup as it was in that round.
     */
    private fun saved(uid: String, data: JsonObject, removedHere: Set<String>, revision: Int, agreedHash: String) {
        requireAccount(uid)
        val before = SharingPolicy.current
        val acknowledged = AccountSwitches.acknowledge(before, readSwitches(data))
        if (acknowledged !== before) SharingPolicy.saveNow(acknowledged, before.revision)
        // Invalidate the old account/cache before writing: failed encryption can leave its
        // file untouched. Cache persistence is optional after a successful reconciliation.
        store.putString(KEY_BASE_USER, null)
        val written = runCatching {
            LiveTvFiles.writeSmall(LiveTvDirs.STATE, BASE_FILE, SyncParts.strip(data).toString())
        }.isSuccess
        requireAccount(uid)
        if (!written) runCatching { LiveTvFiles.delete(LiveTvDirs.STATE, BASE_FILE) }
        if (written) store.putString(KEY_BASE_USER, uid)
        store.putString(KEY_OWNER, uid)
        store.putLong(KEY_AGREED_REVISION, revision.toLong())
        store.putLong(KEY_LAST_SYNC, LiveTvClock.nowMs())
        store.putString(KEY_LOCAL_HASH, agreedHash)
        SyncParts.clearFresh()
        if (removedHere.isNotEmpty()) prefs.forgetRemovedSources(removedHere)
    }

    /** What both sides last agreed on, but only if it was for this account. */
    private fun readBase(uid: String): JsonObject? {
        if (store.getString(KEY_BASE_USER) != uid) return null
        return runCatching {
            LiveTvFiles.readSmall(LiveTvDirs.STATE, BASE_FILE)?.let(::parseObject)
        }.getOrNull()
    }

    // ------------------------------------------------------------------ the service

    private sealed interface Remote {
        data object None : Remote
        class Found(val revision: Int, read: () -> JsonObject) : Remote {
            val data: JsonObject by lazy(LazyThreadSafetyMode.NONE, read)
        }
        data class Failed(val code: Int) : Remote
    }

    private sealed interface Put {
        data class Saved(val revision: Int) : Put
        data object Conflict : Put
        data object TooBig : Put
        data object Limit : Put
        data class Failed(val code: Int) : Put
    }

    private class Reply(val code: Int, val json: JsonObject?) {
        val revision: Int get() = json?.optInt("revision") ?: 0
        /** Names this version of the saved copy (see [SiftSetupSync.headers]). */
        val tag: String get() = json?.optString("tag").orEmpty()
    }

    /** Asks for the saved copy. "Nothing new", or an answer that is a minute late, gives the copy seen here last. */
    private suspend fun fetch(uid: String): Remote {
        val seen = seenCopy(uid)
        val reply = call(uid, "GET", SiftSetupSync.PATH, extraHeaders = SiftSetupSync.headers(seen, LiveTvClock.nowMs()))
        lastLookMs = LiveTvClock.nowMs()
        val data = reply.json?.optJSONObject("data")
        // Read with this device's spot tags (the cloud copy keeps plain ones, see CloudSpotTags).
        return when (SiftSetupSync.read(seen, reply.code, reply.revision, data != null, lastLookMs)) {
            SiftSetupSync.Answer.NEW_COPY -> {
                remember(uid, reply.revision, reply.tag, data!!)
                Remote.Found(reply.revision) { CloudSpotTags.toLocal(data) }
            }
            SiftSetupSync.Answer.SAME_COPY -> Remote.Found(seen!!.revision) { CloudSpotTags.toLocal(seenData()) }
            SiftSetupSync.Answer.NOTHING_SAVED -> {
                forgetSeenCopy()
                Remote.None
            }
            SiftSetupSync.Answer.FAILED -> Remote.Failed(reply.code)
        }
    }

    private suspend fun putSetup(uid: String, baseRevision: Int, data: JsonObject): Put {
        // Plain channel tags in your own groups and copies: each device adds its own.
        val upload = CloudSpotTags.toCloud(data)
        val builtOn = seenCopy(uid)?.takeIf { it.revision == baseRevision && it.tag.isNotEmpty() }
        val body = buildJsonObject {
            put("baseRevision", baseRevision)
            if (builtOn != null) put("baseTag", builtOn.tag)
            put("device", LiveTvFiles.deviceName)
            put("deviceId", drive.deviceId)
            put("data", upload)
        }
        val reply = call(uid, "PUT", SiftSetupSync.PATH, body)
        return when (reply.code) {
            200 -> {
                val revision = reply.revision.takeIf { it > 0 } ?: (baseRevision + 1)
                remember(uid, revision, reply.tag, upload)
                Put.Saved(revision)
            }
            409 -> Put.Conflict
            413 -> Put.TooBig
            429 -> Put.Limit
            else -> Put.Failed(reply.code)
        }
    }

    private fun seenCopy(uid: String): SeenSetup? = SeenSetup.decode(store.getString(KEY_SEEN), uid)

    private fun seenData(): JsonObject = runCatching {
        parseObject(checkNotNull(LiveTvFiles.readSmall(LiveTvDirs.STATE, SEEN_FILE)))
    }.onFailure { forgetSeenCopy() }.getOrThrow() // The next round asks for the whole copy again.

    private fun remember(uid: String, revision: Int, tag: String, data: JsonObject) {
        store.putString(KEY_SEEN, null)
        val written = runCatching { LiveTvFiles.writeSmall(LiveTvDirs.STATE, SEEN_FILE, data.toString()) }.isSuccess
        if (written) store.putString(KEY_SEEN, SeenSetup(uid, revision, tag, LiveTvClock.nowMs()).encode())
    }

    private fun forgetSeenCopy() {
        store.putString(KEY_SEEN, null)
        runCatching { LiveTvFiles.delete(LiveTvDirs.STATE, SEEN_FILE) }
    }

    private fun tokenFor(uid: String): String? = service.tokenFor(uid)

    private fun requireAccount(uid: String) {
        check(tokenFor(uid) != null) { "Nuvio account changed during setup sync" }
    }

    /** Calls the service with the Nuvio sign-in; if the sign-in has just expired, refreshes it once and retries. */
    private suspend fun call(
        uid: String,
        method: String,
        path: String,
        body: JsonObject? = null,
        extraHeaders: Map<String, String> = emptyMap(),
    ): Reply {
        var reply = callOnce(uid, method, path, body, extraHeaders)
        if (reply.code == 401 && tokenFor(uid) != null && service.renewSignIn()) {
            reply = callOnce(uid, method, path, body, extraHeaders)
        }
        requireAccount(uid)
        return reply
    }

    // ------------------------------------------------------------------ recent activity (SiftRecentActivity)

    /** The account that recent activity may follow, or null while it should stay on this device. */
    internal fun recentAccount(): String? =
        userId?.takeIf { isEnabled(it) && _state.value.prompt == null && SyncParts.isOn(SyncPart.SIFT) }

    /** Played links can hold a login, so they go by that switch too. */
    internal fun recentLinksAllowed(): Boolean = SyncParts.isOn(SyncPart.LOGINS)

    internal suspend fun recentCall(uid: String, body: JsonObject?, tag: String): Pair<Int, JsonObject?> {
        val reply = if (body != null) call(uid, "PUT", SiftRecent.PATH, body)
        else call(uid, "GET", SiftRecent.PATH, extraHeaders = if (tag.isEmpty()) emptyMap() else mapOf(SiftSetupSync.TAG_HEADER to tag))
        return reply.code to reply.json
    }

    private suspend fun callOnce(
        uid: String,
        method: String,
        path: String,
        body: JsonObject?,
        extraHeaders: Map<String, String>,
    ): Reply {
        val token = tokenFor(uid)
            ?: return Reply(401, null)
        val headers = buildMap<String, String> {
            put("Authorization", "Bearer $token")
            put("Accept", "application/json")
            if (body != null) put("Content-Type", "application/json; charset=utf-8")
            putAll(extraHeaders)
        }
        val response = service.request(method, path, headers, body?.toString().orEmpty())
        return Reply(response.status, runCatching { parseObject(response.body) }.getOrNull())
    }

    private fun failText(code: Int) = when (code) {
        401 -> drive.text("Sign in to Nuvio again to sync.") { getString(Res.string.livetv_status_sync_sign_in_again) }
        else -> drive.text(NETWORK_TEXT) { getString(Res.string.livetv_status_sync_unreachable) }
    }

    private fun putText(result: Put) = when (result) {
        Put.Conflict -> drive.text("Your saved setup changed on another device. Try again.") { getString(Res.string.livetv_status_sync_conflict) }
        Put.TooBig -> drive.text("Your setup is too big to save to the cloud.") { getString(Res.string.livetv_status_sync_too_big) }
        Put.Limit -> drive.text("Too many saves today. Syncing continues tomorrow.") { getString(Res.string.livetv_status_sync_limit) }
        is Put.Failed -> failText(result.code)
        is Put.Saved -> ""
    }

    private const val LOCAL_SETTINGS_TEXT = "Couldn't prepare this device's settings for sync. Try again."
    private const val NETWORK_TEXT = "Couldn't reach sync. Will try again."
    private const val BASE_FILE = "cloud_base.json"
    private const val SEEN_FILE = "cloud_copy.json"
    private const val MAX_ROUNDS = 6
    private const val KEY_ENABLED = "cloud_enabled_"
    private const val KEY_DECLINED = "cloud_declined_"
    private const val KEY_BASE_USER = "cloud_base_user"
    private const val KEY_LAST_SYNC = "cloud_last_sync"
    private const val KEY_LOCAL_HASH = "cloud_local_hash"
    /** The saved copy's revision both sides agreed on last. */
    private const val KEY_AGREED_REVISION = "cloud_agreed_revision"
    /** The account this device's setup was last synced with. */
    private const val KEY_OWNER = "cloud_owner"
    /** The newest saved copy seen here ([SeenSetup]); its data is in [SEEN_FILE]. */
    private const val KEY_SEEN = "cloud_seen"
    /** The app version the last automatic backup was made on (one is made after each update). */
    private const val KEY_BACKUP_VERSION = "cloud_safety_backup_version"
    private val PROFILE_TAIL = Regex("""(_p\d+|_all)$""")
}
