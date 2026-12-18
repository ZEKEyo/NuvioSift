package com.nuvio.tv.core.sift

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Nuvio Sift Local LAN Companion Server (port 8787).
 *
 * Lets Nuvio Mobile-Sift on the same Wi-Fi network display live "Now Playing" status
 * and send playback + D-pad TV remote commands at zero cloud hosting cost.
 */
object SiftCompanionServer {
    private const val TAG = "SiftCompanionServer"
    const val DEFAULT_PORT = 8787

    data class PlaybackSnapshot(
        val active: Boolean = false,
        val title: String = "",
        val subtitle: String = "",
        val isPlaying: Boolean = false,
        val positionMs: Long = 0L,
        val durationMs: Long = 0L,
        val playbackSpeed: Float = 1f,
        val hasNextEpisode: Boolean = false,
    )

    data class ControlCommand(
        val action: String,
        val value: Long = 0L,
    )

    @Volatile
    var snapshot: PlaybackSnapshot = PlaybackSnapshot()
        private set

    @Volatile
    private var playerControlHandler: ((ControlCommand) -> Boolean)? = null

    @Volatile
    private var navigationControlHandler: ((ControlCommand) -> Boolean)? = null

    private val running = AtomicBoolean(false)
    @Volatile
    private var serverSocket: ServerSocket? = null
    @Volatile
    private var boundPort: Int = DEFAULT_PORT
    private val mainHandler = Handler(Looper.getMainLooper())
    private val clientPool = Executors.newCachedThreadPool()

    fun isRunning(): Boolean = running.get()

    fun currentAddressLabel(): String {
        val ip = detectLocalIpv4()
        return if (ip != null) "$ip:$boundPort" else "Port $boundPort (no Wi-Fi IP)"
    }

    fun deviceDisplayName(): String {
        val model = runCatching { Build.MODEL }.getOrNull().orEmpty().trim()
        return model.ifBlank { "Nuvio TV" }
    }

    fun updatePlayback(newSnapshot: PlaybackSnapshot) {
        snapshot = newSnapshot
    }

    fun clearPlayback() {
        snapshot = PlaybackSnapshot()
        playerControlHandler = null
    }

    fun setPlayerControlHandler(handler: ((ControlCommand) -> Boolean)?) {
        playerControlHandler = handler
    }

    fun setNavigationControlHandler(handler: ((ControlCommand) -> Boolean)?) {
        navigationControlHandler = handler
    }

    fun start(port: Int = DEFAULT_PORT) {
        if (!running.compareAndSet(false, true)) return
        boundPort = port
        thread(isDaemon = true, name = "SiftCompanionServer") {
            try {
                val sock = ServerSocket(port)
                sock.reuseAddress = true
                serverSocket = sock
                Log.i(TAG, "Companion server listening on ${currentAddressLabel()}")
                while (running.get() && !sock.isClosed) {
                    val client = try {
                        sock.accept()
                    } catch (_: Throwable) {
                        break
                    }
                    clientPool.execute { handleClient(client) }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Companion server stopped/failed on port $port: ${t.message}")
            } finally {
                running.set(false)
                runCatching { serverSocket?.close() }
                serverSocket = null
            }
        }
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 3_000
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(' ')
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val rawTarget = parts[1]

            var contentLength = 0
            while (true) {
                val header = reader.readLine() ?: break
                if (header.isEmpty()) break
                if (header.startsWith("Content-Length:", ignoreCase = true)) {
                    contentLength = header.substringAfter(':').trim().toIntOrNull() ?: 0
                }
            }

            var body = ""
            if (method == "POST" && contentLength in 1..65_536) {
                val buf = CharArray(contentLength)
                var readTotal = 0
                while (readTotal < contentLength) {
                    val n = reader.read(buf, readTotal, contentLength - readTotal)
                    if (n <= 0) break
                    readTotal += n
                }
                body = String(buf, 0, readTotal)
            }

            val path = rawTarget.substringBefore('?')
            val query = rawTarget.substringAfter('?', "")

            val responseJson = when {
                path == "/status" || path == "/" -> buildStatusJson()
                path == "/control" -> {
                    val cmd = parseControlCommand(query = query, jsonBody = body)
                    val handled = if (cmd != null) dispatchCommand(cmd) else false
                    buildStatusJson(extraOk = handled)
                }
                path == "/scenes" && method == "POST" -> {
                    val key = runCatching { JSONObject(body).optString("contentKey").trim() }.getOrDefault("")
                    val imported = if (key.isNotBlank()) SiftSceneSkip.importLanScenes(key, body) else 0
                    JSONObject().put("ok", imported > 0).put("imported", imported).put("contentKey", key).toString()
                }
                else -> JSONObject().put("ok", false).put("error", "Not found").toString()
            }

            val bytes = responseJson.toByteArray(Charsets.UTF_8)
            val httpResp = buildString {
                append("HTTP/1.1 200 OK\r\n")
                append("Content-Type: application/json; charset=utf-8\r\n")
                append("Access-Control-Allow-Origin: *\r\n")
                append("Content-Length: ${bytes.size}\r\n")
                append("Connection: close\r\n\r\n")
            }
            val out = socket.getOutputStream()
            out.write(httpResp.toByteArray(Charsets.US_ASCII))
            out.write(bytes)
            out.flush()
        } catch (_: Throwable) {
            // Ignore transient client disconnects
        } finally {
            runCatching { socket.close() }
        }
    }

