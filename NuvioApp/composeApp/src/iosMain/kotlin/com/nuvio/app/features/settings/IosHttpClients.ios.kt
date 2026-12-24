package com.nuvio.app.features.settings

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpRedirect
import io.ktor.client.plugins.HttpTimeout

/** A plain iPhone HTTP client with its own timeouts, for playlists, guides and provider accounts. */
internal fun createIosHttpClient(
    followRedirects: Boolean,
    connectTimeoutMillis: Long,
    socketTimeoutMillis: Long,
    requestTimeoutMillis: Long,
    allowHttpsDowngrade: Boolean = false,
): HttpClient = HttpClient(Darwin) {
    this.followRedirects = followRedirects
    expectSuccess = false
    install(HttpTimeout) {
        this.connectTimeoutMillis = connectTimeoutMillis
        this.socketTimeoutMillis = socketTimeoutMillis
        this.requestTimeoutMillis = requestTimeoutMillis
    }
    install(HttpRedirect) { this.allowHttpsDowngrade = allowHttpsDowngrade }
}
