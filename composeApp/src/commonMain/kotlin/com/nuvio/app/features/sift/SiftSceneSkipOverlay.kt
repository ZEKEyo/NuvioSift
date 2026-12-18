package com.nuvio.app.features.sift

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private data class FlagDraft(
    val startMs: Long,
    val endMs: Long,
    val category: SceneSkipCategory = SceneSkipCategory.NUDITY,
    val note: String = "",
    val replaceId: String? = null,
    val title: String = "Confirm Flagged Scene",
)

/**
 * Nuvio Sift Flagship #3 — Player overlay for Adult Content Scene Skipping:
 * - Dark screen shield + audio mute with live censored dialogue + AI summary
 * - Skip Intro-style pre-scene prompt (`Skip` / `Hide` / `Show`)
 * - Post-skip "What you missed" dialogue + AI summary card with `Rewind`
 * - In-player `Flag Scene` (with confirm dialog on End), `Flag Last 30s`, and `Manual / Scrubber`
 *   flagging with live thumbnail preview + in-player Manage Flagged Scenes editor
 */
@Composable
internal fun SiftSceneSkipOverlay(
    controlsVisible: Boolean,
    isInPip: Boolean,
    onSeekTo: (Long) -> Unit,
    onShowToast: (String) -> Unit,
    censorFn: ((String) -> String)?,
    sourceUrl: String = "",
    sourceHeaders: Map<String, String> = emptyMap(),
    durationMs: Long = 0L,
    modifier: Modifier = Modifier,
) {
    val ui by SiftSceneSkip.state.collectAsStateWithLifecycle()
    val revision by SiftSceneSkip.revision.collectAsStateWithLifecycle()
    val settings by SiftPreferencesRepository.settings.collectAsStateWithLifecycle()
    if (!ui.enabled || isInPip) return

    var activeDraft by remember { mutableStateOf<FlagDraft?>(null) }

    Box(modifier = modifier.fillMaxSize()) {
        // 1. Dark Screen / Hide + Mute Shield (with AI summary + live censored dialogue)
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
                        .padding(horizontal = 28.dp, vertical = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        modifier = Modifier.widthIn(max = 540.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "${hidden.categoryEnum.label} hidden · ${SiftSceneSkip.formatClock(remainMs)} left",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = "Audio muted · ${hidden.sourceEnum.label}",
                            color = Color(0xAAFFFFFF),
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                        )
                        val summary = ui.activeAiSummary
                        if (!summary.isNullOrBlank() || ui.activeAiSummaryPending) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0x22FFFFFF))
                                    .padding(14.dp),
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "Scene summary (AI)",
                                        color = Color(0xFF8BE9FD),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = summary ?: "Summarizing scene dialogue…",
                                        color = if (summary != null) Color.White else Color(0xAAFFFFFF),
                                        fontSize = 14.sp,
                                        lineHeight = 19.sp,
                                    )
                                }
                            }
                        }
                        if (ui.activeMissedDialogue.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0x18FFFFFF))
                                    .padding(12.dp),
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "Dialogue in this scene",
                                        color = Color(0xB3FFFFFF),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    ui.activeMissedDialogue.take(4).forEach { line ->
                                        Text(
                                            text = "• $line",
                                            color = Color(0xE6FFFFFF),
                                            fontSize = 13.sp,
                                            lineHeight = 18.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SceneActionButton(
                                label = "Skip to end",
                                primary = true,
                                onClick = {
                                    SiftSceneSkip.recordManualSkip(hidden, ui.positionMs, settings, censorFn)
                                    onSeekTo(hidden.endMs + 250L)
                                },
                            )
                            SceneActionButton(
                                label = "Show anyway",
                                primary = false,
                                onClick = { SiftSceneSkip.dismissSegment(hidden.id) },
                            )
                        }
                    }
                }
            }
        }

        // 2. Skip-Intro style Pre-Scene Prompt (`Skip` / `Hide` / `Show`)
        val prompt = ui.upcomingPrompt
        AnimatedVisibility(
            visible = prompt != null && hidden == null && activeDraft == null,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = if (controlsVisible) 136.dp else 44.dp),
        ) {
            if (prompt != null) {
                val startsInSec = ((prompt.startMs - ui.positionMs).coerceAtLeast(0L) / 1_000L).toInt()
                val header = if (startsInSec > 0) {
                    "${prompt.categoryEnum.label} in ${startsInSec}s"
                } else {
                    "${prompt.categoryEnum.label} (${prompt.durationSec}s)"
                }
                Column(
                    modifier = Modifier
                        .widthIn(max = 310.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xE614161D))
                        .border(1.dp, Color(0x40FFFFFF), RoundedCornerShape(16.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = header,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "${SiftSceneSkip.formatClock(prompt.startMs)}–${SiftSceneSkip.formatClock(prompt.endMs)} · ${prompt.sourceEnum.label}",
                        color = Color(0xB3FFFFFF),
                        fontSize = 11.sp,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SceneActionButton(
                            label = "Skip",
                            primary = true,
                            onClick = {
                                SiftSceneSkip.recordManualSkip(prompt, ui.positionMs, settings, censorFn)
                                onSeekTo(prompt.endMs + 250L)
                            },
                        )
                        SceneActionButton(
                            label = "Hide",
                            primary = false,
                            onClick = { SiftSceneSkip.hideSegment(prompt.id) },
                        )
                        SceneActionButton(
                            label = "Show",
                            primary = false,
                            onClick = { SiftSceneSkip.dismissSegment(prompt.id) },
                        )
                    }
                }
            }
        }

        // 3. Post-Skip "What You Missed" / AI Summary Card
        val skipped = ui.skippedSummaryCard
        AnimatedVisibility(
            visible = skipped != null && hidden == null && activeDraft == null,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(260)),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 18.dp, top = if (controlsVisible) 70.dp else 22.dp),
        ) {
            if (skipped != null) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 360.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xE614161D))
                        .border(1.dp, Color(0x38FFFFFF), RoundedCornerShape(16.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "Skipped ${skipped.segment.categoryEnum.label} (${SiftSceneSkip.formatClock(skipped.segment.endMs - skipped.segment.startMs)})",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    val summary = skipped.aiSummary
                    if (!summary.isNullOrBlank()) {
                        Text(
                            text = summary,
                            color = Color(0xEB8BE9FD),
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                        )
                    } else if (skipped.missedDialogue.isNotEmpty()) {
                        skipped.missedDialogue.take(3).forEach { line ->
                            Text(
                                text = "• $line",
                                color = Color(0xD9FFFFFF),
                                fontSize = 12.sp,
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
                        SceneActionButton(
                            label = "Rewind & Show",
                            primary = false,
                            onClick = {
                                SiftSceneSkip.dismissSegment(skipped.segment.id)
                                SiftSceneSkip.dismissSummaryCard()
                                onSeekTo(skipped.segment.startMs)
                            },
                        )
                        SceneActionButton(
                            label = "Dismiss",
                            primary = false,
                            onClick = { SiftSceneSkip.dismissSummaryCard() },
                        )
                    }
                }
            }
        }

        // 4. In-Player Flagging Pill (`Flag Scene` / `Last 30s` / `Manual & Manage`)
        val flaggingStart = ui.flaggingStartMs
        AnimatedVisibility(
            visible = (controlsVisible || flaggingStart != null) && hidden == null && activeDraft == null,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = if (controlsVisible) 66.dp else 20.dp, end = 18.dp),
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xCC12141B))
                    .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(14.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (flaggingStart != null) {
                    val elapsed = (ui.positionMs - flaggingStart).coerceAtLeast(0L)
                    SceneActionButton(
                        label = "End Flag (${SiftSceneSkip.formatClock(elapsed)})",
                        primary = true,
                        onClick = {
                            val endMs = ui.positionMs.coerceAtLeast(flaggingStart + 5_000L)
                            activeDraft = FlagDraft(
                                startMs = flaggingStart,
                                endMs = endMs,
                                title = "Confirm Flagged Scene",
                            )
                        },
                    )
                    SceneActionButton(
                        label = "Cancel",
                        primary = false,
                        onClick = { SiftSceneSkip.cancelFlagging() },
                    )
                } else {
                    SceneActionButton(
                        label = "Flag Scene",
                        primary = false,
                        onClick = {
                            SiftSceneSkip.beginFlagging(ui.positionMs)
                            onShowToast("Scene start marked at ${SiftSceneSkip.formatClock(ui.positionMs)} — tap End Flag to confirm")
                        },
                    )
                    SceneActionButton(
                        label = "Last 30s",
                        primary = false,
                        onClick = {
                            val endMs = ui.positionMs.coerceAtLeast(5_000L)
                            val startMs = (endMs - 30_000L).coerceAtLeast(0L)
                            activeDraft = FlagDraft(
                                startMs = startMs,
                                endMs = endMs,
                                title = "Confirm Flag (Last 30s)",
                            )
                        },
                    )
                    val flagCount = remember(revision, ui.segmentCount) { SiftSceneSkip.activeSegmentsSnapshot().size }
                    SceneActionButton(
                        label = if (flagCount > 0) "Manual ($flagCount)" else "Manual",
                        primary = false,
                        onClick = {
                            val startMs = ui.positionMs.coerceAtLeast(0L)
                            val endMs = (startMs + 30_000L).let { if (durationMs > 0L) it.coerceAtMost(durationMs) else it }
                            activeDraft = FlagDraft(
                                startMs = startMs,
                                endMs = endMs,
                                title = "Flag Scene Manually",
                            )
                        },
                    )
                }
            }
        }

        // 5. Confirm / Manual / Thumbnail-Scrubber Flag Scene Modal + In-Player Flag Manager
        val draft = activeDraft
        if (draft != null) {
            FlagSceneEditorOverlay(
                draft = draft,
                durationMs = durationMs,
                sourceUrl = sourceUrl,
                sourceHeaders = sourceHeaders,
                defaultShareToCommunity = settings.sceneSkipCommunity,
                revision = revision,
                onDismiss = {
                    SiftSceneSkip.cancelFlagging()
                    activeDraft = null
                },
                onSave = { startMs, endMs, category, note, share, replaceId ->
                    val saved = SiftSceneSkip.flagRange(
                        startMs = startMs,
                        endMs = endMs,
                        category = category,
                        note = note,
                        shareToCommunity = share,
                        replaceId = replaceId,
                    )
                    activeDraft = null
                    onShowToast("Saved ${saved.categoryEnum.label} (${SiftSceneSkip.formatClock(saved.startMs)}–${SiftSceneSkip.formatClock(saved.endMs)})")
                },
                onEditExisting = { seg ->
                    activeDraft = FlagDraft(
                        startMs = seg.startMs,
                        endMs = seg.endMs,
                        category = seg.categoryEnum,
                        note = seg.note.orEmpty(),
                        replaceId = seg.id,
                        title = "Edit Flagged Scene",
                    )
                },
                onDeleteExisting = { seg ->
                    val key = SiftSceneSkip.currentContentKey()
                    if (key != null && SiftSceneSkip.deleteUserSegment(key, seg.id)) {
                        onShowToast("Deleted flagged scene ${SiftSceneSkip.formatClock(seg.startMs)}–${SiftSceneSkip.formatClock(seg.endMs)}")
                    } else {
                        SiftSceneSkip.dismissSegment(seg.id)
                        onShowToast("Dismissed scene for this playback")
                    }
                },
                onJumpTo = { ms ->
                    activeDraft = null
                    onSeekTo(ms)
                },
            )
        }
    }
}

