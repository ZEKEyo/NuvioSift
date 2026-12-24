/*
 * Nuvio + IPTV ships its own VPN engine (WireGuard and OpenVPN). Sift leaves that out: a VPN app on the box does
 * the same for every app. The fork's calls to it sit in front of each stream request, so they stay in place as
 * plain pass-throughs. That way its updates can be merged without touching all those places again.
 */
package com.nuvio.vpn.android

import android.os.Process
import android.os.SystemClock
import com.nuvio.vpn.core.ProtectionMode
import com.nuvio.vpn.core.StreamRoutePolicy
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale
import java.util.function.BooleanSupplier

internal object VpnHttpClient {
    fun wrap(baseline: OkHttpClient): OkHttpClient = baseline

    fun wrapForRefresh(baseline: OkHttpClient): OkHttpClient = baseline

    /** [requestRouting] runs first, so each alternate address of a provider is a request of its own. */
    fun wrapForRefresh(baseline: OkHttpClient, requestRouting: Interceptor): OkHttpClient =
        baseline.newBuilder().apply { interceptors().add(0, requestRouting) }.build()

    fun openConnection(address: URL): HttpURLConnection = address.openConnection() as HttpURLConnection

    /** Like [openConnection], with [client]'s own settings (its address lookup). */
    fun openConnectionWith(address: URL, client: OkHttpClient): HttpURLConnection =
        if (address.protocol.equals("https", ignoreCase = true)) PlaybackHttpsURLConnection(address, client)
        else PlaybackHttpURLConnection(address, client)
}

internal object VpnPlaybackProtection {
    @Volatile
    private var userProfile = 0
    private val nothing = AutoCloseable { }

    fun activeUserProfile(): Int = userProfile

    fun setActiveUserProfile(id: Int) {
        if (id > 0) userProfile = id
    }

    /** A cold background start may restore its saved profile without overriding an active one. */
    fun initializeActiveUserProfile(id: Int) {
        if (userProfile <= 0) setActiveUserProfile(id)
    }

    fun isOn(): Boolean = false
    fun requireUniformHttpRouting(): String = ProtectionMode.OFF.name + "::0"
    fun playbackRoute(uri: URI, mode: ProtectionMode): StreamRoutePolicy.Route = StreamRoutePolicy.decide(uri, mode, true)

    @Suppress("UNUSED_PARAMETER")
    fun beforeRequest(source: String, cancelled: BooleanSupplier = BooleanSupplier { false }) = Unit

    fun settingsRevision(): Long = 0L
    fun networkRecoveryRevision(): Long = 0L

    @Suppress("UNUSED_PARAMETER")
    fun observeSettings(listener: Runnable): AutoCloseable = nothing

    @Suppress("UNUSED_PARAMETER")
    fun observeNetworkRecovery(listener: Runnable): AutoCloseable = nothing

    @Suppress("UNUSED_PARAMETER")
    fun observeConnectionRecovered(listener: Runnable): AutoCloseable = nothing
}

/** One line for the playback reports: how busy the app keeps the processor. */
internal object VpnPlaybackDiagnostics {
    private const val WINDOW_MS = 10_000L
    private const val UNKNOWN = "app_cpu_pct_of_one_core=unavailable; cpu_window_ms=0; cpu_scope=app_only_excludes_children"
    private var measuredAt = -1L
    private var measuredCpu = 0L
    private var line = UNKNOWN

    fun playbackSample(source: String): String {
        val protocol = source.substringBefore(':').lowercase(Locale.ROOT).takeIf { it == "http" || it == "https" } ?: "other"
        return "OFF/$protocol/direct"
    }

    @Synchronized
    fun appCpuSample(): String {
        val now = SystemClock.elapsedRealtime()
        val elapsed = now - measuredAt
        if (measuredAt < 0 || elapsed !in 0..2 * WINDOW_MS) {
            line = UNKNOWN
        } else if (elapsed >= WINDOW_MS) {
            val used = Process.getElapsedCpuTime() - measuredCpu
            line = "app_cpu_pct_of_one_core=" + String.format(Locale.ROOT, "%.2f", 100.0 * used / elapsed) +
                "; cpu_window_ms=$elapsed; cpu_scope=app_only_excludes_children"
        } else {
            return line
        }
        measuredAt = now
        measuredCpu = Process.getElapsedCpuTime()
        return line
    }
}
