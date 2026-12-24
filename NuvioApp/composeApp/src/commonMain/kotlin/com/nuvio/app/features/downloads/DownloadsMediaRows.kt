package com.nuvio.app.features.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.core.ui.NuvioActionLabel
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioTypeScale
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_resume
import nuvio.composeapp.generated.resources.action_retry
import nuvio.composeapp.generated.resources.compose_action_pause
import nuvio.composeapp.generated.resources.details_actions_menu_label
import nuvio.composeapp.generated.resources.dlp_album_songs
import nuvio.composeapp.generated.resources.dlp_downloading
import nuvio.composeapp.generated.resources.dlp_filter_all
import nuvio.composeapp.generated.resources.dlp_movies
import nuvio.composeapp.generated.resources.dlp_music
import nuvio.composeapp.generated.resources.dlp_paused
import nuvio.composeapp.generated.resources.dlp_remove
import nuvio.composeapp.generated.resources.dlp_storage_used
import nuvio.composeapp.generated.resources.dlp_storage_used_free
import nuvio.composeapp.generated.resources.dlp_this_phone
import nuvio.composeapp.generated.resources.dlp_videos
import nuvio.composeapp.generated.resources.dlp_waiting
import nuvio.composeapp.generated.resources.dlp_waiting_wifi
import nuvio.composeapp.generated.resources.downloads_status_failed
import org.jetbrains.compose.resources.stringResource

/** The Downloads page's filter chips. */
internal enum class DownloadFilter { All, Movies, Videos, Music }

/** "18.4 GB used · 41 GB free", a bar split by kind (Movies & TV, Videos, Music) and its legend. */
@Composable
internal fun StorageBar(movies: Long, videos: Long, music: Long, free: Long?, mediaShown: Boolean) {
    val tokens = MaterialTheme.nuvio
    val used = movies + videos + music
    if (used <= 0L && free == null) return
    val whole = (used + (free ?: 0L)).coerceAtLeast(1L).toFloat()
    val parts = listOf(
        Triple(stringResource(Res.string.dlp_movies), movies, tokens.colors.accent),
        Triple(stringResource(Res.string.dlp_videos), videos, tokens.colors.danger),
        Triple(stringResource(Res.string.dlp_music), music, tokens.colors.warning),
    ).filter { mediaShown || it.second > 0L }
    Column(Modifier.fillMaxWidth().padding(top = NuvioTokens.Space.s4), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(
                text = if (free != null) stringResource(Res.string.dlp_storage_used_free, formatBytes(used), formatBytes(free))
                    else stringResource(Res.string.dlp_storage_used, formatBytes(used)),
                style = MaterialTheme.nuvioTypeScale.bodySm,
                color = tokens.colors.textSecondary,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stringResource(Res.string.dlp_this_phone),
                style = MaterialTheme.nuvioTypeScale.bodySm,
                color = tokens.colors.textMuted,
            )
        }
        Row(
            Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))
                .background(tokens.colors.borderDefault),
        ) {
            parts.forEach { (_, bytes, color) ->
                val share = bytes / whole
                if (share > 0f) Box(Modifier.fillMaxHeight().weight(share).background(color))
            }
            val rest = 1f - parts.sumOf { (it.second / whole).toDouble() }.toFloat()
            if (rest > 0.001f) Spacer(Modifier.weight(rest))
        }
        if (parts.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            parts.forEach { (name, bytes, color) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                    Text(
                        text = "$name ${formatBytes(bytes)}",
                        style = MaterialTheme.nuvioTypeScale.bodySm,
                        color = tokens.colors.textSecondary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** All · Movies & TV · 9 · Videos · 6 · Music · 214 (a kind with nothing downloaded has no chip). */
@Composable
internal fun DownloadFilterChips(
    selected: DownloadFilter,
    movies: Int,
    videos: Int?,
    music: Int?,
    onSelect: (DownloadFilter) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = NuvioTokens.Space.s4),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Chip(stringResource(Res.string.dlp_filter_all), selected == DownloadFilter.All, { onSelect(DownloadFilter.All) })
        Chip(stringResource(Res.string.dlp_movies) + " · " + movies, selected == DownloadFilter.Movies, { onSelect(DownloadFilter.Movies) })
        if (videos != null) Chip(stringResource(Res.string.dlp_videos) + " · " + videos, selected == DownloadFilter.Videos,
            { onSelect(DownloadFilter.Videos) })
        if (music != null) Chip(stringResource(Res.string.dlp_music) + " · " + music, selected == DownloadFilter.Music,
            { onSelect(DownloadFilter.Music) })
    }
}

/** The card at the top: "Downloading · 3", Pause all / Resume all, then every download still going. */
@Composable
internal fun ActiveDownloadsCard(
    count: Int,
    actionText: String?,
    onAction: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Column(
        Modifier.fillMaxWidth().padding(top = NuvioTokens.Space.s8).clip(RoundedCornerShape(14.dp))
            .background(tokens.colors.surfaceCard).padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(Res.string.dlp_downloading, count),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = tokens.colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
            if (actionText != null) NuvioActionLabel(text = actionText, onClick = onAction)
        }
        content()
    }
}

