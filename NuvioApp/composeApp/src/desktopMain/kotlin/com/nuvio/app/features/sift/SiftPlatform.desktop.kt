package com.nuvio.app.features.sift

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.features.audiosync.DesktopAsrModel
import com.nuvio.app.features.audiosync.SubtitleSyncStatus
import com.nuvio.app.features.player.desktop.DesktopHostOs
import com.nuvio.app.features.player.desktop.NativePlayerBridge
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.text.DateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

internal actual fun siftSleepMs(ms: Long) {
    if (ms > 0L) runCatching { Thread.sleep(ms) }
}

internal actual fun siftDeviceRunningHot(): Boolean = false

internal actual fun isSiftSpeechModelReady(): Boolean =
    SubtitleSyncStatus.speechModel.value.downloaded || DesktopAsrModel.isReady()

internal actual fun readSiftDiskUsage(): SiftDiskUsage {
    val (pro, compact, _) = DesktopAsrModel.diskUsageBytes()
    val dir = DesktopStorage.cacheDir.resolve("subtitles").toFile()
    var subFiles = 0
    var subBytes = 0L
    if (dir.isDirectory) {
        dir.listFiles()?.filter { it.isFile }?.forEach {
            subFiles++
            subBytes += it.length()
        }
    }
    return SiftDiskUsage(
        parakeetBytes = pro,
        compactBytes = compact,
        tempSubtitleFiles = subFiles,
        tempSubtitleBytes = subBytes,
    )
}

internal actual fun clearSiftTempSubtitles(): Int {
    val dir = DesktopStorage.cacheDir.resolve("subtitles").toFile()
    if (!dir.isDirectory) return 0
    var removed = 0
    dir.listFiles()?.filter { it.isFile }?.forEach {
        if (it.delete()) removed++
    }
    return removed
}

internal actual fun siftAiProofreaderStatus(): String = "unsupported"

internal actual fun runSiftAiProofread(instructions: String, prompt: String): String? = null

internal actual fun siftFormatLocalClock(epochMs: Long): String = runCatching {
    DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(epochMs))
}.getOrDefault("")

@Suppress("FunctionName")
private interface DesktopThumbLibMpv : Library {
    fun mpv_create(): Pointer?
    fun mpv_initialize(ctx: Pointer): Int
    fun mpv_set_option_string(ctx: Pointer, name: String, data: String): Int
    fun mpv_command(ctx: Pointer, args: Array<String?>): Int
    fun mpv_wait_event(ctx: Pointer, timeout: Double): Pointer
    fun mpv_terminate_destroy(ctx: Pointer)
}

private val desktopThumbMpv: DesktopThumbLibMpv? by lazy {
    runCatching {
        NativePlayerBridge.ensureLoaded()
        val dir = NativePlayerBridge.nativeLibraryDirectory
        val candidates = when (DesktopHostOs.current) {
            DesktopHostOs.WINDOWS -> listOfNotNull(dir?.resolve("libmpv-2.dll")?.absolutePath, "libmpv-2.dll")
            DesktopHostOs.MACOS -> listOfNotNull(dir?.resolve("libmpv.2.dylib")?.absolutePath, "libmpv.2.dylib")
            DesktopHostOs.LINUX -> listOf("libmpv.so.2", "libmpv.so")
            DesktopHostOs.UNKNOWN -> emptyList()
        }
        candidates.firstNotNullOfOrNull { path ->
            runCatching {
                Native.load(path, DesktopThumbLibMpv::class.java, mapOf(Library.OPTION_STRING_ENCODING to "UTF-8"))
            }.getOrNull()
        }
    }.getOrNull()
}

/**
 * Persistent, warm libmpv keyframe grabber for Desktop.
 *
 * Keeps ONE open HTTP/demuxer session (and parsed MKV Cues table) per `sourceUrl` so grabbing
 * frames while hovering/scrubbing or scanning for adult scenes only does a fast keyframe seek +
 * `frame-step` instead of cold-starting a new libmpv process every time.
 */
internal object DesktopFastFrameGrabber {
    private const val EVENT_SHUTDOWN = 1
    private const val EVENT_END_FILE = 7
    private const val EVENT_FILE_LOADED = 8
    private const val EVENT_PLAYBACK_RESTART = 21

    private val lock = Any()
    private val storyboardScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var storyboardJob: Job? = null
    private val latestRequestId = AtomicLong(0L)
    private var activeUrl: String? = null
    private var activeHeadersKey: String? = null
    private var activeHandle: Pointer? = null
    private var activeOutDir: File? = null
    private var activeScale: String = "240:-2"
    private var loaded: Boolean = false

