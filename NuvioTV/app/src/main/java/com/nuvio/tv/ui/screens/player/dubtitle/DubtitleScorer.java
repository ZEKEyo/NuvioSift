package com.nuvio.tv.ui.screens.player.dubtitle;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Scores how well a subtitle matches the audio that is actually playing (for example an English
 * dub): the share of spoken words, as heard by the speech model, that the subtitle also has at
 * about the same time. Mirrors NuvioMobile-Sift's DubtitleScorer (contractions, possessives,
 * spoken numbers, 1-edit long-word ASR tolerance, and per-spot commercial-break shift refinement).
 * Plain Java so it can be tested on its own.
 */
public final class DubtitleScorer {
    /** A heard word, or a subtitle word, with its time in milliseconds. */
    public static final class Word {
        public final long ms;
        public final String text;
        final List<String> canonical;

        public Word(long ms, String text) {
            this.ms = ms;
            this.text = normalize(text);
            this.canonical = expandTokens(text);
        }
    }

    public static final class Score {
        /** 0-100: share of heard words the subtitle has at the found offset. */
        public final int percent;
        /** Add this to the subtitle's times to line them up with the audio. */
        public final long offsetMs;
        public final int heardWords;

        public Score(int percent, long offsetMs, int heardWords) {
            this.percent = percent;
            this.offsetMs = offsetMs;
            this.heardWords = heardWords;
        }

        @Override
        public String toString() {
            return percent + "% at " + offsetMs + " ms (" + heardWords + " words)";
        }
    }

    private static final class Tok {
        final long ms;
        final String text;

        Tok(long ms, String text) {
            this.ms = ms;
            this.text = text;
        }
    }

    static final long MAX_OFFSET_MS = 60_000L;
    static final long BUCKET_MS = 250L;
    static final long TOLERANCE_MS = 2_200L;
    private static final long SPOT_CLUSTER_GAP_MS = 30_000L;
    private static final long LOCAL_SHIFT_MAX_MS = 2_500L;

    /** Very common words say nothing about which subtitle it is. */
    static final Set<String> STOP = new HashSet<>(Arrays.asList(
        "the", "a", "an", "and", "or", "to", "of", "in", "on", "is", "it", "i", "you", "we", "he", "she",
        "they", "that", "this", "what", "be", "are", "was", "for", "with", "my", "your", "me", "do", "no",
        "yes", "oh", "so", "but", "not", "just", "uh", "um", "ah", "hey", "am"));

    private static final Map<String, List<String>> CONTRACTIONS = new HashMap<>();
    static {
        putC("don't", "do", "not"); putC("dont", "do", "not");
        putC("doesn't", "does", "not"); putC("doesnt", "does", "not");
        putC("didn't", "did", "not"); putC("didnt", "did", "not");
        putC("can't", "can", "not"); putC("cant", "can", "not"); putC("cannot", "can", "not");
        putC("won't", "will", "not"); putC("wont", "will", "not");
        putC("isn't", "is", "not"); putC("isnt", "is", "not");
        putC("aren't", "are", "not"); putC("arent", "are", "not");
        putC("wasn't", "was", "not"); putC("wasnt", "was", "not");
        putC("weren't", "were", "not"); putC("werent", "were", "not");
        putC("wouldn't", "would", "not"); putC("wouldnt", "would", "not");
        putC("couldn't", "could", "not"); putC("couldnt", "could", "not");
        putC("shouldn't", "should", "not"); putC("shouldnt", "should", "not");
        putC("haven't", "have", "not"); putC("havent", "have", "not");
        putC("hasn't", "has", "not"); putC("hasnt", "has", "not");
        putC("hadn't", "had", "not"); putC("hadnt", "had", "not");
        putC("i'm", "i", "am"); putC("im", "i", "am");
        putC("you're", "you", "are"); putC("youre", "you", "are");
        putC("we're", "we", "are");
        putC("they're", "they", "are"); putC("theyre", "they", "are");
        putC("it's", "it", "is"); putC("that's", "that", "is"); putC("thats", "that", "is");
        putC("what's", "what", "is"); putC("whats", "what", "is");
        putC("who's", "who", "is"); putC("whos", "who", "is");
        putC("where's", "where", "is"); putC("wheres", "where", "is");
        putC("there's", "there", "is"); putC("theres", "there", "is");
        putC("here's", "here", "is"); putC("heres", "here", "is");
        putC("he's", "he", "is"); putC("she's", "she", "is");
        putC("let's", "let", "us"); putC("lets", "let", "us");
        putC("i'll", "i", "will"); putC("you'll", "you", "will"); putC("youll", "you", "will");
        putC("we'll", "we", "will"); putC("he'll", "he", "will"); putC("she'll", "she", "will");
        putC("they'll", "they", "will"); putC("theyll", "they", "will");
        putC("i've", "i", "have"); putC("you've", "you", "have"); putC("youve", "you", "have");
        putC("we've", "we", "have"); putC("weve", "we", "have");
        putC("they've", "they", "have"); putC("theyve", "they", "have");
        putC("i'd", "i", "would"); putC("you'd", "you", "would"); putC("youd", "you", "would");
        putC("we'd", "we", "would"); putC("he'd", "he", "would"); putC("she'd", "she", "would");
        putC("they'd", "they", "would"); putC("theyd", "they", "would");
        putC("gonna", "going", "to"); putC("wanna", "want", "to");
        putC("gotta", "got", "to"); putC("kinda", "kind", "of");
        putC("sorta", "sort", "of"); putC("alright", "all", "right");
        putC("c'mon", "come", "on"); putC("cmon", "come", "on");
        putC("ok", "okay"); putC("yeah", "yes"); putC("yep", "yes"); putC("yup", "yes");
        putC("nah", "no"); putC("nope", "no");
        putC("everybody", "everyone"); putC("somebody", "someone");
        putC("anybody", "anyone"); putC("nobody", "no", "one");
    }

