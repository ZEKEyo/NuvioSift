@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.player.sift

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Text
import com.nuvio.tv.core.sift.SiftSceneSkip
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * Nuvio Sift Flagship #3 — Android TV D-pad focusable overlay for Adult Content Scene Skipping.
 */
@Composable
internal fun SiftSceneSkipOverlay(
    controlsVisible: Boolean,
    shareCommunity: Boolean,
    onSeekTo: (Long) -> Unit,
    censorFn: ((String) -> String)?,
    modifier: Modifier = Modifier,
) {
    val ui by SiftSceneSkip.state.collectAsState()
    if (!ui.enabled) return
    val context = LocalContext.current

    Box(modifier = modifier.fillMaxSize()) {
        // 1. Dark Screen / Hide + Mute Shield
        val hidden = ui.hiddenScene
        AnimatedVisibility(
            visible = hidden != null,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(260)),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (hidden != null) {
                val remainMs = (hidden.endMs - ui.positionMs).coerceAtLeast(0L)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFA090B10))
                        .padding(horizontal = 48.dp, vertical = 32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        modifier = Modifier.widthIn(max = 640.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text(
                            text = "${hidden.categoryEnum.label} hidden · ${SiftSceneSkip.formatClock(remainMs)} left",
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = "Audio muted · ${hidden.sourceEnum.label}",
                            color = Color(0xAAFFFFFF),
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                        )
                        if (ui.activeMissedDialogue.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0x18FFFFFF))
                                    .padding(16.dp),
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = "Dialogue in this scene",
                                        color = Color(0xB8FFFFFF),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    ui.activeMissedDialogue.take(6).forEach { line ->
                                        Text(
                                            text = "• $line",
                                            color = Color(0xEBFFFFFF),
                                            fontSize = 15.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            TvSceneActionButton(
                                label = "Skip to End",
                                primary = true,
                                onClick = {
                                    SiftSceneSkip.recordManualSkip(hidden, censorFn)
                                    onSeekTo(hidden.endMs + 250L)
                                },
                            )
                            TvSceneActionButton(
                                label = "Show Video",
                                primary = false,
                                onClick = { SiftSceneSkip.dismissSegment(hidden.id) },
                            )
                        }
                    }
                }
            }
        }

        // 2. Skip Intro-Style Prompt
        val prompt = ui.upcomingPrompt
        AnimatedVisibility(
            visible = prompt != null && hidden == null,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(220)),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 36.dp, bottom = if (controlsVisible) 130.dp else 56.dp),
        ) {
            if (prompt != null) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 360.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xE614161D))
                        .border(1.dp, Color(0x40FFFFFF), RoundedCornerShape(16.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Upcoming: ${prompt.categoryEnum.label} · ${SiftSceneSkip.formatClock(prompt.endMs - prompt.startMs)}",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = prompt.note?.takeIf { it.isNotBlank() } ?: prompt.sourceEnum.label,
                        color = Color(0xB3FFFFFF),
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TvSceneActionButton(
                            label = "Skip",
                            primary = true,
                            onClick = {
                                SiftSceneSkip.recordManualSkip(prompt, censorFn)
                                onSeekTo(prompt.endMs + 250L)
                            },
                        )
                        TvSceneActionButton(
                            label = "Hide",
                            primary = false,
                            onClick = { SiftSceneSkip.hideSegment(prompt.id) },
                        )
                        TvSceneActionButton(
                            label = "Show",
                            primary = false,
                            onClick = { SiftSceneSkip.dismissSegment(prompt.id) },
                        )
                    }
                }
            }
        }

        // 3. Post-Skip Missed Dialogue Summary Card
        val skipped = ui.skippedSummaryCard
        AnimatedVisibility(
            visible = skipped != null && hidden == null,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(260)),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 32.dp, top = if (controlsVisible) 88.dp else 28.dp),
        ) {
            if (skipped != null) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 400.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xE614161D))
                        .border(1.dp, Color(0x38FFFFFF), RoundedCornerShape(16.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Skipped ${skipped.segment.categoryEnum.label} (${SiftSceneSkip.formatClock(skipped.segment.endMs - skipped.segment.startMs)})",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (skipped.missedDialogue.isNotEmpty()) {
                        skipped.missedDialogue.take(3).forEach { line ->
                            Text(
                                text = "• $line",
                                color = Color(0xD9FFFFFF),
                                fontSize = 13.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        Text(
                            text = "No spoken dialogue in skipped stretch.",
                            color = Color(0xA6FFFFFF),
                            fontSize = 12.sp,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TvSceneActionButton(
                            label = "Rewind & Show",
                            primary = false,
                            onClick = {
                                SiftSceneSkip.dismissSegment(skipped.segment.id)
                                SiftSceneSkip.dismissSummaryCard()
                                onSeekTo(skipped.segment.startMs)
                            },
                        )
                        TvSceneActionButton(
                            label = "Dismiss",
                            primary = false,
                            onClick = { SiftSceneSkip.dismissSummaryCard() },
                        )
                    }
                }
            }
        }

        // 4. In-Player Flag Scene Pill (shown when controls are visible OR while flagging)
        val flaggingStart = ui.flaggingStartMs
        AnimatedVisibility(
            visible = (controlsVisible || flaggingStart != null) && hidden == null,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = if (controlsVisible) 82.dp else 28.dp, end = 32.dp),
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xCC12141B))
                    .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(14.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (flaggingStart != null) {
                    val elapsed = (ui.positionMs - flaggingStart).coerceAtLeast(0L)
                    TvSceneActionButton(
                        label = "End Flag (${SiftSceneSkip.formatClock(elapsed)})",
                        primary = true,
                        onClick = {
                            val saved = SiftSceneSkip.finishFlagging(context, ui.positionMs, shareToCommunity = shareCommunity)
                            if (saved != null) {
                                Toast.makeText(
                                    context,
                                    "Scene flagged (${SiftSceneSkip.formatClock(saved.startMs)}–${SiftSceneSkip.formatClock(saved.endMs)})",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                    )
                    TvSceneActionButton(
                        label = "Cancel",
                        primary = false,
                        onClick = { SiftSceneSkip.cancelFlagging() },
                    )
                } else {
                    TvSceneActionButton(
                        label = "Flag Scene",
                        primary = false,
                        onClick = {
                            SiftSceneSkip.beginFlagging(ui.positionMs)
                            Toast.makeText(context, "Flagging scene start — press End Flag when finished", Toast.LENGTH_SHORT).show()
                        },
                    )
                    TvSceneActionButton(
                        label = "Flag Last 30s",
                        primary = false,
                        onClick = {
                            val saved = SiftSceneSkip.flagLast30Seconds(context, ui.positionMs, shareToCommunity = shareCommunity)
                            Toast.makeText(
                                context,
                                "Flagged ${SiftSceneSkip.formatClock(saved.startMs)}–${SiftSceneSkip.formatClock(saved.endMs)}",
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun TvSceneActionButton(
    label: String,
    primary: Boolean,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val bg = if (primary) NuvioTheme.colors.Secondary.copy(alpha = 0.85f) else Color(0x2BFFFFFF)
    val fg = when {
        focused -> NuvioTheme.colors.OnSecondary
        primary -> NuvioTheme.colors.OnSecondary
        else -> Color.White
    }
    Card(
        onClick = onClick,
        modifier = Modifier.onFocusChanged { focused = it.isFocused },
        colors = CardDefaults.colors(
            containerColor = bg,
            focusedContainerColor = NuvioTheme.colors.Secondary,
        ),
        border = CardDefaults.border(
            border = Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)), shape = shape),
            focusedBorder = Border(NuvioTheme.focusRing.border(2.dp), shape = shape),
        ),
        shape = CardDefaults.shape(shape),
        scale = CardDefaults.scale(focusedScale = 1.05f),
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}
