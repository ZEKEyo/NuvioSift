package com.nuvio.app.features.livetv.data

import com.nuvio.app.features.livetv.model.LiveChannel
import com.nuvio.app.features.settings.createIosHttpClient

internal actual object LiveTvDns {
    actual val supported: Boolean = false
    actual fun current(): DnsChoice = DnsChoice.SYSTEM
    actual fun set(value: DnsChoice) = Unit
    actual fun noteChannels(channels: List<LiveChannel>) = Unit
}

internal actual suspend fun <T> withXtreamHttpClient(request: suspend (io.ktor.client.HttpClient) -> T): T {
    val client = createIosHttpClient(
        followRedirects = true,
        connectTimeoutMillis = 15_000,
        socketTimeoutMillis = 30_000,
        requestTimeoutMillis = 30_000,
        allowHttpsDowngrade = true,
    )
    return try {
        request(client)
    } finally {
        client.close()
    }
}
