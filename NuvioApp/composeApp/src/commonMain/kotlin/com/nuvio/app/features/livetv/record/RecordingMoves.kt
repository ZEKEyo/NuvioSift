package com.nuvio.app.features.livetv.record

import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.data.VideoPlaying
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.livetv_rec_move_already_in_progress
import nuvio.composeapp.generated.resources.livetv_rec_move_choose_local
import nuvio.composeapp.generated.resources.livetv_rec_move_could_not_move
import nuvio.composeapp.generated.resources.livetv_rec_move_could_not_move_check
import nuvio.composeapp.generated.resources.livetv_rec_move_destination_changed
import nuvio.composeapp.generated.resources.livetv_rec_move_err_already_on_device
import nuvio.composeapp.generated.resources.livetv_rec_move_err_changed_before_commit
import nuvio.composeapp.generated.resources.livetv_rec_move_err_changed_unavailable
import nuvio.composeapp.generated.resources.livetv_rec_move_err_copy_exists
import nuvio.composeapp.generated.resources.livetv_rec_move_err_create_folder
import nuvio.composeapp.generated.resources.livetv_rec_move_err_destination_low
import nuvio.composeapp.generated.resources.livetv_rec_move_err_files_changed
import nuvio.composeapp.generated.resources.livetv_rec_move_err_linked_dirs
import nuvio.composeapp.generated.resources.livetv_rec_move_err_linked_files
import nuvio.composeapp.generated.resources.livetv_rec_move_err_media_incomplete
import nuvio.composeapp.generated.resources.livetv_rec_move_err_metadata_changed
import nuvio.composeapp.generated.resources.livetv_rec_move_err_metadata_grew
import nuvio.composeapp.generated.resources.livetv_rec_move_err_metadata_invalid
import nuvio.composeapp.generated.resources.livetv_rec_move_err_no_custom_folder
import nuvio.composeapp.generated.resources.livetv_rec_move_err_not_enough_space
import nuvio.composeapp.generated.resources.livetv_rec_move_err_not_verified
import nuvio.composeapp.generated.resources.livetv_rec_move_err_permission_changed
import nuvio.composeapp.generated.resources.livetv_rec_move_err_publish_failed
import nuvio.composeapp.generated.resources.livetv_rec_move_err_recording_changed
import nuvio.composeapp.generated.resources.livetv_rec_move_err_stopped_changed
import nuvio.composeapp.generated.resources.livetv_rec_move_err_too_many_files
import nuvio.composeapp.generated.resources.livetv_rec_move_err_too_many_folders
import nuvio.composeapp.generated.resources.livetv_rec_move_moved_count
import nuvio.composeapp.generated.resources.livetv_rec_move_only_finished_local
import nuvio.composeapp.generated.resources.livetv_rec_move_original_kept
import nuvio.composeapp.generated.resources.livetv_rec_move_partial
import nuvio.composeapp.generated.resources.livetv_rec_move_stopped_changed
import nuvio.composeapp.generated.resources.livetv_rec_move_stopped_discarded
import nuvio.composeapp.generated.resources.livetv_rec_move_stopped_kept
import nuvio.composeapp.generated.resources.livetv_rec_move_stop_work_first
import nuvio.composeapp.generated.resources.livetv_rec_move_wait_delete
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString

internal data class RecordingMoveState(val active: Boolean = false, val title: String = "", val bytes: Long = 0,
    val total: Long = 0, val index: Int = 0, val count: Int = 0, val message: String? = null)

/** Explicit screen-owned, foreground-only moves. The existing storage lock also excludes
 * SMB publication, conversion, rename and retention; no provider connection is opened. */
