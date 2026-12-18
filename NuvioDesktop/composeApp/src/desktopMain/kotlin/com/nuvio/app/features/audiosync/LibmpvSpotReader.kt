package com.nuvio.app.features.audiosync

import co.touchlab.kermit.Logger
import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.features.player.desktop.DesktopHostOs
import com.nuvio.app.features.player.desktop.NativePlayerBridge
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

@Suppress("FunctionName")
private interface LibMpv : Library {
    fun mpv_create(): Pointer?
    fun mpv_initialize(ctx: Pointer): Int
    fun mpv_set_option_string(ctx: Pointer, name: String, data: String): Int
    fun mpv_command(ctx: Pointer, args: Array<String?>): Int
    fun mpv_wait_event(ctx: Pointer, timeout: Double): Pointer
    fun mpv_get_property_string(ctx: Pointer, name: String): Pointer?
    fun mpv_free(data: Pointer)
    fun mpv_terminate_destroy(ctx: Pointer)
}

internal object LibmpvSpotReader : AudioSyncSpotReader {
    private const val SAMPLE_RATE = 16_000
    private const val BYTES_PER_SAMPLE = 4
    private const val CHUNK_SAMPLES = SAMPLE_RATE // 1 s chunks
    private const val STREAM_STEP_BYTES = CHUNK_SAMPLES * BYTES_PER_SAMPLE
    private const val READAHEAD_MS = 2_000L
    private const val MAX_SEEK_MISS_MS = 30_000L
    private const val MIN_SPEED_RATIO = 3.0
    private const val WAIT_SECONDS = 0.08

    private const val EVENT_SHUTDOWN = 1
    private const val EVENT_END_FILE = 7
    private const val EVENT_FILE_LOADED = 8
    private const val EVENT_PLAYBACK_RESTART = 21

    private val log = Logger.withTag("NuvioAudioSync")

    private val mpv: LibMpv? by lazy {
        runCatching { candidates() }.getOrDefault(emptyList()).firstNotNullOfOrNull { path ->
            runCatching {
                Native.load(path, LibMpv::class.java, mapOf(Library.OPTION_STRING_ENCODING to "UTF-8"))
            }.getOrNull()
        }.also { if (it == null) log.w { "libmpv is not available for audio sampling" } }
    }

    private fun candidates(): List<String> {
        NativePlayerBridge.ensureLoaded()
        val directory = NativePlayerBridge.nativeLibraryDirectory
        return when (DesktopHostOs.current) {
            DesktopHostOs.WINDOWS -> listOfNotNull(directory?.resolve("libmpv-2.dll")?.absolutePath, "libmpv-2.dll")
            DesktopHostOs.MACOS -> listOfNotNull(directory?.resolve("libmpv.2.dylib")?.absolutePath, "libmpv.2.dylib")
            DesktopHostOs.LINUX -> listOf("libmpv.so.2", "libmpv.so")
            DesktopHostOs.UNKNOWN -> emptyList()
        }
    }

    override fun isUnmetered(): Boolean = true

    override fun read(request: AudioSyncSpotRequest, sink: AudioSyncSpotSink): AudioSyncSpotResult {
        val library = mpv ?: return AudioSyncSpotResult(0, 0, "audio decoder unavailable")
        val directory = DesktopStorage.cacheDir.resolve("audiosync").toFile().also { it.mkdirs() }
        val startedAt = System.nanoTime()
        var bytes = 0L
        var sampled = 0
        var failure: String? = null
        var bytesPerMs = 0.0
        for ((index, spotStartMs) in request.spotsMs.withIndex()) {
            if (sink.isCancelled() || bytes >= request.maxBytes) break
            val share = max(0L, request.targetBytes - bytes) / (request.spotsMs.size - index)
            val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000.0
            val fast = bytesPerMs <= 0.0 || elapsedMs <= 0.0 ||
                bytes / elapsedMs >= MIN_SPEED_RATIO * bytesPerMs
            val pcm = File.createTempFile("spot", ".pcm", directory)
            try {
                val spot = readSpotStreaming(library, request, spotStartMs, pcm, sink) { rate ->
                    bytesPerMs = rate
                    if (rate <= 0.0) return@readSpotStreaming request.spotMs
                    val budgetMs = ((min(share, request.maxBytes - bytes) / rate).toLong() - READAHEAD_MS)
                    when {
                        budgetMs >= request.spotMs -> request.spotMs
                        budgetMs >= request.minSpotMs -> budgetMs
                        fast -> request.minSpotMs
                        else -> 0L
                    }
                }
                if (spot.failure != null) {
                    failure = spot.failure
                    break
                }
                if (spot.decodedMs <= 0L) continue
                bytes += if (bytesPerMs > 0.0) ((spot.decodedMs + READAHEAD_MS) * bytesPerMs).toLong() else 0L
                if (spot.emittedSamples > 0) {
                    sampled++
                    sink.onSpotEnd()
                }
            } finally {
                pcm.delete()
            }
        }
        return AudioSyncSpotResult(sampled, bytes, failure)
    }

