package com.nuvio.tv.ui.screens.player.sift

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Lightweight on-device acoustic voice profiler & anti-hallucination helper (<1 ms per segment).
 * Mirrors NuvioMobile-Sift's SiftVoiceProfile for 100% TV/iOS parity.
 */
internal object SiftVoiceProfile {
    data class Fingerprint(
        val pitchHz: Float,
        val zcr: Float,
        val rms: Float,
        val voicedRatio: Float,
    )

    fun analyze(samples: FloatArray, sampleRate: Int = 16_000): Fingerprint {
        if (samples.size < sampleRate / 10) return Fingerprint(0f, 0f, 0f, 0f)
        var energySum = 0.0
        var crossings = 0
        for (i in samples.indices) {
            val s = samples[i]
            energySum += s * s
            if (i > 0 && ((s >= 0f) != (samples[i - 1] >= 0f))) crossings++
        }
        val rms = sqrt(energySum / samples.size).toFloat()
        val zcr = crossings.toFloat() / samples.size.coerceAtLeast(1)
        if (rms < 0.008f) return Fingerprint(0f, zcr, rms, 0f)

        val winSize = (sampleRate * 40) / 1000
        val minLag = sampleRate / 420
        val maxLag = sampleRate / 80
        val pitches = ArrayList<Float>()
        var totalFrames = 0
        var voicedFrames = 0

        var start = 0
        while (start + winSize <= samples.size) {
            totalFrames++
            var frameEnergy = 0.0
            for (i in start until start + winSize) {
                val v = samples[i]
                frameEnergy += v * v
            }
            val frameRms = sqrt(frameEnergy / winSize)
            if (frameRms > rms * 0.35 && frameRms > 0.012) {
                var bestLag = -1
                var bestCorr = 0.0
                var lag = minLag
                while (lag <= maxLag) {
                    var dot = 0.0
                    var e1 = 0.0
                    var e2 = 0.0
                    val limit = start + winSize - lag
                    var i = start
                    while (i < limit) {
                        val a = samples[i]
                        val b = samples[i + lag]
                        dot += a * b
                        e1 += a * a
                        e2 += b * b
                        i += 2
                    }
                    val denom = sqrt(e1 * e2)
                    if (denom > 1e-6) {
                        val corr = dot / denom
                        if (corr > bestCorr) {
                            bestCorr = corr
                            bestLag = lag
                        }
                    }
                    lag += 2
                }
                if (bestLag > 0 && bestCorr >= 0.42) {
                    voicedFrames++
                    pitches.add(sampleRate.toFloat() / bestLag)
                }
            }
            start += winSize
        }

        val medianPitch = if (pitches.isNotEmpty()) {
            pitches.sort()
            pitches[pitches.size / 2]
        } else {
            0f
        }
        val voicedRatio = if (totalFrames > 0) voicedFrames.toFloat() / totalFrames else 0f
        return Fingerprint(medianPitch, zcr, rms, voicedRatio)
    }

    fun isDifferentSpeaker(prev: Fingerprint?, curr: Fingerprint): Boolean {
        if (prev == null) return false
        if (prev.pitchHz > 60f && curr.pitchHz > 60f) {
            val ratio = if (prev.pitchHz > curr.pitchHz) prev.pitchHz / curr.pitchHz else curr.pitchHz / prev.pitchHz
            if (ratio >= 1.24f) return true
            if (ratio >= 1.15f && abs(prev.zcr - curr.zcr) >= 0.045f) return true
        }
        if (abs(prev.zcr - curr.zcr) >= 0.085f && prev.voicedRatio >= 0.25f && curr.voicedRatio >= 0.25f) {
            return true
        }
        return false
    }

    fun shiftedSliceForReCheck(samples: FloatArray, sampleRate: Int = 16_000): FloatArray? {
        val trimFront = (sampleRate * 55) / 1000
        val trimBack = (sampleRate * 35) / 1000
        if (samples.size <= trimFront + trimBack + sampleRate / 12) return null
        return samples.copyOfRange(trimFront, samples.size - trimBack)
    }

    fun reCheckConfirms(firstWords: List<String>, secondWords: List<String>): Boolean {
        if (secondWords.isEmpty()) return false
        val firstNorm = firstWords.map(::normAlpha).filter { it.isNotEmpty() }.toSet()
        val secondNorm = secondWords.map(::normAlpha).filter { it.isNotEmpty() }.toSet()
        if (firstNorm.isEmpty() || secondNorm.isEmpty()) return false
        return firstNorm.any { it in secondNorm }
    }

    private fun normAlpha(s: String): String =
        buildString(s.length) { for (c in s) if (c.isLetter()) append(c.lowercaseChar()) }
}
