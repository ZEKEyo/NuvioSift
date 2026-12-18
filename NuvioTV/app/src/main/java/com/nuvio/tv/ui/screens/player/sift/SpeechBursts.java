package com.nuvio.tv.ui.screens.player.sift;

import java.util.ArrayList;
import java.util.List;

/**
 * Splits speech audio into bursts of sound: roughly one per word, separated by the short quiet
 * gaps between words. Used when the recogniser can't make out a line (shouting, a crowd): the
 * swear is then placed on the burst at its position in the line instead of a guess from the text.
 */
public final class SpeechBursts {
    static final int FRAME_MS = 10;
    /** Frames quieter than this share of the segment's loud level count as a gap. */
    static final double QUIET_RATIO = 0.30;
    static final long MIN_BURST_US = 60_000L;
    /** Gaps shorter than this don't split a burst (they're inside a word). */
    static final long MIN_GAP_US = 30_000L;

    private SpeechBursts() {}

    /** @return [startUs, endUs] of each burst, on the media timeline */
    public static List<long[]> find(float[] samples, int sampleRate, long segStartUs) {
        List<long[]> out = new ArrayList<>();
        int frame = sampleRate * FRAME_MS / 1000;
        int frames = samples.length / frame;
        if (frames < 3) return out;
        double[] rms = new double[frames];
        for (int f = 0; f < frames; f++) {
            double sum = 0;
            for (int i = f * frame; i < (f + 1) * frame; i++) sum += samples[i] * samples[i];
            rms[f] = Math.sqrt(sum / frame);
        }
        double[] sorted = rms.clone();
        java.util.Arrays.sort(sorted);
        double loud = sorted[(int) (sorted.length * 0.9)];
        if (loud <= 1e-6) return out;
        double quiet = loud * QUIET_RATIO;
        long frameUs = FRAME_MS * 1000L;
        int start = -1, lastLoud = -1;
        for (int f = 0; f < frames; f++) {
            if (rms[f] >= quiet) {
                if (start < 0) start = f;
                else if ((f - lastLoud - 1) * frameUs >= MIN_GAP_US) {
                    add(out, start, lastLoud, segStartUs, frameUs);
                    start = f;
                }
                lastLoud = f;
            }
        }
        if (start >= 0) add(out, start, lastLoud, segStartUs, frameUs);
        return out;
    }

    private static void add(List<long[]> out, int from, int to, long segStartUs, long frameUs) {
        long s = segStartUs + from * frameUs, e = segStartUs + (to + 1) * frameUs;
        if (e - s >= MIN_BURST_US) out.add(new long[]{s, e});
    }
}
