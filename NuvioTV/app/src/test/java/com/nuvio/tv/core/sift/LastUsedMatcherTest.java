package com.nuvio.tv.core.sift;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LastUsedMatcherTest {
    @Test public void sameReleaseNextEpisodeIsSame() {
        int s = LastUsedMatcher.score("Torrentio", "[Judas] Naruto - 011 [1080p][Dual Audio].mkv",
            "Torrentio", "[Judas] Naruto - 012 [1080p][Dual Audio].mkv");
        assertTrue("score " + s, s >= LastUsedMatcher.SAME);
        int scene = LastUsedMatcher.score("Torrentio", "Show.S01E11.1080p.HULU.WEB-DL.DUAL.AAC2.0.H.264-NTb.mkv",
            "Torrentio", "Show.S01E12.1080p.HULU.WEB-DL.DUAL.AAC2.0.H.264-NTb.mkv");
        assertTrue("scene " + scene, scene >= LastUsedMatcher.SAME);
    }

    @Test public void otherReleaseIsNotSame() {
        int s = LastUsedMatcher.score("Torrentio", "[Judas] Naruto - 011 [1080p][Dual Audio].mkv",
            "Torrentio", "[Erai-raws] Naruto - 012 [720p].mkv");
        assertTrue("score " + s, s < LastUsedMatcher.SAME);
    }

    @Test public void showKeys() {
        assertEquals("tt123", LastUsedMatcher.showKey("tt123:1:5"));
        assertEquals("kitsu:6448", LastUsedMatcher.showKey("kitsu:6448:12"));
        assertEquals("tt999", LastUsedMatcher.showKey("tt999"));
    }
}
