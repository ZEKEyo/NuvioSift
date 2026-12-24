package com.nuvio.app.features.downloads

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Settings › Downloads › When: "Only on Wi-Fi" and "Keep going with the app closed". Kept per phone in
 * "nuvio_download_rules" (Music reads the same file for its song downloads).
 */
internal object DownloadRules {
    private const val FILE = "nuvio_download_rules"
    private val _wifiOnly = MutableStateFlow(false)
    val wifiOnly: StateFlow<Boolean> = _wifiOnly.asStateFlow()
    private val _keepGoing = MutableStateFlow(true)
    val keepGoing: StateFlow<Boolean> = _keepGoing.asStateFlow()
    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val p = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        _wifiOnly.value = p.getBoolean("wifi_only", false)
        _keepGoing.value = p.getBoolean("keep_going", true)
    }

    fun setWifiOnly(context: Context, on: Boolean) {
        load(context)
        _wifiOnly.value = on
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean("wifi_only", on).apply()
        onWifiChanged(on)
    }

    fun setKeepGoing(context: Context, on: Boolean) {
        load(context)
        _keepGoing.value = on
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean("keep_going", on).apply()
    }

    /** Optional platform media download hooks; the iOS fork has no Android media download backend. */
    var onWifiChanged: (Boolean) -> Unit = {}
    var onHold: (Boolean) -> Unit = {}
    private var watching = false

    /**
     * Notify an installed platform media backend when the app leaves/returns to the screen.
     * Films and shows always keep going (Android runs them as their own job).
     */
    fun watchApp(app: Context) {
        if (watching) return
        watching = true
        load(app)
        androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onStop(owner: androidx.lifecycle.LifecycleOwner) {
                if (_keepGoing.value) return
                onHold(true)
            }
            override fun onStart(owner: androidx.lifecycle.LifecycleOwner) {
                onHold(false)
            }
        })
    }

    /** False while "Only on Wi-Fi" is on and the phone is on mobile data (or offline). */
    fun networkAllowed(context: Context): Boolean {
        load(context)
        if (!_wifiOnly.value) return true
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    /** Waits until downloads may use the network (Wi-Fi when "Only on Wi-Fi" is on). */
    suspend fun awaitNetwork(context: Context) {
        while (!networkAllowed(context)) delay(5_000)
    }
}
