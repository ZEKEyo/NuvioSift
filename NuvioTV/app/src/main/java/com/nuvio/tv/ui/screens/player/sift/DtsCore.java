package com.nuvio.tv.ui.screens.player.sift;

/**
 * DTS-HD (MA / HRA) frames start with a regular lossy DTS core frame, followed by the HD extension
 * substream. For listening, only the core is decoded: far cheaper than the lossless extension and
 * plenty for speech recognition. The player still plays the full track.
 */
public final class DtsCore {
    private DtsCore() {
    }

    /**
     * @return the length in bytes of the core frame at [offset], or -1 when the data does not start
     *     with a big-endian 16-bit DTS core frame that fits within [size]
     */
    public static int coreLength(byte[] data, int offset, int size) {
        if (size < 8 || offset < 0 || offset + 8 > data.length) return -1;
        if ((data[offset] & 0xFF) != 0x7F || (data[offset + 1] & 0xFF) != 0xFE
            || (data[offset + 2] & 0xFF) != 0x80 || (data[offset + 3] & 0xFF) != 0x01) return -1;
        int b5 = data[offset + 5] & 0xFF, b6 = data[offset + 6] & 0xFF, b7 = data[offset + 7] & 0xFF;
        int frameSize = (((b5 & 0x03) << 12) | (b6 << 4) | (b7 >> 4)) + 1;
        if (frameSize < 96 || frameSize > size) return -1;
        return frameSize;
    }
}
