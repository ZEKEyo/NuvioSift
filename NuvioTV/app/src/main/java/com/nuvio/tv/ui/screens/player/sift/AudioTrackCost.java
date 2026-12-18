package com.nuvio.tv.ui.screens.player.sift;

/**
 * How expensive an audio track is to decode in software, for picking the track Sift listens
 * to. Speech recognition needs none of the quality of lossless or object audio, so a lighter track
 * of the same language and timeline is preferred (the player keeps playing the one the user chose).
 */
public final class AudioTrackCost {
    private AudioTrackCost() {
    }

    /** Lower is cheaper. Unknown formats sit in the middle. */
    public static int cost(String mimeType, int channelCount) {
        int base;
        String mime = mimeType == null ? "" : mimeType;
        switch (mime) {
            case "audio/mp4a-latm": case "audio/opus": case "audio/mpeg": case "audio/vorbis":
                base = 10; break;
            case "audio/ac3":
                base = 20; break;
            case "audio/eac3": case "audio/eac3-joc":
                base = 30; break;
            case "audio/vnd.dts":
                base = 40; break;
            case "audio/raw":
                base = 60; break;
            case "audio/flac": case "audio/alac":
                base = 70; break;
            case "audio/vnd.dts.hd": case "audio/vnd.dts.uhd;profile=p2":
                base = 80; break;
            case "audio/true-hd":
                base = 90; break;
            default:
                base = 50;
        }
        return base + Math.max(0, Math.min(channelCount, 16));
    }

    /** Commentary and audio-description tracks don't carry the film's dialogue as heard. */
    public static boolean isCommentaryLabel(String label) {
        if (label == null) return false;
        String l = label.toLowerCase(java.util.Locale.ROOT);
        return l.contains("comment") || l.contains("descri") || l.contains("narrat");
    }
}
