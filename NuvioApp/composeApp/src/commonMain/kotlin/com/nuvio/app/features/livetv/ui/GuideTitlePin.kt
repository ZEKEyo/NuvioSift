package com.nuvio.app.features.livetv.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** A title stops following the edge once this little of its block is left, and slides off with it. */
private val MinPinnedWidth = 64.dp

/**
 * How far a guide block's text moves right so it starts at the edge of the screen instead of off it.
 * [scroll], [x] and [width] are pixels along the time axis; [minVisible] is the room the text keeps.
 */
internal fun pinnedTitleShift(scroll: Int, x: Int, width: Int, minVisible: Int): Int =
    (scroll - x).coerceIn(0, (width - minVisible).coerceAtLeast(0))

/**
 * Keeps the text of a guide block that started earlier readable while the guide scrolls sideways.
 * The block stays where it is; only its text moves. The scroll position is read while laying out
 * (never while composing), and only blocks crossing the edge are laid out again.
 */
@Composable
internal fun Modifier.pinnedToGuideEdge(scroll: ScrollState, x: Dp, width: Dp): Modifier {
    val density = LocalDensity.current
    val shift by remember(scroll, x, width, density) {
        with(density) {
            val left = x.roundToPx()
            val full = width.roundToPx()
            val keep = MinPinnedWidth.roundToPx()
            derivedStateOf { pinnedTitleShift(scroll.value, left, full, keep) }
        }
    }
    return layout { measurable, constraints ->
        val moved = shift.coerceIn(0, constraints.maxWidth)
        val child = measurable.measure(constraints.copy(minWidth = 0, maxWidth = constraints.maxWidth - moved))
        layout(child.width + moved, child.height) { child.placeRelative(moved, 0) }
    }
}
