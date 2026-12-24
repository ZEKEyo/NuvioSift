package com.nuvio.app.features.trailer

data class TrailerProgressiveDownloadOption(
    val url: String,
    val height: Int?,
) {
    val label: String get() = height?.let { "${it}p" } ?: "Original quality"
}

expect object TrailerPlaybackResolver {
    suspend fun resolveFromYouTubeUrl(
        youtubeUrl: String,
        maxAudioBitrateKbps: Int? = null,
        preferredVideoHeight: Int? = null,
        preferredVideoCodec: String? = null,
    ): TrailerPlaybackSource?

    /** One URL with video and audio together, for playing a YouTube video as a stream. */
    suspend fun resolveSingleUrlFromYouTubeUrl(youtubeUrl: String): String?

    /** A direct progressive MP4, when the source exposes one, for background file downloads. */
    suspend fun resolveProgressiveMp4FromYouTubeUrl(youtubeUrl: String): String?

    /** Direct progressive MP4 formats, ordered from highest quality to lowest. */
    suspend fun resolveProgressiveMp4OptionsFromYouTubeUrl(youtubeUrl: String): List<TrailerProgressiveDownloadOption>

    /** A directly downloadable audio-only YouTube format, when the platform can resolve one. */
    suspend fun resolveAudioDownloadOptionFromYouTubeUrl(
        youtubeUrl: String,
        excludedClients: Set<String> = emptySet(),
        maxAudioBitrateKbps: Int? = null,
    ): TrailerAudioDownloadOption?
}

data class TrailerAudioDownloadOption(
    val url: String,
    val fileExtension: String,
    val client: String = "",
)
