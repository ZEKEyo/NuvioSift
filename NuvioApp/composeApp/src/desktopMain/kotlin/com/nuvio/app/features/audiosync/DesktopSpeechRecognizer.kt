package com.nuvio.app.features.audiosync

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.nuvio.app.features.audiosync.asr.AsrHotwordEncoder
import com.nuvio.app.features.audiosync.asr.AsrTokens
import com.nuvio.app.features.audiosync.asr.SpeechToText
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

private const val SPEECH_SAMPLE_RATE = 16_000

private class DesktopSpeechToText(files: DesktopAsrModel.RecognizerFiles, threads: Int) : SpeechToText {
    private val isParakeet = files.isParakeet
    private val hotwordEncoder: AsrHotwordEncoder? = if (isParakeet) {
        runCatching { AsrHotwordEncoder.fromTokensText(File(files.tokens).readText()) }.getOrNull()
    } else {
        null
    }

    private val recognizer = OfflineRecognizer(
        OfflineRecognizerConfig.builder()
            .setFeatureConfig(
                FeatureConfig.builder()
                    .setSampleRate(SPEECH_SAMPLE_RATE)
                    .setFeatureDim(80)
                    .build(),
            )
            .setOfflineModelConfig(
                OfflineModelConfig.builder()
                    .setTransducer(
                        OfflineTransducerModelConfig.builder()
                            .setEncoder(files.encoder)
                            .setDecoder(files.decoder)
                            .setJoiner(files.joiner)
                            .build(),
                    )
                    .setTokens(files.tokens)
                    .setNumThreads(if (isParakeet) maxOf(threads, 4) else threads)
                    .setModelType(files.modelType)
                    .setProvider(files.provider)
                    .build(),
            )
            .setDecodingMethod(if (isParakeet) "modified_beam_search" else "greedy_search")
            .setMaxActivePaths(4)
            .setHotwordsScore(AsrHotwordEncoder.PARAKEET_HOTWORDS_SCORE)
            .build(),
    )

    override fun transcribe(samples: FloatArray): List<Pair<Double, String>> =
        transcribe(samples, emptyList())

    override fun transcribe(samples: FloatArray, hotwords: Collection<String>): List<Pair<Double, String>> {
        if (samples.isEmpty()) return emptyList()
        val encoded = if (isParakeet && hotwords.isNotEmpty() && hotwordEncoder != null) {
            hotwordEncoder.encode(hotwords)
        } else {
            ""
        }
        val stream = if (encoded.isNotEmpty()) {
            runCatching { recognizer.createStream(encoded) }.getOrElse { recognizer.createStream() }
        } else {
            recognizer.createStream()
        }
        try {
            val normalized = normalizeGain(samples)
            stream.acceptWaveform(normalized, SPEECH_SAMPLE_RATE)
            recognizer.decode(stream)
            val result = recognizer.getResult(stream)
            return AsrTokens.merge(result.tokens.asList(), result.timestamps.map { it.toDouble() })
        } finally {
            stream.release()
        }
    }

    private fun normalizeGain(samples: FloatArray): FloatArray {
        var peak = 0f
        for (s in samples) {
            val a = if (s < 0f) -s else s
            if (a > peak) peak = a
        }
        if (peak < 0.012f || peak >= 0.60f) return samples
        val gain = (0.78f / peak).coerceAtMost(12f)
        return FloatArray(samples.size) { i -> (samples[i] * gain).coerceIn(-0.98f, 0.98f) }
    }

    fun close() = recognizer.release()
}

internal object DesktopSharedRecognizer {
    private const val KEEP_AFTER_LAST_USE_MS = 3 * 60_000L

    private val lock = Any()
    private val closer = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "NuvioAsrRelease").apply { isDaemon = true }
    }
    private var recognizer: DesktopSpeechToText? = null
    private var users = 0
    private var pendingClose: ScheduledFuture<*>? = null

    fun acquire(): SpeechToText? = synchronized(lock) {
        pendingClose?.cancel(false)
        pendingClose = null
        val current = recognizer ?: run {
            val files = DesktopAsrModel.recognizerFiles() ?: return null
            val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 6)
            DesktopSpeechToText(files, threads).also { recognizer = it }
        }
        users++
        current
    }

    fun release() = synchronized(lock) {
        if (users == 0) return
        users--
        if (users > 0) return
        pendingClose = closer.schedule({
            synchronized(lock) {
                if (users == 0) {
                    recognizer?.close()
                    recognizer = null
                }
            }
        }, KEEP_AFTER_LAST_USE_MS, TimeUnit.MILLISECONDS)
    }

    fun resetNow() = synchronized(lock) {
        pendingClose?.cancel(false)
        pendingClose = null
        if (users == 0) {
            recognizer?.close()
            recognizer = null
        }
    }
}

internal object DesktopAudioSyncRecognizers : AudioSyncRecognizers {
    override fun isModelReady(): Boolean = DesktopAsrModel.isReady()

    override fun acquire(): SpeechToText? = DesktopSharedRecognizer.acquire()

    override fun release() {
        DesktopSharedRecognizer.release()
    }
}