internal object RecordingMoves {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutable = MutableStateFlow(RecordingMoveState())
    val state = mutable.asStateFlow()
    val busy: Boolean get() = mutable.value.active
    private val stopped = MutableStateFlow(false)
    private val ownerProfile = MutableStateFlow(-1)
    private val ownerGeneration = MutableStateFlow(-1L)
    private var ownerUser: String? = null
    private var job: Job? = null
    private var protectedIds = emptySet<String>()
    private val admission = SynchronizedObject()
    private var documentDeletes = 0
    internal fun reserveDocumentDelete(): (() -> Unit)? = synchronized(admission) {
        if (busy) return@synchronized null
        documentDeletes++
        var released = false
        val release: () -> Unit = { synchronized(admission) { if (!released) { released = true; documentDeletes-- } } }
        release
    }
    fun protects(id: String): Boolean = busy && id in protectedIds
    internal fun publishAllowed(id: String): Boolean = protects(id) && permitted(ownerProfile.value)
    fun cancel() { stopped.value = true; job?.cancel() }
    /** A queued delete must not remove one transaction copy and rediscover the other. */
    internal fun editWhenIdle(edit: () -> Unit): Boolean = synchronized(admission) {
        if (busy) false else { edit(); true }
    }

    /** A move check's English message in the current language (unknown ones show as they are). */
    private suspend fun moveProblemText(message: String?): String = when (message) {
        "Recording changed or its drive is unavailable" -> getString(Res.string.livetv_rec_move_err_changed_unavailable)
        "Recording is already on that device" -> getString(Res.string.livetv_rec_move_err_already_on_device)
        "A copy of this recording already exists on the destination" -> getString(Res.string.livetv_rec_move_err_copy_exists)
        "Cannot create the recording move folder" -> getString(Res.string.livetv_rec_move_err_create_folder)
        "Recording metadata changed" -> getString(Res.string.livetv_rec_move_err_metadata_changed)
        "Recording media is incomplete" -> getString(Res.string.livetv_rec_move_err_media_incomplete)
        "Not enough space on the destination" -> getString(Res.string.livetv_rec_move_err_not_enough_space)
        "Move stopped; recording, profile, playback or storage changed" -> getString(Res.string.livetv_rec_move_err_stopped_changed)
        "Destination storage is low" -> getString(Res.string.livetv_rec_move_err_destination_low)
        "The copied recording could not be verified" -> getString(Res.string.livetv_rec_move_err_not_verified)
        "Recording files changed while moving" -> getString(Res.string.livetv_rec_move_err_files_changed)
        "Could not publish the verified recording copy" -> getString(Res.string.livetv_rec_move_err_publish_failed)
        "Recording changed before the move could be committed" -> getString(Res.string.livetv_rec_move_err_changed_before_commit)
        "Recording move permission changed" -> getString(Res.string.livetv_rec_move_err_permission_changed)
        "The recording has too many nested folders" -> getString(Res.string.livetv_rec_move_err_too_many_folders)
        "Linked recording directories cannot be moved" -> getString(Res.string.livetv_rec_move_err_linked_dirs)
        "Linked recording files cannot be moved" -> getString(Res.string.livetv_rec_move_err_linked_files)
        "The recording has too many files to move safely" -> getString(Res.string.livetv_rec_move_err_too_many_files)
        "Recording metadata is invalid or too large" -> getString(Res.string.livetv_rec_move_err_metadata_invalid)
        "Recording metadata grew during the move" -> getString(Res.string.livetv_rec_move_err_metadata_grew)
        "This move does not use a custom recording folder" -> getString(Res.string.livetv_rec_move_err_no_custom_folder)
        "Recording changed" -> getString(Res.string.livetv_rec_move_err_recording_changed)
        "Check failed." -> getString(Res.string.livetv_rec_move_could_not_move)
        else -> message ?: getString(Res.string.livetv_rec_move_could_not_move)
    }

    private fun permitted(profile: Int): Boolean = !stopped.value &&
        profile == LiveTvPreferences.activeProfile.value && profile == ProfileRepository.activeProfileId &&
        LiveTvPreferences.activeProfileGeneration == ownerGeneration.value &&
        (AuthRepository.state.value as? AuthState.Authenticated)?.userId == ownerUser &&
        RecordingOptimizationPlatform.foreground.value && VideoPlaying.open.value == 0 &&
        !LiveTvRecorder.anyRecording() && LiveTvRecorder.writerCount.value == 0 &&
        !RecordingOptimization.busy && !NetworkUploads.busy

