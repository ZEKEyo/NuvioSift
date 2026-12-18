package com.nuvio.tv.ui.screens.player.sift;

/**
 * Moves a word's rough edges (from the recogniser's time stamps) onto the short quiet gaps that
 * almost always separate spoken words, so a mute starts and stops between words instead of
 * inside the neighbouring ones.
 */
public final class EdgeSnapper {
    static final int FRAME_MS = 10;
    /** How far to look for the gap before the word's start / after its end, and into the word. */
    static final long OUTSIDE_US = 220_000L;
    static final long INSIDE_US = 70_000L;
    /** The start may only move this little into the word: soft first sounds (an "f") are quiet. */
    static final long START_INSIDE_US = 10_000L;
    /** A gap must be this much quieter than the word itself to count. */
    static final double GAP_RATIO = 0.35;

    private EdgeSnapper() {}

    /**
     * @param samples   mono audio of the speech segment
     * @param segStartUs media time of samples[0]
     * @param limitStartUs the mute may not start before this (end of the previous word, or MIN_VALUE)
     * @param limitEndUs   the mute may not end after this (start of the next word, or MAX_VALUE)
     * @return {startUs, endUs, exact ? 1 : 0}
     */
    public static long[] snap(float[] samples, int sampleRate, long segStartUs, long startUs, long endUs,
                              long limitStartUs, long limitEndUs) {
        return snap(samples, sampleRate, segStartUs, startUs, endUs, limitStartUs, limitEndUs, Long.MIN_VALUE);
    }

    /**
     * @param minEndUs the mute may not end before this: a word's own short silences (the stop in
     *     the middle of "fucking") must not be taken for the gap after it
     */
    public static long[] snap(float[] samples, int sampleRate, long segStartUs, long startUs, long endUs,
                              long limitStartUs, long limitEndUs, long minEndUs) {
        int frame = sampleRate * FRAME_MS / 1000;
        int frames = samples.length / frame;
        if (frames < 3 || endUs <= startUs) return new long[]{startUs, endUs, 0};
        double[] rms = new double[frames];
        for (int f = 0; f < frames; f++) {
            double sum = 0;
            for (int i = f * frame; i < (f + 1) * frame; i++) sum += samples[i] * samples[i];
            rms[f] = Math.sqrt(sum / frame);
        }
        int wordFrom = frameAt(startUs, segStartUs, frames);
        int wordTo = frameAt(endUs, segStartUs, frames);
        double level = 0;
        int n = 0;
        for (int f = wordFrom; f <= wordTo; f++) { level += rms[f]; n++; }
        level = n > 0 ? level / n : 0;
        if (level <= 1e-6) return new long[]{startUs, endUs, 0};

        long newStart = startUs;
        long newEnd = endUs;
        boolean startFound = false;
        boolean endFound = false;
        int s0 = frameAt(Math.max(startUs - OUTSIDE_US, limitStartUs), segStartUs, frames);
        int s1 = frameAt(startUs + START_INSIDE_US, segStartUs, frames);
        int best = quietest(rms, s0, s1);
        if (best >= 0 && rms[best] < level * GAP_RATIO) {
            // Start muting at the end of the quiet frame: the swear begins right after it.
            newStart = segStartUs + (long) (best + 1) * FRAME_MS * 1000L;
            startFound = true;
        }
        int e0 = frameAt(Math.max(endUs - INSIDE_US, minEndUs), segStartUs, frames);
        int e1 = frameAt(Math.min(endUs + OUTSIDE_US, limitEndUs), segStartUs, frames);
        best = quietest(rms, e0, e1);
        if (best >= 0 && rms[best] < level * GAP_RATIO) {
            // Stop at the start of the quiet frame: the swear has ended.
            newEnd = segStartUs + (long) best * FRAME_MS * 1000L;
            endFound = true;
        }
        if (newEnd <= newStart) return new long[]{startUs, endUs, 0};
        return new long[]{newStart, newEnd, startFound && endFound ? 1 : 0};
    }

    private static int frameAt(long us, long segStartUs, int frames) {
        long f = (us - segStartUs) / (FRAME_MS * 1000L);
        return (int) Math.max(0, Math.min(frames - 1, f));
    }

    private static int quietest(double[] rms, int from, int to) {
        int best = -1;
        for (int f = from; f <= to && f < rms.length; f++) if (best < 0 || rms[f] < rms[best]) best = f;
        return best;
    }
}
