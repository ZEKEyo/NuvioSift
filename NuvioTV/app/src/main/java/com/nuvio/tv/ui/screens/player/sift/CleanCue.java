package com.nuvio.tv.ui.screens.player.sift;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A subtitle line on the media timeline (microseconds), plus a small SRT / VTT / ASS reader. */
public final class CleanCue {
    public final long startUs;
    public final long endUs;
    public final String text;
    /** Sift addon marker spans inside this line ([start, end] pairs), when it came from the addon. */
    public final List<long[]> markerSpans;

    public CleanCue(long startUs, long endUs, String text) {
        this(startUs, endUs, text, new ArrayList<>());
    }

    public CleanCue(long startUs, long endUs, String text, List<long[]> markerSpans) {
        this.startUs = startUs;
        this.endUs = endUs;
        this.text = text;
        this.markerSpans = markerSpans;
    }

    private static final Pattern TIME = Pattern.compile(
        "((?:\\d+:)?\\d{1,2}:\\d{2}[.,]\\d{1,3})\\s*-->\\s*((?:\\d+:)?\\d{1,2}:\\d{2}[.,]\\d{1,3})");
    private static final Pattern TAGS = Pattern.compile("<[^>]*>|\\{[^}]*\\}");

    static long parseTimeUs(String s) {
        s = s.trim().replace(',', '.');
        String[] p = s.split(":");
        double secs = 0;
        for (String part : p) secs = secs * 60 + Double.parseDouble(part);
        return Math.round(secs * 1_000_000d);
    }

    public static String stripTags(String t) {
        return TAGS.matcher(t).replaceAll("").replace("\\N", "\n").replace("\\n", "\n");
    }

    /** Parses SRT, WebVTT or ASS/SSA text. Cues come back sorted, with the Sift marker splits joined. */
    public static List<CleanCue> parse(String text) {
        if (text == null) return new ArrayList<>();
        text = text.replace("﻿", "").replace("\r\n", "\n").replace('\r', '\n');
        List<CleanCue> cues = text.contains("[Events]") || text.startsWith("[Script Info]") ? parseAss(text) : parseSrtVtt(text);
        cues.sort((a, b) -> Long.compare(a.startUs, b.startUs));
        return joinMarkerSplits(cues);
    }

    private static List<CleanCue> parseSrtVtt(String text) {
        List<CleanCue> cues = new ArrayList<>();
        for (String block : text.split("\n\\s*\n")) {
            String[] lines = block.split("\n");
            for (int i = 0; i < lines.length; i++) {
                Matcher m = TIME.matcher(lines[i]);
                if (!m.find()) continue;
                StringBuilder body = new StringBuilder();
                for (int j = i + 1; j < lines.length; j++) {
                    if (body.length() > 0) body.append('\n');
                    body.append(lines[j]);
                }
                String t = stripTags(body.toString()).trim();
                if (!t.isEmpty() || body.toString().indexOf(ProfanityMatcher.MUTE_MARK) >= 0) {
                    try {
                        cues.add(new CleanCue(parseTimeUs(m.group(1)), parseTimeUs(m.group(2)), t));
                    } catch (NumberFormatException ignored) {
                    }
                }
                break;
            }
        }
        return cues;
    }

    private static List<CleanCue> parseAss(String text) {
        List<CleanCue> cues = new ArrayList<>();
        String[] format = null;
        boolean events = false;
        for (String line : text.split("\n")) {
            if (line.trim().equalsIgnoreCase("[Events]")) { events = true; continue; }
            if (!events) continue;
            if (line.regionMatches(true, 0, "Format:", 0, 7)) {
                format = line.substring(7).split(",");
                for (int i = 0; i < format.length; i++) format[i] = format[i].trim().toLowerCase();
                continue;
            }
            if (format == null || !line.regionMatches(true, 0, "Dialogue:", 0, 9)) continue;
            String[] parts = line.substring(9).split(",", format.length);
            int s = indexOf(format, "start"), e = indexOf(format, "end"), t = indexOf(format, "text");
            if (s < 0 || e < 0 || t < 0 || parts.length <= t) continue;
            try {
                cues.add(new CleanCue(parseTimeUs(parts[s]), parseTimeUs(parts[e]), stripTags(parts[t]).trim()));
            } catch (NumberFormatException ignored) {
            }
        }
        return cues;
    }

    private static int indexOf(String[] a, String k) {
        for (int i = 0; i < a.length; i++) if (a[i].equals(k)) return i;
        return -1;
    }

    /** The addon splits a line around each swear; put the pieces back together into one cue. */
    public static List<CleanCue> joinMarkerSplits(List<CleanCue> cues) {
        List<CleanCue> out = new ArrayList<>();
        for (CleanCue c : cues) {
            boolean marked = c.text.indexOf(ProfanityMatcher.MUTE_MARK) >= 0;
            String plain = c.text.replace(String.valueOf(ProfanityMatcher.MUTE_MARK), "");
            List<long[]> spans = new ArrayList<>();
            if (marked) spans.add(new long[]{c.startUs, c.endUs});
            CleanCue last = out.isEmpty() ? null : out.get(out.size() - 1);
            if (last != null && last.text.equals(plain) && c.startUs - last.endUs <= 20_000) {
                List<long[]> merged = new ArrayList<>(last.markerSpans);
                merged.addAll(spans);
                out.set(out.size() - 1, new CleanCue(last.startUs, Math.max(last.endUs, c.endUs), plain, merged));
            } else {
                out.add(new CleanCue(c.startUs, c.endUs, plain, spans));
            }
        }
        return out;
    }

    @Override
    public String toString() {
        return startUs / 1000 + "-" + endUs / 1000 + " " + text;
    }
}
