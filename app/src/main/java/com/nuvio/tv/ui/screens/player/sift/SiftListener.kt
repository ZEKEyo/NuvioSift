@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.tv.ui.screens.player.sift

import android.content.Context
import android.os.Process
import android.util.Log
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import com.nuvio.tv.R
import com.nuvio.tv.ui.screens.player.audiosync.AudioSampleSink
import com.nuvio.tv.ui.screens.player.audiosync.AudioSyncDecoder
import com.nuvio.tv.ui.screens.player.audiosync.PlaybackPcmListener
import com.nuvio.tv.ui.screens.player.audiosync.SileroVad
import com.nuvio.tv.ui.screens.player.audiosync.SileroVadWeights
import com.nuvio.tv.ui.screens.player.audiosync.SpeechAnalyzer
import com.nuvio.tv.ui.screens.player.audiosync.SpeechTimeline
import com.nuvio.tv.ui.screens.player.audiosync.SpotConnections
import com.nuvio.tv.ui.screens.player.audiosync.asr.AsrModel
import com.nuvio.tv.ui.screens.player.audiosync.asr.SharedRecognizer
import com.nuvio.tv.ui.screens.player.audiosync.asr.SherpaSpeechToText
import com.nuvio.tv.ui.screens.player.audiosync.asr.SpeechSegmenter
import java.util.PriorityQueue
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Sift: hears the film's audio ahead of playback and turns it into words for
 * [SiftEngine].
 *
 * Reuses Nuvio's audio-sync building blocks: compressed audio copied while ExoPlayer demuxes it
 * (as far ahead as the player buffers) or sampled ahead over its own connection (libmpv), decoded
 * on a background thread ([AudioSyncDecoder]), cut into speech segments by Silero VAD
 * ([SpeechSegmenter]) and transcribed on-device by the shared sherpa-onnx recogniser.
 * Segments are transcribed nearest-first; ones playback has already passed are dropped.
 */
