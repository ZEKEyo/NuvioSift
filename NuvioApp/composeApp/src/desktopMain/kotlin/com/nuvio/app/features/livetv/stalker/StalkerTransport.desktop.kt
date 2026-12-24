package com.nuvio.app.features.livetv.stalker

import com.nuvio.app.core.network.DesktopIPv4FirstDns
import com.nuvio.stalker.StalkerError
import com.nuvio.stalker.StalkerException
import com.nuvio.stalker.StalkerGuideHttpResponse
import com.nuvio.stalker.StalkerGuideReader
import com.nuvio.stalker.StalkerGuideRow
import com.nuvio.stalker.StalkerHttpResponse
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Portal (MAG box) logins on the PC. Everything the app does uses the PC's own network route, so there is
 * only one: the route checks only make sure a link is a real web address and the session is this one.
 */
private const val DESKTOP_ROUTE = "OFF:DESKTOP_SYSTEM_ROUTE"
private const val PORTAL_BODY_LIMIT = 32 * 1024 * 1024
private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

private val portalGuideHttp by lazy {
    OkHttpClient.Builder()
        .dns(DesktopIPv4FirstDns())
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()
}
private val portalHttp by lazy { portalGuideHttp.newBuilder().callTimeout(65, TimeUnit.SECONDS).build() }

internal actual suspend fun stalkerRouteIdentity(): String = DESKTOP_ROUTE

internal actual suspend fun stalkerCheckMediaRoute(url: String, route: String, portalUrl: String) {
    if (url.toHttpUrlOrNull() == null) throw StalkerException(StalkerError.LINK_UNAVAILABLE)
    stalkerCheckRouteNow(route, portalUrl, url)
}

internal actual fun stalkerCheckRouteNow(route: String, portalUrl: String?, actualUrl: String) {
    if (route != DESKTOP_ROUTE) throw StalkerException(StalkerError.STALE_SESSION)
    if (actualUrl.toHttpUrlOrNull() == null || (portalUrl != null && portalUrl.toHttpUrlOrNull() == null)) {
        throw StalkerRouteMismatchException()
    }
}

internal actual suspend fun stalkerHttpGet(url: String, headers: Map<String, String>, route: String): StalkerHttpResponse {
    val reply = portalGet(url, headers, route) { response ->
        val content = response.body ?: return@portalGet ""
        content.byteStream().use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (output.size() + count > PORTAL_BODY_LIMIT) throw StalkerException(StalkerError.TOO_LARGE)
                output.write(buffer, 0, count)
            }
            output.toString(Charsets.UTF_8)
        }
    }
    return StalkerHttpResponse(reply.status, reply.value.orEmpty(), finalUrl = reply.url)
}

internal actual suspend fun stalkerHttpGuide(
    url: String,
    headers: Map<String, String>,
    route: String,
    onRow: (String?, StalkerGuideRow) -> Unit,
): StalkerGuideHttpResponse {
    val reply = portalGet(url, headers, route, streaming = true) { response ->
        if (response.code !in 200..299) return@portalGet null
        response.body?.charStream()?.use { reader -> StalkerGuideReader.read(reader, onRow) } ?: StalkerError.INVALID_RESPONSE
    }
    return StalkerGuideHttpResponse(reply.status, reply.value, reply.url)
}

private data class PortalReply<T>(val status: Int, val url: String, val location: String?, val value: T?)

/** Parsing stays on OkHttp's worker. Cancellation closes the active call during body reads too. */
private suspend fun <T> portalGet(
    url: String,
    headers: Map<String, String>,
    route: String,
    streaming: Boolean = false,
    read: (Response) -> T,
): PortalReply<T> {
    val origin = url.toHttpUrlOrNull() ?: throw StalkerException(StalkerError.INVALID_CONFIG)
    var target: HttpUrl = origin
    repeat(6) { redirects ->
        if (stalkerRouteIdentity() != route) throw StalkerException(StalkerError.STALE_SESSION)
        val request = try {
            Request.Builder().url(target).get().apply { headers.forEach { (name, value) -> header(name, value) } }.build()
        } catch (_: IllegalArgumentException) {
            throw StalkerException(StalkerError.INVALID_CONFIG)
        }
        val reply = (if (streaming) portalGuideHttp else portalHttp).newCall(request).readPortalResponse { response ->
            val redirect = response.code in REDIRECT_CODES
            PortalReply(response.code, response.request.url.toString(), response.header("Location"), if (redirect) null else read(response))
        }
        if (reply.status !in REDIRECT_CODES) return reply
        val next = reply.location?.let { target.resolve(it) } ?: throw StalkerException(StalkerError.INVALID_RESPONSE)
        if (redirects == 5 || !sameOrigin(origin, next)) throw StalkerException(StalkerError.INVALID_RESPONSE)
        target = next
    }
    throw StalkerException(StalkerError.INVALID_RESPONSE)
}

private fun sameOrigin(first: HttpUrl, next: HttpUrl): Boolean =
    first.scheme == next.scheme && first.host == next.host && first.port == next.port &&
        next.username.isEmpty() && next.password.isEmpty()

private suspend fun <T> Call.readPortalResponse(read: (Response) -> T): T = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (continuation.isActive) continuation.resumeWith(Result.failure(StalkerException(StalkerError.NETWORK)))
        }

        override fun onResponse(call: Call, response: Response) {
            val result = try {
                response.use { Result.success(read(it)) }
            } catch (failure: StalkerException) {
                Result.failure(failure)
            } catch (_: Exception) {
                Result.failure(StalkerException(StalkerError.NETWORK))
            }
            if (continuation.isActive) continuation.resumeWith(result)
        }
    })
}
