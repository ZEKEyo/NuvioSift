package com.nuvio.tv.ui.screens.player.sift;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Sift decision logic, free of Android so it can be tested on its own.
 *
 * Inputs: the selected subtitle's lines when they are known ahead (addon subtitles), words heard
 * by the speech recogniser ahead of playback, the playhead, and the line currently on screen.
 * Output: {@link #schedule}, the media-time ranges to mute, plus a "mute this line now" answer for
 * lines that are only known once they appear (built-in subtitles).
 *
 * Modes:
 *  - listening off: lines with swears are muted whole (or just the addon's marked span).
 *  - listening, guided: only speech around lines with swears is transcribed; each swear is placed
 *    by aligning the line's words with the heard words ({@link WordLocator}).
 *  - listening, everything: all speech is transcribed and every heard swear is muted, even ones
 *    the subtitles leave out; lines are still used to place swears the recogniser mishears.
 */
public final class SiftEngine {
    public final MuteSchedule schedule = new MuteSchedule();

    private final Object lock = new Object();
    private volatile ProfanityMatcher matcher = ProfanityMatcher.standard();
    private volatile boolean listening = true;
    private volatile boolean listenAll = false;
    private volatile long padUs = 120_000L;
    /** Noisy lines whose swear can't be placed are muted whole (setting; on by default). */
    private volatile boolean noisySafe = true;
    /**
     * Padding after a heard word. Small: the word's end is already placed just before the next
     * word starts, and more padding here cuts into the next word.
     */
    static final long TAIL_PAD_US = 30_000L;
    /** Padding on both sides of a word whose edges were snapped onto the gaps between words. */
    static final long EXACT_PAD_US = 15_000L;

    private List<CleanCue> flagged = Collections.emptyList();
    /** Nothing more to do for the line (placed exactly, or past). */
    private boolean[] resolved = new boolean[0];
    /** The line is muted by a guess for now; keep trying to place it exactly until it plays. */
    private boolean[] guessed = new boolean[0];
    private volatile long lastPlayheadUs = Long.MIN_VALUE;
    private boolean cuesKnown = false;
    private final TreeMap<Long, HeardWord> heard = new TreeMap<>();
    /** Bursts of speech sound (about one per word) in the audio transcribed so far. */
    private final TreeMap<Long, Long> bursts = new TreeMap<>();

    private int located, fallbacks, heardSwears;
    private volatile long lastHeardEndUs = Long.MIN_VALUE;

    /** Receives one line per decision, for diagnostics (adb logcat -s Sift). */
    public interface Logger {
        void log(String line);
    }

    private volatile Logger logger;

    public void setLogger(Logger logger) {
        this.logger = logger;
    }

    private void log(String line) {
        Logger l = logger;
        if (l != null) l.log(line);
    }

    static String clock(long us) {
        long s = Math.max(0, us / 1_000_000L);
        return String.format(java.util.Locale.ROOT, "%d:%02d:%02d.%d", s / 3600, (s / 60) % 60, s % 60, Math.max(0, us / 100_000L) % 10);
    }

    /** Decide this long before a line starts, at the latest. */
    static final long DECISION_LEAD_US = 450_000L;
    static final long LINE_PAD_US = 100_000L;
    /** Lines up to this long are muted whole when a swear can't be placed; longer ones get an estimate. */
    static final long SHORT_LINE_US = 2_200_000L;
    static final long TIGHT_SHORT_LINE_US = 900_000L;
    static final long MIN_GUESS_HALF_US = 550_000L;
    static final long TIGHT_GUESS_HALF_US = 320_000L;
    static final long KEEP_HEARD_US = 60_000_000L;

    public void setOptions(ProfanityMatcher matcher, boolean listening, boolean listenAll, long padMs) {
        this.matcher = matcher;
        this.listening = listening;
        this.listenAll = listenAll;
        this.padUs = Math.max(0, padMs) * 1000L;
    }

    public void setNoisySafe(boolean noisySafe) {
        this.noisySafe = noisySafe;
    }

    public ProfanityMatcher matcher() {
        return matcher;
    }

    /** The selected subtitle's lines are known in advance (null: not known, e.g. built-in subtitles). */
    public void setCues(List<CleanCue> cues) {
        synchronized (lock) {
            if (cues == null) {
                cuesKnown = false;
                clearLineMutes();
                flagged = Collections.emptyList();
                resolved = new boolean[0];
                guessed = new boolean[0];
                return;
            }
            List<CleanCue> f = new ArrayList<>();
            for (CleanCue c : cues) if (matcher.contains(c.text) || !c.markerSpans.isEmpty()) f.add(c);
            f.sort((a, b) -> Long.compare(a.startUs, b.startUs));
            clearLineMutes();
            flagged = f;
            resolved = new boolean[f.size()];
            guessed = new boolean[f.size()];
            cuesKnown = true;
        }
    }

    public boolean cuesKnown() {
        synchronized (lock) {
            return cuesKnown;
        }
    }

    /** Whether speech in [startUs, endUs] should be transcribed. */
    public boolean wantsSpeech(long startUs, long endUs) {
        if (!listening) return false;
        synchronized (lock) {
            if (listenAll || !cuesKnown) return true;
            for (int i = 0; i < flagged.size(); i++) {
                CleanCue c = flagged.get(i);
                if (c.startUs - 1_500_000L >= endUs) break;
                if (!resolved[i] && c.endUs + 1_500_000L > startUs) return true;
            }
            return false;
        }
    }

    /**
     * Whether audio at [timeUs] needs decoding at all. With lines known ahead and "listen to
     * everything" off, only the audio around lines with an undecided swear is decoded.
     */
    public boolean wantsAudioAt(long timeUs) {
        if (!listening) return false;
        synchronized (lock) {
            if (listenAll || !cuesKnown) return true;
            for (int i = 0; i < flagged.size(); i++) {
                CleanCue c = flagged.get(i);
                if (c.startUs - 3_000_000L >= timeUs) break;
                if (!resolved[i] && c.endUs + 2_000_000L > timeUs) return true;
            }
            return false;
        }
    }

    /** Speech overlapping a line with an undecided swear: transcribe it before anything else. */
    public boolean isPriority(long startUs, long endUs) {
        synchronized (lock) {
            for (int i = 0; i < flagged.size(); i++) {
                CleanCue c = flagged.get(i);
                if (c.startUs - 1_000_000L >= endUs) break;
                if (!resolved[i] && c.endUs + 1_000_000L > startUs) return true;
            }
            return false;
        }
    }

    /**
     * Swear words the subtitles say are spoken in or near [startUs, endUs], for the recogniser to
     * listen for. Empty when the subtitles aren't known ahead.
     */
    public List<String> expectedSwears(long startUs, long endUs) {
        List<String> out = new ArrayList<>();
        synchronized (lock) {
            if (!cuesKnown) return out;
            for (CleanCue c : flagged) {
                if (c.startUs - 1_000_000L >= endUs || c.endUs + 1_000_000L <= startUs) continue;
                String plain = CleanCue.stripTags(c.text).replace(String.valueOf(ProfanityMatcher.MUTE_MARK), "");
                for (int[] h : matcher.find(plain)) {
                    String word = plain.substring(h[0], h[1]);
                    // Masked swears ("f***") can't be listened for.
                    if (word.matches("[\\p{L}' ]+") && !out.contains(word)) out.add(word);
                }
            }
        }
        return out;
    }

    /** How far past the playhead speech has been transcribed (negative: behind). */
    public long transcribedAheadUs(long playheadUs) {
        long last = lastHeardEndUs;
        return last == Long.MIN_VALUE ? Long.MIN_VALUE : last - playheadUs;
    }

    /** Words heard in one speech segment. Heard swears are muted directly; lines nearby are retried. */
    public void onHeard(List<HeardWord> words) {
        if (words.isEmpty()) return;
        long last = Long.MIN_VALUE;
        synchronized (lock) {
            for (HeardWord w : words) {
                // Deduplicate identical words shifted by a few frames across overlapping windows.
                Map.Entry<Long, HeardWord> prev = heard.floorEntry(w.startUs);
                if (prev != null && Math.abs(w.startUs - prev.getKey()) <= 180_000L
                    && prev.getValue().text.equalsIgnoreCase(w.text)) {
                    last = Math.max(last, w.endUs);
                    lastHeardEndUs = Math.max(lastHeardEndUs, w.endUs);
                    continue;
                }
                Map.Entry<Long, HeardWord> next = heard.ceilingEntry(w.startUs);
                if (next != null && Math.abs(next.getKey() - w.startUs) <= 180_000L
                    && next.getValue().text.equalsIgnoreCase(w.text)) {
                    last = Math.max(last, w.endUs);
                    lastHeardEndUs = Math.max(lastHeardEndUs, w.endUs);
                    continue;
                }
                heard.put(w.startUs, w);
                last = Math.max(last, w.endUs);
                lastHeardEndUs = Math.max(lastHeardEndUs, w.endUs);
                if (listening && matcher.isSwearWord(w.text)) {
                    schedule.set("heard:" + w.startUs / 50_000L, Collections.singletonList(
                        new long[]{w.startUs - leadPad(w), w.endUs + tailPad(w)}));
                    heardSwears++;
                    log("heard swear " + clock(w.startUs) + "-" + clock(w.endUs) + (w.exactEdges ? " (edges snapped)" : "")
                        + " \"" + matcher.censor(w.text) + "\" in: " + context(words, w));
                }
            }
            // A flagged line is ready once speech after it has been heard.
            // A flagged line is ready once speech after it has been heard. Lines muted by a guess
            // are retried too, as long as they haven't finished playing.
            for (int i = 0; i < flagged.size(); i++) {
                CleanCue c = flagged.get(i);
                if (!resolved[i] && c.endUs < last && c.endUs > lastPlayheadUs) resolve(i, false);
            }
        }
    }

    /**
     * "Check your work": the same speech was transcribed again with the planned mutes silenced.
     * A swear still heard gets muted too; a neighbouring word that disappeared is kept audible
     * (only outside the swears the first listen heard).
     */
    public void onVerified(List<HeardWord> first, List<HeardWord> second, List<long[]> mutes) {
        synchronized (lock) {
            for (HeardWord w : second) {
                if (!matcher.isSwearWord(w.text)) continue;
                schedule.set("verify:" + w.startUs / 50_000L, Collections.singletonList(
                    new long[]{w.startUs - leadPad(w), w.endUs + tailPad(w)}));
                log("check: swear still heard at " + clock(w.startUs) + "-" + clock(w.endUs) + ", muted it too");
            }
            for (long[] r : mutes) {
                for (HeardWord w : first) {
                    if (matcher.isSwearWord(w.text) || w.endUs <= r[0] || w.startUs >= r[1]) continue;
                    boolean survived = false;
                    for (HeardWord v : second) {
                        if (Math.abs(v.startUs - w.startUs) < 250_000L
                            && WordLocator.similar(WordLocator.normalize(v.text), WordLocator.normalize(w.text))) {
                            survived = true;
                            break;
                        }
                    }
                    if (survived) continue;
                    long from = Math.max(w.startUs, r[0]), to = Math.min(w.endUs, r[1]);
                    // Never give back time where a swear was heard, by either listen.
                    for (HeardWord x : first) if (matcher.isSwearWord(x.text)) { long[] t = trimAround(from, to, x); from = t[0]; to = t[1]; }
                    for (HeardWord x : second) if (matcher.isSwearWord(x.text)) { long[] t = trimAround(from, to, x); from = t[0]; to = t[1]; }
                    if (to - from < 40_000L) continue;
                    schedule.allow("keep:" + w.startUs / 50_000L, from, to);
                    log("check: \"" + w.text + "\" was cut off at " + clock(from) + "-" + clock(to) + ", kept it audible");
                }
            }
        }
    }

    /** Shrinks [from, to) so it doesn't overlap the word (plus a little), keeping the larger side. */
    private static long[] trimAround(long from, long to, HeardWord x) {
        long xs = x.startUs - EXACT_PAD_US, xe = x.endUs + EXACT_PAD_US;
        if (xe <= from || xs >= to) return new long[]{from, to};
        long left = xs - from, right = to - xe;
        if (left <= 0 && right <= 0) return new long[]{from, from};
        return left >= right ? new long[]{from, xs} : new long[]{xe, to};
    }

    /** Bursts of speech sound in a transcribed segment (see {@link SpeechBursts}). */
    public void onBursts(List<long[]> found) {
        synchronized (lock) {
            for (long[] b : found) bursts.put(b[0], b[1]);
        }
    }

    /** Called often with the playhead: lines about to start get decided, using a fallback if needed. */
    public void tick(long playheadUs) {
        synchronized (lock) {
            lastPlayheadUs = playheadUs;
            for (int i = 0; i < flagged.size(); i++) {
                if (resolved[i]) continue;
                CleanCue c = flagged.get(i);
                if (c.startUs - playheadUs > DECISION_LEAD_US) break;
                if (c.endUs < playheadUs) { resolved[i] = true; continue; }
                if (!guessed[i]) resolve(i, true);
            }
            Long cut = heard.lowerKey(playheadUs - KEEP_HEARD_US);
            if (cut != null) heard.headMap(cut, true).clear();
            Long bcut = bursts.lowerKey(playheadUs - KEEP_HEARD_US);
            if (bcut != null) bursts.headMap(bcut, true).clear();
        }
    }

    /** Drops heard words & bursts older than cutUs (safe to call when profanity muting is off). */
    public void pruneHeardBefore(long cutUs) {
        if (cutUs <= 0L) return;
        synchronized (lock) {
            Long cut = heard.lowerKey(cutUs);
            if (cut != null) heard.headMap(cut, true).clear();
            Long bcut = bursts.lowerKey(cutUs);
            if (bcut != null) bursts.headMap(bcut, true).clear();
        }
    }

    /** After a seek, lines ahead are decided again from fresh audio. */
    public void onSeek(long playheadUs) {
        synchronized (lock) {
            lastHeardEndUs = Long.MIN_VALUE;
            lastPlayheadUs = playheadUs;
            for (int i = 0; i < flagged.size(); i++) {
                if (flagged.get(i).endUs >= playheadUs) {
                    // Decide it again from fresh audio; an old guess must not linger.
                    if (guessed[i]) schedule.remove(lineKey(i));
                    resolved[i] = false;
                    guessed[i] = false;
                }
            }
        }
    }

    private void resolve(int i, boolean force) {
        CleanCue c = flagged.get(i);
        if (listening) {
            List<long[]> spans = WordLocator.locate(c.text, c.startUs, c.endUs, heardList(), matcher);
            if (spans != null && !spans.isEmpty()) {
                List<long[]> padded = new ArrayList<>();
                for (long[] s : spans) padded.add(new long[]{s[0] - leadPad(heard.get(s[0])), s[1] + tailPad(heard.get(s[0]))});
                schedule.set(lineKey(i), padded); // replaces a guess made earlier
                boolean upgraded = guessed[i];
                resolved[i] = true;
                guessed[i] = false;
                located++;
                log((upgraded ? "placed (replacing guess) " : "placed ") + describe(spans) + " in line " + clock(c.startUs)
                    + " \"" + matcher.censor(c.text) + "\"");
                return;
            }
        }
        if (!force) return;
        String reason = !listening ? "listening off"
            : lastHeardEndUs == Long.MIN_VALUE ? "nothing transcribed yet"
            : lastHeardEndUs < c.endUs ? "speech not transcribed yet (behind by " + (c.endUs - lastHeardEndUs) / 1000 + " ms)"
            : "could not align line with heard words";
        List<long[]> spans = listening ? burstSpans(c) : null;
        String how = "from speech bursts";
        boolean heardOther = listening && !heard.subMap(c.startUs - 300_000L, true, c.endUs + 300_000L, true).isEmpty();
        if (spans == null && heardOther && noisySafe) {
            // Speech was heard but none of it matches the line: loud background, or other people
            // talking over it. The swear could be anywhere, so never let it through: mute the
            // whole line when it's short, or a wide window around the swear's place in the text.
            spans = noisyLineSpans(c);
            how = "whole line or wide window (noisy, words not recognised)";
        }
        if (spans == null) {
            spans = !c.markerSpans.isEmpty() ? (listening ? narrowMarkerSpans(c.markerSpans) : c.markerSpans)
                : estimateSpans(c.text, c.startUs, c.endUs, matcher, listening && !noisySafe);
            how = "from text position";
        }
        schedule.set(lineKey(i), spans);
        // Listening: keep trying to place it exactly until it plays. Not listening: final.
        if (listening) guessed[i] = true; else resolved[i] = true;
        fallbacks++;
        log("fallback " + describe(spans) + " " + how + " for line " + clock(c.startUs) + "-" + clock(c.endUs) + " (" + reason + ") \""
            + matcher.censor(c.text) + "\"; heard: " + heardIn(c.startUs - 500_000L, c.endUs + 500_000L));
    }

    /**
     * The recogniser couldn't place the swear: place it on the burst of sound at its position in the
     * line. With one burst per word that is exact; otherwise the swear's share of the line's text is
     * mapped onto the line's speech time (pauses left out). Null when no speech was found there.
     */
    private List<long[]> burstSpans(CleanCue c) {
        List<long[]> in = new ArrayList<>();
        for (Map.Entry<Long, Long> e : bursts.subMap(c.startUs - 300_000L, true, c.endUs + 300_000L, true).entrySet()) {
            in.add(new long[]{e.getKey(), e.getValue()});
        }
        if (in.isEmpty()) return null;
        String plain = CleanCue.stripTags(c.text).replace(String.valueOf(ProfanityMatcher.MUTE_MARK), "");
        List<WordLocator.Token> tokens = WordLocator.tokenize(plain, matcher);
        if (tokens.isEmpty()) return null;
        List<long[]> out = new ArrayList<>();
        if (in.size() == tokens.size()) {
            for (int k = 0; k < tokens.size(); k++) {
                if (tokens.get(k).swear) out.add(new long[]{in.get(k)[0] - EXACT_PAD_US, in.get(k)[1] + EXACT_PAD_US});
            }
            return out.isEmpty() ? null : out;
        }
        // Bursts that don't line up one per word aren't trustworthy enough to place a swear by.
        if (noisySafe) return null;
        long speech = 0;
        for (long[] b : in) speech += b[1] - b[0];
        int letters = 0;
        for (WordLocator.Token t : tokens) letters += Math.max(1, t.norm.length());
        int before = 0;
        for (WordLocator.Token t : tokens) {
            int len = Math.max(1, t.norm.length());
            if (t.swear) {
                long from = speechTimeAt(in, speech * before / letters);
                long to = speechTimeAt(in, speech * (before + len) / letters);
                long mid = (from + to) / 2;
                long half = Math.max(BURST_GUESS_HALF_US, (to - from) / 2 + 60_000L);
                out.add(new long[]{mid - half, mid + half});
            }
            before += len;
        }
        return out.isEmpty() ? null : out;
    }

    static final long BURST_GUESS_HALF_US = 280_000L;
    /** Noisy lines up to this long are muted whole when the swear can't be placed. */
    static final long NOISY_WHOLE_LINE_US = 2_600_000L;
    static final long NOISY_HALF_US = 650_000L;

    private List<long[]> noisyLineSpans(CleanCue c) {
        List<long[]> out = new ArrayList<>();
        if (c.endUs - c.startUs <= NOISY_WHOLE_LINE_US) {
            out.add(new long[]{c.startUs - LINE_PAD_US, c.endUs + LINE_PAD_US});
            return out;
        }
        String plain = CleanCue.stripTags(c.text).replace(String.valueOf(ProfanityMatcher.MUTE_MARK), "");
        long dur = c.endUs - c.startUs;
        for (int[] h : matcher.find(plain)) {
            long center = c.startUs + dur * (h[0] + h[1]) / 2 / Math.max(1, plain.length());
            out.add(new long[]{Math.max(c.startUs - LINE_PAD_US, center - NOISY_HALF_US), Math.min(c.endUs + LINE_PAD_US, center + NOISY_HALF_US)});
        }
        if (out.isEmpty()) out.add(new long[]{c.startUs - LINE_PAD_US, c.endUs + LINE_PAD_US});
        return out;
    }

    /** Media time at a given amount of speech into the bursts (pauses skipped). */
    private static long speechTimeAt(List<long[]> bursts, long offsetUs) {
        long left = offsetUs;
        for (long[] b : bursts) {
            long d = b[1] - b[0];
            if (left <= d) return b[0] + left;
            left -= d;
        }
        return bursts.get(bursts.size() - 1)[1];
    }

    private String heardIn(long fromUs, long toUs) {
        StringBuilder b = new StringBuilder();
        for (HeardWord w : heard.subMap(fromUs, true, toUs, true).values()) {
            if (b.length() > 0) b.append(' ');
            b.append(matcher.censor(w.text)).append('@').append(clock(w.startUs));
        }
        return b.length() == 0 ? "nothing" : b.toString();
    }

    private String lineKey(int i) {
        CleanCue c = flagged.get(i);
        return "line:" + c.startUs + ":" + i;
    }

    private void clearLineMutes() {
        for (int i = 0; i < flagged.size(); i++) schedule.remove(lineKey(i));
    }

    /** The addon pads its estimated swear windows generously; keep a tighter window around the middle. */
    static final long MARKER_HALF_US = 300_000L;

    private long leadPad(HeardWord w) { return w != null && w.exactEdges ? EXACT_PAD_US : padUs; }

    private static long tailPad(HeardWord w) { return w != null && w.exactEdges ? EXACT_PAD_US : TAIL_PAD_US; }

    /** The swear with up to two heard words either side, with times, for the log. */
    private String context(List<HeardWord> words, HeardWord w) {
        int i = words.indexOf(w);
        StringBuilder b = new StringBuilder();
        for (int k = Math.max(0, i - 2); k <= Math.min(words.size() - 1, i + 2); k++) {
            HeardWord x = words.get(k);
            if (b.length() > 0) b.append(' ');
            b.append(k == i ? matcher.censor(x.text) : x.text).append('@').append(clock(x.startUs));
        }
        return b.toString();
    }

    static List<long[]> narrowMarkerSpans(List<long[]> spans) {
        List<long[]> out = new ArrayList<>();
        for (long[] s : spans) {
            long mid = (s[0] + s[1]) / 2;
            long half = Math.min((s[1] - s[0]) / 2, MARKER_HALF_US);
            out.add(new long[]{mid - half, mid + half});
        }
        return out;
    }

    /**
     * Where the swears probably are when they couldn't be placed from the audio: short lines are
     * muted whole; in longer lines each swear gets a window around its position in the text.
     */
    static List<long[]> estimateSpans(String text, long startUs, long endUs, ProfanityMatcher matcher) {
        return estimateSpans(text, startUs, endUs, matcher, false);
    }

    static List<long[]> estimateSpans(String text, long startUs, long endUs, ProfanityMatcher matcher, boolean tight) {
        List<long[]> out = new ArrayList<>();
        String plain = CleanCue.stripTags(text).replace(String.valueOf(ProfanityMatcher.MUTE_MARK), "");
        List<int[]> hits = matcher.find(plain);
        long dur = endUs - startUs;
        long shortLimit = tight ? TIGHT_SHORT_LINE_US : SHORT_LINE_US;
        if (hits.isEmpty() || dur <= shortLimit || plain.length() == 0) {
            out.add(new long[]{startUs - LINE_PAD_US, endUs + LINE_PAD_US});
            return out;
        }
        long minHalf = tight ? TIGHT_GUESS_HALF_US : MIN_GUESS_HALF_US;
        long pct = tight ? 8 : 12;
        long half = Math.max(minHalf, dur * pct / 100);
        for (int[] h : hits) {
            long center = startUs + dur * (h[0] + h[1]) / 2 / plain.length();
            out.add(new long[]{Math.max(startUs - LINE_PAD_US, center - half), Math.min(endUs + LINE_PAD_US, center + half)});
        }
        return out;
    }

    private static String describe(List<long[]> spans) {
        StringBuilder sb = new StringBuilder();
        for (long[] s : spans) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(clock(s[0])).append('-').append(clock(s[1]));
        }
        return sb.toString();
    }

    private List<HeardWord> heardList() {
        return new ArrayList<>(heard.values());
    }

    /**
     * A line just appeared on screen and its lines were not known ahead (built-in subtitles).
     * @return true when the whole line should be muted until it changes (the swear could not be placed)
     */
    public boolean onVisibleLine(String text, long playheadUs) {
        if (text == null || text.isEmpty()) return false;
        boolean marked = text.indexOf(ProfanityMatcher.MUTE_MARK) >= 0;
        String plain = text.replace(String.valueOf(ProfanityMatcher.MUTE_MARK), "");
        synchronized (lock) {
            if (cuesKnown) return marked && !listening; // handled ahead; only the old marker behaviour remains
            if (!matcher.contains(plain)) return marked;
            if (listening) {
                List<long[]> spans = WordLocator.locate(plain, playheadUs - 300_000L, Long.MIN_VALUE, heardList(), matcher);
                if (spans != null && !spans.isEmpty()) {
                    boolean anyAhead = false;
                    for (long[] s : spans) {
                        schedule.add(s[0] - leadPad(heard.get(s[0])), s[1] + tailPad(heard.get(s[0])));
                        anyAhead |= s[1] + tailPad(heard.get(s[0])) > playheadUs;
                    }
                    located++;
                    log("placed " + describe(spans) + " in shown line \"" + matcher.censor(plain) + "\"");
                    if (anyAhead) return false;
                }
            }
            fallbacks++;
            // Line end unknown: estimate it from the text (about 14 characters a second).
            long estEnd = playheadUs + Math.max(1_500_000L, CleanCue.stripTags(plain).length() * 1_000_000L / 14);
            if (estEnd - playheadUs > SHORT_LINE_US) {
                List<long[]> guess = estimateSpans(plain, playheadUs, estEnd, matcher);
                for (long[] g : guess) schedule.add(g[0], g[1]);
                log("fallback " + describe(guess) + " for shown line (could not place) \"" + matcher.censor(plain) + "\"");
                return false;
            }
            log("fallback whole shown line at " + clock(playheadUs) + " (could not place) \"" + matcher.censor(plain) + "\"");
            return true;
        }
    }

    /** Short status for the player's diagnostics. */
    public String stats() {
        synchronized (lock) {
            return "located=" + located + " fallback=" + fallbacks
                + " heardUntil=" + (lastHeardEndUs == Long.MIN_VALUE ? "-" : clock(lastHeardEndUs)) + " heardSwears=" + heardSwears
                + " flagged=" + flagged.size() + " heard=" + heard.size() + " mutes=" + schedule.size();
        }
    }

    public void reset() {
        synchronized (lock) {
            heard.clear();
            bursts.clear();
            schedule.clear();
            flagged = Collections.emptyList();
            resolved = new boolean[0];
            guessed = new boolean[0];
            lastPlayheadUs = Long.MIN_VALUE;
            cuesKnown = false;
            located = fallbacks = heardSwears = 0;
            lastHeardEndUs = Long.MIN_VALUE;
        }
    }

    /** Words heard between two times (for tests and diagnostics). */
    public List<HeardWord> heardBetween(long fromUs, long toUs) {
        synchronized (lock) {
            List<HeardWord> out = new ArrayList<>();
            for (Map.Entry<Long, HeardWord> e : heard.subMap(fromUs, true, toUs, true).entrySet()) out.add(e.getValue());
            return out;
        }
    }
}
