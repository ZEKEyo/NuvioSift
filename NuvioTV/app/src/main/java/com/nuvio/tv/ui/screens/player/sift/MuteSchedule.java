package com.nuvio.tv.ui.screens.player.sift;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Thread-safe set of media-time ranges (microseconds) to mute. Overlapping ranges are merged.
 * Written by the analysis threads, read by the audio output thread for every buffer.
 *
 * Ranges belong to a source key (a subtitle line, a heard word), so a rough guess for a line can
 * be replaced by the exact placement once the audio has been heard, and dropped after a seek.
 */
public final class MuteSchedule {
    private static final long[] EMPTY_RANGES = new long[0];

    private final Map<String, List<long[]>> sources = new HashMap<>();
    /** Ranges kept audible even inside a mute (a word the double-check found was cut off). */
    private final Map<String, long[]> allowed = new HashMap<>();
    /** Lock-free sorted flat pairs [start0, end0, start1, end1, ...] for the real-time audio thread. */
    private volatile long[] flatRanges = EMPTY_RANGES;
    private long anonymous = 0;
    private volatile long version = 0;

    /** Adds ranges that are never replaced. */
    public synchronized void add(long startUs, long endUs) {
        if (endUs <= startUs) return;
        List<long[]> one = new ArrayList<>();
        one.add(new long[]{startUs, endUs});
        sources.put("anon:" + (anonymous++), one);
        rebuild();
    }

    /** Sets (replacing) the ranges of one source. */
    public synchronized void set(String key, List<long[]> ranges) {
        List<long[]> copy = new ArrayList<>();
        for (long[] r : ranges) if (r[1] > r[0]) copy.add(new long[]{r[0], r[1]});
        if (copy.isEmpty()) sources.remove(key); else sources.put(key, copy);
        rebuild();
    }

    public synchronized void remove(String key) {
        if (sources.remove(key) != null) rebuild();
    }

    /** Keeps [startUs, endUs) audible even if a mute covers it. */
    public synchronized void allow(String key, long startUs, long endUs) {
        if (endUs <= startUs) return;
        allowed.put(key, new long[]{startUs, endUs});
        rebuild();
    }

    public synchronized boolean has(String key) {
        return sources.containsKey(key);
    }

    private void rebuild() {
        List<long[]> all = new ArrayList<>();
        for (List<long[]> l : sources.values()) all.addAll(l);
        all.sort((a, b) -> Long.compare(a[0], b[0]));
        TreeMap<Long, Long> m = new TreeMap<>();
        long s = 0, e = Long.MIN_VALUE;
        for (long[] r : all) {
            if (e == Long.MIN_VALUE) { s = r[0]; e = r[1]; continue; }
            if (r[0] <= e) e = Math.max(e, r[1]);
            else { m.put(s, e); s = r[0]; e = r[1]; }
        }
        if (e != Long.MIN_VALUE) m.put(s, e);
        for (long[] a : allowed.values()) m = subtract(m, a[0], a[1]);
        if (m.isEmpty()) {
            flatRanges = EMPTY_RANGES;
        } else {
            long[] flat = new long[m.size() * 2];
            int idx = 0;
            for (Map.Entry<Long, Long> entry : m.entrySet()) {
                flat[idx++] = entry.getKey();
                flat[idx++] = entry.getValue();
            }
            flatRanges = flat;
        }
        version++;
    }

    private static TreeMap<Long, Long> subtract(TreeMap<Long, Long> in, long from, long to) {
        TreeMap<Long, Long> out = new TreeMap<>();
        for (Map.Entry<Long, Long> r : in.entrySet()) {
            long s = r.getKey(), e = r.getValue();
            if (e <= from || s >= to) { out.put(s, e); continue; }
            if (s < from) out.put(s, from);
            if (e > to) out.put(to, e);
        }
        return out;
    }

    /** Lock-free check on the real-time audio thread. */
    public boolean isMuted(long timeUs) {
        long[] r = flatRanges;
        int n = r.length >> 1;
        if (n == 0) return false;
        int lo = 0, hi = n - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            long s = r[mid << 1];
            if (timeUs < s) {
                hi = mid - 1;
            } else if (timeUs >= r[(mid << 1) + 1]) {
                lo = mid + 1;
            } else {
                return true;
            }
        }
        return false;
    }

    /** Muted ranges that overlap [fromUs, toUs), clipped to it. Lock-free and zero-alloc when empty. */
    public List<long[]> overlapping(long fromUs, long toUs) {
        long[] r = flatRanges;
        int n = r.length >> 1;
        if (n == 0 || toUs <= fromUs) return Collections.emptyList();
        // Binary search for first range whose end > fromUs
        int lo = 0, hi = n;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (r[(mid << 1) + 1] <= fromUs) lo = mid + 1;
            else hi = mid;
        }
        if (lo >= n || r[lo << 1] >= toUs) return Collections.emptyList();
        List<long[]> out = new ArrayList<>(2);
        for (int i = lo; i < n; i++) {
            long s = r[i << 1];
            if (s >= toUs) break;
            long e = r[(i << 1) + 1];
            if (e > fromUs) out.add(new long[]{Math.max(fromUs, s), Math.min(toUs, e)});
        }
        return out;
    }

    public synchronized void clear() {
        sources.clear();
        allowed.clear();
        flatRanges = EMPTY_RANGES;
        version++;
    }

    public int size() {
        return flatRanges.length >> 1;
    }

    public long version() {
        return version;
    }
}
