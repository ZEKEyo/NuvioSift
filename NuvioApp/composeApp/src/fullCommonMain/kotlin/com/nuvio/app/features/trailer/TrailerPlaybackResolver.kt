package com.nuvio.app.features.trailer

import kotlinx.coroutines.sync.Mutex
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

actual object TrailerPlaybackResolver {
    private val extractor by lazy { InAppYouTubeExtractor() }
    private val cacheMutex = Mutex()
    private var playbackCache = emptyMap<String, CachedPlaybackSource>()

    actual suspend fun resolveFromYouTubeUrl(
        youtubeUrl: String,
        maxAudioBitrateKbps: Int?,
        preferredVideoHeight: Int?,
        preferredVideoCodec: String?,
    ): TrailerPlaybackSource? {
        if (youtubeUrl.isBlank()) return null
        val cacheKey = "$youtubeUrl|$maxAudioBitrateKbps|$preferredVideoHeight|$preferredVideoCodec"
        cacheMutex.lock()
        try {
            playbackCache = playbackCache.filterValues { entry ->
                entry.cachedAt.elapsedNow() < PlaybackCacheTtl
            }
            playbackCache[cacheKey]?.let { cached ->
                TrailerExtractionPlatform.diagnostic(
                    "cache hit ageMs=${cached.cachedAt.elapsedNow().inWholeMilliseconds}",
                )
                return cached.source
            }
        } finally {
            cacheMutex.unlock()
        }

        val source = extractor.extractPlaybackSource(
            youtubeUrl,
            maxAudioBitrateKbps,
            preferredVideoHeight,
            preferredVideoCodec,
        )
        if (source != null) {
            cacheMutex.lock()
            try {
                playbackCache = playbackCache + (
                    cacheKey to CachedPlaybackSource(
                        source = source,
                        cachedAt = TimeSource.Monotonic.markNow(),
                    )
                )
            } finally {
                cacheMutex.unlock()
            }
        }
        return source
    }

    actual suspend fun resolveSingleUrlFromYouTubeUrl(youtubeUrl: String): String? {
        if (youtubeUrl.isBlank()) return null
        return extractor.extractSingleUrl(youtubeUrl)
    }

    actual suspend fun resolveProgressiveMp4FromYouTubeUrl(youtubeUrl: String): String? {
        if (youtubeUrl.isBlank()) return null
        return extractor.extractProgressiveMp4Url(youtubeUrl)
    }

    actual suspend fun resolveProgressiveMp4OptionsFromYouTubeUrl(
        youtubeUrl: String,
    ): List<TrailerProgressiveDownloadOption> {
        if (youtubeUrl.isBlank()) return emptyList()
        return extractor.extractProgressiveMp4Options(youtubeUrl)
    }

    actual suspend fun resolveAudioDownloadOptionFromYouTubeUrl(
        youtubeUrl: String,
        excludedClients: Set<String>,
        maxAudioBitrateKbps: Int?,
    ): TrailerAudioDownloadOption? {
        if (youtubeUrl.isBlank()) return null
        return extractor.extractAudioDownloadOption(youtubeUrl, excludedClients, maxAudioBitrateKbps)
    }

    private data class CachedPlaybackSource(
        val source: TrailerPlaybackSource,
        val cachedAt: TimeMark,
    )
}

private val PlaybackCacheTtl = 10.minutes
