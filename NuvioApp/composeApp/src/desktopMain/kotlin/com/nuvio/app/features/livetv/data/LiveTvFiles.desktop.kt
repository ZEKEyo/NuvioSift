package com.nuvio.app.features.livetv.data

import com.nuvio.app.core.network.DesktopIPv4FirstDns
import com.nuvio.app.features.livetv.model.PlaylistSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.net.ConnectException
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.net.ssl.SSLException
import kotlin.concurrent.withLock

/** Live TV's files on the PC, in `%APPDATA%\Nuvio Sift\livetv` (see [DesktopLiveTvPaths]). */
internal actual object LiveTvFiles {
    private val smallLock = ReentrantLock()

    /** Private state replaced in one step, so a crash while saving can't leave half a file. */
    private val atomicSmallNames = setOf(
        "recording_schedules.json",
        "calendar_phone_plans_v1.json",
        "live_tv_preferences_v1.json",
        "live_tv_device_preferences_v1.json",
        "cloud_base.json",
        "drive_base.json",
        "sift_recent.json",
    )
    private const val MAX_SMALL_BYTES = 16 * 1024 * 1024
    private const val IO_CHUNK = 64 * 1024

    private val playlistHttp: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(DesktopIPv4FirstDns())
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            // A provider that trickles data forever would otherwise hold up every other update.
            .callTimeout(10, TimeUnit.MINUTES)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    /** Guide files: a busy provider can take minutes to start sending one (playlists keep 90 s). */
    private val guideHttp by lazy { playlistHttp.newBuilder().readTimeout(4, TimeUnit.MINUTES).build() }

    private val contentStamps = DecodedContentStamp { it.parentFile?.name == LiveTvDirs.EPG }

    private fun file(dir: String, name: String): File = DesktopLiveTvPaths.file(dir, name).toFile()

    actual fun exists(dir: String, name: String): Boolean = file(dir, name).isFile

    actual fun lastModified(dir: String, name: String): Long = file(dir, name).takeIf { it.isFile }?.lastModified() ?: 0L

    actual fun size(dir: String, name: String): Long = file(dir, name).takeIf { it.isFile }?.length() ?: 0L

    actual fun contentStamp(dir: String, name: String): String = contentStamps.stamp(file(dir, name))

    actual fun delete(dir: String, name: String) {
        val target = file(dir, name)
        contentStamps.forget(target)
        target.delete()
    }

    actual fun list(dir: String): List<String> =
        DesktopLiveTvPaths.directory(dir).toFile().listFiles()?.filter { it.isFile }?.map { it.name }.orEmpty()

    actual fun replace(dir: String, from: String, to: String): Boolean {
        val source = file(dir, from)
        if (!source.isFile) return false
        val target = file(dir, to)
        contentStamps.forget(target)
        return runCatching { moveReplacing(source, target) }.isSuccess
    }

    /**
     * A guide file picked on this PC (plain XML or .gz), kept zipped in [dir]/[name] when it looks
     * like a TV guide (XMLTV). False when it couldn't be read, or isn't one.
     */
    fun storeGuideFile(input: InputStream, dir: String, name: String, maxBytes: Long): Boolean {
        val part = file(dir, "$name.part")
        try {
            val buffered = BufferedInputStream(input, IO_CHUNK)
            buffered.mark(4)
            val zipped = buffered.read() == 0x1f && buffered.read() == 0x8b
            buffered.reset()
            var read = 0L
            val fileOut = part.outputStream()
            (if (zipped) fileOut else GZIPOutputStream(fileOut, IO_CHUNK)).use { out ->
                val buf = ByteArray(IO_CHUNK)
                while (true) {
                    val n = buffered.read(buf)
                    if (n < 0) break
                    read += n
                    check(read <= maxBytes) { "too big" }
                    out.write(buf, 0, n)
                }
            }
            val head = GZIPInputStream(part.inputStream()).use { zip ->
                val bytes = zip.readNBytes(8 * 1024)
                String(bytes, Charsets.UTF_8)
            }
            if (!head.contains("<tv", ignoreCase = true)) return false
            val target = file(dir, name)
            contentStamps.forget(target)
            moveReplacing(part, target)
            return true
        } catch (_: Exception) {
            return false
        } finally {
            part.delete()
        }
    }

    actual suspend fun download(
        url: String,
        dir: String,
        name: String,
        userAgent: String,
        checkPlaylist: Boolean,
        onProgress: ((bytes: Long) -> Unit)?,
    ): Boolean = withContext(Dispatchers.IO) {
        val target = file(dir, name)
        val tmp = File(target.parentFile, "$name.tmp")
        contentStamps.forget(tmp)
        val context = currentCoroutineContext()
        try {
            val request = Request.Builder()
                .url(PlaylistSource.tidyLink(url))
                .header("User-Agent", userAgent.ifBlank { XtreamClient.DEFAULT_UA })
                .header("Accept", "*/*")
                .header("Accept-Encoding", "gzip")
                .get()
                .build()
            (if (dir == LiveTvDirs.EPG) guideHttp else playlistHttp).newCall(request).execute().use { response ->
                if (checkPlaylist && (response.code == 403 || response.code == 406)) {
                    throw NotAPlaylistException("an error (${XtreamClient.httpError(response.code)})")
                }
                if (!response.isSuccessful) throw HttpStatusException(response.code, XtreamClient.httpError(response.code))
                val raw = response.body?.byteStream() ?: error("Empty response")
                // Whatever came down (gzip from the server, a .gz file, or plain text) is stored
                // compressed, so reading it back is always the same.
                val plain = unzipIfNeeded(BufferedInputStream(raw, IO_CHUNK))
                    .let { if (checkPlaylist && !it.markSupported()) BufferedInputStream(it, IO_CHUNK) else it }
                if (checkPlaylist) notAPlaylist(plain)?.let { throw NotAPlaylistException(it) }
                var total = 0L
                GZIPOutputStream(tmp.outputStream().buffered(IO_CHUNK), IO_CHUNK).use { out ->
                    val buf = ByteArray(IO_CHUNK)
                    while (true) {
                        context.ensureActive()
                        val n = plain.read(buf)
                        if (n < 0) break
                        if (n == 0) continue
                        out.write(buf, 0, n)
                        total += n
                        onProgress?.invoke(total)
                    }
                }
                if (total == 0L) error("Empty response")
            }
            publish(tmp, target)
        } catch (e: Exception) {
            if (e is CancellationException || e is NotAPlaylistException || e is HttpStatusException) throw e
            throw IllegalStateException(describe(e), e)
        } finally {
            tmp.delete()
        }
    }

    actual fun writeText(dir: String, name: String, text: String): Boolean {
        val target = file(dir, name)
        val tmp = File(target.parentFile, "$name.tmp")
        contentStamps.forget(tmp)
        return try {
            GZIPOutputStream(tmp.outputStream().buffered(IO_CHUNK), IO_CHUNK).use { it.write(text.toByteArray()) }
            publish(tmp, target)
        } finally {
            tmp.delete()
        }
    }

    actual suspend fun writeTextStream(
        dir: String,
        name: String,
        publish: (() -> Unit) -> Unit,
        producer: suspend ((String) -> Unit) -> Unit,
    ): Boolean = withContext(Dispatchers.IO) {
        val target = file(dir, name)
        val tmp = File(target.parentFile, "$name.stalker.tmp")
        contentStamps.forget(tmp)
        val context = currentCoroutineContext()
        try {
            GZIPOutputStream(tmp.outputStream().buffered(IO_CHUNK), IO_CHUNK).bufferedWriter(Charsets.UTF_8).use { writer ->
                producer {
                    context.ensureActive()
                    writer.write(it)
                }
            }
            val changed = !target.isFile || !sameDecoded(target, tmp)
            val stamp = contentStamps.stamp(tmp)
            publish { commit(tmp, target, stamp) }
            changed
        } finally {
            tmp.delete()
        }
    }

    actual fun <T> readChunks(dir: String, name: String, block: (Sequence<String>) -> T): T? {
        val source = file(dir, name)
        if (!source.isFile) return null
        val plain = unzipIfNeeded(BufferedInputStream(source.inputStream(), IO_CHUNK))
        return InputStreamReader(plain, Charsets.UTF_8).use { reader ->
            val buf = CharArray(256 * 1024)
            block(
                generateSequence {
                    val n = reader.read(buf)
                    if (n < 0) null else String(buf, 0, n)
                },
            )
        }
    }

    actual fun readSmall(dir: String, name: String): String? {
        if (dir == LiveTvDirs.STATE && name in atomicSmallNames) return readSmallAtomic(dir, name, MAX_SMALL_BYTES)
        return file(dir, name).takeIf { it.isFile }?.let { runCatching { it.readText() }.getOrNull() }
    }

    actual fun writeSmall(dir: String, name: String, text: String) {
        if (dir == LiveTvDirs.STATE && name in atomicSmallNames) {
            check(writeSmallAtomic(dir, name, text)) { "Couldn't save Live TV data" }
        } else {
            runCatching { file(dir, name).writeText(text) }
        }
    }

    actual fun readSmallAtomic(dir: String, name: String, maxBytes: Int): String? = smallLock.withLock {
        if (dir != LiveTvDirs.STATE || name !in atomicSmallNames || maxBytes !in 1..MAX_SMALL_BYTES) return@withLock null
        val target = file(dir, name)
        if (!target.isFile || target.length() > maxBytes) return@withLock null
        runCatching { target.readBytes().decodeToString(throwOnInvalidSequence = true) }.getOrNull()
    }

    actual fun writeSmallAtomic(dir: String, name: String, text: String, canCommit: () -> Boolean): Boolean = smallLock.withLock {
        if (dir != LiveTvDirs.STATE || name !in atomicSmallNames) return@withLock false
        val bytes = text.encodeToByteArray().takeIf { it.size <= MAX_SMALL_BYTES } ?: return@withLock false
        val target = file(dir, name)
        val staged = File(target.parentFile, "$name.atomic.tmp")
        try {
            if (!canCommit()) return@withLock false
            FileOutputStream(staged).use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            if (!canCommit()) return@withLock false
            moveReplacing(staged, target)
            target.length() == bytes.size.toLong() && readSmallAtomic(dir, name, MAX_SMALL_BYTES) == text
        } catch (_: Exception) {
            false
        } finally {
            staged.delete()
        }
    }

    actual val deviceName: String by lazy {
        System.getenv("COMPUTERNAME")?.takeIf { it.isNotBlank() }
            ?: runCatching { InetAddress.getLocalHost().hostName }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: "PC"
    }

    /** Puts a finished download in place. True when its content differs from what was there. */
    private fun publish(tmp: File, target: File): Boolean {
        val changed = !target.isFile || !sameDecoded(target, tmp)
        commit(tmp, target, contentStamps.stamp(tmp))
        return changed
    }

    private fun commit(tmp: File, target: File, stamp: String) {
        moveReplacing(tmp, target)
        // Touch it so "last updated" is now even when the content didn't change.
        target.setLastModified(System.currentTimeMillis())
        contentStamps.remember(target, stamp)
    }

    /**
     * Swaps [source] in for [target]. Windows refuses while another thread still reads the old file (a
     * guide being rebuilt from it), so that is retried for a moment before giving up.
     */
    private fun moveReplacing(source: File, target: File) {
        var attempt = 0
        while (true) {
            try {
                try {
                    Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
                return
            } catch (e: FileSystemException) {
                if (++attempt >= 20 || !source.isFile) throw e
                Thread.sleep(100)
            }
        }
    }

    private fun sameDecoded(a: File, b: File): Boolean = runCatching {
        contentStamps.stamp(a) == contentStamps.stamp(b)
    }.getOrDefault(false)

    /** A gzip stream is read through; anything else is handed back as is. */
    private fun unzipIfNeeded(input: BufferedInputStream): InputStream {
        input.mark(2)
        val zipped = input.read() == 0x1f && input.read() == 0x8b
        input.reset()
        return if (zipped) GZIPInputStream(input, IO_CHUNK) else input
    }

    /**
     * Looks at the start of a (plain, unzipped) download, leaving it unread, and says what it is when
     * it's clearly not an M3U: a video or other binary file, or a web page. Anything else, including
     * lists without the usual header, is let through.
     */
    private fun notAPlaylist(input: InputStream): String? {
        if (!input.markSupported()) return null
        val peekSize = 16 * 1024
        input.mark(peekSize + 1)
        val raw = input.readNBytes(peekSize)
        input.reset()
        if (raw.isEmpty()) return null // reported as an empty response
        val text = String(raw, Charsets.UTF_8)
        if (text.contains("#EXTM3U", ignoreCase = true) || text.contains("#EXTINF", ignoreCase = true)) return null
        val binary = (0 until minOf(raw.size, 1024)).any { (raw[it].toInt() and 0xff) < 0x09 }
        if (binary) return "a video or other file"
        if (text.trimStart('\uFEFF', ' ', '\t', '\r', '\n').startsWith("<")) return "a web page"
        return null
    }

    private fun describe(e: Exception): String = when (e) {
        // Names the address that wasn't found: it can differ from the one typed in, when the
        // provider sends the app on to another server.
        is UnknownHostException -> "Couldn't find the provider's server${missingHost(e)}. Check the address, your internet, or try again later."
        is SocketTimeoutException -> "The provider took too long to answer (timeout). It may be busy; try again later."
        is ConnectException -> "Couldn't connect to the provider's server."
        is SSLException -> "Secure connection to the provider failed."
        is IllegalArgumentException -> "That isn't a valid web address."
        else -> e.message ?: e.javaClass.simpleName
    }

    /** " (cdn.example.com)" from Java's "No such host is known (cdn.example.com)", or "" when it names none. */
    private fun missingHost(e: Exception): String {
        val message = e.message.orEmpty()
        val host = when {
            '"' in message -> message.substringAfter('"').substringBefore('"')
            '(' in message -> message.substringAfterLast('(').substringBefore(')')
            else -> message.substringBefore(':').trim()
        }
        return if (host.isNotEmpty() && '.' in host && host.length <= 100 && host.none { it.isWhitespace() }) " ($host)" else ""
    }
}
