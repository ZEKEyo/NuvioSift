package com.nuvio.app.features.player.thumbs

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.livetv_thumbs_msg_4k_off
import nuvio.composeapp.generated.resources.livetv_thumbs_msg_catchup_direct
import nuvio.composeapp.generated.resources.livetv_thumbs_msg_dash
import nuvio.composeapp.generated.resources.livetv_thumbs_msg_format
import nuvio.composeapp.generated.resources.livetv_thumbs_msg_link_kind
import nuvio.composeapp.generated.resources.livetv_thumbs_msg_low_memory
import nuvio.composeapp.generated.resources.livetv_thumbs_msg_making
import nuvio.composeapp.generated.resources.livetv_thumbs_msg_no_pictures
import nuvio.composeapp.generated.resources.livetv_thumbs_msg_open_failed
import nuvio.composeapp.generated.resources.livetv_thumbs_msg_protected
import nuvio.composeapp.generated.resources.livetv_thumbs_msg_stopped
import nuvio.composeapp.generated.resources.livetv_thumbs_msg_torrent
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

private val PreviewShape = RoundedCornerShape(10.dp)
private val PreviewBack = Color(0xF20E1218)

/**
 * The seek thumbnail above the seek bar while you drag it: the picture (or why there's none) and
 * the time. Takes no room, so nothing on screen moves. Shows nothing while seek thumbnails are off.
 */
@Composable
internal fun SeekThumbAbove(
    positionMs: Long,
    fraction: Float,
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!SeekThumbsPlatform.supported) return
    val settings by SeekThumbsPlatform.settings.collectAsState()
    if (!settings.enabled || !visible) return
    val version by SeekThumbsPlatform.version.collectAsState()
    val message by SeekThumbsPlatform.message.collectAsState()
    LaunchedEffect(positionMs) { SeekThumbsPlatform.want(positionMs) }
    val picture = remember(positionMs, version) { SeekThumbsPlatform.frame(positionMs) }
    if (picture == null && message == null) return
    Layout(
        content = {
            Column(
                Modifier.clip(PreviewShape).background(PreviewBack)
                    .border(1.dp, Color.White.copy(alpha = 0.14f), PreviewShape)
                    .padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Box(
                    Modifier.size(width = 160.dp, height = 90.dp).clip(RoundedCornerShape(7.dp))
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (picture != null) {
                        Image(
                            bitmap = picture,
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Text(
                            seekThumbMessageText(message.orEmpty()),
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = 11.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 10.dp)
                        )
                    }
                }
                Text(
                    seekThumbTime(positionMs),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().height(18.dp)
                )
            }
        },
        modifier = modifier.fillMaxWidth().height(0.dp)
    ) { measurables, constraints ->
        val p = measurables.first().measure(Constraints())
        val width = constraints.maxWidth
        layout(width, 0) {
            val x = (width * fraction.coerceIn(0f, 1f) - p.width / 2f).roundToInt()
                .coerceIn(0, (width - p.width).coerceAtLeast(0))
            p.place(x, -p.height - 10.dp.roundToPx())
        }
    }
}

/**
 * What the preview spot says, in the user's language. The thumbnail maker stores the English
 * words (and replays them from its per-video cache), so they are mapped to resources here at
 * display time — the same pattern the TV app uses. Anything unrecognised (for example a raw
 * error from the frame reader) is shown as-is.
 */
@Composable
internal fun seekThumbMessageText(message: String): String = when (message) {
    SeekThumbMessages.MAKING -> stringResource(Res.string.livetv_thumbs_msg_making)
    SeekThumbMessages.LOW_MEMORY -> stringResource(Res.string.livetv_thumbs_msg_low_memory)
    SeekThumbMessages.FOUR_K_OFF -> stringResource(Res.string.livetv_thumbs_msg_4k_off)
    SeekThumbMessages.TORRENT -> stringResource(Res.string.livetv_thumbs_msg_torrent)
    SeekThumbMessages.DASH -> stringResource(Res.string.livetv_thumbs_msg_dash)
    SeekThumbMessages.CATCHUP_DIRECT -> stringResource(Res.string.livetv_thumbs_msg_catchup_direct)
    SeekThumbMessages.PROTECTED -> stringResource(Res.string.livetv_thumbs_msg_protected)
    "No thumbnails for this kind of link" -> stringResource(Res.string.livetv_thumbs_msg_link_kind)
    "Thumbnails stopped working for this video" -> stringResource(Res.string.livetv_thumbs_msg_stopped)
    "The server didn't send thumbnail pictures" -> stringResource(Res.string.livetv_thumbs_msg_no_pictures)
    "This video's format can't make thumbnails on this device" -> stringResource(Res.string.livetv_thumbs_msg_format)
    "This video couldn't be opened for thumbnails" -> stringResource(Res.string.livetv_thumbs_msg_open_failed)
    else -> message
}

/** "1:02:03" / "12:04". */
internal fun seekThumbTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    fun two(n: Long) = n.toString().padStart(2, '0')
    return if (h > 0) "$h:${two(m)}:${two(sec)}" else "$m:${two(sec)}"
}
