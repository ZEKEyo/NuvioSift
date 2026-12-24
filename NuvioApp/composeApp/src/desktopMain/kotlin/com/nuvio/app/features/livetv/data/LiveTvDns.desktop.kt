package com.nuvio.app.features.livetv.data

import com.nuvio.app.features.livetv.model.LiveChannel
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpRedirect
import io.ktor.client.plugins.HttpTimeout

/** Windows' own name lookup is used, so there is no DNS choice here. */
internal actual object LiveTvDns {
    actual val supported: Boolean = false
    actual fun current(): DnsChoice = DnsChoice.SYSTEM
    actual fun set(value: DnsChoice) = Unit
    actual fun noteChannels(channels: List<LiveChannel>) = Unit
}

private val xtreamHttpClient by lazy {
    HttpClient(CIO) {
        followRedirects = true
        expectSuccess = false
        install(HttpTimeout) {
            requestTimeoutMillis = 30_000
            connectTimeoutMillis = 15_000
            socketTimeoutMillis = 30_000
        }
        install(HttpRedirect) { allowHttpsDowngrade = true }
    }
}

internal actual suspend fun <T> withXtreamHttpClient(request: suspend (HttpClient) -> T): T = request(xtreamHttpClient)
