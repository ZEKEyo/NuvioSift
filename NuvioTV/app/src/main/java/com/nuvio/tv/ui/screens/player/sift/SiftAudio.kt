@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.tv.ui.screens.player.sift

import android.net.Uri
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ExtractorsFactory
import com.nuvio.tv.ui.screens.player.audiosync.AudioSampleSink
import com.nuvio.tv.ui.screens.player.audiosync.AudioSpotSampler
import com.nuvio.tv.ui.screens.player.audiosync.AudioSyncExtractorsFactory
import com.nuvio.tv.ui.screens.player.audiosync.PlaybackAudioTap
import com.nuvio.tv.ui.screens.player.audiosync.PlaybackPcmListener
import java.nio.ByteBuffer
import kotlin.math.abs

/**
 * Sift hooks into ExoPlayer, installed once per player like Nuvio's audio-sync taps:
 *  - [wrapExtractors] copies the selected audio track to the active [SiftListener] while it is
 *    demuxed, i.e. well ahead of playback;
 *  - [wrapAudioSink] silences scheduled ranges sample-accurately right before the audio output, and
 *    lets the listener hear decoded audio when the look-ahead copy can't be decoded.
 * Nothing changes while no listener/schedule is attached.
 */
internal object SiftAudio {
    @Volatile var listener: SiftListener? = null
    @Volatile var schedule: MuteSchedule? = null

    /** False while the output is passthrough (still encoded), where samples can't be silenced. */
    @Volatile var outputIsPcm: Boolean = true
        private set

    /**
     * The player's audio delay (Audio sync / manual). Nuvio shifts audio sample times by it, so the
     * output sees media time minus this; the mute schedule is in media time.
     */
    @Volatile var audioDelayUs: Long = 0L

    fun wrapExtractors(factory: ExtractorsFactory): ExtractorsFactory =
        AudioSyncExtractorsFactory(factory, object : AudioSampleSink {
            override fun wantsSamples(format: Format): Boolean = listener?.wantsSamples(format) == true
            override fun onSample(format: Format, timeUs: Long, data: ByteArray, offset: Int, size: Int) {
                listener?.onSample(format, timeUs, data, offset, size)
            }
            override fun onDiscontinuity() {
                listener?.onDiscontinuity()
            }
        })

    fun wrapAudioSink(sink: AudioSink): AudioSink =
        // The tap hears the original audio; muting happens after it.
        PlaybackAudioTap(MuteSink(sink), object : PlaybackPcmListener {
            override fun wantsPlaybackPcm(mediaTimeUs: Long, durationUs: Long): Boolean =
                listener?.wantsPlaybackPcm(mediaTimeUs + audioDelayUs, durationUs) == true
            override fun onPlaybackPcm(mono: FloatArray, frames: Int, sampleRate: Int, mediaTimeUs: Long) {
                listener?.onPlaybackPcm(mono, frames, sampleRate, mediaTimeUs + audioDelayUs)
            }
        })

    /**
     * Silences scheduled ranges in the decoded PCM. Decoder output buffers can be read-only, so a
     * buffer that needs muting is copied first; the copy is handed on (and handed on again while the
     * output consumes it partially, as AudioSink requires the same buffer until it is consumed).
     */
    private class MuteSink(sink: AudioSink) : ForwardingAudioSink(sink) {
        private var format: Format? = null
        private var streamOffsetUs = 0L
        private var scratch: ByteBuffer? = null
        private val router = MuteBufferRouter()

        override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
            format = inputFormat.takeIf {
                it.sampleMimeType == MimeTypes.AUDIO_RAW &&
                    (it.pcmEncoding == C.ENCODING_PCM_16BIT || it.pcmEncoding == C.ENCODING_PCM_FLOAT) &&
                    it.channelCount > 0 && it.sampleRate > 0
            }
            outputIsPcm = format != null
            router.reset()
            super.configure(inputFormat, specifiedBufferSize, outputChannels)
        }