    private class Spot(val decodedMs: Long, val emittedSamples: Int, val failure: String?)

    /**
     * Decodes a spot using libmpv `ao=pcm` and **incrementally streams** 1-second PCM chunks to
     * [sink] as they arrive (instead of blocking until the entire 30s chunk finishes), stamped
     * with the **actual** post-seek `time-pos` so captions align tightly even on huge 4K MKVs.
     */
    private fun readSpotStreaming(
        library: LibMpv,
        request: AudioSyncSpotRequest,
        spotStartMs: Long,
        pcm: File,
        sink: AudioSyncSpotSink,
        lengthFor: (bytesPerMs: Double) -> Long,
    ): Spot {
        val handle = library.mpv_create() ?: return Spot(0, 0, "audio decoder unavailable")
        var actualStartMs = spotStartMs
        var emittedSamples = 0
        var lengthMs = request.spotMs
        val readBuf = ByteArray(STREAM_STEP_BYTES)

        fun drainAvailable(flushTail: Boolean) {
            if (sink.isCancelled()) return
            val availableSamples = (pcm.length() / BYTES_PER_SAMPLE).toInt()
            val pending = availableSamples - emittedSamples
            if (pending <= 0) return
            if (!flushTail && pending < CHUNK_SAMPLES) return
            runCatching {
                RandomAccessFile(pcm, "r").use { file ->
                    file.seek(emittedSamples.toLong() * BYTES_PER_SAMPLE)
                    while (emittedSamples < availableSamples) {
                        if (sink.isCancelled()) return
                        val remaining = availableSamples - emittedSamples
                        if (!flushTail && remaining < CHUNK_SAMPLES) break
                        val count = min(CHUNK_SAMPLES, remaining)
                        file.readFully(readBuf, 0, count * BYTES_PER_SAMPLE)
                        val samples = FloatArray(count)
                        ByteBuffer.wrap(readBuf, 0, count * BYTES_PER_SAMPLE)
                            .order(ByteOrder.LITTLE_ENDIAN)
                            .asFloatBuffer()
                            .get(samples, 0, count)
                        normalizeQuietDialogueZeroLatency(samples, count)
                        val timeUs = actualStartMs * 1_000L + emittedSamples * 1_000_000L / SAMPLE_RATE
                        sink.onPcm(samples, count, SAMPLE_RATE, timeUs)
                        emittedSamples += count
                    }
                }
            }
        }

        var failure: String? = null
        var terminated = false
        try {
            val options = buildList {
                add("config" to "no")
                add("terminal" to "no")
                add("idle" to "no")
                add("vid" to "no")
                add("sid" to "no")
                add("ytdl" to "no")
                add("load-scripts" to "no")
                add("audio-display" to "no")
                add("input-default-bindings" to "no")
                add("cache" to "yes")
                add("demuxer-max-bytes" to "24MiB")
                add("demuxer-readahead-secs" to "25")
                add("network-timeout" to "20")
                add("hr-seek" to "yes")
                add("ao" to "pcm")
                add("ao-pcm-file" to pcm.absolutePath)
                add("ao-pcm-waveheader" to "no")
                add("audio-format" to "float")
                add("audio-samplerate" to SAMPLE_RATE.toString())
                add("audio-channels" to "mono")
                add("audio-normalize-downmix" to "yes")
                // NOTE: Do NOT use lavfi dynaudnorm here — its Gaussian look-ahead window shifts PCM
                // timestamps by 1.5–2.5s and truncates chunk tails. Zero-latency RMS AGC runs in Kotlin instead.
                add("start" to seconds(spotStartMs))
                add("end" to seconds(spotStartMs + request.spotMs))
                request.audioLanguage?.takeIf { it.isNotBlank() }?.let { add("alang" to it) }
                request.headers.forEach { (name, value) ->
                    when {
                        name.equals("User-Agent", ignoreCase = true) -> add("user-agent" to value)
                        name.equals("Referer", ignoreCase = true) -> add("referrer" to value)
                        else -> add("http-header-fields-append" to "$name: $value")
                    }
                }
            }
            options.forEach { (name, value) -> library.mpv_set_option_string(handle, name, value) }
            if (library.mpv_initialize(handle) < 0) return Spot(0, 0, "audio decoder unavailable")
            library.mpv_command(handle, arrayOf("loadfile", request.url, null))
            var started = false
            while (true) {
                if (sink.isCancelled()) return Spot(0, emittedSamples, null)
                val event = library.mpv_wait_event(handle, WAIT_SECONDS).getInt(0)
                when (event) {
                    EVENT_FILE_LOADED -> {
                        if (property(library, handle, "seekable") == "no") {
                            failure = "stream cannot seek"
                            break
                        }
                        val size = property(library, handle, "file-size")?.toLongOrNull() ?: 0L
                        val durationMs = property(library, handle, "duration")?.toDoubleOrNull()?.times(1_000.0) ?: 0.0
                        lengthMs = lengthFor(if (size > 0 && durationMs > 0.0) size / durationMs else 0.0)
                        if (lengthMs <= 0L) break
                    }
                    EVENT_PLAYBACK_RESTART -> if (!started) {
                        started = true
                        val positionMs = property(library, handle, "time-pos")?.toDoubleOrNull()?.times(1_000.0)
                        if (positionMs != null) {
                            // ao=pcm decodes untimed at 50-100x realtime, so time-pos is already ahead
                            // by however much PCM has already been written. Subtract decodedMs to get sample-0 start!
                            val alreadyDecodedMs = pcm.length() / BYTES_PER_SAMPLE * 1_000.0 / SAMPLE_RATE
                            val estimatedStartMs = (positionMs - alreadyDecodedMs).coerceAtLeast(0.0)
                            if (abs(estimatedStartMs - spotStartMs) > MAX_SEEK_MISS_MS) {
                                failure = "stream cannot seek"
                                break
                            }
                        }
                    }
                    EVENT_END_FILE, EVENT_SHUTDOWN -> break
                }
                if (started) {
                    drainAvailable(flushTail = false)
                    if (pcm.length() / BYTES_PER_SAMPLE >= lengthMs * SAMPLE_RATE / 1_000) break
                }
            }
        } finally {
            library.mpv_terminate_destroy(handle)
            terminated = true
        }
        // After mpv closes and flushes the PCM file, emit any remaining buffered tail samples.
        if (failure == null && terminated && !sink.isCancelled()) {
            drainAvailable(flushTail = true)
        }
        val decodedMs = pcm.length() / BYTES_PER_SAMPLE * 1_000 / SAMPLE_RATE
        return Spot(min(decodedMs, lengthMs), emittedSamples, failure)
    }

