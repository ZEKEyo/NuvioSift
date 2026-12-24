package com.nuvio.app.features.livetv.multiview

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.nuvio.app.features.livetv.model.LiveChannel
import com.nuvio.app.features.livetv.player.LivePlayRequest
import com.nuvio.app.features.livetv.player.LiveTvPlayback
import com.nuvio.app.features.livetv.ui.LiveTvViewState
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.trailer.desktop.NativeMpvSurfacePlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

actual val isMultiviewSupported: Boolean = true

@Composable
actual fun rememberMultiviewPlayer(
    mayPlayChannel: ((LiveChannel) -> Boolean)?,
    beforePrepare: (suspend (LiveChannel) -> Boolean)?,
): MultiviewPlayer {
    fun profile() = ProfileRepository.state.value.activeProfile?.profileIndex ?: ProfileRepository.activeProfileId
    val owner = remember { profile() }
    val allowed = rememberUpdatedState(mayPlayChannel)
    val prepare = rememberUpdatedState(beforePrepare)
    val player = remember(beforePrepare != null) {
        WindowsMultiviewPlayer(
            allowed = { channel ->
                owner == profile() && (allowed.value?.invoke(channel)
                    ?: LiveTvViewState.list.value.visible.any { it.key == channel.key })
            },
            prepare = { channel -> prepare.value?.invoke(channel) ?: (beforePrepare == null) },
        )
    }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    LaunchedEffect(player, lifecycle) { player.setStarted(lifecycle.isAtLeast(Lifecycle.State.STARTED)) }
    DisposableEffect(player) { onDispose { player.release() } }
    return player
}

@Composable
actual fun PlatformMultiviewSurface(player: MultiviewPlayer, modifier: Modifier) {
    val pane = player as? WindowsMultiviewPlayer ?: return
    DisposableEffect(pane) { onDispose { pane.resize(IntSize.Zero) } }
    Canvas(modifier.onSizeChanged(pane::resize)) {
        val renderer = pane.surface ?: return@Canvas
        renderer.frameTick.intValue
        val frame = renderer.currentFrame ?: return@Canvas
        drawImage(frame, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
    }
}

/** A single visible pane. All state transitions happen on the UI thread, decoding on libmpv's worker. */
internal class WindowsMultiviewPlayer(
    private val allowed: (LiveChannel) -> Boolean,
    private val prepare: suspend (LiveChannel) -> Boolean,
    private val resolve: suspend (LiveChannel) -> LivePlayRequest = { LiveTvPlayback.requestFor(it, probeMimeType = false) },
) : MultiviewPlayer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val status = MutableStateFlow(MultiviewTileState())
    override val state: StateFlow<MultiviewTileState> = status

    var surface by mutableStateOf<NativeMpvSurfacePlayer?>(null)
        private set
    private var closing: NativeMpvSurfacePlayer? = null
    private var channel: LiveChannel? = null
    private var size = IntSize.Zero
    private var started = false
    private var paused = false
    private var muted = true
    private var released = false
    private var generation = 0L
    private var opening: Job? = null

    fun resize(value: IntSize) {
        size = value
        if (!visible()) stop() else {
            surface?.setSize(value.width, value.height)
            start()
        }
    }

    fun setStarted(value: Boolean) {
        if (started == value) return
        started = value
        if (started) start() else stop()
    }

    override fun play(channel: LiveChannel) {
        if (released) return
        stop()
        this.channel = channel
        paused = false
        start()
    }

    override fun setMuted(muted: Boolean) {
        this.muted = muted
        surface?.setMuted(muted)
    }

    override fun setPaused(paused: Boolean) {
        if (this.paused == paused) return
        this.paused = paused
        if (paused) stop() else start()
    }

    private fun visible() = !released && started && !paused && size.width >= 16 && size.height >= 16

    private fun start() {
        val selected = channel ?: return
        if (!visible() || surface != null || opening?.isActive == true || status.value.failed) return
        if (!allowed(selected)) return
        // Portal logins need the main player's per-host media policy. They must never be
        // forwarded as unrestricted headers on the independent pane connections.
        if (selected.drm != null || selected.stalker != null) {
            fail("This channel needs the main player.")
            return
        }
        val token = ++generation
        status.value = MultiviewTileState(isLoading = true)
        opening = scope.launch {
            try {
                closing?.awaitClosed()
                closing = null
                if (!prepare(selected) || !allowed(selected)) {
                    if (token == generation) status.value = MultiviewTileState()
                    return@launch
                }
                ensureActive()
                val request = resolve(selected)
                ensureActive()
                if (token != generation || !allowed(selected)) {
                    if (token == generation) status.value = MultiviewTileState()
                    return@launch
                }
                if (request.mediaPolicy != null ||
                    !(request.url.startsWith("https://", true) || request.url.startsWith("http://", true))
                ) {
                    fail("This channel needs the main player.")
                    return@launch
                }
                val failed: () -> Unit = { if (token == generation) fail() }
                surface = NativeMpvSurfacePlayer(
                    videoUrl = request.url,
                    audioUrl = null,
                    startPositionMillis = 0L,
                    playWhenReady = true,
                    initialMuted = muted,
                    fillFrame = false,
                    scope = scope,
                    onReady = {
                        if (token == generation) {
                            status.value = MultiviewTileState(isPlaying = true, hasRenderedVideoFrame = true)
                        }
                    },
                    onEnded = failed,
                    onError = failed,
                    liveHeaders = request.headers,
                ).also { it.setSize(size.width, size.height) }
                while (generation == token) {
                    delay(500L)
                    if (!allowed(selected)) {
                        stop()
                        break
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (token == generation) fail()
            }
        }
    }

    private fun fail(message: String = "This channel could not be played.") {
        stop()
        status.value = MultiviewTileState(failed = true, error = message)
    }

    private fun stop() {
        generation++
        opening?.cancel()
        opening = null
        surface?.let {
            it.setMuted(true)
            it.dispose()
            closing = it
        }
        surface = null
        status.value = MultiviewTileState()
    }

    override fun release() {
        if (released) return
        released = true
        stop()
        channel = null
        scope.cancel()
    }

    override suspend fun releaseAndJoin() {
        release()
        closing?.awaitClosed()
        closing = null
    }
}