        override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) {
            streamOffsetUs = outputStreamOffsetUs
            super.setOutputStreamOffsetUs(outputStreamOffsetUs)
        }

        override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
            val f = format
            val plan = schedule
            // The output may take a buffer over several calls and requires the same buffer object
            // each time, so copy-or-not is decided once per buffer (MuteBufferRouter).
            val out = router.route(buffer, f != null && plan != null && needsMute(buffer, presentationTimeUs, f, plan)) { original ->
                mutedCopy(original, presentationTimeUs, f!!, plan!!)
            }
            val consumed = super.handleBuffer(out, presentationTimeUs, encodedAccessUnitCount)
            router.onResult(buffer, consumed)
            return consumed
        }

        private fun needsMute(buffer: ByteBuffer, presentationTimeUs: Long, f: Format, plan: MuteSchedule): Boolean {
            if (plan.size() == 0) return false
            val frameBytes = (if (f.pcmEncoding == C.ENCODING_PCM_FLOAT) 4 else 2) * f.channelCount
            val startUs = presentationTimeUs - streamOffsetUs + audioDelayUs
            val durationUs = buffer.remaining() / frameBytes * 1_000_000L / f.sampleRate
            return plan.overlapping(startUs - PcmMuter.RAMP_US, startUs + durationUs + PcmMuter.RAMP_US).isNotEmpty()
        }

        private fun mutedCopy(original: ByteBuffer, presentationTimeUs: Long, f: Format, plan: MuteSchedule): ByteBuffer {
            val size = original.remaining()
            var out = scratch
            if (out == null || out.capacity() < size) {
                out = ByteBuffer.allocateDirect(maxOf(size, 16_384))
                scratch = out
            }
            out!!.clear()
            out.order(original.order())
            out.put(original.duplicate())
            out.flip()
            runCatching {
                PcmMuter.apply(out, f.pcmEncoding == C.ENCODING_PCM_FLOAT, f.channelCount, f.sampleRate,
                    presentationTimeUs - streamOffsetUs + audioDelayUs, plan)
            }.onFailure { Log.w("Sift", "mute failed: ${it.message}") }
            return out
        }

        override fun flush() {
            router.reset()
            super.flush()
        }

        override fun handleDiscontinuity() {
            router.reset()
            super.handleDiscontinuity()
        }

        override fun reset() {
            router.reset()
            super.reset()
        }
    }
}

/**
 * libmpv plays the stream itself, so nothing is demuxed through ExoPlayer. This reads the audio
 * ahead of the playhead over its own connection (Nuvio's [AudioSpotSampler]), one stretch at a
 * time, into the listener. It costs extra bandwidth (the video in each stretch is downloaded too).
 */
internal class SiftMpvReader(
    private val uri: Uri,
    private val dataSourceFactory: DataSource.Factory,
    private val sink: AudioSampleSink,
    private val playheadMs: () -> Long,
) {
    @Volatile private var stopped = false
    private var readUntilMs = -1L
    private val thread = Thread({ loop() }, "SiftMpvReader").apply { isDaemon = true }

    fun start() = thread.start()

    fun stop() {
        stopped = true
        thread.interrupt()
    }

    private fun loop() {
        while (!stopped) {
            try {
                val head = playheadMs()
                if (readUntilMs < head || readUntilMs - head > AHEAD_MS + STRETCH_MS * 2) readUntilMs = head
                if (readUntilMs - head >= AHEAD_MS) {
                    Thread.sleep(400)
                    continue
                }
                val from = readUntilMs
                val sampler = AudioSpotSampler(uri, dataSourceFactory, BUDGET, BUDGET, STRETCH_MS)
                val result = sampler.run(
                    spotsMs = listOf(from),
                    spotMs = STRETCH_MS,
                    maxWorkers = 1,
                    newWorker = { AudioSyncExtractorsFactory(DefaultExtractorsFactory(), sink) },
                    mayAddConnection = { false },
                    isCancelled = { stopped || abs(playheadMs() - head) > SEEK_JUMP_MS },
                    onSpot = { _, _ -> },
                )
                if (result.failure != null) {
                    Log.w("Sift", "mpv look-ahead read failed: ${result.failure}")
                    Thread.sleep(3_000)
                }
                if (readUntilMs == from) readUntilMs = from + STRETCH_MS
            } catch (_: InterruptedException) {
                return
            } catch (error: Throwable) {
                Log.w("Sift", "mpv look-ahead error: ${error.message}")
                try { Thread.sleep(3_000) } catch (_: InterruptedException) { return }
            }
        }
    }

    private companion object {
        const val AHEAD_MS = 30_000L
        const val STRETCH_MS = 15_000L
        const val SEEK_JUMP_MS = 20_000L
        const val BUDGET = Long.MAX_VALUE / 4
    }
}