    internal fun parseControlCommand(query: String, jsonBody: String): ControlCommand? {
        if (jsonBody.isNotBlank()) {
            val parsed = runCatching {
                val obj = JSONObject(jsonBody)
                val action = obj.optString("action").trim().lowercase()
                val value = obj.optLong("value", 0L)
                if (action.isNotBlank()) ControlCommand(action, value) else null
            }.getOrNull()
            if (parsed != null) return parsed
        }
        if (query.isNotBlank()) {
            val params = query.split('&').mapNotNull { pair ->
                val idx = pair.indexOf('=')
                if (idx <= 0) null
                else {
                    val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                    val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                    k to v
                }
            }.toMap()
            val action = params["action"]?.trim()?.lowercase().orEmpty()
            if (action.isNotBlank()) {
                val value = params["value"]?.toLongOrNull() ?: 0L
                return ControlCommand(action, value)
            }
        }
        return null
    }

    internal fun buildStatusJson(extraOk: Boolean = true): String {
        val snap = snapshot
        return JSONObject().apply {
            put("ok", extraOk)
            put("app", "Nuvio Sift (Android TV)")
            put("deviceName", deviceDisplayName())
            put("ip", detectLocalIpv4().orEmpty())
            put("port", boundPort)
            put("active", snap.active)
            put("title", snap.title)
            put("subtitle", snap.subtitle)
            put("isPlaying", snap.isPlaying)
            put("positionMs", snap.positionMs)
            put("durationMs", snap.durationMs)
            put("playbackSpeed", snap.playbackSpeed.toDouble())
            put("hasNextEpisode", snap.hasNextEpisode)
        }.toString()
    }

    private fun dispatchCommand(cmd: ControlCommand): Boolean {
        val isPlaybackCmd = cmd.action in setOf("play", "pause", "toggle", "seek", "seekby", "next", "stop")
        val targetHandler = if (isPlaybackCmd) playerControlHandler ?: navigationControlHandler else navigationControlHandler
        if (targetHandler == null) return false
        mainHandler.post {
            runCatching { targetHandler(cmd) }
        }
        return true
    }

    fun detectLocalIpv4(): String? = runCatching {
        val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching null
        var fallback: String? = null
        while (interfaces.hasMoreElements()) {
            val nif = interfaces.nextElement()
            if (!nif.isUp || nif.isLoopback) continue
            val addrs = nif.inetAddresses
            while (addrs.hasMoreElements()) {
                val addr = addrs.nextElement()
                if (addr is Inet4Address && !addr.isLoopbackAddress) {
                    val host = addr.hostAddress ?: continue
                    if (host.startsWith("192.168.") || host.startsWith("10.") || host.startsWith("172.")) {
                        return@runCatching host
                    }
                    if (fallback == null) fallback = host
                }
            }
        }
        fallback
    }.getOrNull()
}
