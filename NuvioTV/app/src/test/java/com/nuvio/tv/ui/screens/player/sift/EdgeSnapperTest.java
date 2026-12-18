package com.nuvio.tv.ui.screens.player.sift;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class EdgeSnapperTest {
    private static float[] speech(int rate, double[][] words, double totalS) {
        float[] s = new float[(int) (totalS * rate)];
        for (double[] w : words)
            for (int i = (int) (w[0] * rate); i < (int) (w[1] * rate) && i < s.length; i++)
                s[i] = (float) (0.5 * Math.sin(i * 0.3));
        for (int i = 0; i < s.length; i++) s[i] += (float) (0.002 * Math.sin(i * 1.7)); // room noise
        return s;
    }

    @Test
    public void snapsLateRoughEdgesOntoGaps() {
        int rate = 16000;
        // "job" 0-0.30, gap, swear 0.34-0.70, gap, "McDonald's" 0.73-1.0
        float[] s = speech(rate, new double[][]{{0, 0.30}, {0.34, 0.70}, {0.73, 1.0}}, 1.0);
        long seg = 10_000_000L;
        // The recogniser said the swear runs 0.40-0.76 (both edges late).
        long[] r = EdgeSnapper.snap(s, rate, seg, seg + 400_000, seg + 760_000, seg + 80_000, seg + 820_000);
        assertEquals(1L, r[2]);
        assertTrue("start " + (r[0] - seg), Math.abs((r[0] - seg) - 340_000) <= 20_000);
        assertTrue("end " + (r[1] - seg), Math.abs((r[1] - seg) - 700_000) <= 20_000);
    }

    @Test
    public void keepsEdgesWhenNoGap() {
        int rate = 16000;
        float[] s = speech(rate, new double[][]{{0, 1.0}}, 1.0);
        long[] r = EdgeSnapper.snap(s, rate, 0, 400_000, 700_000, Long.MIN_VALUE, Long.MAX_VALUE);
        assertEquals(0L, r[2]);
        assertEquals(400_000L, r[0]);
        assertEquals(700_000L, r[1]);
    }

    @Test
    public void silenceInsideTheWordIsNotTakenForTheEnd() {
        int rate = 16000;
        // "fuck" 0.30-0.52, its own stop closure 0.52-0.58, "ing" 0.58-0.75, gap, next word 0.80-1.0
        float[] s = speech(rate, new double[][]{{0, 0.25}, {0.30, 0.52}, {0.58, 0.75}, {0.80, 1.0}}, 1.0);
        long seg = 0;
        long[] r = EdgeSnapper.snap(s, rate, seg, 300_000, 700_000, 80_000, 800_000, 300_000 + 400_000);
        assertTrue("end " + r[1], r[1] >= 700_000);
    }
}
