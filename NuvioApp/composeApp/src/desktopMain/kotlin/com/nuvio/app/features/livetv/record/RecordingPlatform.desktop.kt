package com.nuvio.app.features.livetv.record

import com.nuvio.app.core.network.DesktopIPv4FirstDns
import com.nuvio.app.core.window.DesktopNotifications
import com.nuvio.app.core.window.DesktopPower
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.sports.probe.LiveChannelProbeLease
import com.nuvio.app.features.livetv.stalker.StalkerMediaHttp
import com.nuvio.app.features.livetv.stalker.StalkerMediaPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.awt.SystemTray
import java.io.File
import java.io.FileOutputStream
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.text.Normalizer
import java.util.concurrent.TimeUnit

/** Live TV recordings on the PC. They run while the app is open (or in the tray). */
internal actual object RecordingPlatform {
    private const val MAX_PLAYLIST_BYTES = 1024L * 1024
    private val HLS_TYPES = setOf(
        "application/vnd.apple.mpegurl", "application/x-mpegurl", "application/mpegurl",
        "application/m3u8", "audio/mpegurl", "audio/x-mpegurl",
    )

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(DesktopIPv4FirstDns())
            .connectTimeout(20, TimeUnit.SECONDS)
            // A live stream never ends; only a stall counts as a failure.
            .readTimeout(45, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }
    private val storage = ManagedRecordingStorage(DesktopRecordingStorage::choices)
    private val alarms = DesktopAlarms()

    actual fun composeUnicode(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFC)

    actual val available: Boolean get() = true

    private fun root(): File? = runCatching { storage.captureRoot(LiveTvPreferences.currentSettings().recordingStorage) }.getOrNull()

    actual fun recordingsRoot(): String = root()?.absolutePath.orEmpty()
    actual fun storageChoices(): List<RecordingStorageChoice> = DesktopRecordingStorage.choices()
    actual fun usableSpaceAt(path: String): Long = storage.free(path)
    actual fun sameRecordingStorage(a: String, b: String): Boolean = storage.sameRoot(a, b)

    actual suspend fun moveRecording(
        recording: LiveTvRecording,
        destinationId: String,
        current: () -> Boolean,
        progress: (Long, Long) -> Unit,
        publish: (String) -> Boolean,
    ): RecordingMoveResult = withContext(Dispatchers.IO) {
        ManagedRecordingMove(storage).move(recording, destinationId, current, progress, publish)
    }

    actual fun listRecordingDirs(): List<String> = storage.directories()
    actual fun ownsRecordingDirectory(path: String, id: String): Boolean = storage.owns(path, id)

    actual fun readText(path: String): String? =
        File(path).takeIf { it.isFile }?.let { file -> runCatching { file.readText() }.getOrNull() }

    actual fun writeText(path: String, text: String) {
        val file = File(path)
        file.parentFile?.mkdirs()
        val staged = File(file.parentFile, file.name + ".tmp")
        try {
            staged.writeText(text)
            moveReplacing(staged, file)
        } finally {
            staged.delete()
        }
    }

    actual fun replaceText(path: String, expected: String, text: String) {
        val file = File(path)
        val staged = File.createTempFile(".info-rename-", ".tmp", file.parentFile)
        try {
            FileOutputStream(staged).use { out ->
                out.write(text.toByteArray(Charsets.UTF_8))
                out.fd.sync()
            }
            check(file.isFile && file.readText() == expected) { RecordingRename.CHANGED }
            runCatching { moveReplacing(staged, file) }.getOrElse { error("The recording's title couldn't be saved") }
        } finally {
            staged.delete()
        }
    }

    /** Windows refuses to replace a file another thread is reading; that is over in a moment. */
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
                Thread.sleep(50)
            }
        }
    }

    actual fun exists(path: String): Boolean = File(path).exists()

    actual fun deleteDir(path: String) {
        check(storage.owns(path, File(path).name)) { "Recording directory is not owned by this device" }
        File(path).deleteRecursively()
    }

    actual fun dirSize(path: String): Long = runCatching { File(path).listFiles()?.sumOf { it.length() } ?: 0L }.getOrDefault(0L)
    actual fun fileSize(path: String): Long = File(path).takeIf { it.isFile }?.length() ?: 0L
    actual fun usableSpace(): Long = root()?.usableSpace ?: 0L
    actual fun playUrl(path: String): String = File(path).toURI().toString()

    private fun request(url: String, headers: Map<String, String>): Request = Request.Builder().url(url)
        .apply { headers.forEach { (name, value) -> if (name.isNotBlank() && value.isNotBlank()) header(name, value) } }
        .get().build()

    private fun calls(mediaPolicy: StalkerMediaPolicy?): Call.Factory = mediaPolicy?.let(StalkerMediaHttp::calls) ?: http

    /** Runs [url]'s request on the IO thread; cancelling the recording also ends a read that is waiting for data. */
    @OptIn(InternalCoroutinesApi::class)
    private suspend fun <T> open(url: String, headers: Map<String, String>, mediaPolicy: StalkerMediaPolicy?, read: (Response) -> T): T =
        LiveChannelProbeLease.withMediaReader {
            withContext(Dispatchers.IO) {
                val call = calls(mediaPolicy).newCall(request(url, headers))
                val cancellation = currentCoroutineContext()[Job]?.invokeOnCompletion(onCancelling = true, invokeImmediately = true) {
                    if (it != null) call.cancel()
                }
                try {
                    call.execute().use { response ->
                        if (!response.isSuccessful) throw RecordingHttpError(response.code)
                        read(response)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (e is RecordingHlsResponse || e is RecordingContentError || e is RecordingHttpError) throw e
                    currentCoroutineContext().ensureActive()
                    throw IllegalStateException(describe(e), e)
                } finally {
                    cancellation?.dispose()
                }
            }
        }

    actual suspend fun download(
        url: String,
        headers: Map<String, String>,
        path: String,
        append: Boolean,
        shouldStop: () -> Boolean,
        mediaPolicy: StalkerMediaPolicy?,
        onProgress: (Long) -> Unit,
    ) = open(url, headers, mediaPolicy) { response ->
        val body = response.body ?: error("Empty response")
        requireMedia(response)
        val target = File(path).also { it.parentFile?.mkdirs() }
        body.byteStream().use { input ->
            FileOutputStream(target, append).buffered(256 * 1024).use { out ->
                val buffer = ByteArray(64 * 1024)
                var total = if (append) target.length() else 0L
                while (!shouldStop()) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (count == 0) continue
                    out.write(buffer, 0, count)
                    total += count
                    onProgress(total)
                }
            }
        }
    }

    /**
     * Looks at the start of the answer being saved, leaving it unread: an HLS playlist is handed over as
     * one, and a provider's error page is reported instead of being saved as if it were video.
     */
    private fun requireMedia(response: Response) {
        val body = response.body ?: return
        val source = body.source()
        source.request(512)
        val bytes = source.buffer.clone().readByteArray(minOf(source.buffer.size, 512L))
        val prefix = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF").trimStart()
        val type = body.contentType()?.toString()?.substringBefore(';')?.lowercase().orEmpty()
        val binary = (bytes.size > 376 && listOf(0, 188, 376).all { bytes[it] == 0x47.toByte() }) ||
            (bytes.size >= 8 && bytes.copyOfRange(4, 8).toString(Charsets.US_ASCII) in setOf("ftyp", "styp")) ||
            (bytes.size >= 4 && bytes.take(4) == listOf(0x1a, 0x45, 0xdf, 0xa3).map { it.toByte() })
        val hlsHint = type in HLS_TYPES || response.request.url.encodedPath.endsWith(".m3u8", ignoreCase = true)
        if (!binary && prefix.startsWith("#EXTM3U")) {
            if (source.request(MAX_PLAYLIST_BYTES + 1)) throw RecordingContentError("The provider's HLS playlist is too large")
            val text = source.readUtf8().removePrefix("\uFEFF").trimStart()
            if (!text.startsWith("#EXTM3U")) throw RecordingContentError("The provider returned an invalid HLS playlist")
            throw RecordingHlsResponse(text, response.request.url.toString())
        }
        val readable = prefix.none { it == '\uFFFD' || (it.code < 32 && !it.isWhitespace()) }
        val jsonStart = prefix.drop(1).trimStart().firstOrNull()
        val json = (prefix.startsWith("{") && jsonStart in listOf('"', '}')) ||
            (prefix.startsWith("[") && jsonStart in listOf('"', '{', '[', ']'))
        val page = type == "text/html" || type == "application/json" || type == "text/json" || json ||
            prefix.startsWith("<!doctype html", ignoreCase = true) || prefix.startsWith("<html", ignoreCase = true)
        if (!binary && readable && (hlsHint || page)) {
            throw RecordingContentError(
                if (hlsHint) "The provider returned an invalid HLS playlist"
                else "The provider returned an error page instead of video",
            )
        }
    }

    actual suspend fun fetchText(url: String, headers: Map<String, String>, mediaPolicy: StalkerMediaPolicy?): String =
        fetchTextAt(url, headers, mediaPolicy).first

    actual suspend fun fetchTextAt(url: String, headers: Map<String, String>, mediaPolicy: StalkerMediaPolicy?): Pair<String, String> =
        open(url, headers, mediaPolicy) { response ->
            val body = response.body ?: error("Empty response")
            body.string() to response.request.url.toString()
        }

    private fun describe(e: Exception): String = when (e) {
        is UnknownHostException -> "Couldn't find the provider's server"
        is SocketTimeoutException -> "The provider stopped sending (timeout)"
        is ConnectException -> "Couldn't connect to the provider's server"
        else -> "The recording connection could not be opened"
    }

    actual fun keepAlive(active: Boolean) = DesktopPower.keepAwake(active)

    actual suspend fun scheduleAlarm(id: String, atMs: Long, current: () -> Boolean): Boolean {
        if (!current()) return false
        alarms.schedule(id, atMs)
        if (!current()) {
            alarms.cancel(id)
            return false
        }
        return true
    }

    actual suspend fun scheduleCalendarAlarm(id: String, atMs: Long, current: () -> Boolean): Boolean = scheduleAlarm(id, atMs, current)

    actual suspend fun reconcileAlarmRequests(scope: LocalAlarmScope, desiredIds: Set<String>) = alarms.retain(scope, desiredIds)

    actual fun cancelAlarm(id: String) = alarms.cancel(id)
    actual fun canScheduleExact(): Boolean = true
    actual fun requestExactAlarms() = Unit
    actual fun notificationsAllowed(): Boolean = SystemTray.isSupported()

    actual fun notify(id: String, title: String, text: String) = DesktopNotifications.show(title, text)

    actual fun notifyReminder(id: String, title: String, text: String, openUrl: String?, important: Boolean) =
        DesktopNotifications.show(title, text, openUrl)

    /** Windows takes its own notifications away. */
    actual fun cancelNotification(id: String) = Unit

    actual fun online(): Boolean = true
}