internal class SiftListener(
    context: Context,
    private val engine: SiftEngine,
    /** Tell the recogniser which swears the subtitles say are coming (Remove Profanity setting). */
    private val expectSwears: Boolean = true,
    /** Double-check each muted spot by listening again with the mute applied (heavy). */
    private val verifyMutes: Boolean = false,
) : AudioSampleSink, PlaybackPcmListener {
    private val appContext = context.applicationContext
    private val lock = Object()
    // Lines with an undecided swear first, then nearest first.
    private val pending = PriorityQueue<Segment>(compareBy<Segment>({ !it.priority }, { it.startUs }))
    private val draining = AtomicBoolean(false)
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            runnable.run()
        }, "SiftAsr").apply { isDaemon = true }
    }

    private class Segment(val startUs: Long, val samples: FloatArray, val priority: Boolean)

    @Volatile private var decoder: AudioSyncDecoder? = null
    @Volatile private var decoderFailed = false
    @Volatile private var released = false
    @Volatile private var recognizer: SherpaSpeechToText? = null
    @Volatile private var recognizerTried = false
    @Volatile private var lockedTrackId: String? = null

    /** Look-ahead copy can't be decoded (e.g. a vendor-only codec): listen to playback output instead. */
    @Volatile private var useLiveAudio = false

    /**
     * The audio track to listen to (a lighter track of the same language when the film has one,
     * see siftAnalysisFormat); samples of other tracks are ignored.
     */
    @Volatile var selectedAudioFormat: Format? = null

    @Volatile var playheadUs: Long = 0L

    /** Highest media timestamp (in µs) transcribed by this listener so far. */
    @Volatile var coveredUntilUs: Long = -1L
        private set

    /** The player is buffering or low on buffer: transcription waits so playback gets the CPU. */
    @Volatile var playerStarved: Boolean = false

    @Volatile var status: String = "starting"
        private set

    @Volatile var segmentsHeard = 0
        private set

    private var lastVoiceProfile: SiftVoiceProfile.Fingerprint? = null
    private var lastVoiceEndUs: Long = Long.MIN_VALUE
    private var droppedHallucinations = 0
    private var speakerBreaksDetected = 0

    val pendingSegments: Int get() = synchronized(pending) { pending.size }

    private fun ensureDecoder(): AudioSyncDecoder? {
        decoder?.let { return it }
        if (released || decoderFailed) return null
        synchronized(lock) {
            decoder?.let { return it }
            val weights = runCatching {
                appContext.resources.openRawResource(R.raw.silero_vad_v5_16k).use { SileroVadWeights.read(it) }
            }.getOrElse {
                Log.w(TAG, "VAD weights unavailable: ${it.message}")
                decoderFailed = true
                status = "speech detection unavailable"
                return null
            }
            val analyzer = SpeechAnalyzer(SileroVad(weights), SpeechTimeline())
            val liveAnalyzer = SpeechAnalyzer(SileroVad(weights), SpeechTimeline())
            // Hysteresis VAD: higher onset (0.55) rejects brief grunts while lower keep-alive (0.36) keeps quiet endings.
            analyzer.chunkListener = SpeechSegmenter(
                speechThreshold = 0.36f,
                onsetThreshold = 0.55f,
                prerollFrames = 6,
                tailFrames = 6,
                hangoverFrames = 14,
                minSpeechFrames = 4,
                onSegment = ::onSegment,
            )
            liveAnalyzer.chunkListener = SpeechSegmenter(
                speechThreshold = 0.36f,
                onsetThreshold = 0.55f,
                prerollFrames = 6,
                tailFrames = 6,
                hangoverFrames = 14,
                minSpeechFrames = 4,
                onSegment = ::onSegment,
            )
            // No vendor decoders: never compete with the player for its hardware decoder.
            return AudioSyncDecoder(analyzer, liveAnalyzer, allowVendorDecoders = false, dialogueOnly = true) { mime ->
                Log.i(TAG, "look-ahead decode unavailable for $mime; listening to playback output")
                useLiveAudio = true
            }.also { decoder = it }
        }
    }

    // ---- audio in -------------------------------------------------------------------------

    private fun isSelectedTrack(format: Format): Boolean {
        val selected = selectedAudioFormat
        val id = format.id?.substringAfterLast(':')
        if (selected == null) {
            // Unknown selection (libmpv sampling): stay with the first audio track seen.
            val locked = lockedTrackId ?: id.also { lockedTrackId = it }
            return locked == id
        }
        val selectedId = selected.id?.substringAfterLast(':')
        if (id != null && selectedId != null) return id == selectedId
        return format.sampleMimeType == selected.sampleMimeType &&
            format.language == selected.language &&
            format.channelCount == selected.channelCount
    }

    override fun wantsSamples(format: Format): Boolean {
        if (released || useLiveAudio || !isSelectedTrack(format)) return false
        val d = ensureDecoder() ?: return false
        if (!d.accepts(format)) {
            useLiveAudio = true
            return false
        }
        return true
    }

    /** True while samples are being skipped (audio far from any line with a swear). */
    @Volatile private var skipping = false

    override fun onSample(format: Format, timeUs: Long, data: ByteArray, offset: Int, size: Int) {
        if (!engine.wantsAudioAt(timeUs)) {
            skipping = true
            return
        }
        if (skipping) {
            skipping = false
            decoder?.discontinuity()
        }
        if (format.sampleMimeType == MimeTypes.AUDIO_DTS_HD) {
            // Decode only the lossy DTS core inside each DTS-HD frame (much lighter).
            val core = DtsCore.coreLength(data, offset, size)
            if (core > 0) {
                decoder?.offer(dtsCoreFormat(format), timeUs, data, offset, core)
                return
            }
        }
        decoder?.offer(format, timeUs, data, offset, size)
    }

    private var dtsHdFormat: Format? = null
    private var dtsCore: Format? = null

    private fun dtsCoreFormat(hd: Format): Format {
        if (hd !== dtsHdFormat) {
            dtsHdFormat = hd
            dtsCore = hd.buildUpon().setSampleMimeType(MimeTypes.AUDIO_DTS).setCodecs(null).build()
        }
        return dtsCore!!
    }

    override fun onDiscontinuity() {
        decoder?.discontinuity()
    }

    override fun wantsPlaybackPcm(mediaTimeUs: Long, durationUs: Long): Boolean = !released && useLiveAudio

    override fun onPlaybackPcm(mono: FloatArray, frames: Int, sampleRate: Int, mediaTimeUs: Long) {
        ensureDecoder()?.offerPlaybackPcm(mono, frames, sampleRate, mediaTimeUs)
    }

    // ---- speech segments ------------------------------------------------------------------

    private fun onSegment(startFrame: Int, samples: FloatArray) {
        if (released || samples.isEmpty()) return
        val startUs = startFrame.toLong() * SpeechTimeline.FRAME_DURATION_US
        val endUs = startUs + samples.size * 1_000_000L / SileroVad.SAMPLE_RATE
        if (endUs < playheadUs) return
        if (!engine.wantsSpeech(startUs, endUs)) return
        synchronized(pending) {
            pending.add(Segment(startUs, samples.copyOf(), engine.isPriority(startUs, endUs)))
            if (pending.size > MAX_PENDING) {
                // Drop what playback already passed, then the furthest-ahead ordinary speech.
                pending.removeAll { it.startUs + it.samples.size * 1_000_000L / SileroVad.SAMPLE_RATE < playheadUs }
                while (pending.size > MAX_PENDING) {
                    val victim = pending.filter { !it.priority }.maxByOrNull { it.startUs } ?: pending.maxByOrNull { it.startUs }
                    victim?.let { pending.remove(it) } ?: break
                }
            }
        }
        if (draining.compareAndSet(false, true)) {
            try {
                worker.execute(::drain)
            } catch (_: Exception) {
                draining.set(false)
            }
        }
    }

    private fun drain() {
        try {
            while (!released) {
                val segment = synchronized(pending) {
                    // Drop what playback has already passed, then take the most urgent segment:
                    // speech about to play beats speech far ahead, so after a seek the new spot is
                    // heard first instead of whatever was queued for the old spot.
                    val now = playheadUs
                    pending.removeAll { it.startUs + it.samples.size * 1_000_000L / SileroVad.SAMPLE_RATE < now }
                    val next = pending.minWithOrNull(
                        compareBy<Segment>({ it.startUs - now > URGENT_US }, { !it.priority }, { it.startUs })
                    )
                    next?.also { pending.remove(it) }
                } ?: break
                // Give the player the processor while its buffer is low (waits at most a few seconds;
                // segments that playback passes meanwhile are dropped on the next round). Speech that
                // plays within seconds only waits briefly, or it would miss its line.
                val urgent = segment.startUs - playheadUs <= URGENT_US
                val maxWaitMs = if (urgent) URGENT_WAIT_MS else STARVED_WAIT_MS
                var waitedMs = 0
                while (playerStarved && !released && waitedMs < maxWaitMs) {
                    Thread.sleep(100)
                    waitedMs += 100
                }
                val segmentEnd = segment.startUs + segment.samples.size * 1_000_000L / SileroVad.SAMPLE_RATE
                if (segmentEnd < playheadUs) continue
                val rec = ensureRecognizer()
                if (rec == null) {
                    synchronized(pending) { pending.clear() }
                    break
                }
                val segmentEndUs = segment.startUs + segment.samples.size * 1_000_000L / SileroVad.SAMPLE_RATE
                val segDurationMs = segment.samples.size.toLong() * 1_000L / SileroVad.SAMPLE_RATE
                val voice = SiftVoiceProfile.analyze(segment.samples, SileroVad.SAMPLE_RATE)
                val expected = if (expectSwears) engine.expectedSwears(segment.startUs, segmentEndUs) else emptyList()
                val animeHotwords = if (com.nuvio.tv.ui.screens.player.dubtitle.AutoDubtitle.active) {
                    com.nuvio.tv.ui.screens.player.dubtitle.AutoDubtitle.currentAsrHotwords()
                } else {
                    emptyList()
                }
                val combinedHotwords = when {
                    expected.isEmpty() -> animeHotwords
                    animeHotwords.isEmpty() -> expected
                    else -> expected + animeHotwords
                }
                val words = runCatching {
                    if (combinedHotwords.isEmpty()) rec.transcribe(segment.samples) else rec.transcribe(segment.samples, combinedHotwords)
                }.getOrElse {
                    Log.w(TAG, "transcribe failed: ${it.message}")
                    emptyList()
                }
                segmentsHeard++
                val profanityActive = SiftAudio.schedule != null
                val suspiciousShort = words.isNotEmpty() && words.size <= 2 &&
                    (segDurationMs < 650L || voice.voicedRatio < 0.22f)
                if (suspiciousShort && !profanityActive) {
                    val slice = SiftVoiceProfile.shiftedSliceForReCheck(segment.samples, SileroVad.SAMPLE_RATE)
                    if (slice != null) {
                        val recheck = runCatching { rec.transcribe(slice) }.getOrDefault(emptyList())
                        if (!SiftVoiceProfile.reCheckConfirms(words.map { it.second }, recheck.map { it.second })) {
                            droppedHallucinations++
                            if (droppedHallucinations <= 12 || droppedHallucinations % 10 == 0) {
                                com.nuvio.tv.core.sift.SiftDiagnostics.record(
                                    "Hallucination",
                                    "dropped \"${words.joinToString(" ") { it.second }}\" (${segDurationMs}ms, recheck=\"${recheck.joinToString(" ") { it.second }}\")",
                                )
                            }
                            if (segmentEndUs > coveredUntilUs) coveredUntilUs = segmentEndUs
                            continue
                        }
                    }
                }
                if (words.isNotEmpty()) {
                    val gapSincePrevUs = if (lastVoiceEndUs != Long.MIN_VALUE) segment.startUs - lastVoiceEndUs else Long.MAX_VALUE
                    if (gapSincePrevUs in 0L..4_000_000L && SiftVoiceProfile.isDifferentSpeaker(lastVoiceProfile, voice)) {
                        speakerBreaksDetected++
                        com.nuvio.tv.ui.screens.player.dubtitle.AutoDubtitle.recordSpeakerBreak(segment.startUs)
                    }
                    if (voice.voicedRatio >= 0.18f || voice.pitchHz > 60f) {
                        lastVoiceProfile = voice
                        lastVoiceEndUs = segmentEndUs
                    }
                }
                if (profanityActive) {
                    engine.onBursts(SpeechBursts.find(segment.samples, SileroVad.SAMPLE_RATE, segment.startUs))
                }
                val heardWords = toHeardWords(segment, words, snapSwears = profanityActive)
                engine.onHeard(heardWords)
                if (segmentEndUs > coveredUntilUs) coveredUntilUs = segmentEndUs
                // Paused while the dubtitle search needs the processor (see DubtitleStatus.hunting).
                if (profanityActive && verifyMutes && !com.nuvio.tv.ui.screens.player.dubtitle.DubtitleStatus.hunting) {
                    verify(rec, segment, segmentEndUs, expected, heardWords)
                }
            }
        } finally {
            draining.set(false)
            val more = synchronized(pending) { pending.isNotEmpty() }
            if (more && !released && draining.compareAndSet(false, true)) {
                try { worker.execute(::drain) } catch (_: Exception) { draining.set(false) }
            }
        }
    }

    /**
     * "Check your work": silence the planned mutes in a copy of the speech, listen again, and let
     * the engine fix what went wrong (a swear still heard, or a neighbouring word cut off). Skipped
     * when transcription is running behind, so it never makes Sift late.
     */
    private fun verify(
        rec: SherpaSpeechToText,
        segment: Segment,
        segmentEndUs: Long,
        expected: List<String>,
        first: List<HeardWord>,
    ) {
        if (segment.startUs - playheadUs < VERIFY_MIN_LEAD_US) return
        val mutes = engine.schedule.overlapping(segment.startUs, segmentEndUs)
        if (mutes.isEmpty()) return
        val copy = segment.samples.copyOf()
        val rate = SileroVad.SAMPLE_RATE
        for (m in mutes) {
            val from = ((m[0] - segment.startUs) * rate / 1_000_000L).toInt().coerceIn(0, copy.size)
            val to = ((m[1] - segment.startUs) * rate / 1_000_000L).toInt().coerceIn(0, copy.size)
            for (i in from until to) copy[i] = 0f
        }
        val words = runCatching {
            if (expected.isEmpty()) rec.transcribe(copy) else rec.transcribe(copy, expected)
        }.getOrElse { return }
        engine.onVerified(first, toHeardWords(Segment(segment.startUs, copy, segment.priority), words), mutes)
    }

    private fun toHeardWords(
        segment: Segment,
        words: List<Pair<Double, String>>,
        snapSwears: Boolean = true,
    ): List<HeardWord> {
        val segEndUs = segment.startUs + segment.samples.size * 1_000_000L / SileroVad.SAMPLE_RATE
        return words.mapIndexed { index, (seconds, text) ->
            val start = segment.startUs + (seconds * 1_000_000.0).toLong()
            val nextStart = words.getOrNull(index + 1)?.let { segment.startUs + (it.first * 1_000_000.0).toLong() }
            // The recognizer gives start times only. The next word's time stamp tends to land a
            // little after that word really begins, so end this word a bit before it, and no later
            // than a typical spoken length for its letters, so muting stops before the next word.
            val beforeNext = nextStart?.let { it - NEXT_WORD_GUARD_US } ?: segEndUs
            val typical = start + TYPICAL_WORD_BASE_US + text.count(Char::isLetter) * TYPICAL_WORD_PER_LETTER_US
            val end = minOf(beforeNext, typical, start + MAX_WORD_US, segEndUs).coerceAtLeast(start + 80_000L)
            if (snapSwears && engine.matcher().isSwearWord(text)) {
                // Swears only: move the edges onto the quiet gaps between words in the audio itself.
                val prevEnd = words.getOrNull(index - 1)?.let { segment.startUs + (it.first * 1_000_000.0).toLong() + 80_000L }
                // A swear lasts at least most of its typical length (or up to the next word).
                val minEnd = minOf(start + (typical - start) * 3 / 4, beforeNext)
                val snapped = EdgeSnapper.snap(
                    segment.samples, SileroVad.SAMPLE_RATE, segment.startUs, start, end,
                    prevEnd ?: Long.MIN_VALUE, nextStart ?: Long.MAX_VALUE, minEnd,
                )
                HeardWord(snapped[0], snapped[1], text, snapped[2] == 1L)
            } else {
                HeardWord(start, end, text)
            }
        }
    }

    private fun ensureRecognizer(): SherpaSpeechToText? {
        recognizer?.let { return it }
        if (recognizerTried) return null
        recognizerTried = true
        if (!AsrModel.isReady(appContext)) {
            status = "speech model not downloaded (Settings → Audio sync); muting whole lines"
            return null
        }
        return runCatching {
            SharedRecognizer.acquire(
                AsrModel.directory(appContext),
                RECOGNIZER_THREADS,
                lowMemory = SpotConnections.isLowMemoryTv(appContext),
                hotwords = expectSwears,
            )
        }.onSuccess {
            recognizer = it
            status = "listening"
        }.onFailure {
            Log.w(TAG, "speech recognizer unavailable: ${it.message}")
            status = "speech recognizer unavailable; muting whole lines"
        }.getOrNull()
    }

    fun release() {
        if (released) return
        released = true
        synchronized(pending) { pending.clear() }
        runCatching { decoder?.release() }
        worker.shutdown()
        if (recognizer != null) {
            recognizer = null
            SharedRecognizer.release()
        }
    }

    init {
        // Load the speech model straight away (it takes several seconds), so the first lines
        // after starting or seeking are heard instead of guessed.
        try {
            worker.execute { if (!released) ensureRecognizer() }
        } catch (_: Exception) {
        }
    }

    private companion object {
        const val TAG = "Sift"
        const val MAX_PENDING = 24
        const val MAX_WORD_US = 700_000L
        const val NEXT_WORD_GUARD_US = 60_000L
        const val TYPICAL_WORD_BASE_US = 150_000L
        const val TYPICAL_WORD_PER_LETTER_US = 55_000L
        const val RECOGNIZER_THREADS = 2
        const val STARVED_WAIT_MS = 4_000
        /** Speech starting within this much of the playhead is transcribed first. */
        const val URGENT_US = 20_000_000L
        const val URGENT_WAIT_MS = 800
        /** Only double-check speech at least this far ahead of playback. */
        const val VERIFY_MIN_LEAD_US = 4_000_000L
    }
}
