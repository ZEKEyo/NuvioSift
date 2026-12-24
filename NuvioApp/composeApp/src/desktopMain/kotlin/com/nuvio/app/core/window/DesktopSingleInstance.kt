package com.nuvio.app.core.window

import co.touchlab.kermit.Logger
import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.features.player.desktop.DesktopHostOs
import com.sun.jna.Function
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.SecureRandom
import kotlin.concurrent.thread

/**
 * One running app per person. Starting Sift again (its icon while the window is hidden by the clock, or a
 * nuvio:// link) passes the links on to the app that is running and ends. Two copies would write the same
 * settings and guide, and record the same programme twice over a login that allows one connection.
 */
internal class DesktopSingleInstance(private val folder: Path) {
    private val log = Logger.withTag("DesktopSingleInstance")
    private var channel: FileChannel? = null
    private var lock: FileLock? = null
    private var server: ServerSocket? = null

    /** False when another copy runs and took over [links]: this one should end. */
    fun claim(links: List<String>, waitMs: Long = 6_000L, onOpen: (List<String>) -> Unit): Boolean = runCatching {
        Files.createDirectories(folder)
        val deadline = System.nanoTime() + waitMs * 1_000_000L
        var claimed: Boolean? = null
        while (claimed == null) {
            claimed = when {
                takeLock() -> {
                    listen(onOpen)
                    true
                }
                handOver(links) -> false
                // The other copy is closing, starting, or stuck. Stuck: open anyway, as before.
                System.nanoTime() >= deadline -> true
                else -> {
                    Thread.sleep(150L)
                    null
                }
            }
        }
        claimed
    }.getOrElse { error ->
        log.w(error) { "could not check for a running copy" }
        true
    }

    fun release() {
        runCatching { server?.close() }
        runCatching { lock?.release() }
        runCatching { channel?.close() }
        server = null
        lock = null
        channel = null
    }

    private fun takeLock(): Boolean {
        val file = channel ?: FileChannel.open(
            folder.resolve(LOCK_FILE), StandardOpenOption.CREATE, StandardOpenOption.WRITE,
        ).also { channel = it }
        lock = try {
            file.tryLock()
        } catch (_: OverlappingFileLockException) {
            null
        }
        return lock != null
    }

    private fun listen(onOpen: (List<String>) -> Unit) {
        val socket = ServerSocket(0, 8, InetAddress.getLoopbackAddress())
        server = socket
        val token = ByteArray(16).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
        val temporary = folder.resolve("$ADDRESS_FILE.tmp")
        Files.writeString(temporary, "${socket.localPort}\n$token\n${ProcessHandle.current().pid()}\n")
        Files.move(temporary, folder.resolve(ADDRESS_FILE), StandardCopyOption.REPLACE_EXISTING)
        thread(name = "sift-single-instance", isDaemon = true) {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: continue
                runCatching {
                    client.use {
                        it.soTimeout = 2_000
                        val lines = it.getInputStream().bufferedReader()
                        if (lines.readLine() != token) return@use
                        val links = generateSequence { lines.readLine()?.takeIf(String::isNotEmpty) }.take(MAX_LINKS).toList()
                        it.getOutputStream().apply { write("ok\n".toByteArray()); flush() }
                        onOpen(links)
                    }
                }.onFailure { error -> log.w(error) { "a second start could not be handled" } }
            }
        }
    }

    private fun handOver(links: List<String>): Boolean = runCatching {
        val (port, token, pid) = Files.readAllLines(folder.resolve(ADDRESS_FILE))
        // Windows only lets the program somebody just started bring a window to the front.
        if (DesktopHostOs.current == DesktopHostOs.WINDOWS) runCatching {
            Function.getFunction("user32", "AllowSetForegroundWindow").invokeInt(arrayOf(pid.toInt()))
        }
        Socket().use { socket ->
            socket.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), port.toInt()), 1_000)
            socket.soTimeout = 2_000
            val message = buildString {
                appendLine(token)
                links.take(MAX_LINKS).forEach { appendLine(it.replace('\n', ' ').replace('\r', ' ')) }
                appendLine()
            }
            socket.getOutputStream().apply { write(message.toByteArray()); flush() }
            socket.getInputStream().bufferedReader().readLine() == "ok"
        }
    }.getOrDefault(false)

    companion object {
        private const val LOCK_FILE = "running.lock"
        private const val ADDRESS_FILE = "running.txt"
        private const val MAX_LINKS = 20

        /** Next to the cache, which neither signing out nor clearing the cache empties. */
        val app: DesktopSingleInstance by lazy {
            DesktopSingleInstance(DesktopStorage.cacheDir.resolveSibling("instance"))
        }
    }
}
