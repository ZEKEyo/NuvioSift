package com.nuvio.app.features.sift

import androidx.compose.ui.graphics.ImageBitmap
import com.nuvio.app.features.sift.dubtitle.DubtitleMemory
import com.nuvio.app.features.sift.dubtitle.SiftShowKnowledge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal expect fun siftSleepMs(ms: Long)

internal expect fun isSiftSpeechModelReady(): Boolean

/** True when the OS reports the device is getting hot (iPhone thermal state serious or worse). */
internal expect fun siftDeviceRunningHot(): Boolean

internal data class SiftDiskUsage(
    val parakeetBytes: Long = 0L,
    val compactBytes: Long = 0L,
    val tempSubtitleFiles: Int = 0,
    val tempSubtitleBytes: Long = 0L,
)

internal expect fun readSiftDiskUsage(): SiftDiskUsage

internal expect fun clearSiftTempSubtitles(): Int

internal expect fun siftAiProofreaderStatus(): String

internal expect fun runSiftAiProofread(instructions: String, prompt: String): String?

internal expect fun siftFormatLocalClock(epochMs: Long): String

internal expect fun siftGrabSeekThumbnailJpeg(
    url: String,
    headers: Map<String, String>,
    positionMs: Long,
): ByteArray?

/** Decodes a JPEG/PNG [ByteArray] directly into a Compose [ImageBitmap] (avoids Coil ByteArray gaps on iOS/Skiko). */
internal expect fun siftDecodeImageBitmap(bytes: ByteArray): ImageBitmap?

/** Diagnostics events saved to disk, so a session that froze and had to be force-closed can still be exported. */
internal expect fun siftReadDiagnosticsLog(): String?

internal expect fun siftWriteDiagnosticsLog(text: String)

private val seekThumbnailGate = Mutex()

/**
 * One seek thumbnail at a time. Each grab opens the stream again and decodes a keyframe (on iPhone
 * a 4K keyframe in software), and scrubbing used to start a new grab for every 2 s of the bar while
 * the earlier ones were still running. Callers still waiting are dropped when the user moves on.
 */
internal suspend fun siftGrabSeekThumbnailBitmap(
    url: String,
    headers: Map<String, String>,
    positionMs: Long,
): ImageBitmap? = seekThumbnailGate.withLock {
    if (siftDeviceRunningHot()) return@withLock null
    withContext(Dispatchers.Default) {
        runCatching {
            siftGrabSeekThumbnailJpeg(url, headers, positionMs)?.let { siftDecodeImageBitmap(it) }
        }.getOrNull()
    }
}

/**
 * In-memory storyboard thumbnail cache (seconds -> Base64 JPEG data URL) shared between Desktop's
 * background storyboard pre-generator and the player's seek-bar hover preview for 0 ms thumbnails.
 */
internal object SiftStoryboardCache {
    private val lock = kotlinx.atomicfu.locks.SynchronizedObject()
    private var activeUrl: String = ""
    private val frames = LinkedHashMap<Long, String>()
    private val _revision = kotlinx.coroutines.flow.MutableStateFlow(0)
    val revision: kotlinx.coroutines.flow.StateFlow<Int> = _revision

    fun resetForUrl(url: String) {
        kotlinx.atomicfu.locks.synchronized(lock) {
            if (activeUrl == url) return
            activeUrl = url
            frames.clear()
        }
        _revision.value = _revision.value + 1
    }

    fun put(url: String, sec: Long, dataUrl: String) {
        kotlinx.atomicfu.locks.synchronized(lock) {
            if (activeUrl != url) {
                activeUrl = url
                frames.clear()
            }
            if (frames.size >= 160 && sec !in frames) {
                frames.keys.firstOrNull()?.let { frames.remove(it) }
            }
            frames[sec] = dataUrl
        }
        _revision.value = _revision.value + 1
    }