    fun prewarm(url: String, headers: Map<String, String>) {
        if (!isSupportedUrl(url)) return
        synchronized(lock) {
            ensureSessionLocked(url, headers, "240:-2")
        }
    }

    /**
     * Background storyboard pre-generator (YouTube/Plex style): extracts ~40 evenly-spaced
     * keyframe thumbnails across the entire movie/episode in binary-refinement order (50%, 25%,
     * 75%, 12.5%, ...) and caches them in [SiftStoryboardCache] + disk so hovering anywhere on
     * the seek bar shows an instant 0 ms thumbnail!
     */
    fun startStoryboardPreload(
        url: String,
        headers: Map<String, String>,
        durationMsProvider: () -> Long,
    ) {
        storyboardJob?.cancel()
        if (!isSupportedUrl(url)) return
        SiftStoryboardCache.resetForUrl(url)
        storyboardJob = storyboardScope.launch {
            val cacheDir = storyboardDiskDir(url)
            // 1. Immediately hydrate any frames already cached on disk from an earlier watch session!
            if (cacheDir.isDirectory) {
                cacheDir.listFiles()?.forEach { f ->
                    if (!isActive) return@launch
                    val sec = f.nameWithoutExtension.toLongOrNull() ?: return@forEach
                    val bytes = runCatching { f.readBytes() }.getOrNull() ?: return@forEach
                    if (bytes.size > 120) {
                        SiftStoryboardCache.put(url, sec, "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(bytes))
                    }
                }
            }

            // Wait briefly for main playback + duration to settle before opening the storyboard grabber.
            delay(2_000L)
            var durMs = durationMsProvider()
            var waits = 0
            while (durMs <= 10_000L && waits < 20 && isActive) {
                delay(500L)
                durMs = durationMsProvider()
                waits++
            }
            if (durMs <= 10_000L || !isActive) return@launch

            val totalSec = (durMs / 1_000L).coerceAtLeast(10L)
            val slotCount = when {
                totalSec >= 5_400L -> 48 // ~90+ min movie: every ~2-3 min
                totalSec >= 1_800L -> 36 // 30-90 min: every ~1-2 min
                else -> 24               // <30 min anime: every ~30-60 s
            }
            val orderedFractions = buildBinaryOrderFractions(slotCount)
            cacheDir.mkdirs()
            val dedupSec = (totalSec / 12L).coerceIn(1L, 4L)
            val edgeMarginSec = if (totalSec <= 25L) 1L else 2L

            for (frac in orderedFractions) {
                if (!isActive) break
                val sec = ((totalSec * frac).toLong()).coerceIn(edgeMarginSec, (totalSec - edgeMarginSec).coerceAtLeast(edgeMarginSec))
                if (SiftStoryboardCache.nearest(url, sec, maxDeltaSec = dedupSec) != null) continue
                val diskFile = File(cacheDir, "$sec.jpg")
                val jpeg = if (diskFile.isFile && diskFile.length() > 120L) {
                    runCatching { diskFile.readBytes() }.getOrNull()
                } else {
                    grabJpegLowPriority(url, headers, sec * 1_000L)
                }
                if (jpeg != null && jpeg.size > 120) {
                    if (!diskFile.exists()) {
                        runCatching { diskFile.writeBytes(jpeg) }
                    }
                    SiftStoryboardCache.put(url, sec, "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(jpeg))
                }
                // Each grab decodes a full-size keyframe in software (4K on remuxes). Space them
                // out so the preview strip doesn't pin the CPU while the film starts.
                delay(600L)
            }
        }
    }

    private fun buildBinaryOrderFractions(count: Int): List<Double> {
        val out = ArrayList<Double>(count)
        val seen = HashSet<Int>()
        // BFS midpoints so within 3-5 grabs we cover the whole timeline evenly!
        val queue = ArrayDeque<Pair<Int, Int>>()
        queue.add(1 to count)
        while (queue.isNotEmpty() && out.size < count) {
            val (lo, hi) = queue.removeFirst()
            if (lo > hi) continue
            val mid = (lo + hi) / 2
            if (seen.add(mid)) {
                out.add(mid.toDouble() / (count + 1).toDouble())
            }
            if (lo <= mid - 1) queue.add(lo to (mid - 1))
            if (mid + 1 <= hi) queue.add((mid + 1) to hi)
        }
        return out
    }

    private fun storyboardDiskDir(url: String): File {
        // Key by filename/path stem (stripping volatile query/token params) so resuming a title hits disk cache!
        val stable = url.substringBefore('?').substringAfterLast('/').ifBlank { url.substringBefore('?') }
        val hash = stable.hashCode().toUInt().toString(16)
        return DesktopStorage.cacheDir.resolve("storyboards/$hash").toFile()
    }

    private fun grabJpegLowPriority(url: String, headers: Map<String, String>, positionMs: Long): ByteArray? {
        val beforeReq = latestRequestId.get()
        val lib = desktopThumbMpv ?: return null
        synchronized(lock) {
            // Yield immediately if user is actively hovering the seek bar!
            if (latestRequestId.get() != beforeReq) return null
            if (!ensureSessionLocked(url, headers, "240:-2")) return null
            if (latestRequestId.get() != beforeReq) return null
            val handle = activeHandle ?: return null
            val outDir = activeOutDir ?: return null
            outDir.listFiles()?.forEach { runCatching { it.delete() } }
            val targetSec = String.format(Locale.US, "%.3f", positionMs.coerceAtLeast(0L) / 1000.0)
            if (lib.mpv_command(handle, arrayOf("seek", targetSec, "absolute+keyframes", null)) < 0) {
                closeLocked()
                return null
            }
            var restarted = false
            val deadline = System.currentTimeMillis() + 2_800L
            while (System.currentTimeMillis() < deadline) {
                if (latestRequestId.get() != beforeReq) return null
                val evId = lib.mpv_wait_event(handle, 0.04).getInt(0)
                if (evId == EVENT_SHUTDOWN) { closeLocked(); return null }
                if (evId == EVENT_PLAYBACK_RESTART && !restarted) {
                    restarted = true
                    latestFinishedJpeg(outDir)?.let { return it }
                    lib.mpv_command(handle, arrayOf("frame-step", null))
                }
                if (restarted) {
                    latestFinishedJpeg(outDir)?.let { return it }
                }
            }
            return if (restarted) latestFinishedJpeg(outDir) else null
        }
    }

    fun release() {
        storyboardJob?.cancel()
        storyboardJob = null
        synchronized(lock) {
            closeLocked()
        }
    }

    fun grabJpeg(
        url: String,
        headers: Map<String, String>,
        positionMs: Long,
        scale: String = "240:-2",
        timeoutMs: Long = 3_500L,
    ): ByteArray? {
        if (!isSupportedUrl(url)) return null
        val lib = desktopThumbMpv ?: return null
        val reqId = latestRequestId.incrementAndGet()
        synchronized(lock) {
            if (reqId != latestRequestId.get()) return null
            if (!ensureSessionLocked(url, headers, scale)) return null
            if (reqId != latestRequestId.get()) return null
            val handle = activeHandle ?: return null
            val outDir = activeOutDir ?: return null

            // Clean any previous frame files so we strictly detect the newly sought frame.
            outDir.listFiles()?.forEach { runCatching { it.delete() } }

            val targetSec = String.format(Locale.US, "%.3f", positionMs.coerceAtLeast(0L) / 1000.0)
            if (lib.mpv_command(handle, arrayOf("seek", targetSec, "absolute+keyframes", null)) < 0) {
                closeLocked()
                return null
            }

            // Wait strictly for seek restart so a stale pre-seek frame can never leak through.
            var restarted = false
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                if (reqId != latestRequestId.get()) return null
                val evId = lib.mpv_wait_event(handle, 0.04).getInt(0)
                if (evId == EVENT_SHUTDOWN) {
                    closeLocked()
                    return null
                }
                if (evId == EVENT_PLAYBACK_RESTART && !restarted) {
                    restarted = true
                    val already = latestFinishedJpeg(outDir)
                    if (already != null) return already
                    lib.mpv_command(handle, arrayOf("frame-step", null))
                }
                if (restarted) {
                    val jpg = latestFinishedJpeg(outDir)
                    if (jpg != null) return jpg
                }
            }
            return if (restarted) latestFinishedJpeg(outDir) else null
        }
    }

    private fun latestFinishedJpeg(dir: File): ByteArray? {
        val file = dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".jpg", ignoreCase = true) && it.length() > 120L }
            ?.maxByOrNull { it.lastModified() }
            ?: return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        // Verify JPEG SOI (FF D8) and EOI (FF D9) markers so we never return a half-written image
        if (bytes.size < 120) return null
        val hasSoi = (bytes[0].toInt() and 0xFF) == 0xFF && (bytes[1].toInt() and 0xFF) == 0xD8
        val hasEoi = (bytes[bytes.size - 2].toInt() and 0xFF) == 0xFF && (bytes[bytes.size - 1].toInt() and 0xFF) == 0xD9
        return if (hasSoi && hasEoi) bytes else null
    }

    private fun ensureSessionLocked(url: String, headers: Map<String, String>, scale: String): Boolean {
        val headersKey = headers.entries.sortedBy { it.key }.joinToString("|") { "${it.key}=${it.value}" }
        if (activeHandle != null && loaded && activeUrl == url && activeHeadersKey == headersKey && activeScale == scale) {
            return true
        }
        closeLocked()
        val lib = desktopThumbMpv ?: return false
        val outDir = DesktopStorage.cacheDir.resolve("seek-thumbs/session-${System.nanoTime()}").toFile().also { it.mkdirs() }
        val ctx = lib.mpv_create() ?: run {
            outDir.deleteRecursively()
            return false
        }
        val opts = buildList {
            add("config" to "no")
            add("terminal" to "no")
            add("idle" to "yes")
            add("keep-open" to "yes")
            add("pause" to "yes")
            add("ytdl" to "no")
            add("load-scripts" to "no")
            add("input-default-bindings" to "no")
            add("ao" to "null")
            add("aid" to "no")
            add("sid" to "no")
            add("hwdec" to "no")
            add("vd-lavc-fast" to "yes")
            add("vd-lavc-skipframe" to "nonkey")
            add("vd-lavc-skiploopfilter" to "all")
            add("vd-lavc-threads" to "4")
            add("sws-fast" to "yes")
            add("hr-seek" to "no")
            add("cache" to "yes")
            add("demuxer-max-bytes" to "6MiB")
            add("demuxer-max-back-bytes" to "0")
            add("demuxer-readahead-secs" to "0")
            add("network-timeout" to "8")
            add("vo" to "image")
            add("vo-image-format" to "jpg")
            add("vo-image-jpeg-quality" to "72")
            add("vo-image-outdir" to outDir.absolutePath)
            add("vf" to "scale=$scale:flags=fast_bilinear")
            headers.entries.forEach { (k, v) ->
                when {
                    k.equals("User-Agent", ignoreCase = true) -> add("user-agent" to v)
                    k.equals("Referer", ignoreCase = true) -> add("referrer" to v)
                    else -> add("http-header-fields-append" to "$k: $v")
                }
            }
        }
        opts.forEach { (k, v) -> lib.mpv_set_option_string(ctx, k, v) }
        if (lib.mpv_initialize(ctx) < 0) {
            runCatching { lib.mpv_terminate_destroy(ctx) }
            outDir.deleteRecursively()
            return false
        }
        if (lib.mpv_command(ctx, arrayOf("loadfile", url, null)) < 0) {
            runCatching { lib.mpv_terminate_destroy(ctx) }
            outDir.deleteRecursively()
            return false
        }
        val deadline = System.currentTimeMillis() + 8_000L
        var fileLoaded = false
        while (System.currentTimeMillis() < deadline) {
            val evId = lib.mpv_wait_event(ctx, 0.05).getInt(0)
            if (evId == EVENT_FILE_LOADED) {
                fileLoaded = true
                break
            }
            if (evId == EVENT_END_FILE || evId == EVENT_SHUTDOWN) break
        }
        if (!fileLoaded) {
            runCatching { lib.mpv_terminate_destroy(ctx) }
            outDir.deleteRecursively()
            return false
        }
        activeHandle = ctx
        activeOutDir = outDir
        activeUrl = url
        activeHeadersKey = headersKey
        activeScale = scale
        loaded = true
        return true
    }

    private fun closeLocked() {
        val lib = desktopThumbMpv
        activeHandle?.let { h -> runCatching { lib?.mpv_terminate_destroy(h) } }
        activeHandle = null
        activeOutDir?.let { d -> runCatching { d.deleteRecursively() } }
        activeOutDir = null
        activeUrl = null
        activeHeadersKey = null
        loaded = false
    }

    private fun isSupportedUrl(url: String): Boolean =
        url.startsWith("http://", ignoreCase = true) ||
            url.startsWith("https://", ignoreCase = true) ||
            url.startsWith("file://", ignoreCase = true)
}

internal actual fun siftGrabSeekThumbnailJpeg(
    url: String,
    headers: Map<String, String>,
    positionMs: Long,
): ByteArray? = DesktopFastFrameGrabber.grabJpeg(
    url = url,
    headers = headers,
    positionMs = positionMs,
    scale = "240:-2",
)

internal actual fun siftDecodeImageBitmap(bytes: ByteArray): ImageBitmap? = runCatching {
    org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
}.getOrNull()

private fun desktopDiagnosticsLogFile(): File = DesktopStorage.cacheDir.resolve("sift_diagnostics.log").toFile()

internal actual fun siftReadDiagnosticsLog(): String? =
    runCatching { desktopDiagnosticsLogFile().takeIf { it.isFile }?.readText() }.getOrNull()

internal actual fun siftWriteDiagnosticsLog(text: String) {
    runCatching {
        val file = desktopDiagnosticsLogFile()
        file.parentFile?.mkdirs()
        file.writeText(text)
    }
}
