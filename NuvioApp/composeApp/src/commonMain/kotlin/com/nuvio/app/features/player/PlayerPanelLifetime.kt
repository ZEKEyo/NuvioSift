package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

private const val PANEL_EXIT_MS = 600L

/**
 * Composes a player panel only while it is open or animating out. The panels sort and filter long
 * lists (1,400+ subtitles, hundreds of sources) before they check whether they are visible, and did
 * so on the main thread each time an add-on answered, even if the panel was never opened.
 */
@Composable
internal fun ComposeWhileShown(visible: Boolean, content: @Composable (visible: Boolean) -> Unit) {
    var active by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (visible) {
            active = true
        } else if (active) {
            delay(PANEL_EXIT_MS)
            active = false
        }
    }
    if (!active) return
    // The first pass is hidden so the panel's own enter animation still plays.
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    content(visible && entered)
}
