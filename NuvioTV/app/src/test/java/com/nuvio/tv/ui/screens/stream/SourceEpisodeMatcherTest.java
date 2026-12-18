package com.nuvio.tv.ui.screens.stream;

import static com.nuvio.tv.ui.screens.stream.SourceEpisodeMatcher.*;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class SourceEpisodeMatcherTest {
    private static int naruto12(String text) { return match(text, "Naruto", 1, 12); }

    @Test public void rightEpisodeMatches() {
        assertEquals(MATCH, naruto12("[Judas] Naruto - 012 [1080p][Dual Audio].mkv"));
        assertEquals(MATCH, naruto12("Naruto.S01E12.1080p.HULU.WEB-DL.DUAL.AAC2.0.H.264"));
        assertEquals(MATCH, naruto12("Naruto Episode 12 English Dub"));
        assertEquals(MATCH, naruto12("Naruto 1x12 Dual Audio"));
    }

    @Test public void otherShowInFranchiseIsRejected() {
        assertEquals(MISMATCH, naruto12("Naruto Shippuden - 012 [1080p][Dual Audio]"));
        assertEquals(MISMATCH, naruto12("Naruto.Shippuuden.S01E12.1080p"));
        assertEquals(MISMATCH, naruto12("Boruto Naruto Next Generations - 012"));
        assertEquals(MATCH, match("Naruto Shippuden - 012 [Dual Audio]", "Naruto: Shippuden", 1, 12));
    }

    @Test public void otherEpisodeIsRejected() {
        assertEquals(MISMATCH, naruto12("[Judas] Naruto - 112 [1080p][Dual Audio].mkv"));
        assertEquals(MISMATCH, naruto12("Naruto.S01E13.1080p.WEB-DL"));
        assertEquals(MISMATCH, naruto12("Naruto.S02E12.1080p.WEB-DL"));
    }

    @Test public void batchesHoldingTheEpisodeStayNeutral() {
        assertEquals(UNKNOWN, naruto12("Naruto 001-220 Complete [Dual Audio] 1080p"));
        assertEquals(MISMATCH, naruto12("Naruto 100-220 [Dual Audio] 1080p"));
        assertEquals(UNKNOWN, naruto12("Naruto Complete Series Dual Audio 1080p x265"));
    }

    @Test public void resolutionAndCodecsAreNotEpisodes() {
        assertEquals(UNKNOWN, naruto12("Naruto 1080p BluRay x264 AAC 5.1 Dual Audio"));
    }
}