@Composable
private fun FlagSceneEditorOverlay(
    draft: FlagDraft,
    durationMs: Long,
    sourceUrl: String,
    sourceHeaders: Map<String, String>,
    defaultShareToCommunity: Boolean,
    revision: Int,
    onDismiss: () -> Unit,
    onSave: (startMs: Long, endMs: Long, category: SceneSkipCategory, note: String, share: Boolean, replaceId: String?) -> Unit,
    onEditExisting: (SceneSkipSegment) -> Unit,
    onDeleteExisting: (SceneSkipSegment) -> Unit,
    onJumpTo: (Long) -> Unit,
) {
    var startMs by remember(draft) { mutableStateOf(draft.startMs) }
    var endMs by remember(draft) { mutableStateOf(draft.endMs) }
    var startText by remember(draft) { mutableStateOf(SiftSceneSkip.formatClock(draft.startMs)) }
    var endText by remember(draft) { mutableStateOf(SiftSceneSkip.formatClock(draft.endMs)) }
    var category by remember(draft) { mutableStateOf(draft.category) }
    var note by remember(draft) { mutableStateOf(draft.note) }
    var shareToCommunity by remember(draft) { mutableStateOf(defaultShareToCommunity) }
    var previewPosMs by remember(draft) { mutableStateOf(draft.startMs) }
    var previewBitmap by remember(sourceUrl) { mutableStateOf<ImageBitmap?>(null) }
    var errorText by remember(draft) { mutableStateOf<String?>(null) }

    val previewBucketSec = (previewPosMs / 2_000L) * 2L
    LaunchedEffect(sourceUrl, previewBucketSec) {
        if (sourceUrl.isBlank()) return@LaunchedEffect
        delay(220L)
        val bmp = withContext(Dispatchers.Default) {
            runCatching {
                siftGrabSeekThumbnailJpeg(sourceUrl, sourceHeaders, previewBucketSec * 1_000L)
                    ?.let { siftDecodeImageBitmap(it) }
            }.getOrNull()
        }
        if (bmp != null) previewBitmap = bmp
    }

    val existingSegments = remember(revision, draft) { SiftSceneSkip.activeSegmentsSnapshot() }
    val scrollState = rememberScrollState()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xB805070B))
            .clickable(onClick = onDismiss)
            .padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 480.dp)
                .heightIn(max = 560.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Color(0xF7141720))
                .border(1.dp, Color(0x40FFFFFF), RoundedCornerShape(18.dp))
                .clickable(enabled = false) {}
                .verticalScroll(scrollState)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = draft.title,
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Type timestamps (MM:SS or H:MM:SS) or scrub sliders with thumbnail preview — no need to watch the scene.",
                color = Color(0xB3FFFFFF),
                fontSize = 11.sp,
            )

            // Live thumbnail preview box for Start / End verification
            if (sourceUrl.isNotBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .width(136.dp)
                            .height(76.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF1C202B)),
                        contentAlignment = Alignment.Center,
                    ) {
                        val bmp = previewBitmap
                        if (bmp != null) {
                            Image(
                                bitmap = bmp,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Text(
                                text = SiftSceneSkip.formatClock(previewPosMs),
                                color = Color(0xAAFFFFFF),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Preview @ ${SiftSceneSkip.formatClock(previewPosMs)}",
                            color = Color(0xFF8BE9FD),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SceneActionButton("Preview Start", primary = false) { previewPosMs = startMs }
                            SceneActionButton("Preview End", primary = false) { previewPosMs = endMs }
                        }
                    }
                }
            }

            // Manual timestamp inputs
            val textFieldColors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = Color(0x44FFFFFF),
                focusedLabelColor = Color(0xFF8BE9FD),
                unfocusedLabelColor = Color(0xAAFFFFFF),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = startText,
                    onValueChange = { raw ->
                        startText = raw
                        SiftSceneSkip.parseClockMs(raw)?.let { parsed ->
                            startMs = parsed
                            previewPosMs = parsed
                            errorText = null
                        }
                    },
                    label = { Text("Start (MM:SS)", fontSize = 11.sp) },
                    singleLine = true,
                    colors = textFieldColors,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = endText,
                    onValueChange = { raw ->
                        endText = raw
                        SiftSceneSkip.parseClockMs(raw)?.let { parsed ->
                            endMs = parsed
                            previewPosMs = parsed
                            errorText = null
                        }
                    },
                    label = { Text("End (MM:SS)", fontSize = 11.sp) },
                    singleLine = true,
                    colors = textFieldColors,
                    modifier = Modifier.weight(1f),
                )
            }

            // Quick nudge & thumbnail scrubber sliders when duration is known
            if (durationMs > 10_000L) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Start slider: ${SiftSceneSkip.formatClock(startMs)}", color = Color(0xCCFFFFFF), fontSize = 11.sp)
                    Slider(
                        value = startMs.coerceIn(0L, durationMs).toFloat(),
                        onValueChange = { v ->
                            startMs = v.toLong()
                            startText = SiftSceneSkip.formatClock(startMs)
                            previewPosMs = startMs
                            if (endMs <= startMs + 3_000L) {
                                endMs = (startMs + 15_000L).coerceAtMost(durationMs)
                                endText = SiftSceneSkip.formatClock(endMs)
                            }
                        },
                        valueRange = 0f..durationMs.toFloat(),
                    )
                    Text("End slider: ${SiftSceneSkip.formatClock(endMs)}", color = Color(0xCCFFFFFF), fontSize = 11.sp)
                    Slider(
                        value = endMs.coerceIn(0L, durationMs).toFloat(),
                        onValueChange = { v ->
                            endMs = v.toLong()
                            endText = SiftSceneSkip.formatClock(endMs)
                            previewPosMs = endMs
                        },
                        valueRange = 0f..durationMs.toFloat(),
                    )
                }
            }

            // Category chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SceneSkipCategory.entries.forEach { cat ->
                    SceneActionButton(
                        label = cat.label,
                        primary = category == cat,
                        onClick = { category = cat },
                    )
                }
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Optional note (e.g. bedroom scene)", fontSize = 11.sp) },
                singleLine = true,
                colors = textFieldColors,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Share anonymously to Community Hub",
                    color = Color(0xCCFFFFFF),
                    fontSize = 12.sp,
                )
                Switch(
                    checked = shareToCommunity,
                    onCheckedChange = { shareToCommunity = it },
                )
            }

            errorText?.let { err ->
                Text(text = err, color = Color(0xFFFF6B6B), fontSize = 11.sp)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SceneActionButton(label = "Cancel", primary = false, onClick = onDismiss)
                Spacer(modifier = Modifier.width(8.dp))
                SceneActionButton(
                    label = "Confirm & Save",
                    primary = true,
                    onClick = {
                        val parsedStart = SiftSceneSkip.parseClockMs(startText)
                        val parsedEnd = SiftSceneSkip.parseClockMs(endText)
                        if (parsedStart == null || parsedEnd == null) {
                            errorText = "Use MM:SS or H:MM:SS (e.g. 58:00)"
                        } else if (parsedEnd <= parsedStart + 2_000L) {
                            errorText = "End time must be at least 3 seconds after start time"
                        } else {
                            onSave(parsedStart, parsedEnd, category, note, shareToCommunity, draft.replaceId)
                        }
                    },
                )
            }

            // In-player Flagged Scenes Manager for this title
            if (existingSegments.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Flagged in this title (${existingSegments.size})",
                    color = Color(0xFF8BE9FD),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
                existingSegments.forEach { seg ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0x18FFFFFF))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${SiftSceneSkip.formatClock(seg.startMs)}–${SiftSceneSkip.formatClock(seg.endMs)} · ${seg.categoryEnum.label}",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = seg.sourceEnum.label + (seg.note?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                                color = Color(0x99FFFFFF),
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            SceneActionButton("Go", primary = false) { onJumpTo(seg.startMs) }
                            if (seg.sourceEnum == SceneSkipSource.USER) {
                                SceneActionButton("Edit", primary = false) { onEditExisting(seg) }
                            }
                            SceneActionButton("Del", primary = false) { onDeleteExisting(seg) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SceneActionButton(
    label: String,
    primary: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    val bg = if (primary) MaterialTheme.colorScheme.primary else Color(0x2BFFFFFF)
    val fg = if (primary) MaterialTheme.colorScheme.onPrimary else Color.White
    Box(
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}