    private static void putC(String k, String... vals) {
        CONTRACTIONS.put(k, Arrays.asList(vals));
    }

    private static final String[] ONES = {
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
        "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen"
    };
    private static final String[] TENS = {
        "", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety"
    };

    private DubtitleScorer() {}

    static String normalize(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length());
        for (char c : s.toLowerCase(Locale.ROOT).toCharArray()) {
            if (Character.isLetterOrDigit(c)) b.append(c);
        }
        return b.toString();
    }

    static List<String> expandTokens(String raw) {
        if (raw == null || raw.isEmpty()) return Collections.emptyList();
        String lower = raw.toLowerCase(Locale.ROOT).replace('\u2019', '\'');
        int start = 0;
        int end = lower.length();
        while (start < end && !Character.isLetterOrDigit(lower.charAt(start)) && lower.charAt(start) != '\'') start++;
        while (end > start && !Character.isLetterOrDigit(lower.charAt(end - 1)) && lower.charAt(end - 1) != '\'') end--;
        if (start >= end) return Collections.emptyList();
        String cleaned = lower.substring(start, end);
        List<String> mapped = CONTRACTIONS.get(cleaned);
        if (mapped != null) return mapped;
        String stem = (cleaned.length() >= 4 && cleaned.endsWith("'s"))
            ? cleaned.substring(0, cleaned.length() - 2)
            : cleaned;
        String norm = normalize(stem);
        if (norm.isEmpty()) return Collections.emptyList();
        mapped = CONTRACTIONS.get(norm);
        if (mapped != null) return mapped;
        if (norm.length() <= 4) {
            boolean allDigits = true;
            for (int i = 0; i < norm.length(); i++) {
                if (!Character.isDigit(norm.charAt(i))) {
                    allDigits = false;
                    break;
                }
            }
            if (allDigits) {
                try {
                    int num = Integer.parseInt(norm);
                    if (num >= 0 && num <= 9999) return numberToWords(num);
                } catch (NumberFormatException ignored) {}
            }
        }
        return Collections.singletonList(norm);
    }

    private static List<String> numberToWords(int n) {
        if (n < 20) return Collections.singletonList(ONES[n]);
        List<String> out = new ArrayList<>(4);
        int rem = n;
        if (rem >= 1000) {
            out.add(ONES[rem / 1000]);
            out.add("thousand");
            rem %= 1000;
        }
        if (rem >= 100) {
            out.add(ONES[rem / 100]);
            out.add("hundred");
            rem %= 100;
        }
        if (rem >= 20) {
            out.add(TENS[rem / 10]);
            rem %= 10;
        }
        if (rem > 0) out.add(ONES[rem]);
        return out;
    }

    /** Splits subtitle cues into words, spreading each cue's words evenly over its time. */
    public static List<Word> cueWords(long startMs, long endMs, String text, List<Word> into) {
        String[] parts = text.replaceAll("<[^>]*>|\\{[^}]*\\}", " ").split("[\\s\\-\u2014\u2013]+");
        List<String> rawWords = new ArrayList<>();
        for (String p : parts) {
            if (!normalize(p).isEmpty()) rawWords.add(p);
        }
        long dur = Math.max(1, endMs - startMs);
        for (int i = 0; i < rawWords.size(); i++) {
            into.add(new Word(startMs + dur * (2L * i + 1) / (2L * rawWords.size()), rawWords.get(i)));
        }
        return into;
    }

    /** @return the score, or null when too few words were heard to judge (under 25). */
    public static Score score(List<Word> heard, List<Word> subtitle) {
        return score(heard, subtitle, 25);
    }

    /** As {@link #score(List, List)}, judging from as few as {@code minUseful} useful heard words. */
    public static Score score(List<Word> heard, List<Word> subtitle, int minUseful) {
        List<Tok> useful = new ArrayList<>(heard.size());
        for (Word w : heard) {
            for (String tok : w.canonical) {
                if (tok.length() >= 2 && !STOP.contains(tok)) useful.add(new Tok(w.ms, tok));
            }
        }
        if (useful.size() < minUseful || subtitle.isEmpty()) return null;

        Map<String, List<Long>> byText = new HashMap<>();
        List<Tok> subToks = new ArrayList<>(subtitle.size());
        for (Word w : subtitle) {
            for (String tok : w.canonical) {
                if (tok.length() < 2 || STOP.contains(tok)) continue;
                byText.computeIfAbsent(tok, k -> new ArrayList<>()).add(w.ms);
                subToks.add(new Tok(w.ms, tok));
            }
        }
        if (subToks.isEmpty()) return null;
        subToks.sort(Comparator.comparingLong(t -> t.ms));

        // Vote for global offset.
        Map<Long, Integer> votes = new HashMap<>();
        for (Tok h : useful) {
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
        long globalOffset = bestBucket * BUCKET_MS;

        useful.sort(Comparator.comparingLong(t -> t.ms));
        List<List<Tok>> clusters = new ArrayList<>();
        List<Tok> cur = new ArrayList<>();
        for (Tok h : useful) {
            if (!cur.isEmpty() && h.ms - cur.get(cur.size() - 1).ms > SPOT_CLUSTER_GAP_MS) {
                clusters.add(cur);
                cur = new ArrayList<>();
            }
            cur.add(h);
        }
        if (!cur.isEmpty()) clusters.add(cur);

        int matched = 0;
        for (List<Tok> cluster : clusters) {
            long localOffset = refineClusterOffset(cluster, byText, globalOffset);
            for (Tok h : cluster) {
                if (hasExactMatch(h, byText, localOffset) || hasNearMatch(h, subToks, localOffset)) {
                    matched++;
                }
            }
        }
        int pct = Math.max(0, Math.min(100, (int) Math.round(100.0 * matched / useful.size())));
        return new Score(pct, globalOffset, useful.size());
    }

    private static long refineClusterOffset(List<Tok> cluster, Map<String, List<Long>> byText, long globalOffset) {
        if (cluster.size() < 4) return globalOffset;
        int baseMatches = 0;
        for (Tok t : cluster) if (hasExactMatch(t, byText, globalOffset)) baseMatches++;
        long bestOffset = globalOffset;
        int bestMatches = baseMatches;
        for (long shift = -LOCAL_SHIFT_MAX_MS; shift <= LOCAL_SHIFT_MAX_MS; shift += BUCKET_MS) {
            if (shift == 0L) continue;
            long cand = globalOffset + shift;
            int m = 0;
            for (Tok t : cluster) if (hasExactMatch(t, byText, cand)) m++;
            if (m >= bestMatches + 2 || (m > bestMatches && m >= baseMatches + 2)) {
                bestMatches = m;
                bestOffset = cand;
            }
        }
        return bestOffset;
    }

    private static boolean hasExactMatch(Tok h, Map<String, List<Long>> byText, long offset) {
        List<Long> at = byText.get(h.text);
        if (at == null) return false;
        for (long s : at) {
            if (Math.abs(s + offset - h.ms) <= TOLERANCE_MS) return true;
        }
        return false;
    }

    private static boolean hasNearMatch(Tok h, List<Tok> subToks, long offset) {
        if (h.text.length() < 5) return false;
        long targetSubMs = h.ms - offset;
        long loMs = targetSubMs - TOLERANCE_MS;
        long hiMs = targetSubMs + TOLERANCE_MS;
        int lo = 0;
        int hi = subToks.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (subToks.get(mid).ms < loMs) lo = mid + 1; else hi = mid;
        }
        char firstChar = h.text.charAt(0);
        for (int idx = lo; idx < subToks.size() && subToks.get(idx).ms <= hiMs; idx++) {
            String cand = subToks.get(idx).text;
            if (cand.length() >= 5 && cand.charAt(0) == firstChar && Math.abs(cand.length() - h.text.length()) <= 1) {
                if (editDistanceAtMostOne(h.text, cand)) return true;
            }
        }
        return false;
    }

    private static boolean editDistanceAtMostOne(String a, String b) {
        int m = a.length();
        int n = b.length();
        if (Math.abs(m - n) > 1) return false;
        int i = 0;
        int j = 0;
        int diffs = 0;
        while (i < m && j < n) {
            if (a.charAt(i) == b.charAt(j)) {
                i++;
                j++;
            } else {
                diffs++;
                if (diffs > 1) return false;
                if (m > n) i++;
                else if (n > m) j++;
                else {
                    i++;
                    j++;
                }
            }
        }
        if (i < m || j < n) diffs++;
        return diffs <= 1;
    }

    /**
     * Hints from file names: subtitles named as dub subtitles, or matching the stream's dub tags,
     * get a small boost; "forced" and "signs" get a penalty.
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