    /** Null means started, otherwise a message to display. Selection never changes Save To. */
    fun start(recordings: List<LiveTvRecording>, destinationId: String): String? = synchronized(admission) {
        startLocked(recordings, destinationId)
    }
    private fun startLocked(recordings: List<LiveTvRecording>, destinationId: String): String? {
        if (busy) return LiveTvRecorder.text("A recording move is already in progress") { getString(Res.string.livetv_rec_move_already_in_progress) }
        if (documentDeletes != 0) return LiveTvRecorder.text("Wait for recording deletion to finish before moving") { getString(Res.string.livetv_rec_move_wait_delete) }
        val profile = LiveTvPreferences.activeProfile.value
        ownerGeneration.value = LiveTvPreferences.activeProfileGeneration
        ownerUser = (AuthRepository.state.value as? AuthState.Authenticated)?.userId
        stopped.value = false
        if (!permitted(profile)) return LiveTvRecorder.text("Stop playback, recording or other recording work before moving") { getString(Res.string.livetv_rec_move_stop_work_first) }
        val wanted = recordings.distinctBy { it.id }
        if (wanted.isEmpty() || wanted.any { it.status != RecordingStatus.DONE || NetworkLibrary.isNetwork(it) ||
                NetworkUploads.isPending(it) || !RecordingPlatform.ownsRecordingDirectory(it.dir, it.id) })
            return LiveTvRecorder.text("Only finished local recordings without pending uploads can be moved") { getString(Res.string.livetv_rec_move_only_finished_local) }
        if (destinationId != RecordingStorageSelection.normalize(destinationId) || destinationId == RecordingStorageSelection.NETWORK)
            return LiveTvRecorder.text("Choose an available local recording device") { getString(Res.string.livetv_rec_move_choose_local) }
        protectedIds = wanted.mapTo(HashSet()) { it.id }
        ownerProfile.value = profile
        mutable.value = RecordingMoveState(active = true, title = wanted.first().title, count = wanted.size)
        val task = scope.launch(start = CoroutineStart.LAZY) {
            var done = 0
            var message = getString(Res.string.livetv_rec_move_stopped_discarded)
            val stoppedChanged = getString(Res.string.livetv_rec_move_stopped_changed)
            RecordingCommercialDetection.beginMediaOpen()
            try {
                RecordingCommercialDetection.awaitClosure()
                NetworkUploads.withStorageLock {
                    for ((index, expected) in wanted.withIndex()) {
                        check(permitted(profile)) { stoppedChanged }
                        var location = expected.dir
                        fun current(): Boolean = permitted(profile) && LiveTvRecorder.recordings.value.any {
                            it.id == expected.id && it.startedAtMs == expected.startedAtMs && it.dir == location && it.status == RecordingStatus.DONE
                        }
                        mutable.value = RecordingMoveState(true, expected.title, index = index + 1, count = wanted.size)
                        val moved = RecordingPlatform.moveRecording(expected, destinationId, ::current,
                            progress = { bytes, total -> mutable.value = mutable.value.copy(bytes = bytes, total = total) },
                            publish = { destination ->
                                LiveTvRecorder.publishMove(expected, destination).also { if (it) location = destination }
                            })
                        done++
                        if (!moved.sourceRemoved) {
                            val restored = moved.restoreSource && LiveTvRecorder.restoreMoveSource(expected, moved.destination)
                            message = if (restored) getString(Res.string.livetv_rec_move_destination_changed)
                                else getString(Res.string.livetv_rec_move_original_kept)
                            return@withStorageLock
                        }
                    }
                    message = getPluralString(Res.plurals.livetv_rec_move_moved_count, done, done)
                }
            } catch (_: CancellationException) {
                message = getString(Res.string.livetv_rec_move_stopped_kept)
            } catch (failure: Exception) {
                val problem = if (failure is IllegalStateException || failure is IllegalArgumentException)
                    moveProblemText(failure.message)
                else getString(Res.string.livetv_rec_move_could_not_move_check)
                message = if (done > 0) getString(Res.string.livetv_rec_move_partial, done, wanted.size, problem) else problem
            } finally {
                RecordingCommercialDetection.endMediaOpen()
                protectedIds = emptySet()
                mutable.value = RecordingMoveState(message = message)
                RecordingNotices.show(message)
                LiveTvRecorder.refreshStorage()
                NetworkUploads.kick(force = true)
            }
        }
        job = task
        task.start()
        return null
    }
}
