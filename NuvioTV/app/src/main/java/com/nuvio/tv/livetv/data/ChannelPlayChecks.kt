package com.nuvio.tv.livetv.data

import android.content.Context
import com.nuvio.sift.core.SiftChannelAnswer
import com.nuvio.sift.core.SiftChannelCheck
import com.nuvio.sift.core.SiftChannelCheckProgress
import com.nuvio.sift.core.SiftChannelHealth
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.player.LiveTvPlaybackController
import com.nuvio.tv.livetv.record.LiveTvRecorder
import com.nuvio.tv.livetv.sports.probe.AndroidSportsChannelProbe
import com.nuvio.tv.livetv.sports.probe.SPORTS_PROBE_TIMED_OUT
import com.nuvio.tv.livetv.sports.probe.SportsProbeStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Finds the channels that don't play, for the guide's "Hide channels that don't play" (see [SiftChannelHealth]). */
@Singleton
class ChannelPlayChecks @Inject constructor(
    @ApplicationContext context: Context,
    private val probe: AndroidSportsChannelProbe,
    private val playback: LiveTvPlaybackController,
    private val recorder: LiveTvRecorder,
) {
    private val file = File(context.filesDir, "channel_checks.txt")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _health = MutableStateFlow(SiftChannelHealth())
    val health: StateFlow<SiftChannelHealth> = _health.asStateFlow()
    private val _progress = MutableStateFlow(SiftChannelCheckProgress())
    val progress: StateFlow<SiftChannelCheckProgress> = _progress.asStateFlow()
    private var job: Job? = null
    val running: Boolean get() = job?.isActive == true

    init {
        scope.launch {
            val saved = withContext(Dispatchers.IO) { SiftChannelHealth.decode(runCatching { file.takeIf { it.exists() }?.readText() }.getOrNull()) }
            _health.update { now -> if (now == SiftChannelHealth()) saved else now.copy(seen = saved.seen + now.seen) }
        }
        // A channel somebody watches plays, whatever a check said.
        scope.launch {
            playback.state.collect { state ->
                if (state.channelKey != null) stop()
                val channel = playback.playingChannel ?: return@collect
                if (state.isPlaying && state.hasRenderedVideoFrame && _health.value.dead(id(channel), System.currentTimeMillis())) {
                    _health.update { it.with(id(channel), true, System.currentTimeMillis()) }
                    save()
                }
            }
        }
    }

    fun setHidden(hide: Boolean) {
        if (_health.value.hide == hide) return
        _health.update { it.copy(hide = hide) }
        save()
    }

    fun isDead(channel: LiveChannel, health: SiftChannelHealth, nowMs: Long): Boolean = health.dead(id(channel), nowMs)

    /**
     * Checks [channels] one at a time, and from then on hides the ones that don't play. What is playing
     * stops first: many providers allow one connection.
     */
    fun check(channels: List<LiveChannel>) {
        if (running) return
        val now = System.currentTimeMillis()
        val todo = channels.filter { it.drm == null && !_health.value.known(id(it), now) }.take(SiftChannelHealth.MAX_CHECK)
        setHidden(true)
        if (todo.isEmpty() || busy()) return
        val good = channels.firstOrNull { _health.value.plays(id(it), now) }
        if (playback.state.value.channelKey != null) playback.stop()
        _progress.value = SiftChannelCheckProgress(total = todo.size, running = true)
        job = scope.launch {
            try {
                SiftChannelCheck.run(todo, good, ::ask,
                    found = { channel, plays -> _health.update { it.with(id(channel), plays, System.currentTimeMillis()) } },
                    progress = { _progress.value = it })
            } finally {
                _progress.update { it.copy(running = false) }
                save()
            }
        }
    }

    fun stop() { job?.cancel() }

    /** Forgets what is known, so the next check starts over. */
    fun forget() {
        stop()
        _health.update { it.copy(seen = emptyMap()) }
        _progress.value = SiftChannelCheckProgress()
        save()
    }

    private suspend fun ask(channel: LiveChannel): SiftChannelAnswer {
        // Something started to play: the provider's connection is needed there.
        if (busy()) throw CancellationException("Playback comes first")
        val result = try {
            withTimeoutOrNull(TIMEOUT_MS) { probe.check(channel) } ?: return SiftChannelAnswer.DEAD
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return SiftChannelAnswer.UNSURE
        }
        return when {
            result.status == SportsProbeStatus.WORKING -> SiftChannelAnswer.PLAYS
            result.status == SportsProbeStatus.UNAVAILABLE || result.detail == SPORTS_PROBE_TIMED_OUT -> SiftChannelAnswer.DEAD
            else -> SiftChannelAnswer.UNSURE
        }
    }

    private fun busy(): Boolean = BackgroundWork.nuvioPlaying.value || BackgroundWork.onDemandPlaying.value ||
        recorder.recordings.value.any { it.isRecording }

    private fun id(channel: LiveChannel) = SiftChannelHealth.idOf(channel.key, channel.url)

    private fun save() {
        scope.launch(Dispatchers.IO) { synchronized(file) { runCatching { file.writeText(_health.value.encode()) } } }
    }

    private companion object {
        const val TIMEOUT_MS = 15_000L
    }
}
