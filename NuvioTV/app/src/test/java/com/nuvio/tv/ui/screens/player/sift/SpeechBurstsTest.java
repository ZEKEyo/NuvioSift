package com.nuvio.tv.ui.screens.player.sift;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class SpeechBurstsTest {
    static long ms(double s) { return (long) (s * 1_000_000L); }

    static float[] speech(int rate, double[][] words, double totalS) {
        float[] s = new float[(int) (totalS * rate)];
        for (double[] w : words)
            for (int i = (int) (w[0] * rate); i < (int) (w[1] * rate) && i < s.length; i++)
                s[i] = (float) (0.5 * Math.sin(i * 0.3));
        for (int i = 0; i < s.length; i++) s[i] += (float) (0.01 * Math.sin(i * 1.7));
        return s;
    }

    @Test
    public void findsOneBurstPerWord() {
        float[] s = speech(16000, new double[][]{{0.1, 0.5}, {0.6, 0.9}, {1.0, 1.4}}, 1.6);
        List<long[]> b = SpeechBursts.find(s, 16000, ms(100));
        assertEquals(3, b.size());
        assertTrue(Math.abs(b.get(1)[0] - ms(100.6)) <= 20_000);
    }

    @Test
    public void unrecognisedSwearIsPlacedOnItsBurst() {
        SiftEngine e = new SiftEngine();
        e.setOptions(ProfanityMatcher.standard(), true, false, 120);
        e.setCues(Arrays.asList(new CleanCue(ms(10.0), ms(11.6), "Yeah! fuck, yeah.")));
        // The recogniser only made out noise, but the three words are three bursts.
        float[] s = speech(16000, new double[][]{{0.05, 0.45}, {0.62, 0.95}, {1.1, 1.5}}, 1.6);
        e.onBursts(SpeechBursts.find(s, 16000, ms(10.0)));
        e.onHeard(Arrays.asList(new HeardWord(ms(10.0), ms(10.4), "YEAH"), new HeardWord(ms(12.0), ms(12.3), "UH")));
        e.tick(ms(9.8));
        assertTrue("swear muted", e.schedule.isMuted(ms(10.8)));
        assertFalse("first yeah not muted", e.schedule.isMuted(ms(10.3)));
        assertFalse("last yeah not muted", e.schedule.isMuted(ms(11.2)));
    }

    @Test
    public void noisyLineWithOtherSpeechIsMutedWhole() {
        SiftEngine e = new SiftEngine();
        e.setOptions(ProfanityMatcher.standard(), true, false, 120);
        e.setCues(Arrays.asList(new CleanCue(ms(20.0), ms(21.4), "Fuck, yeah!")));
        // A crowd: the recogniser hears other words, and the bursts don't line up with the line.
        float[] s = speech(16000, new double[][]{{0.0, 0.3}, {0.35, 0.6}, {0.7, 0.9}, {1.0, 1.3}}, 1.5);
        e.onBursts(SpeechBursts.find(s, 16000, ms(19.9)));
        e.onHeard(Arrays.asList(new HeardWord(ms(20.1), ms(20.3), "UP"), new HeardWord(ms(20.4), ms(20.7), "THERE"),
            new HeardWord(ms(22.0), ms(22.2), "OK")));
        e.tick(ms(19.8));
        assertTrue("start of line muted", e.schedule.isMuted(ms(20.1)));
        assertTrue("end of line muted", e.schedule.isMuted(ms(21.3)));
    }
}
