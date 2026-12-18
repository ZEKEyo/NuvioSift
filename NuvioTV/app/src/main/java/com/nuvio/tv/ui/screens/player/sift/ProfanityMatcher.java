package com.nuvio.tv.ui.screens.player.sift;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sift: finds swear words in subtitle text or recognised speech.
 * "*" at the end of an entry allows any suffix, at the start any prefix; plain entries are whole words.
 * Words that the source already masked (f**k, s***, ****) count as swears too, so subtitles
 * cleaned by the Sift addon are still recognised.
 */
public final class ProfanityMatcher {
    /** Invisible marker the Sift addon puts on the exact stretch of a swear. */
    public static final char MUTE_MARK = '⁠';

    static final String[] MILD = {"damn", "damned", "dammit", "damnit", "hell", "crap*", "ass", "arse", "piss*",
        "bloody", "bugger*", "badass", "smartass", "dumbass", "jackass", "butthole"};
    static final String[] MODERATE = {"*shit*", "*bitch*", "bastard*", "*asshole*", "arsehole*", "dick", "dicks",
        "dickhead*", "douche*", "goddamn*", "goddam", "prick*", "twat*", "wank*", "bollocks", "slut*", "whore*",
        "cock", "cocks", "cocksuck*", "pussy", "pussies", "tits", "titties", "skank*"};
    static final String[] STRONG = {"*fuck*", "*fuk*", "fck*", "fcuk*", "effing", "cunt*", "motherf*", "nigger*",
        "nigga*", "faggot*", "fag", "fags", "retard", "retarded", "spic", "spics", "chink*", "kike*", "tranny",
        "dyke*", "wetback*"};
    static final String[] BLASPHEMY = {"oh my god", "my god", "jesus christ", "jesus", "christ", "god", "omg"};

    private final Pattern pattern;

    public ProfanityMatcher(boolean mild, boolean moderate, boolean strong, boolean blasphemy) {
        List<String> words = new ArrayList<>();
        if (mild) Collections.addAll(words, MILD);
        if (moderate) Collections.addAll(words, MODERATE);
        if (strong) Collections.addAll(words, STRONG);
        if (blasphemy) Collections.addAll(words, BLASPHEMY);
        List<String> parts = new ArrayList<>();
        for (String w : words) parts.add(toPattern(w));
        parts.sort((a, b) -> b.length() - a.length());
        // already masked by the source: f**k, sh*t, b!tch, ****
        parts.add("\\p{L}{1,3}[*#@$%!]{2,}\\p{L}{0,3}");
        parts.add("\\p{L}{1,3}\\*\\p{L}{1,4}");
        parts.add("\\*{3,}");
        pattern = Pattern.compile("(?<![\\p{L}\\p{N}])(?:" + String.join("|", parts) + ")(?![\\p{L}\\p{N}])",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    private static final ProfanityMatcher STANDARD = new ProfanityMatcher(false, true, true, false);

    /** Default filter: moderate + strong. */
    public static ProfanityMatcher standard() {
        return STANDARD;
    }

    private static String toPattern(String w) {
        w = w.trim().toLowerCase(Locale.ROOT);
        String pre = "", post = "";
        if (w.startsWith("*")) { pre = "\\p{L}*"; w = w.substring(1); }
        if (w.endsWith("*")) { post = "[\\p{L}']*"; w = w.substring(0, w.length() - 1); }
        StringBuilder sb = new StringBuilder();
        for (String piece : w.split("\\s+")) {
            if (sb.length() > 0) sb.append("[\\s\\-]+");
            sb.append(Pattern.quote(piece));
        }
        return pre + sb + post;
    }

    /** Character ranges [start, end) of every swear in [text]. */
    public List<int[]> find(CharSequence text) {
        List<int[]> out = new ArrayList<>();
        if (text == null || text.length() == 0) return out;
        Matcher m = pattern.matcher(text);
        while (m.find()) {
            if (m.end() > m.start()) out.add(new int[]{m.start(), m.end()});
        }
        return out;
    }

    public boolean contains(CharSequence text) {
        return text != null && text.length() > 0 && pattern.matcher(text).find();
    }

    /** Replaces every letter of each swear with '*', keeping everything else. */
    public String censor(String text) {
        List<int[]> hits = find(text);
        if (hits.isEmpty()) return text;
        StringBuilder sb = new StringBuilder(text);
        for (int[] h : hits) {
            for (int i = h[0]; i < h[1]; i++) {
                if (!Character.isWhitespace(sb.charAt(i))) sb.setCharAt(i, '*');
            }
        }
        return sb.toString();
    }

    /** True when the text is a swear on its own, e.g. a single recognised word. */
    public boolean isSwearWord(String word) {
        return contains(word);
    }
}
