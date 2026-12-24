package com.nuvio.tv.livetv.data

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor

/**
 * Sift's own service (`sift-addon/` in this repository). It keeps each Nuvio account's Live TV and
 * Sift setup under /v1/setup. Nuvio + IPTV's own service has a second, keyed door (/v2/) that is
 * only for its builds, so Sift has no key: sports files come from the public nuvio-data repository.
 */
internal object ForkService {
    const val URL = "https://sift-nuvio.vercel.app"
    const val HEADER = "X-App-Key"

    private const val PUBLIC_DATA = "https://raw.githubusercontent.com/homelessbrian/nuvio-data/main/"
    private val DATA_FOLDERS = listOf("sportsdb/", "espn/", "football/", "genres/")

    const val appKey: String = ""
    val hasKey: Boolean get() = appKey.isNotEmpty()

    /** "/v1/setup" -> "/v2/setup" when this build has the key. */
    fun syncPath(v1Path: String): String =
        if (hasKey && v1Path.startsWith("/v1/")) "/v2/" + v1Path.removePrefix("/v1/") else v1Path

    /**
     * Sends requests for the public nuvio-data files (sports, and On Demand's genre file) to the service's /v2/data/ instead,
     * with the key. Everything else (and every request in a build without the key) goes out as is.
     */
    val dataInterceptor = Interceptor { chain ->
        val req = chain.request()
        val url = req.url.toString()
        val rest = url.takeIf { hasKey && it.startsWith(PUBLIC_DATA) }?.removePrefix(PUBLIC_DATA)
        if (rest == null || DATA_FOLDERS.none { rest.startsWith(it) }) return@Interceptor chain.proceed(req)
        chain.proceed(
            req.newBuilder()
                .url("$URL/v2/data/$rest".toHttpUrl())
                .header(HEADER, appKey)
                .build()
        )
    }
}
