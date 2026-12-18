package com.nuvio.tv.core.sift;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Nuvio Sift: how alike two sources (or two subtitles) of a show are, ignoring episode numbers and
 * titles, so the one you used for episode 11 is found again for episode 12: same addon, same release
 * group, same resolution and the same release words (WEB-DL, Dual Audio, x265...).
 *
 * <p>Plain Java so it is unit tested with the other Sift tests.
 */
public final class LastUsedMatcher {
    private LastUsedMatcher() {}

    /** Score at or above which a candidate counts as "the same as last time". */
    public static final int SAME = 7;

    private static final Pattern GROUP_BRACKET = Pattern.compile("^\\s*\\[([^\\]]{2,30})\\]");
    private static final Pattern GROUP_SCENE = Pattern.compile("-([a-z0-9]{2,20})(?:\\.(?:mkv|mp4|avi))?\\s*$");
    private static final Pattern RESOLUTION = Pattern.compile("\\b(2160p|1080p|720p|576p|480p|4k|uhd)\\b");
    private static final Pattern WORD = Pattern.compile("[a-z][a-z0-9+]{1,}");
    private static final Set<String> RELEASE_WORDS = new HashSet<>(java.util.Arrays.asList(
        "web", "webdl", "webrip", "bluray", "bdrip", "remux", "hdtv", "dual", "audio", "multi", "dub", "dubbed",
        "x264", "x265", "h264", "h265", "hevc", "avc", "10bit", "hdr", "dv", "aac", "ac3", "eac3", "dts",
        "flac", "opus", "atmos", "hulu", "amzn", "nf", "dsnp", "funi", "cr", "hidive", "sdh", "cc"
    ));

    /**
     * @param addonA addon name of the remembered one; textA its name/title/description/file name
     * @param addonB addon name of the candidate; textB its text
     * @return a score: addon +3, release group +4, resolution +2, each shared release word +1 (max 4)
     */
    public static int score(String addonA, String textA, String addonB, String textB) {
        int score = 0;
        if (addonA != null && addonA.equalsIgnoreCase(addonB)) score += 3;
        String a = norm(textA);
        String b = norm(textB);
        String groupA = group(a);
        if (groupA != null && groupA.equals(group(b))) score += 4;
        String resA = first(RESOLUTION, a);
        if (resA != null && resA.equals(first(RESOLUTION, b))) score += 2;
        Set<String> wordsA = releaseWords(a);
        wordsA.retainAll(releaseWords(b));
        score += Math.min(4, wordsA.size());
        return score;
    }

    private static String norm(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT).replace('_', ' ').replace('-', '-');
    }

    /** "[Judas] Naruto - 012" → judas; "Naruto.S01E12.1080p.WEB-DL-NTb.mkv" → ntb. */
    static String group(String text) {
        for (String line : text.split("\\n")) {
            Matcher m = GROUP_BRACKET.matcher(line);
            if (m.find()) return m.group(1).trim();
        }
        for (String line : text.split("\\n")) {
            Matcher m = GROUP_SCENE.matcher(line.trim());
            if (m.find()) {
                String g = m.group(1);
                if (!RELEASE_WORDS.contains(g) && !g.matches("\\d+p?")) return g;
            }
        }
        return null;
    }

    private static String first(Pattern p, String text) {
        Matcher m = p.matcher(text);
        return m.find() ? m.group(1) : null;
    }

    private static Set<String> releaseWords(String text) {
        Set<String> out = new HashSet<>();
        Matcher m = WORD.matcher(text.replace("web-dl", "webdl").replace("dual audio", "dual"));
        while (m.find()) if (RELEASE_WORDS.contains(m.group())) out.add(m.group());
        return out;
    }

    /** The show a video id belongs to: "tt123:1:5" → "tt123", "kitsu:6448:12" → "kitsu:6448". */
    public static String showKey(String videoId) {
        if (videoId == null || videoId.isEmpty()) return null;
        String[] parts = videoId.split(":");
        String p = parts[0].toLowerCase(Locale.ROOT);
        boolean prefixed = p.equals("kitsu") || p.equals("mal") || p.equals("anilist") || p.equals("anidb") || p.equals("tmdb");
        if (prefixed && parts.length >= 2) return parts[0] + ":" + parts[1];
        return parts[0];
    }
}
