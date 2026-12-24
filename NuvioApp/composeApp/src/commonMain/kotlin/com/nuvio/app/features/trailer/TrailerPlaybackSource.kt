package com.nuvio.app.features.trailer

import com.nuvio.app.features.streams.StreamSubtitle

data class TrailerPlaybackSource(
    val videoUrl: String,
    val audioUrl: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val audioFileExtension: String? = null,
    val audioClient: String? = null,
    val externalSubtitles: List<StreamSubtitle> = emptyList(),
)
