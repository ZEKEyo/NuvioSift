package com.nuvio.tv.ui.screens.player.sift;

import java.nio.ByteBuffer;

/**
 * Decides which buffer to hand to the audio output for each decoded buffer, keeping the AudioSink
 * contract: once the output has started consuming a buffer (handleBuffer returned false), the very
 * same buffer object must be passed again until it is consumed.
 *
 * The decision to send a muted copy or the original is therefore made once, when a buffer is first
 * seen, and kept until the output reports it consumed. A mute scheduled in between applies to the
 * next buffer instead (at most one buffer, tens of milliseconds, later).
 */
public final class MuteBufferRouter {
    /** Makes a muted copy of a buffer (the original is left as it is). */
    public interface Copier {
        ByteBuffer mutedCopy(ByteBuffer original);
    }

    private ByteBuffer pendingIn;
    private ByteBuffer pendingOut;

    /**
     * @param needsMute whether [in] overlaps a muted range (only used for a buffer seen for the first time)
     * @return the buffer to pass to the output for this call
     */
    public ByteBuffer route(ByteBuffer in, boolean needsMute, Copier copier) {
        if (in == pendingIn && pendingOut != null) return pendingOut;
        if (pendingIn != null && in != pendingIn) {
            // A different buffer means the previous one is gone (flush, new stream): start over.
            pendingIn = null;
            pendingOut = null;
        }
        ByteBuffer out = needsMute ? copier.mutedCopy(in) : in;
        pendingIn = in;
        pendingOut = out;
        return out;
    }

    /** Report what the output returned for the buffer from the last [route] call. */
    public void onResult(ByteBuffer in, boolean consumed) {
        if (!consumed) return;
        if (pendingOut != null && pendingOut != in) in.position(in.limit());
        pendingIn = null;
        pendingOut = null;
    }

    /** True when [in] is going out as a muted copy. */
    public boolean isCopy(ByteBuffer in) {
        return in == pendingIn && pendingOut != null && pendingOut != in;
    }

    public void reset() {
        pendingIn = null;
        pendingOut = null;
    }
}
