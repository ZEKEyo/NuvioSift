/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.livetv.media

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.StreamKey
import androidx.media3.common.util.Util
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import androidx.media3.exoplayer.upstream.ParsingLoadable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Keep the selection with this transfer only. Never persist a temporary playback URL. */
class VideoDownloadQuality internal constructor(val height: Int?, internal val item: MediaItem)

suspend fun downloadQualities(context: Context, source: String): List<VideoDownloadQuality> =
    withContext(Dispatchers.IO) {
        val uri = Uri.parse(source)
        if (Util.inferContentType(uri) != C.CONTENT_TYPE_HLS) {
            return@withContext listOf(VideoDownloadQuality(null, MediaItem.fromUri(uri)))
        }
        val original = VideoDownloadQuality(null,
            MediaItem.Builder().setUri(uri).setMimeType(MimeTypes.APPLICATION_M3U8).build())
        val master = ParsingLoadable.load(
            DefaultDataSource.Factory(context).createDataSource(), HlsPlaylistParser(), uri, C.DATA_TYPE_MANIFEST,
        ) as? HlsMultivariantPlaylist ?: return@withContext listOf(original)
        master.downloadQualities(uri).ifEmpty { listOf(original) }
    }

/** Keep the master and matching audio group. A bare variant URL can be video-only. */
internal fun HlsMultivariantPlaylist.downloadQualities(uri: Uri): List<VideoDownloadQuality> =
    variants.withIndex()
        .filter { it.value.format.height > 0 && it.value.format.roleFlags and C.ROLE_FLAG_TRICK_PLAY == 0 }
        .sortedWith(compareByDescending<IndexedValue<HlsMultivariantPlaylist.Variant>> { it.value.format.height }
            .thenByDescending { it.value.format.bitrate })
        .distinctBy { it.value.format.height }
        .map { (index, variant) ->
            val keys = buildList {
                add(StreamKey(HlsMultivariantPlaylist.GROUP_INDEX_VARIANT, index))
                audios.forEachIndexed { audioIndex, audio ->
                    if (audio.groupId == variant.audioGroupId) {
                        add(StreamKey(HlsMultivariantPlaylist.GROUP_INDEX_AUDIO, audioIndex))
                    }
                }
            }
            VideoDownloadQuality(variant.format.height,
                MediaItem.Builder().setUri(uri).setMimeType(MimeTypes.APPLICATION_M3U8).setStreamKeys(keys).build())
        }
