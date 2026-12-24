package com.nuvio.app.features.livetv.stalker

import com.nuvio.app.core.network.DesktopIPv4FirstDns
import okhttp3.Call
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.TimeUnit

/** Strict TLS, no URL breadcrumbs, and account headers selected separately for every hop. */
internal object StalkerMediaHttp {
    private const val BOX_USER_AGENT = "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) " +
        "MAG250 stbapp ver: 2 rev: 250 Safari/533.3"
    private val ACCOUNT_HEADERS = listOf("Authorization", "Cookie", "SN", "X-User-Agent", "Origin", "Referer")

    fun calls(policy: StalkerMediaPolicy): Call.Factory {
        (policy.platformTransport.value as? Call.Factory)?.let { return it }
        val created = client(policy)
        return if (policy.platformTransport.compareAndSet(null, created)) created
        else policy.platformTransport.value as Call.Factory
    }

    private fun client(policy: StalkerMediaPolicy): OkHttpClient {
        // A redirect may upgrade to HTTPS, but that individual call must never downgrade.
        val secureCalls = Collections.synchronizedMap(WeakHashMap<Call, Boolean>())
        return OkHttpClient.Builder()
            .dns(DesktopIPv4FirstDns())
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addNetworkInterceptor { chain ->
                val request = chain.request()
                synchronized(secureCalls) {
                    if (request.url.isHttps) secureCalls[chain.call()] = true
                    else if (secureCalls[chain.call()] == true) throw IOException("A Stalker media redirect cannot downgrade HTTPS.")
                }
                val headers = try {
                    policy.headersFor(request.url.toString())
                } catch (_: Exception) {
                    throw IOException("The Stalker source changed. Reopen the stream.")
                }
                val safe = request.newBuilder()
                ACCOUNT_HEADERS.forEach(safe::removeHeader)
                safe.header("User-Agent", BOX_USER_AGENT)
                headers.forEach { (name, value) -> safe.header(name, value) }
                chain.proceed(safe.build())
            }
            .build()
    }
}
