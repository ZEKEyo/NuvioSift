package com.nuvio.tv.core.player

import androidx.media3.common.MimeTypes
import java.util.Collections

/**
 * Lossless surround passthrough stability policy (adapted from Nuvio Arc, GPL-3.0).
 *
 * Tracks bitstream codec groups (`TrueHD`, `DTS-HD`, `DTS`, `E-AC3`, `AC3`) that the device's
 * HDMI/ARC AudioTrack refused at runtime so the player automatically falls back to in-app
 * FFmpeg 5.1 PCM decoding instead of playing silent audio — while remaining 100% compatible
 * with Nuvio Sift's PCM profanity muter.
 */
object AudioPassthroughPolicy {
    enum class Group { AC3, EAC3, TRUEHD, DTS, DTS_HD }

    private val learnedDenied: MutableSet<Group> = Collections.synchronizedSet(HashSet())

    fun groupOf(mimeType: String?): Group? = when (mimeType) {
        MimeTypes.AUDIO_AC3 -> Group.AC3
        MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> Group.EAC3
        MimeTypes.AUDIO_TRUEHD -> Group.TRUEHD
        MimeTypes.AUDIO_DTS -> Group.DTS
        MimeTypes.AUDIO_DTS_HD -> Group.DTS_HD
        else -> null
    }

    fun isDenied(mimeType: String?): Boolean {
        val group = groupOf(mimeType) ?: return false
        return group in learnedDenied
    }

    /** Records a bitstream passthrough failure so Media3 switches this format to PCM 5.1 decoding. */
    fun recordPassthroughFailure(mimeType: String?): Boolean {
        val group = groupOf(mimeType) ?: return false
        return learnedDenied.add(group)
    }

    fun learnedDeniedGroups(): Set<Group> = synchronized(learnedDenied) { learnedDenied.toSet() }

    fun reset() {
        learnedDenied.clear()
    }
}
