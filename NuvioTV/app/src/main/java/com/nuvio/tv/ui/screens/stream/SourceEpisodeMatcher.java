package com.nuvio.tv.ui.screens.stream;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Nuvio Sift: reads a source's name, title, description and file name and decides whether it is
 * the episode being opened. Used so the dub-first ordering for anime never floats the wrong show
 * (Naruto Shippuden for Naruto) or the wrong episode to the top.
 *
 * <p>Plain Java so it is unit tested with the other Sift tests.
 */
public final class SourceEpisodeMatcher {
    public static final int MISMATCH = -1;
    public static final int UNKNOWN = 0;
    public static final int MATCH = 1;

    private SourceEpisodeMatcher() {}

    /** Words that mark a different show or sequel when the wanted title doesn't have them. */
    private static final String[] SEQUEL_MARKERS = {
        "shippuden", "shippuuden", "boruto", "next generations", "brotherhood", "kai",
        "zoku", "2nd season", "3rd season", "season 2", "season 3", "final season",
        "the movie", "movie", "ova", "oad", "special", "recap"
    };

    private static final Pattern SXXEYY = Pattern.compile("\\bs(\\d{1,2})[ ._-]?e(\\d{1,4})\\b");
    private static final Pattern NXNN = Pattern.compile("\\b(\\d{1,2})x(\\d{2,4})\\b");
    private static final Pattern EPISODE_WORD = Pattern.compile("\\b(?:ep|episode|e)[ ._#-]?(\\d{1,4})\\b");
    private static final Pattern DASH_NUMBER = Pattern.compile("(?:^|\\s)-\\s+(\\d{1,4})(?:v\\d)?(?=\\s|\\[|\\(|\\.|$)");
    private static final Pattern HASH_NUMBER = Pattern.compile("#(\\d{1,4})\\b");
    private static final Pattern RANGE = Pattern.compile("\\b(\\d{1,4})\\s*(?:-|~|to)\\s*(\\d{1,4})\\b");
    private static final Pattern SEASON_ONLY = Pattern.compile("\\b(?:s|season[ ._-]?)(\\d{1,2})\\b(?![ ._-]?e\\d)");

    /**
     * @param text everything known about the source (name, title, description, file name)
     * @param showTitle the show's name, e.g. "Naruto"
     * @param season the wanted season, or null when unknown (anime ids often have none)
     * @param episode the wanted episode number, or null for a film
     * @return {@link #MATCH}, {@link #MISMATCH} or {@link #UNKNOWN}
     */
    public static int match(String text, String showTitle, Integer season, Integer episode) {
        if (text == null || text.isEmpty()) return UNKNOWN;
        String t = text.toLowerCase(Locale.ROOT).replace('_', ' ').replace('.', ' ');
        String title = showTitle == null ? "" : showTitle.toLowerCase(Locale.ROOT);

        // Another show in the same franchise: "Naruto Shippuden" when "Naruto" is wanted.
        if (!title.isEmpty()) {
            for (String marker : SEQUEL_MARKERS) {
                if (!title.contains(marker) && containsWord(t, marker)) return MISMATCH;
            }
        }
        if (episode == null) return UNKNOWN;

        boolean sawEpisode = false;
        Matcher m = SXXEYY.matcher(t);
        while (m.find()) {
            sawEpisode = true;
            int s = Integer.parseInt(m.group(1));
            int e = Integer.parseInt(m.group(2));
            if (e == episode && (season == null || s == season)) return MATCH;
        }
        m = NXNN.matcher(t);
        while (m.find()) {
            sawEpisode = true;
            int s = Integer.parseInt(m.group(1));
            int e = Integer.parseInt(m.group(2));
            if (e == episode && (season == null || s == season)) return MATCH;
        }
        // A batch ("001-220", "Episodes 1~26") holding the wanted episode can't be ruled out.
        boolean inBatch = false;
        boolean sawBatch = false;
        m = RANGE.matcher(t);
        while (m.find()) {
            int a = Integer.parseInt(m.group(1));
            int b = Integer.parseInt(m.group(2));
            if (b <= a || a > 2000 || looksLikeResolutionOrYear(a) || looksLikeResolutionOrYear(b)) continue;
            sawBatch = true;
            if (episode >= a && episode <= b) inBatch = true;
        }
        List<Integer> numbers = new ArrayList<>();
        for (Pattern p : new Pattern[] {EPISODE_WORD, DASH_NUMBER, HASH_NUMBER}) {
            m = p.matcher(t);
            while (m.find()) numbers.add(Integer.parseInt(m.group(1)));
        }
        for (int n : numbers) {
            if (n == episode) return MATCH;
        }
        if (inBatch) return UNKNOWN;
        if (sawEpisode || !numbers.isEmpty() || sawBatch) return MISMATCH;

        // A season-only label for another season ("S02" pack) when the season is known.
        if (season != null) {
            m = SEASON_ONLY.matcher(t);
            while (m.find()) {
                if (Integer.parseInt(m.group(1)) != season) return MISMATCH;
            }
        }
        return UNKNOWN;
    }

    private static boolean looksLikeResolutionOrYear(int n) {
        return n == 480 || n == 576 || n == 720 || n == 1080 || n == 2160 || (n >= 1900 && n <= 2100);
    }

    private static boolean containsWord(String text, String word) {
        int from = 0;
        while (true) {
            int i = text.indexOf(word, from);
            if (i < 0) return false;
            boolean startOk = i == 0 || !Character.isLetterOrDigit(text.charAt(i - 1));
            int end = i + word.length();
            boolean endOk = end >= text.length() || !Character.isLetterOrDigit(text.charAt(end));
            if (startOk && endOk) return true;
            from = i + 1;
        }
    }
}