/** A NuTube video or song still downloading: picture, name, what's happening, a thin bar, and pause / go on. */
@Composable
internal fun ActiveMediaRow(item: MediaDownload, onToggle: () -> Unit, onRemove: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        MediaArt(item, height = 44)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(item.title, style = MaterialTheme.typography.titleSmall, color = tokens.colors.textPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            val status = when (item.state) {
                MediaDownloadState.Waiting -> stringResource(Res.string.dlp_waiting)
                MediaDownloadState.WaitingForWifi -> stringResource(Res.string.dlp_waiting_wifi)
                MediaDownloadState.Paused -> stringResource(Res.string.dlp_paused)
                MediaDownloadState.Failed -> stringResource(Res.string.downloads_status_failed)
                MediaDownloadState.Downloading -> if (item.total > 0L) "${(item.progress * 100).toInt()}%" else null
                MediaDownloadState.Done -> null
            }
            Text(
                text = listOfNotNull(item.detail.takeIf { it.isNotBlank() }, status).joinToString(DownloadTextSeparator),
                style = MaterialTheme.nuvioTypeScale.bodySm,
                color = if (item.state == MediaDownloadState.Failed) tokens.colors.danger else tokens.colors.textSecondary,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (item.state == MediaDownloadState.Downloading) {
                if (item.total > 0L) LinearProgressIndicator(
                    progress = { item.progress },
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = tokens.colors.accent,
                    trackColor = tokens.colors.borderDefault,
                ) else LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = tokens.colors.accent,
                    trackColor = tokens.colors.borderDefault,
                )
            }
        }
        if (item.state == MediaDownloadState.Failed || item.state == MediaDownloadState.Paused) {
            IconButton(onClick = onRemove) {
                Icon(Icons.Rounded.Close, stringResource(Res.string.dlp_remove), tint = tokens.colors.textMuted)
            }
        }
        IconButton(onClick = onToggle) {
            when (item.state) {
                MediaDownloadState.Failed -> Icon(Icons.Rounded.Refresh, stringResource(Res.string.action_retry), tint = tokens.colors.danger)
                MediaDownloadState.Paused -> Icon(Icons.Rounded.PlayArrow, stringResource(Res.string.action_resume), tint = tokens.colors.textPrimary)
                else -> Icon(Icons.Rounded.Pause, stringResource(Res.string.compose_action_pause), tint = tokens.colors.textPrimary)
            }
        }
    }
}

/** A downloaded NuTube video: wide picture, title, "channel · 1080p · 612 MB", ⋯. */
@Composable
internal fun DownloadedVideoRow(item: MediaDownload, onPlay: () -> Unit, onOpenActions: () -> Unit) {
    DownloadRow(
        artwork = { DownloadThumbnail(imageUrl = item.artwork) },
        title = item.title,
        subtitle = listOfNotNull(item.detail.takeIf { it.isNotBlank() }, formatBytes(item.bytes).takeIf { item.bytes > 0 })
            .joinToString(DownloadTextSeparator),
        onClick = onPlay,
        onLongClick = onOpenActions,
        trailing = {
            IconButton(onClick = onOpenActions) {
                Icon(Icons.Rounded.MoreVert, stringResource(Res.string.details_actions_menu_label),
                    tint = MaterialTheme.nuvio.colors.textSecondary)
            }
        },
    )
}

/** Music filter: one row per album of downloaded songs (cover, album, artist · songs · size). */
@Composable
internal fun DownloadedAlbumRow(songs: List<MediaDownload>, onOpen: () -> Unit) {
    val first = songs.first()
    DownloadRow(
        artwork = { Cover(first.artwork, 56) },
        title = first.albumTitle?.takeIf { it.isNotBlank() } ?: first.title,
        subtitle = listOfNotNull(
            first.artist?.takeIf { it.isNotBlank() },
            stringResource(Res.string.dlp_album_songs, songs.size),
            formatBytes(songs.sumOf { it.bytes }),
        ).joinToString(DownloadTextSeparator),
        onClick = onOpen,
        onLongClick = null,
    )
}

/** All: the downloaded albums' covers in one row; a tap opens Music › Local. */
@Composable
internal fun AlbumCoverRow(albums: List<List<MediaDownload>>, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        albums.take(30).forEach { songs ->
            Box(Modifier.clickable(onClick = onOpen)) { Cover(songs.first().artwork, 76) }
        }
    }
}

@Composable
private fun MediaArt(item: MediaDownload, height: Int) {
    if (item.kind == MediaDownloadKind.Song) Cover(item.artwork, height)
    else Box(Modifier.width((height * 16 / 9).dp).height(height.dp).clip(RoundedCornerShape(6.dp))
        .background(MaterialTheme.nuvio.colors.borderDefault)) {
        if (item.artwork != null) AsyncImage(item.artwork, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
private fun Cover(url: String?, size: Int) {
    val tokens = MaterialTheme.nuvio
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape(8.dp)).background(tokens.colors.borderDefault),
        contentAlignment = Alignment.Center,
    ) {
        if (url == null) Icon(Icons.Rounded.MusicNote, null, tint = tokens.colors.textMuted)
        else AsyncImage(url, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
    }
}
