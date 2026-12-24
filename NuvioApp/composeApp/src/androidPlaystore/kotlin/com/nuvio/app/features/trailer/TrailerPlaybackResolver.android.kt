package com.nuvio.app.features.trailer

actual object TrailerPlaybackResolver {
    actual suspend fun resolveFromYouTubeUrl(
        youtubeUrl: String,
        maxAudioBitrateKbps: Int?,
        preferredVideoHeight: Int?,
        preferredVideoCodec: String?,
    ): TrailerPlaybackSource? = null

    actual suspend fun resolveSingleUrlFromYouTubeUrl(youtubeUrl: String): String? = null

    actual suspend fun resolveProgressiveMp4FromYouTubeUrl(youtubeUrl: String): String? = null

    actual suspend fun resolveProgressiveMp4OptionsFromYouTubeUrl(youtubeUrl: String): List<TrailerProgressiveDownloadOption> = emptyList()

    actual suspend fun resolveAudioDownloadOptionFromYouTubeUrl(
        youtubeUrl: String,
        excludedClients: Set<String>,
        maxAudioBitrateKbps: Int?,
    ): TrailerAudioDownloadOption? = null
}
