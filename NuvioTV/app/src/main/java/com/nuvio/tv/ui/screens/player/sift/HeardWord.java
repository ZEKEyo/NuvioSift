package com.nuvio.tv.ui.screens.player.sift;

/** A word the speech recogniser heard, on the media timeline (microseconds). */
public final class HeardWord {
    public final long startUs;
    public final long endUs;
    public final String text;
    /** Edges were snapped onto the quiet gaps around the word, so little padding is needed. */
    public final boolean exactEdges;

    public HeardWord(long startUs, long endUs, String text) {
        this(startUs, endUs, text, false);
    }

    public HeardWord(long startUs, long endUs, String text, boolean exactEdges) {
        this.startUs = startUs;
        this.endUs = endUs;
        this.text = text;
        this.exactEdges = exactEdges;
    }

    @Override
    public String toString() {
        return text + "@" + startUs / 1000 + "-" + endUs / 1000;
    }
}
