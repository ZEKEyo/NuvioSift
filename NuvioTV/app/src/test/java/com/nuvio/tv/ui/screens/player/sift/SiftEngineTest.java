package com.nuvio.tv.ui.screens.player.sift;

import static org.junit.Assert.assertTrue;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

/** Sift decision logic: matching, subtitle parsing, word placement, scheduling, PCM muting. */
public class SiftEngineTest {
    static void check(String name, boolean ok, Object detail) {
        assertTrue(name + " -> " + detail, ok);
    }
    static long ms(double s) { return Math.round(s * 1_000_000); }
    static HeardWord w(String t, double s, double e) { return new HeardWord(ms(s), ms(e), t); }
    static String r(List<long[]> l) { if (l == null) return "null"; StringBuilder sb = new StringBuilder(); for (long[] x : l) sb.append("[").append(x[0]/1000).append("-").append(x[1]/1000).append("]"); return sb.toString(); }
    static boolean covers(List<long[]> l, double s, double e) { if (l == null) return false; for (long[] x : l) if (x[0] <= ms(s) && x[1] >= ms(e)) return true; return false; }

    @Test
    public void endToEnd() {
        ProfanityMatcher m = ProfanityMatcher.standard();
        check("matcher f-word", m.contains("What the fuck?"), "");
        check("matcher no false hit class/pass/Scunthorpe", !m.contains("Hello class, pass. Scunthorpe"), "");
        check("matcher masked f**k", m.contains("that is f**k"), "");
        check("matcher stars ****", m.contains("What the **** is this"), "");
        check("matcher motherfucking", m.contains("You motherfucking idiot"), "");
        check("censor keeps spacing", m.censor("holy shit, man").equals("holy ****, man"), m.censor("holy shit, man"));

        String srt = "1\n00:00:01,000 --> 00:00:01,877\nWhat the **** is this?\n\n2\n00:00:01,877 --> 00:00:03,123\nWhat the **** is this?⁠\n\n3\n00:00:03,123 --> 00:00:04,000\nWhat the **** is this?\n\n4\n00:00:05,000 --> 00:00:07,000\n<i>Hello</i> there.\n";
        List<CleanCue> cues = CleanCue.parse(srt);
        check("addon splits joined", cues.size() == 2 && cues.get(0).startUs == ms(1) && cues.get(0).endUs == ms(4), cues);
        check("marker span kept", cues.get(0).markerSpans.size() == 1 && cues.get(0).markerSpans.get(0)[0] == ms(1.877), cues.get(0).markerSpans.size());
        check("tags stripped", cues.get(1).text.equals("Hello there."), cues.get(1).text);
        List<CleanCue> vtt = CleanCue.parse("WEBVTT\n\n00:01.000 --> 00:02.500 align:start\nShit happens\n");
        check("vtt parse", vtt.size() == 1 && vtt.get(0).endUs == ms(2.5), vtt);
        List<CleanCue> ass = CleanCue.parse("[Script Info]\n\n[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\nDialogue: 0,0:00:01.00,0:00:03.00,Default,,0,0,0,,{\\i1}Damn it,{\\i0} you bastard\n");
        check("ass parse", ass.size() == 1 && ass.get(0).text.equals("Damn it, you bastard"), ass);

        // Long line, swear late. Position-guessing would put it at ~70% = 5.2s; really spoken at 7.1s.
        String line = "I told you a hundred times not to touch my car, you stupid fucking idiot.";
        List<HeardWord> heard = Arrays.asList(w("i",1.0,1.1), w("told",1.1,1.4), w("you",1.4,1.5), w("a",1.5,1.6), w("hundred",1.6,2.0),
            w("times",2.0,2.4), w("not",3.5,3.7), w("to",3.7,3.8), w("touch",3.8,4.1), w("my",4.1,4.3), w("car",4.3,4.8),
            w("you",6.3,6.5), w("stupid",6.5,7.0), w("ducking",7.05,7.45), w("idiot",7.5,8.0));
        List<long[]> got = WordLocator.locate(line, ms(1.0), ms(8.2), heard, m);
        check("misheard swear placed in its own slot (7.05-7.45)", covers(got, 7.05, 7.45) && got.get(0)[0] >= ms(7.0), r(got));
        List<HeardWord> heard2 = new ArrayList<>(heard); heard2.set(13, w("fucking",7.05,7.45));
        check("heard swear placed exactly", covers(WordLocator.locate(line, ms(1.0), ms(8.2), heard2, m), 7.05, 7.45), r(WordLocator.locate(line, ms(1.0), ms(8.2), heard2, m)));
        List<HeardWord> heard3 = new ArrayList<>(heard); heard3.remove(13);
        List<long[]> got3 = WordLocator.locate(line, ms(1.0), ms(8.2), heard3, m);
        check("skipped swear placed between neighbours (7.0-7.5)", got3 != null && got3.get(0)[0] >= ms(6.95) && got3.get(0)[1] <= ms(7.55), r(got3));
        check("unrelated audio -> null (fallback)", WordLocator.locate(line, ms(1.0), ms(8.2), Arrays.asList(w("music",1,2), w("plays",2,3)), m) == null, "");
        check("swear-only line with heard swear", covers(WordLocator.locate("Shit!", ms(10), ms(11), Arrays.asList(w("shit",10.2,10.5)), m), 10.2, 10.5), "");
        check("swear-only line unheard -> null", WordLocator.locate("Shit!", ms(10), ms(11), Arrays.asList(w("oh",10.2,10.5)), m) == null, "");

        // Engine, guided mode with known cues
        SiftEngine e = new SiftEngine();
        e.setOptions(m, true, false, 100);
        e.setCues(Arrays.asList(new CleanCue(ms(1.0), ms(8.2), line), new CleanCue(ms(20), ms(22), "Nice weather today."), new CleanCue(ms(30), ms(32), "Holy shit.")));
        check("guided: wants speech near swear line", e.wantsSpeech(ms(6), ms(9)), "");
        check("guided: skips clean speech", !e.wantsSpeech(ms(19), ms(23)), "");
        e.onHeard(heard);
        e.onHeard(Arrays.asList(w("okay", 9.0, 9.3)));
        check("guided: precise mute at 7.05-7.45", e.schedule.isMuted(ms(7.2)) && !e.schedule.isMuted(ms(6.6)) && !e.schedule.isMuted(ms(5.2)), e.stats());
        e.tick(ms(29.7));
        check("guided: unheard line falls back to whole line", e.schedule.isMuted(ms(31)), e.stats());

        // Listening off: addon marker spans used
        SiftEngine off = new SiftEngine();
        off.setOptions(m, false, false, 100);
        off.setCues(cues);
        off.tick(ms(0.8));
        check("listening off: marker span muted, rest of line not", off.schedule.isMuted(ms(2.0)) && !off.schedule.isMuted(ms(1.2)) && !off.schedule.isMuted(ms(3.5)), off.stats());

        // Built-in subtitles (cues unknown): line shown, words already heard ahead
        SiftEngine b = new SiftEngine();
        b.setOptions(m, true, false, 100);
        b.setCues(null);
        check("built-in: transcribes everything", b.wantsSpeech(ms(0), ms(5)), "");
        b.onHeard(heard);
        check("heard swear muted directly in full listening", !b.schedule.isMuted(ms(7.2)) , "ducking not swear");
        boolean lineMute = b.onVisibleLine(line, ms(1.0));
        check("built-in: located ahead, no line mute", !lineMute && b.schedule.isMuted(ms(7.2)) && !b.schedule.isMuted(ms(4)), b.stats());
        check("built-in: unplaceable line -> line mute", new SiftEngine().onVisibleLine("Shit!", ms(50)), "");
        check("built-in: clean line no mute", !b.onVisibleLine("Hello there", ms(60)), "");

        // Listen-to-everything: swear not in subtitles at all
        SiftEngine all = new SiftEngine();
        all.setOptions(m, true, true, 100);
        all.setCues(Arrays.asList(new CleanCue(ms(20), ms(22), "Nice weather today.")));
        check("everything: transcribes clean lines too", all.wantsSpeech(ms(19), ms(23)), "");
        all.onHeard(Arrays.asList(w("nice",20,20.3), w("fucking",20.3,20.7), w("weather",20.7,21.1)));
        check("everything: mutes swear the subtitles left out", all.schedule.isMuted(ms(20.5)) && !all.schedule.isMuted(ms(20.9)), all.stats());

        // Long line, nothing heard in time: estimate around the swear instead of muting all 6 seconds
        SiftEngine est = new SiftEngine();
        est.setOptions(m, true, false, 100);
        List<String> logs = new ArrayList<>();
        est.setLogger(logs::add);
        est.setCues(Arrays.asList(new CleanCue(ms(40), ms(46), "Listen to me, I am telling you this is the best fucking deal on the street.")));
        check("priority speech near undecided swear line", est.isPriority(ms(44), ms(45)) && !est.isPriority(ms(60), ms(61)), "");
        est.tick(ms(39.7));
        check("long-line fallback is an estimate, not the whole line", est.schedule.isMuted(ms(44.6)) && !est.schedule.isMuted(ms(41.0)), est.stats());
        check("decision logged with reason", logs.size() == 1 && logs.get(0).contains("fallback") && logs.get(0).contains("nothing transcribed yet") && !logs.get(0).contains("fucking"), logs);
        // Built-in long line that can't be placed: estimate instead of muting until it disappears
        SiftEngine bl = new SiftEngine();
        bl.setOptions(m, true, false, 100);
        bl.setCues(null);
        boolean lm = bl.onVisibleLine("Listen to me, I am telling you this is the best fucking deal on the street.", ms(70));
        check("built-in long line: estimated window, no open-ended mute", !lm && bl.schedule.size() == 1 && !bl.schedule.isMuted(ms(70.5)), bl.stats());

        // Guided decoding: only audio near undecided swear lines
        SiftEngine g = new SiftEngine();
        g.setOptions(m, true, false, 100);
        g.setCues(Arrays.asList(new CleanCue(ms(100), ms(103), "What the fuck?"), new CleanCue(ms(200), ms(202), "Hello.")));
        check("decode near swear line", g.wantsAudioAt(ms(98)) && g.wantsAudioAt(ms(104)), "");
        check("skip decode far from swears", !g.wantsAudioAt(ms(150)) && !g.wantsAudioAt(ms(201)), "");
        g.setOptions(m, true, true, 100);
        check("listen to everything decodes all", g.wantsAudioAt(ms(150)), "");
        // Lighter track preferred
        check("AC3 cheaper than DTS-HD MA", AudioTrackCost.cost("audio/ac3", 6) < AudioTrackCost.cost("audio/vnd.dts.hd", 6), "");
        check("stereo AAC cheapest", AudioTrackCost.cost("audio/mp4a-latm", 2) < AudioTrackCost.cost("audio/ac3", 6), "");
        check("TrueHD most expensive", AudioTrackCost.cost("audio/true-hd", 8) > AudioTrackCost.cost("audio/vnd.dts.hd", 6), "");
        check("commentary skipped", AudioTrackCost.isCommentaryLabel("Director's Commentary") && !AudioTrackCost.isCommentaryLabel("English 5.1"), "");

        // DTS-HD frame: core (2012 bytes) + extension
        byte[] dts = new byte[3000];
        dts[0] = 0x7F; dts[1] = (byte) 0xFE; dts[2] = (byte) 0x80; dts[3] = 0x01;
        dts[5] = 0x00; dts[6] = 0x7D; dts[7] = (byte) 0xB0;
        check("DTS core length read from header", DtsCore.coreLength(dts, 0, 3000) == 2012, DtsCore.coreLength(dts, 0, 3000));
        check("non-DTS data rejected", DtsCore.coreLength(new byte[3000], 0, 3000) == -1, "");
        check("core larger than sample rejected", DtsCore.coreLength(dts, 0, 1000) == -1, "");

        // MuteSchedule merging
        MuteSchedule s = new MuteSchedule();
        s.add(ms(1), ms(2)); s.add(ms(1.5), ms(3)); s.add(ms(5), ms(6));
        check("schedule merges", s.size() == 2 && s.isMuted(ms(2.5)) && !s.isMuted(ms(4)), s.size());
        check("schedule overlap clip", s.overlapping(ms(2.5), ms(5.5)).size() == 2, s.overlapping(ms(2.5), ms(5.5)).size());

        // PCM muting: 1s of 48kHz stereo 16-bit at full scale, mute 0.25-0.5s
        int rate = 48000, ch = 2;
        ByteBuffer buf = ByteBuffer.allocate(rate * ch * 2).order(ByteOrder.nativeOrder());
        for (int i = 0; i < rate * ch; i++) buf.putShort((short) 10000);
        buf.flip();
        MuteSchedule ps = new MuteSchedule(); ps.add(ms(10.25), ms(10.5));
        int changed = PcmMuter.apply(buf, false, ch, rate, ms(10.0), ps);
        short mid = buf.getShort((int)(0.375 * rate) * ch * 2), before = buf.getShort((int)(0.1 * rate) * ch * 2), edge = buf.getShort(((int)(0.25 * rate) - 144) * ch * 2);
        check("pcm: muted inside", mid == 0, mid);
        check("pcm: untouched well outside", before == 10000, before);
        check("pcm: fade at edge", edge > 0 && edge < 10000, edge);
        check("pcm: position unchanged", buf.position() == 0, buf.position());
        ByteBuffer fb = ByteBuffer.allocate(4800 * 4).order(ByteOrder.nativeOrder());
        for (int i = 0; i < 4800; i++) fb.putFloat(0.5f); fb.flip();
        PcmMuter.apply(fb, true, 1, 48000, ms(10.24), ps);
        check("pcm float muted", fb.getFloat(2000 * 4) == 0f, fb.getFloat(2000*4));

            }

