package com.nuvio.tv.ui.screens.player.sift;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.ByteBuffer;
import java.util.Random;
import org.junit.Test;

/** The audio output must get the same buffer back until it has consumed it (Media3 DefaultAudioSink rule). */
public class MuteBufferRouterTest {
    /** Mimics DefaultAudioSink: takes at most [chunk] bytes per call and rejects a different buffer mid-way. */
    static final class StrictSink {
        ByteBuffer inputBuffer;
        int violations;
        long bytesOut;
        final int chunk;
        StrictSink(int chunk) { this.chunk = chunk; }
        boolean handleBuffer(ByteBuffer b) {
            if (inputBuffer != null && b != inputBuffer) { violations++; return false; }
            inputBuffer = b;
            int n = Math.min(chunk, b.remaining());
            b.position(b.position() + n);
            bytesOut += n;
            if (!b.hasRemaining()) { inputBuffer = null; return true; }
            return false;
        }
    }

    static ByteBuffer copy(ByteBuffer in) {
        ByteBuffer c = ByteBuffer.allocate(in.remaining());
        c.put(in.duplicate()).flip();
        for (int i = 0; i < c.limit(); i++) c.put(i, (byte) 0);
        return c;
    }

    @Test
    public void muteScheduledWhileBufferPendingKeepsSameBuffer() {
        StrictSink sink = new StrictSink(100);
        MuteBufferRouter router = new MuteBufferRouter();
        ByteBuffer decoded = ByteBuffer.allocate(350);
        // first call: no mute yet -> original goes out, partially consumed
        ByteBuffer out = router.route(decoded, false, MuteBufferRouterTest::copy);
        router.onResult(decoded, sink.handleBuffer(out));
        // a mute gets scheduled now; the same decoded buffer comes back
        for (int i = 0; i < 5; i++) {
            out = router.route(decoded, true, MuteBufferRouterTest::copy);
            router.onResult(decoded, sink.handleBuffer(out));
        }
        assertEquals("sink saw a swapped buffer", 0, sink.violations);
        assertEquals(350, sink.bytesOut);
    }

    @Test
    public void mutedCopyIsKeptUntilConsumedAndOriginalMarkedDone() {
        StrictSink sink = new StrictSink(64);
        MuteBufferRouter router = new MuteBufferRouter();
        ByteBuffer decoded = ByteBuffer.allocate(200);
        for (int i = 0; i < 200; i++) decoded.put(i, (byte) 7);
        boolean consumed = false;
        int calls = 0;
        while (!consumed && calls++ < 10) {
            ByteBuffer out = router.route(decoded, calls % 2 == 1, MuteBufferRouterTest::copy); // flip-flopping schedule
            consumed = sink.handleBuffer(out);
            router.onResult(decoded, consumed);
        }
        assertTrue(consumed);
        assertEquals(0, sink.violations);
        assertEquals("original reported fully used", decoded.limit(), decoded.position());
    }

    @Test
    public void randomisedNeverViolatesContract() {
        Random rnd = new Random(42);
        StrictSink sink = new StrictSink(1);
        MuteBufferRouter router = new MuteBufferRouter();
        long expected = 0;
        for (int n = 0; n < 2000; n++) {
            ByteBuffer decoded = ByteBuffer.allocate(1 + rnd.nextInt(500));
            expected += decoded.remaining();
            int chunk = 1 + rnd.nextInt(300);
            StrictSink s = sink;
            boolean consumed = false;
            while (!consumed) {
                ByteBuffer out = router.route(decoded, rnd.nextBoolean(), MuteBufferRouterTest::copy);
                int before = out.remaining();
                int take = Math.min(chunk, before);
                if (s.inputBuffer != null && out != s.inputBuffer) { s.violations++; break; }
                s.inputBuffer = out;
                out.position(out.position() + take);
                s.bytesOut += take;
                consumed = !out.hasRemaining();
                if (consumed) s.inputBuffer = null;
                router.onResult(decoded, consumed);
            }
        }
        assertEquals(0, sink.violations);
        assertEquals(expected, sink.bytesOut);
    }
}
