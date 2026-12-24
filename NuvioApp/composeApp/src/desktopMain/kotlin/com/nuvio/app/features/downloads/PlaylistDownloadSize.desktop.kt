package com.nuvio.app.features.downloads

import com.nuvio.app.features.addons.desktopHttpClient
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private val previewClient by lazy {
    desktopHttpClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()
}

private val redirectCodes = setOf(300, 301, 302, 303, 307, 308)
private val oneByteRange = Regex("bytes\\s+0-0/([0-9]+)", RegexOption.IGNORE_CASE)

/** The size shown before downloading: asked from the server when it says, else worked out from the bitrate. */
internal actual suspend fun probePlaylistDownloadSize(
    url: String,
    headers: Map<String, String>,
    estimatedBytes: Long?,
): PlaylistDownloadSize? {
    val origin = url.toHttpUrlOrNull() ?: return null
    if (isUnsupportedPlaylistFile(origin, null)) return null
    val head = withTimeoutOrNull(1_500L) { fetchSizeHeaders(origin, headers, head = true) }
    val result = if (head?.bytes != null || head?.unsupported == true) head
    else withTimeoutOrNull(2_500L) { fetchSizeHeaders(origin, headers, head = false) }
    if (result?.unsupported == true) return null
    result?.bytes?.let { return PlaylistDownloadSize(it, estimated = false) }
    return estimatedBytes?.takeIf { it > 0L }?.let { PlaylistDownloadSize(it, estimated = true) }
}

private data class SizeHeaders(val bytes: Long? = null, val unsupported: Boolean = false)

private suspend fun fetchSizeHeaders(origin: HttpUrl, headers: Map<String, String>, head: Boolean): SizeHeaders? {
    var target = origin
    try {
        repeat(11) {
            if (isUnsupportedPlaylistFile(target, null)) return SizeHeaders(unsupported = true)
            val request = Request.Builder().url(target).apply {
                val sameServer = origin.scheme == target.scheme && origin.host == target.host && origin.port == target.port
                if (sameServer) headers.forEach { (key, value) ->
                    if (!key.equals("Range", true) && !key.equals("If-Range", true)) header(key, value)
                }
                header("Accept-Encoding", "identity")
                if (head) head() else header("Range", "bytes=0-0")
            }.build()
            val reply = previewClient.newCall(request).readSizeHeaders()
            if (reply.code in redirectCodes) {
                val next = reply.headers["Location"]?.let(target::resolve) ?: return null
                if (target.isHttps && !next.isHttps) return SizeHeaders(unsupported = true)
                target = next
            } else {
                if (reply.code != 200 && (head || reply.code != 206)) return null
                if (isUnsupportedPlaylistFile(target, reply.headers["Content-Type"])) return SizeHeaders(unsupported = true)
                val encoding = reply.headers["Content-Encoding"]
                if (encoding != null && !encoding.equals("identity", true)) return null
                val range = reply.headers["Content-Range"]
                val bytes = if (reply.code == 206) {
                    range?.trim()?.let(oneByteRange::matchEntire)?.groupValues?.get(1)?.toLongOrNull()
                } else if (range == null) {
                    reply.headers["Content-Length"]?.trim()?.toLongOrNull()
                } else {
                    null
                }
                return SizeHeaders(bytes?.takeIf { it > 0L })
            }
        }
    } catch (_: IOException) {
        return null
    }
    return null
}

private fun isUnsupportedPlaylistFile(url: HttpUrl, contentType: String?): Boolean {
    val path = url.encodedPath.lowercase()
    val type = contentType.orEmpty().substringBefore(';').trim().lowercase()
    return listOf(".m3u", ".m3u8", ".mpd", ".torrent").any(path::endsWith) ||
        type.startsWith("text/") || "mpegurl" in type || "dash+xml" in type ||
        "json" in type || "xml" in type || "bittorrent" in type || type.startsWith("image/")
}

private data class PreviewReply(val code: Int, val headers: Headers)

private suspend fun Call.readSizeHeaders(): PreviewReply = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (continuation.isActive) continuation.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            val reply = PreviewReply(response.code, response.headers)
            // A server may ignore Range and start serving the full file. Do not read it.
            call.cancel()
            response.close()
            if (continuation.isActive) continuation.resume(reply)
        }
    })
}
