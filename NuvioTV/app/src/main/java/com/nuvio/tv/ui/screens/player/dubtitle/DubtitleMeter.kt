package com.nuvio.tv.ui.screens.player.dubtitle

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import kotlinx.coroutines.delay

/**
 * Nuvio Sift: a small, quiet chip in the corner of the player while the dubtitle search runs
 * ("Finding dubtitle… 40%" with a thin bar), then its result for a few seconds, then nothing.
 */
@Composable
internal fun DubtitleMeter(hidden: Boolean, modifier: Modifier = Modifier) {
    val meter by DubtitleStatus.meter.collectAsState()
    val autoDubActive by AutoDubtitle.isActiveFlow.collectAsState()
    var expired by remember { mutableStateOf(false) }
    LaunchedEffect(meter?.done, meter?.text, autoDubActive) {
        expired = false
        if (autoDubActive) {
            expired = true
        } else if (meter?.done == true) {
            delay(RESULT_SHOWN_MS)
            expired = true
        } else if (meter != null) {
            delay(25_000L)
            expired = true
        }
    }
    val current = meter
    val fraction by animateFloatAsState(current?.fraction ?: 0f, tween(600), label = "dubtitleMeter")
    AnimatedVisibility(
        visible = current != null && !expired && !hidden && !autoDubActive,
        enter = fadeIn(tween(300)),
        exit = fadeOut(tween(600)),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .background(Color(0x99000000), RoundedCornerShape(12.dp))
                .padding(horizontal = 10.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (current?.done != true) {
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(3.dp)
                        .background(Color(0x40FFFFFF), RoundedCornerShape(2.dp))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(fraction.coerceIn(0.03f, 1f))
                            .background(Color(0xCC5BE38A), RoundedCornerShape(2.dp))
                    )
                }
            }
            Text(
                text = current?.text.orEmpty(),
                fontSize = 12.sp,
                color = Color(0xD9FFFFFF)
            )
        }
    }
}

private const val RESULT_SHOWN_MS = 6_000L