    @Test
    public void guessIsReplacedByExactPlacementAndDroppedOnSeek() {
        SiftEngine e = new SiftEngine();
        e.setOptions(ProfanityMatcher.standard(), true, false, 120);
        e.setCues(java.util.Arrays.asList(new CleanCue(ms(10.0), ms(12.0), "who's got big voluptuous tits.")));
        e.tick(ms(9.8)); // nothing heard yet: guess
        org.junit.Assert.assertTrue("guess mutes something", e.schedule.size() > 0);
        e.onHeard(java.util.Arrays.asList(w("who's", 10.0, 10.2), w("got", 10.2, 10.4), w("big", 10.4, 10.6),
            w("voluptuous", 10.6, 11.2), w("tits", 11.25, 11.6), w("okay", 12.5, 12.8)));
        org.junit.Assert.assertTrue("swear muted", e.schedule.isMuted(ms(11.4)));
        org.junit.Assert.assertFalse("voluptuous not muted", e.schedule.isMuted(ms(10.9)));
        // Rewind and play again: the old decision is dropped and made again.
        e.onSeek(ms(9.0));
        e.tick(ms(9.0));
        org.junit.Assert.assertFalse("voluptuous still not muted after seek", e.schedule.isMuted(ms(10.9)));
    }

    @Test
    public void doubleCheckWidensForLeaksAndKeepsCutOffWords() {
        SiftEngine e = new SiftEngine();
        e.setOptions(ProfanityMatcher.standard(), true, true, 120);
        java.util.List<HeardWord> first = java.util.Arrays.asList(w("get", 5.0, 5.2), w("a", 5.2, 5.3), w("job", 5.3, 5.55),
            w("fucking", 5.6, 6.0), w("now", 6.05, 6.3));
        e.onHeard(first);
        org.junit.Assert.assertTrue(e.schedule.isMuted(ms(5.8)));
        // Pretend the mute also covered the end of "job" (5.45-5.55).
        e.schedule.add(ms(5.45), ms(5.6));
        org.junit.Assert.assertTrue(e.schedule.isMuted(ms(5.5)));
        // Second listen: "job" is gone, and a swear still came through at 6.0-6.04.
        java.util.List<HeardWord> second = java.util.Arrays.asList(w("get", 5.0, 5.2), w("a", 5.2, 5.3), w("fuck", 6.0, 6.04),
            w("now", 6.05, 6.3));
        e.onVerified(first, second, e.schedule.overlapping(ms(4.9), ms(6.4)));
        org.junit.Assert.assertFalse("job kept audible", e.schedule.isMuted(ms(5.5)));
        org.junit.Assert.assertTrue("swear still muted", e.schedule.isMuted(ms(5.8)));
        org.junit.Assert.assertTrue("leaked tail muted", e.schedule.isMuted(ms(6.02)));
    }
}
