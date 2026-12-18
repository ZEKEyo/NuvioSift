package com.nuvio.tv.ui.screens.player.sift

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.util.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Floating seek-bar preview card for Android TV D-pad scrubbing.
 *
 * Shows the target timestamp and seek delta immediately, while lazily grabbing
 * a scaled sync keyframe from [streamUrl] on [Dispatchers.IO] with a 5-second
 * bucket cache so rapid D-pad holds stay silky smooth.
 */
@Composable
fun SiftTvSeekPreview(
    visible: Boolean,
    streamUrl: String?,
    previewPositionMs: Long?,
    currentPositionMs: Long,
    durationMs: Long,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible && previewPositionMs != null && durationMs > 0L,
        enter = fadeIn(animationSpec = tween(100)),
        exit = fadeOut(animationSpec = tween(120)),
        modifier = modifier,
    ) {
        val targetMs = (previewPositionMs ?: 0L).coerceIn(0L, durationMs)
        val fraction = (targetMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        val bucketSec = (targetMs / 5_000L) * 5L
        var frame by remember(streamUrl) { mutableStateOf<Bitmap?>(null) }

        LaunchedEffect(streamUrl, bucketSec) {
            val url = streamUrl?.trim().orEmpty()
            if (url.isBlank() || url.contains(".m3u8", ignoreCase = true) || url.contains(".mpd", ignoreCase = true)) {
                frame = null
                return@LaunchedEffect
            }
            val cacheKey = "$url@$bucketSec"
            SiftTvSeekFrameCache.get(cacheKey)?.let {
                frame = it
                return@LaunchedEffect
            }
            delay(180L)
            val decoded = withContext(Dispatchers.IO) {
                grabKeyframe(url, targetMs)
            }
            if (decoded != null) {
                SiftTvSeekFrameCache.put(cacheKey, decoded)
                frame = decoded
            }
        }

        val deltaMs = targetMs - currentPositionMs
        val deltaText = formatSeekDelta(deltaMs)

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp),
        ) {
            val cardWidth = 200.dp
            val maxOffsetPx = (constraints.maxWidth - with(androidx.compose.ui.platform.LocalDensity.current) { cardWidth.toPx() }).coerceAtLeast(0f)
            val offsetX = (maxOffsetPx * fraction).roundToInt()

            Column(
                modifier = Modifier
                    .offset { IntOffset(offsetX, 0) }
                    .width(cardWidth)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xEB0E1118))
                    .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(12.dp))
                    .padding(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                val bmp = frame
                if (bmp != null && !bmp.isRecycled) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(104.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black),
                    ) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = formatSeekClock(targetMs),
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (deltaText != null) {
                        Text(
                            text = deltaText,
                            color = Color(0xFF8AB4F8),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

private object SiftTvSeekFrameCache {
    private val cache = LruCache<String, Bitmap>(24)
    fun get(key: String): Bitmap? = synchronized(cache) { cache.get(key) }
    fun put(key: String, bitmap: Bitmap) = synchronized(cache) { cache.put(key, bitmap) }
}

private fun grabKeyframe(url: String, positionMs: Long): Bitmap? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(url, emptyMap())
        val raw = retriever.getFrameAtTime(
            positionMs.coerceAtLeast(0L) * 1_000L,
            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
        ) ?: return null
        val targetW = 240
        val targetH = ((raw.height.toFloat() / raw.width.coerceAtLeast(1)) * targetW)
            .roundToInt()
            .coerceIn(90, 180)
        if (raw.width > targetW) {
            val scaled = Bitmap.createScaledBitmap(raw, targetW, targetH, true)
            if (scaled !== raw) raw.recycle()
            scaled
        } else {
            raw
        }
    } catch (_: Throwable) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}

internal fun formatSeekClock(ms: Long): String {
    val totalSec = (ms / 1_000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

internal fun formatSeekDelta(deltaMs: Long): String? {
    val sec = (deltaMs / 1_000L)
    if (abs(sec) < 1L) return null
    val sign = if (sec > 0L) "+" else "-"
    val a = abs(sec)
    val m = a / 60L
    val s = a % 60L
    return if (m > 0L) "$sign${m}m ${s}s" else "$sign${s}s"
}
