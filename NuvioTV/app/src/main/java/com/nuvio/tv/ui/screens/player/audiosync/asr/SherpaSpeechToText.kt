package com.nuvio.tv.ui.screens.player.audiosync.asr

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import java.io.File

/**
 * English speech recognition with sherpa-onnx (Apache-2.0) and an int8 Zipformer transducer
 * trained on GigaSpeech (podcasts and YouTube, close to film dialogue). Runs fully on-device.
 */
internal class SherpaSpeechToText(
    modelDir: File,
    threads: Int,
    /** Trades some speed for a smaller footprint (see [AsrModelFiles.provider]). */
    lowMemory: Boolean = false,
    /** Sift: allow listening for expected words (beam search with hotwords). */
    hotwords: Boolean = false,
) : SpeechToText, AutoCloseable {
    val modelFormat = AsrModelFiles.format(modelDir)
    val isParakeetModel = AsrModelFiles.isParakeet(modelDir)

    /**
     * Sift: the BPE vocabulary for Zipformer hotwords, OR the pure-Kotlin BPE encoder for
     * Parakeet TDT `modified_beam_search` per-stream anime cast & jargon hotwords.
     */
    private val bpeVocab: File? = if (hotwords && !isParakeetModel) runCatching { ensureBpeVocab(modelDir) }.getOrNull() else null
    private val parakeetHotwordEncoder: AsrHotwordEncoder? = if (isParakeetModel) {
        runCatching { AsrHotwordEncoder.fromTokensText(File(modelDir, AsrModel.TOKENS).readText()) }.getOrNull()
    } else {
        null
    }
    val supportsHotwords: Boolean get() = bpeVocab != null || parakeetHotwordEncoder != null

    private val recognizer = OfflineRecognizer(
        config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
            modelConfig = OfflineModelConfig(
                transducer = OfflineTransducerModelConfig(
                    encoder = File(modelDir, "encoder.int8.${modelFormat.extension}").absolutePath,
                    decoder = File(modelDir, "decoder.int8.${modelFormat.extension}").absolutePath,
                    joiner = File(modelDir, "joiner.int8.${modelFormat.extension}").absolutePath,
                ),
                tokens = File(modelDir, AsrModel.TOKENS).absolutePath,
                numThreads = if (isParakeetModel && !lowMemory) maxOf(threads, 4) else threads,
                modelType = if (isParakeetModel) AsrModelFiles.PARAKEET_MODEL_TYPE else AsrModelFiles.ZIPFORMER_MODEL_TYPE,
                provider = AsrModelFiles.provider(modelDir, modelFormat, lowMemory),
            ).also { model ->
                if (bpeVocab != null) {
                    model.modelingUnit = "bpe"
                    model.bpeVocab = bpeVocab.absolutePath
                }
            },
            decodingMethod = if (bpeVocab != null || isParakeetModel) "modified_beam_search" else "greedy_search",
            maxActivePaths = 4,
            hotwordsScore = if (isParakeetModel) AsrHotwordEncoder.PARAKEET_HOTWORDS_SCORE else HOTWORD_SCORE,
        ),
    )

    override fun transcribe(samples: FloatArray): List<Pair<Double, String>> {
        val stream = recognizer.createStream()
        try {
            stream.acceptWaveform(normalizeGain(samples), SAMPLE_RATE)
            recognizer.decode(stream)
            val result = recognizer.getResult(stream)
            return mergeTokens(result.tokens, result.timestamps)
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

    /**
     * Like [transcribe], but listens harder for [hotwords] (either anime cast/jargon terms for
     * Parakeet Pro via BPE encoding, or expected swear words for Zipformer).
     */
    override fun transcribe(samples: FloatArray, hotwords: Collection<String>): List<Pair<Double, String>> {
        if (!supportsHotwords || hotwords.isEmpty()) return transcribe(samples)
        val streamArg = if (isParakeetModel && parakeetHotwordEncoder != null) {
            parakeetHotwordEncoder.encode(hotwords)
        } else {
            hotwords
                .map { word ->
                    word.uppercase().filter { c -> c in 'A'..'Z' || c == '\'' || c == ' ' }
                        .split(' ').filter { it.isNotEmpty() }.joinToString(" ")
                }
                .filter { it.length >= 2 }
                .distinct()
                .joinToString("/")
        }
        if (streamArg.isEmpty()) return transcribe(samples)
        val stream = runCatching { recognizer.createStream(streamArg) }
            .getOrElse { return transcribe(samples) }
        try {
            stream.acceptWaveform(normalizeGain(samples), SAMPLE_RATE)
            recognizer.decode(stream)
            val result = recognizer.getResult(stream)
            return mergeTokens(result.tokens, result.timestamps)
        } finally {
            stream.release()
        }
    }

    override fun close() = recognizer.release()

    companion object {
        private const val SAMPLE_RATE = 16_000
        private const val HOTWORD_SCORE = 2.0f
        private const val BPE_VOCAB = "bpe.vocab"

        /**
         * Builds a sentencepiece-style bpe.vocab ("piece<TAB>score") from tokens.txt ("piece id").
         * For BPE models sentencepiece scores pieces by merge order, which is the id order:
         * score = -id, and 0 for the special pieces (<blk>, <sos/eos>, <unk>).
         */
        internal fun ensureBpeVocab(modelDir: File): File {
            val out = File(modelDir, BPE_VOCAB)
            if (out.isFile && out.length() > 0L) return out
            val lines = File(modelDir, AsrModel.TOKENS).readLines().mapNotNull { line ->
                val parts = line.trim().split(Regex("\\s+"))
                if (parts.size != 2) return@mapNotNull null
                val id = parts[1].toIntOrNull() ?: return@mapNotNull null
                val piece = parts[0]
                val score = if (piece.startsWith("<") && piece.endsWith(">")) 0f else -id.toFloat()
                id to "$piece\t$score"
            }.sortedBy { it.first }.map { it.second }
            require(lines.size > 10) { "tokens.txt looks empty" }
            val tmp = File(modelDir, "$BPE_VOCAB.tmp")
            tmp.writeText(lines.joinToString("\n", postfix = "\n"))
            require(tmp.renameTo(out)) { "could not write $BPE_VOCAB" }
            return out
        }

        /** BPE pieces starting with "▁" (or a space) begin a new word. */
        fun mergeTokens(tokens: Array<String>, timestamps: FloatArray): List<Pair<Double, String>> {
            val words = ArrayList<Pair<Double, String>>()
            val current = StringBuilder()
            var start = 0.0
            for (i in tokens.indices) {
                val token = tokens[i]
                val startsWord = token.startsWith('▁') || token.startsWith(' ') || current.isEmpty()
                if (startsWord) {
                    if (current.isNotEmpty()) words += start to current.toString()
                    current.setLength(0)
                    start = timestamps.getOrElse(i) { 0f }.toDouble()
                }
                current.append(token.trimStart('▁', ' '))
            }
            if (current.isNotEmpty()) words += start to current.toString()
            return words
        }
    }
}