    /** Returns `(matchedSec, dataUrl)` for the closest cached frame within [maxDeltaSec], or null. */
    fun nearest(url: String, targetSec: Long, maxDeltaSec: Long = 300L): Pair<Long, String>? =
        kotlinx.atomicfu.locks.synchronized(lock) {
            if (activeUrl != url || frames.isEmpty()) return null
            var bestSec = -1L
            var bestDist = Long.MAX_VALUE
            var bestVal: String? = null
            for ((sec, data) in frames) {
                val d = kotlin.math.abs(sec - targetSec)
                if (d < bestDist) {
                    bestDist = d
                    bestSec = sec
                    bestVal = data
                }
            }
            if (bestVal != null && bestDist <= maxDeltaSec) bestSec to bestVal else null
        }

    fun countForUrl(url: String): Int =
        kotlinx.atomicfu.locks.synchronized(lock) {
            if (activeUrl == url) frames.size else 0
        }
}

/** Formats a live finish time ("Ends 9:42 PM") from remaining duration & playback speed. */
internal fun siftFormatEndsAt(
    positionMs: Long,
    durationMs: Long,
    playbackSpeed: Float,
    nowEpochMs: Long,
): String? {
    if (durationMs <= 0L) return null
    val speed = if (playbackSpeed > 0.1f && playbackSpeed <= 8f) playbackSpeed else 1f
    val remainingMs = ((durationMs - positionMs).coerceAtLeast(0L) / speed).toLong()
    val clock = siftFormatLocalClock(nowEpochMs + remainingMs).trim()
    return if (clock.isNotEmpty()) "Ends $clock" else null
}

data class SiftStorageSnapshot(
    val parakeetBytes: Long = 0L,
    val compactBytes: Long = 0L,
    val tempSubtitleFiles: Int = 0,
    val tempSubtitleBytes: Long = 0L,
    val knowledgeShows: Int = 0,
    val knowledgeTerms: Int = 0,
    val knowledgeBytes: Long = 0L,
    val memoryEpisodes: Int = 0,
    val memoryBytes: Long = 0L,
    val lastUsedEntries: Int = 0,
    val lastUsedBytes: Long = 0L,
) {
    val totalCacheBytes: Long
        get() = tempSubtitleBytes + knowledgeBytes + memoryBytes + lastUsedBytes

    val totalBytes: Long
        get() = parakeetBytes + compactBytes + totalCacheBytes
}

internal fun readSiftStorageSnapshot(): SiftStorageSnapshot {
    val disk = runCatching { readSiftDiskUsage() }.getOrDefault(SiftDiskUsage())
    val (kShows, kTerms, kBytes) = runCatching { SiftShowKnowledge.storageStats() }.getOrDefault(Triple(0, 0, 0L))
    val (mEpisodes, mBytes) = runCatching { DubtitleMemory.storageStats() }.getOrDefault(0 to 0L)
    val (lEntries, lBytes) = runCatching { SiftLastUsed.storageStats() }.getOrDefault(0 to 0L)
    return SiftStorageSnapshot(
        parakeetBytes = disk.parakeetBytes,
        compactBytes = disk.compactBytes,
        tempSubtitleFiles = disk.tempSubtitleFiles,
        tempSubtitleBytes = disk.tempSubtitleBytes,
        knowledgeShows = kShows,
        knowledgeTerms = kTerms,
        knowledgeBytes = kBytes,
        memoryEpisodes = mEpisodes,
        memoryBytes = mBytes,
        lastUsedEntries = lEntries,
        lastUsedBytes = lBytes,
    )
}

internal fun clearAllSiftCacheKeepingModels() {
    runCatching { clearSiftTempSubtitles() }
    runCatching { SiftShowKnowledge.clearAll() }
    runCatching { DubtitleMemory.clearAll() }
    runCatching { SiftLastUsed.clearAll() }
    SiftDiagnostics.record("Storage", "cleared all Sift cache (kept speech models)")
}

internal fun formatSiftBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1.0) return "$bytes B"
    val mb = kb / 1024.0
    if (mb < 1.0) return "${kb.toInt()} KB"
    val tenths = ((mb * 10.0) + 0.5).toLong()
    return if (tenths >= 100L) "${tenths / 10} MB" else "${tenths / 10}.${tenths % 10} MB"
}
