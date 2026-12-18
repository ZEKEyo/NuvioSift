package com.nuvio.tv.ui.screens.player.sift;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

/**
 * Silences the parts of a decoded PCM buffer that fall inside muted ranges, sample-accurately,
 * with a short fade at each edge so the cut doesn't click. Works in place on 16-bit or float PCM.
 */
public final class PcmMuter {
    static final long RAMP_US = 6_000L;

    private PcmMuter() {
    }

    /**
     * @param buffer      PCM from position() to limit(), interleaved; position/limit are not changed
     * @param startUs     media time of the first frame in the buffer
     * @return number of frames changed
     */
    public static int apply(ByteBuffer buffer, boolean isFloat, int channels, int sampleRate, long startUs,
                            MuteSchedule schedule) {
        int bytesPerSample = isFloat ? 4 : 2;
        int frameBytes = bytesPerSample * channels;
        int frames = buffer.remaining() / frameBytes;
        if (frames <= 0 || sampleRate <= 0) return 0;
        long endUs = startUs + frames * 1_000_000L / sampleRate;
        List<long[]> ranges = schedule.overlapping(startUs - RAMP_US, endUs + RAMP_US);
        if (ranges.isEmpty()) return 0;
        ByteBuffer data = buffer.duplicate().order(ByteOrder.nativeOrder());
        int base = buffer.position();
        int changed = 0;
        for (int f = 0; f < frames; f++) {
            long t = startUs + f * 1_000_000L / sampleRate;
            float gain = gainAt(t, ranges);
            if (gain >= 1f) continue;
            changed++;
            int at = base + f * frameBytes;
            for (int c = 0; c < channels; c++) {
                int idx = at + c * bytesPerSample;
                if (isFloat) data.putFloat(idx, data.getFloat(idx) * gain);
                else data.putShort(idx, (short) Math.round(data.getShort(idx) * gain));
            }
        }
        return changed;
    }

    /** 0 inside a range, ramping to 1 over RAMP_US outside its edges. */
    static float gainAt(long t, List<long[]> ranges) {
        float gain = 1f;
        for (long[] r : ranges) {
            float g;
            if (t >= r[0] && t < r[1]) g = 0f;
            else if (t < r[0]) g = Math.min(1f, (r[0] - t) / (float) RAMP_US);
            else g = Math.min(1f, (t - r[1]) / (float) RAMP_US);
            gain = Math.min(gain, g);
        }
        return gain;
    }
}