    private fun property(library: LibMpv, handle: Pointer, name: String): String? {
        val value = library.mpv_get_property_string(handle, name) ?: return null
        return try {
            value.getString(0, "UTF-8")
        } finally {
            library.mpv_free(value)
        }
    }

    private fun seconds(ms: Long): String = String.format(Locale.ROOT, "%.3f", ms / 1_000.0)

    /**
     * Zero-latency adaptive dialogue gain (per 250 ms sub-window): boosts quiet 5.1 downmixed
     * speech up toward target RMS 0.14 (up to 6x gain) with soft knee limiting, while leaving
     * pure silence (< 0.003 RMS) untouched so Silero VAD never false-triggers on noise floor.
     */
    private fun normalizeQuietDialogueZeroLatency(samples: FloatArray, count: Int) {
        val window = SAMPLE_RATE / 4 // 250 ms
        var offset = 0
        while (offset < count) {
            val end = min(count, offset + window)
            var sumSq = 0.0
            for (i in offset until end) {
                val v = samples[i].toDouble()
                sumSq += v * v
            }
            val rms = kotlin.math.sqrt(sumSq / max(1, end - offset)).toFloat()
            if (rms in 0.003f..0.135f) {
                val gain = (0.14f / rms).coerceIn(1.0f, 6.0f)
                for (i in offset until end) {
                    val boosted = samples[i] * gain
                    // Smooth soft-clip above 0.90 to avoid harsh distortion
                    samples[i] = when {
                        boosted > 0.90f -> 0.90f + 0.09f * kotlin.math.tanh(((boosted - 0.90f) * 5f).toDouble()).toFloat()
                        boosted < -0.90f -> -0.90f + 0.09f * kotlin.math.tanh(((boosted + 0.90f) * 5f).toDouble()).toFloat()
                        else -> boosted
                    }
                }
            }
            offset = end
        }
    }
}
