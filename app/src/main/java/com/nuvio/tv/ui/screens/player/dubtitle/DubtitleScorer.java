package com.nuvio.tv.ui.screens.player.dubtitle;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Scores how well a subtitle matches the audio that is actually playing (for example an English
 * dub): the share of spoken words, as heard by the speech model, that the subtitle also has at
 * about the same time. A "dubtitle" written from the dub script scores high; subtitles translated
 * from the original language say the same thing in other words and score low.
 *
 * The subtitle may be offset from the audio, so the best offset is found first (every heard word
 * votes for the offsets at which the subtitle has the same word), and returned too, for syncing.
 * Plain Java so it can be tested on its own.
 */
public final class DubtitleScorer {
    /** A heard word, or a subtitle word, with its time in milliseconds. */
    public static final class Word {
        public final long ms;
        public final String text;
        public Word(long ms, String text) { this.ms = ms; this.text = normalize(text); }
    }

    public static final class Score {
        /** 0-100: share of heard words the subtitle has at the found offset. */
        public final int percent;
        /** Add this to the subtitle's times to line them up with the audio. */
        public final long offsetMs;
        public final int heardWords;
        public Score(int percent, long offsetMs, int heardWords) {
            this.percent = percent; this.offsetMs = offsetMs; this.heardWords = heardWords;
        }
        @Override public String toString() { return percent + "% at " + offsetMs + " ms (" + heardWords + " words)"; }
    }

    static final long MAX_OFFSET_MS = 60_000L;
    static final long BUCKET_MS = 250L;
    static final long TOLERANCE_MS = 1_500L;
    /** Very common words say nothing about which subtitle it is. */
    static final java.util.Set<String> STOP = new java.util.HashSet<>(java.util.Arrays.asList(
        "the", "a", "an", "and", "or", "to", "of", "in", "on", "is", "it", "i", "you", "we", "he", "she",
        "they", "that", "this", "what", "be", "are", "was", "for", "with", "my", "your", "me", "do", "no",
        "yes", "oh", "so", "but", "not", "just", "uh", "um", "ah", "hey"));

    private DubtitleScorer() {}

    static String normalize(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toLowerCase(Locale.ROOT).toCharArray()) if (Character.isLetterOrDigit(c)) b.append(c);
        return b.toString();
    }

    /** Splits subtitle cues into words, spreading each cue's words evenly over its time. */
    public static List<Word> cueWords(long startMs, long endMs, String text, List<Word> into) {
        String[] parts = text.replaceAll("<[^>]*>|\\{[^}]*\\}", " ").split("[\\s\\-—]+");
        List<String> words = new ArrayList<>();
        for (String p : parts) { String n = normalize(p); if (!n.isEmpty()) words.add(n); }
        long dur = Math.max(1, endMs - startMs);
        for (int i = 0; i < words.size(); i++) {
            into.add(new Word(startMs + dur * (2L * i + 1) / (2L * words.size()), words.get(i)));
        }
        return into;
    }

    /** @return the score, or null when too few words were heard to judge (under 25). */
    public static Score score(List<Word> heard, List<Word> subtitle) {
        return score(heard, subtitle, 25);
    }

    /** As {@link #score(List, List)}, judging from as few as {@code minUseful} useful heard words. */
    public static Score score(List<Word> heard, List<Word> subtitle, int minUseful) {
        List<Word> useful = new ArrayList<>();
        for (Word w : heard) if (w.text.length() >= 2 && !STOP.contains(w.text)) useful.add(w);
        if (useful.size() < minUseful || subtitle.isEmpty()) return null;
        Map<String, List<Long>> byText = new HashMap<>();
        for (Word w : subtitle) {
            if (w.text.length() < 2 || STOP.contains(w.text)) continue;
            byText.computeIfAbsent(w.text, k -> new ArrayList<>()).add(w.ms);
        }

        // Vote for offsets.
        Map<Long, Integer> votes = new HashMap<>();
        for (Word h : useful) {
            List<Long> at = byText.get(h.text);
            if (at == null) continue;
            for (long s : at) {
                long off = h.ms - s;
                if (Math.abs(off) > MAX_OFFSET_MS) continue;
                long b = Math.round((double) off / BUCKET_MS);
                votes.merge(b, 1, Integer::sum);
                votes.merge(b - 1, 1, Integer::sum);
                votes.merge(b + 1, 1, Integer::sum);
            }
        }
        long bestBucket = 0;
        int best = -1;
        for (Map.Entry<Long, Integer> e : votes.entrySet()) {
            if (e.getValue() > best || (e.getValue() == best && Math.abs(e.getKey()) < Math.abs(bestBucket))) {
                best = e.getValue();
                bestBucket = e.getKey();
            }
        }
        long offset = bestBucket * BUCKET_MS;

        // Share of heard words the subtitle has near the same time.
        int matched = 0;
        for (Word h : useful) {
            List<Long> at = byText.get(h.text);
            if (at == null) continue;
            for (long s : at) if (Math.abs(s + offset - h.ms) <= TOLERANCE_MS) { matched++; break; }
        }
        return new Score((int) Math.round(100.0 * matched / useful.size()), offset, useful.size());
    }

    /**
     * Hints from file names: subtitles named as dub subtitles, or matching the stream's dub tags,
     * get a small boost; "forced" and "SDH/CC" (captions of the original audio) get none.
     */
    public static int nameBonus(String subtitleName, String streamName) {
        String s = subtitleName == null ? "" : subtitleName.toLowerCase(Locale.ROOT);
        String v = streamName == null ? "" : streamName.toLowerCase(Locale.ROOT);
        int bonus = 0;
        if (s.contains("dubtitle") || s.contains("dub")) bonus += 5;
        if ((v.contains("dub") || v.contains("dual audio")) && s.contains("dub")) bonus += 3;
        if (s.contains("forced") || s.contains("signs")) bonus -= 10;
        return bonus;
    }
}
