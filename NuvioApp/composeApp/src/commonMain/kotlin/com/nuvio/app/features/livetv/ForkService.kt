package com.nuvio.app.features.livetv

/**
 * Sift's sync service (sift-addon on Vercel). The fork this came from has a second door (/v2/) for builds
 * that carry its app key; Sift has no such key, so it uses /v1/ sync and the public nuvio-data files.
 */
internal object ForkService {
    const val URL = "https://sift-nuvio.vercel.app"
    const val HEADER = "X-App-Key"

    private const val PUBLIC_DATA = "https://raw.githubusercontent.com/homelessbrian/nuvio-data/main/"
    private val DATA_FOLDERS = listOf("sportsdb/", "espn/", "football/")

    const val appKey: String = ""
    val hasKey: Boolean get() = appKey.isNotEmpty()

    /** "/v1/setup" -> "/v2/setup" when this build has the key. */
    fun syncPath(v1Path: String): String =
        if (hasKey && v1Path.startsWith("/v1/")) "/v2/" + v1Path.removePrefix("/v1/") else v1Path

    /** The service's address for a public nuvio-data sports file, or null to use [url] as is. */
    fun dataUrl(url: String): String? {
        if (!hasKey || !url.startsWith(PUBLIC_DATA)) return null
        val rest = url.removePrefix(PUBLIC_DATA)
        return if (DATA_FOLDERS.any { rest.startsWith(it) }) "$URL/v2/data/$rest" else null
    }
}
