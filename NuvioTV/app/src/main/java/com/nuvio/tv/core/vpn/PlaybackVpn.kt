package com.nuvio.tv.core.vpn

import android.content.Context
import androidx.media3.datasource.HttpDataSource

// Nuvio + IPTV waits here for its own VPN before a stream starts. Sift has none (see NoVpn.kt), so nothing waits.

@Suppress("UNUSED_PARAMETER", "RedundantSuspendModifier")
internal suspend fun awaitVpnForPlayback(context: Context, source: String) = Unit

@Suppress("UNUSED_PARAMETER")
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun protectHttpFactory(
    upstream: HttpDataSource.Factory,
    headers: Map<String, String>,
    userAgent: String,
): HttpDataSource.Factory = upstream
