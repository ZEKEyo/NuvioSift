package com.nuvio.tv.ui.screens.player.sift;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class CleanCueJoinTest {
    @Test
    public void joinsAddonPiecesIntoOneLine() {
        String line = "and a $40,000 gold fucking watch!";
        List<CleanCue> pieces = Arrays.asList(
            new CleanCue(5_006_700_000L, 5_007_900_000L, line),
            new CleanCue(5_007_900_000L, 5_009_200_000L, line + "⁠"),
            new CleanCue(5_009_200_000L, 5_009_400_000L, line));
        List<CleanCue> joined = CleanCue.joinMarkerSplits(pieces);
        assertEquals(1, joined.size());
        assertEquals(5_006_700_000L, joined.get(0).startUs);
        assertEquals(5_009_400_000L, joined.get(0).endUs);
        assertEquals(1, joined.get(0).markerSpans.size());
        assertEquals(5_007_900_000L, joined.get(0).markerSpans.get(0)[0]);
    }
}
