package com.nuvio.app.features.livetv.multiview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.nuvio.app.features.livetv.model.LiveChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Multiview needs the Windows libmpv surface renderer. */
actual val isMultiviewSupported: Boolean = false

private object NoMultiviewPlayer : MultiviewPlayer {
    override val state: StateFlow<MultiviewTileState> = MutableStateFlow(MultiviewTileState(failed = true))
    override fun play(channel: LiveChannel) = Unit
    override fun setMuted(muted: Boolean) = Unit
    override fun setPaused(paused: Boolean) = Unit
    override fun release() = Unit
}

@Composable
actual fun rememberMultiviewPlayer(
    mayPlayChannel: ((LiveChannel) -> Boolean)?,
    beforePrepare: (suspend (LiveChannel) -> Boolean)?,
): MultiviewPlayer = remember { NoMultiviewPlayer }

@Composable
actual fun PlatformMultiviewSurface(player: MultiviewPlayer, modifier: Modifier) = Unit
