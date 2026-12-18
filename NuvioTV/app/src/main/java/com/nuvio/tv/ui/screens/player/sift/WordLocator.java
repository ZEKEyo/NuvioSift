package com.nuvio.tv.ui.screens.player.sift;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds when each swear in a subtitle line is actually spoken.
 *
 * The line's words are aligned against the words the recogniser heard around the line's time
 * (semi-global alignment: every subtitle word is placed, extra heard words around it are free).
 * A swear is then located either directly (the recogniser heard it, or heard something else in
 * exactly that slot) or between the nearest matched words before and after it. That still works
 * when the recogniser mangles or skips the swear itself, which is common.
 */
public final class WordLocator {
    private static final Pattern TOKEN = Pattern.compile("\\p{L}[\\p{L}\\p{N}'*#@$%!]*|\\*{2,}|\\p{N}+");
    private static final long WINDOW_SLACK_US = 1_000_000L;
    private static final long MAX_GUESS_US = 650_000L;

    private WordLocator() {
    }

    static final class Token {
        final String norm;
        final boolean swear;
        Token(String norm, boolean swear) { this.norm = norm; this.swear = swear; }
    }

    static List<Token> tokenize(String text, ProfanityMatcher matcher) {
        List<int[]> hits = matcher.find(text);
        List<Token> out = new ArrayList<>();
        Matcher m = TOKEN.matcher(text);
        while (m.find()) {
            boolean swear = false;
            for (int[] h : hits) if (m.start() < h[1] && m.end() > h[0]) { swear = true; break; }
            out.add(new Token(normalize(m.group()), swear));
        }
        return out;
    }

    static String normalize(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toLowerCase(Locale.ROOT).toCharArray()) if (Character.isLetterOrDigit(c)) sb.append(c);
        return sb.toString();
    }

    static boolean similar(String a, String b) {
        if (a.isEmpty() || b.isEmpty()) return false;
        if (a.equals(b)) return true;
        int la = a.length(), lb = b.length();
        if (Math.min(la, lb) >= 3 && Math.abs(la - lb) <= 2 && (a.startsWith(b) || b.startsWith(a))) return true;
        return Math.min(la, lb) >= 4 && Math.abs(la - lb) <= 1 && editDistance(a, b) <= 1;
    }

    static int editDistance(String a, String b) {
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[b.length()];
    }

    /**
     * @param cueEndUs end of the line, or {@code Long.MIN_VALUE} when unknown (a line just shown on screen)
     * @return [start, end] media ranges (microseconds) of each swear, without padding, or null when the
     *     line could not be placed in what was heard
     */
    public static List<long[]> locate(String cueText, long cueStartUs, long cueEndUs, List<HeardWord> heardAll,
                                      ProfanityMatcher matcher) {
        List<Token> cue = tokenize(cueText, matcher);
        boolean anySwear = false;
        for (Token t : cue) anySwear |= t.swear;
        if (!anySwear) return new ArrayList<>();

        long end = cueEndUs == Long.MIN_VALUE ? cueStartUs + 7_000_000L : cueEndUs;
        List<HeardWord> heard = new ArrayList<>();
        for (HeardWord w : heardAll) {
            if (w.startUs >= cueStartUs - WINDOW_SLACK_US && w.startUs <= end + WINDOW_SLACK_US) heard.add(w);
        }
        if (heard.isEmpty()) return null;
        int n = cue.size(), m = heard.size();
        String[] hn = new String[m];
        boolean[] hSwear = new boolean[m];
        for (int j = 0; j < m; j++) {
            hn[j] = normalize(heard.get(j).text);
            hSwear[j] = matcher.isSwearWord(heard.get(j).text);
        }

        // score[i][j]: best alignment of cue[0..i) ending at heard j (heard prefix free)
        double[][] score = new double[n + 1][m + 1];
        byte[][] move = new byte[n + 1][m + 1]; // 1 diag, 2 up (cue gap), 3 left (heard skip)
        for (int i = 1; i <= n; i++) { score[i][0] = score[i - 1][0] - 1; move[i][0] = 2; }
        for (int i = 1; i <= n; i++) {
            for (int j = 1; j <= m; j++) {
                Token t = cue.get(i - 1);
                double pair;
                if (t.swear && hSwear[j - 1]) pair = 3;
                else if (!t.swear && similar(t.norm, hn[j - 1])) pair = 2;
                else pair = -0.6;
                double diag = score[i - 1][j - 1] + pair;
                double up = score[i - 1][j] - 1;
                double left = score[i][j - 1] - 0.4;
                if (diag >= up && diag >= left) { score[i][j] = diag; move[i][j] = 1; }
                else if (up >= left) { score[i][j] = up; move[i][j] = 2; }
                else { score[i][j] = left; move[i][j] = 3; }
            }
        }
        int bestJ = 0;
        for (int j = 1; j <= m; j++) if (score[n][j] > score[n][bestJ]) bestJ = j;

        int[] alignedTo = new int[n];
        boolean[] anchor = new boolean[n];
        java.util.Arrays.fill(alignedTo, -1);
        int i = n, j = bestJ;
        while (i > 0) {
            byte mv = j == 0 ? 2 : move[i][j];
            if (mv == 1) {
                alignedTo[i - 1] = j - 1;
                Token t = cue.get(i - 1);
                anchor[i - 1] = t.swear ? hSwear[j - 1] : similar(t.norm, hn[j - 1]);
                i--; j--;
            } else if (mv == 2) {
                i--;
            } else {
                j--;
            }
        }
        int anchors = 0, plainTokens = 0;
        for (int k = 0; k < n; k++) {
            if (!cue.get(k).swear) { plainTokens++; if (anchor[k]) anchors++; }
        }

        List<long[]> out = new ArrayList<>();
        for (int k = 0; k < n; k++) {
            if (!cue.get(k).swear) continue;
            int a = alignedTo[k];
            if (a >= 0 && hSwear[a]) { // heard the swear itself
                out.add(new long[]{heard.get(a).startUs, heard.get(a).endUs});
                continue;
            }
            int prev = -1, next = -1;
            for (int p = k - 1; p >= 0; p--) if (!cue.get(p).swear && anchor[p]) { prev = alignedTo[p]; break; }
            for (int q = k + 1; q < n; q++) if (!cue.get(q).swear && anchor[q]) { next = alignedTo[q]; break; }
            boolean trusted = anchors >= Math.min(2, plainTokens) && anchors > 0;
            if (!trusted || (prev < 0 && next < 0)) return null;
            if (a >= 0 && (prev < 0 || a > prev) && (next < 0 || a < next)) { // misheard in its own slot
                out.add(new long[]{heard.get(a).startUs, heard.get(a).endUs});
            } else if (prev >= 0 && next >= 0) {
                if (next - prev > 1) {
                    out.add(new long[]{heard.get(prev + 1).startUs, heard.get(next - 1).endUs});
                } else {
                    long s = heard.get(prev).endUs, e = heard.get(next).startUs;
                    if (e - s < 150_000L) { s = (s + e) / 2 - 200_000L; e = s + 400_000L; }
                    out.add(new long[]{s, Math.min(e, s + 2 * MAX_GUESS_US)});
                }
            } else if (prev >= 0) {
                long s = heard.get(prev).endUs;
                out.add(new long[]{s, s + MAX_GUESS_US});
            } else {
                long e = heard.get(next).startUs;
                out.add(new long[]{e - MAX_GUESS_US, e});
            }
        }
        return out;
    }
}
