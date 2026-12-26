package com.nuvio.app.features.livetv.data

import com.nuvio.app.features.autosync.AutoSyncHttpClientKind
import com.nuvio.app.features.autosync.autoSyncHttpGet
import com.nuvio.app.features.livetv.model.LiveChannel
import com.nuvio.app.features.livetv.model.LiveTvClock
import com.nuvio.app.features.livetv.player.LiveTvPlayback
import com.nuvio.app.features.livetv.sports.probe.LiveChannelProbeLease
import com.nuvio.app.features.livetv.sports.probe.LiveChannelProbeOwner
import com.nuvio.app.features.livetv.ui.CurrentGuideStationProbeHost
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.sift.core.SiftChannelAnswer
import com.nuvio.sift.core.SiftChannelCheck
import com.nuvio.sift.core.SiftChannelCheckProgress
import com.nuvio.sift.core.SiftChannelHealth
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

/** Finds the channels that don't play, for the guide's "Hide channels that don't play" (see [SiftChannelHealth]). */
internal object ChannelPlayChecks {
    private const val FILE = "channel_checks.txt"
    private const val TIMEOUT_MS = 10_000L
    private const val START_BYTES = 16 * 1024

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _health = MutableStateFlow(SiftChannelHealth.decode(runCatching { LiveTvFiles.readSmall(LiveTvDirs.STATE, FILE) }.getOrNull()))
    val health: StateFlow<SiftChannelHealth> = _health.asStateFlow()
    private val _progress = MutableStateFlow(SiftChannelCheckProgress())
    val progress: StateFlow<SiftChannelCheckProgress> = _progress.asStateFlow()
    private var job: Job? = null
    private var session = 0L

    fun setHidden(hide: Boolean) {
        if (_health.value.hide == hide) return
        _health.update { it.copy(hide = hide) }
        save()
    }

    fun isDead(channel: LiveChannel, health: SiftChannelHealth, nowMs: Long): Boolean = health.dead(id(channel), nowMs)

    /** The ones of [channels] a check would go through: without the ones it knows already. */
    fun unchecked(channels: List<LiveChannel>): List<LiveChannel> {
        val now = LiveTvClock.nowMs()
        return channels.filter { it.drm == null && !AddonChannels.isRef(it.url) && !_health.value.known(id(it), now) }.take(SiftChannelHealth.MAX_CHECK)
    }

    /** Checks [channels] one at a time, and from then on hides the ones that don't play. */
    fun check(channels: List<LiveChannel>) {
        if (job?.isActive == true) return
        val now = LiveTvClock.nowMs()
        val todo = unchecked(channels)
        setHidden(true)
        if (todo.isEmpty()) return
        val good = channels.firstOrNull { _health.value.plays(id(it), now) }
        val host = CurrentGuideStationProbeHost("")
        val owner = LiveChannelProbeOwner.Guide("channel-check", ++session, ProfileRepository.activeProfileId)
        fun allowed() = !host.blocked() && host.currentProfile(owner.profileId)
        _progress.value = SiftChannelCheckProgress(total = todo.size, running = true)
        job = scope.launch {
            try {
                SiftChannelCheck.run(
                    todo, good,
                    ask = { channel ->
                        // Something started to play (or the app was left): the provider's connection is needed there.
                        LiveChannelProbeLease.check(owner, ::allowed) { ask(channel) } ?: throw CancellationException("Playback comes first")
                    },
                    found = { channel, plays -> _health.update { it.with(id(channel), plays, LiveTvClock.nowMs()) } },
                    progress = { _progress.value = it },
                )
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
        val answer = withTimeoutOrNull(TIMEOUT_MS) {
            try {
                val request = LiveTvPlayback.requestFor(channel, probeMimeType = false)
                if (!request.url.startsWith("http", ignoreCase = true)) SiftChannelAnswer.UNSURE else follow(request.url, request.headers)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                SiftChannelAnswer.DEAD
            }
        }
        return answer ?: SiftChannelAnswer.DEAD
    }

    private suspend fun follow(link: String, headers: Map<String, String>): SiftChannelAnswer {
        var url = link
        // The list of qualities, the list of pieces, then a piece of video.
        repeat(3) {
            var next: String? = null
            val answer = autoSyncHttpGet(url, headers, AutoSyncHttpClientKind.SUBTITLE, TIMEOUT_MS) { response ->
                val start = ByteArray(START_BYTES)
                var count = 0
                while (count < start.size) {
                    val read = response.body.read(start, count, start.size - count)
                    if (read < 0) break
                    count += read
                    // A stream has no end; a list is read whole, as far as it fits.
                    if (count > 0 && start[0] != '#'.code.toByte()) break
                }
                // A list that didn't fit ends in half a link.
                val text = start.decodeToString(0, count).let { if (count == start.size) it.substringBeforeLast('\n') else it }
                val verdict = SiftChannelCheck.read(response.status, start, count)
                if (verdict == SiftChannelAnswer.PLAYS && text.startsWith("#EXTM3U")) {
                    next = SiftChannelCheck.nextLink(text, response.finalUrl)
                    if (next == null) SiftChannelAnswer.DEAD else verdict
                } else verdict
            }
            url = next ?: return answer
        }
        return SiftChannelAnswer.PLAYS
    }

    private fun id(channel: LiveChannel) = SiftChannelHealth.idOf(channel.key, channel.url)

    private fun save() {
        scope.launch { withContext(Dispatchers.Default) { runCatching { LiveTvFiles.writeSmall(LiveTvDirs.STATE, FILE, _health.value.encode()) } } }
    }
}
