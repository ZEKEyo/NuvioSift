package com.nuvio.sift.core

/**
 * When the captions made on this device go to Sift's shared captions (`sift-addon/lib/cache.js`), and for
 * which title.
 *
 * They are kept in a small free store where every save counts, so they go out in big steps while a title
 * plays (in case the app is closed suddenly) and once more, complete, when it ends. A transcript belongs to
 * the title that was playing when its first line was written: at the change to the next episode the player
 * already has the new title while the old transcript is still here.
 *
 * Not thread-safe: the apps call it under their own lock.
 */
class SiftCaptionUploads {
    /** One upload to do now: [cues] captions of [key]. [final] when no more will follow. */
    class Upload internal constructor(val key: String, val cues: Int, val durationMs: Long, val final: Boolean)

    private var transcript = NO_TRANSCRIPT
    private var key = ""
    private var durationMs = 0L
    private var sent = 0
    private var sentBefore = 0
    private var waitUntilMs = 0L

    /**
     * Called over and over while captions are written. [transcript] is a number that changes when the app
     * starts a new, empty one; [playing] is the title that plays now.
     */
    fun progress(transcript: Int, playing: String?, cues: Int, durationMs: Long, nowMs: Long): Upload? {
        if (cues <= 0) return null
        val title = playing?.trim().orEmpty()
        if (transcript != this.transcript) {
            if (title.isEmpty()) return null
            this.transcript = transcript
            key = title
            this.durationMs = 0L
            sent = 0
            sentBefore = 0
            waitUntilMs = nowMs + STEP_MS
        }
        if (durationMs > 0L && title == key) this.durationMs = durationMs
        return if (nowMs >= waitUntilMs && cues >= sent * 2) take(cues, final = false, nowMs) else null
    }

    /** Called when the player closes or opens something else, before the transcript is cleared. */
    fun finish(transcript: Int, cues: Int, nowMs: Long): Upload? =
        if (transcript == this.transcript && cues > sent) take(cues, final = true, nowMs) else null

    /** The upload didn't arrive: what it had counts as not sent. */
    fun failed(upload: Upload, nowMs: Long) {
        if (key != upload.key || sent != upload.cues) return
        sent = sentBefore
        waitUntilMs = nowMs + STEP_MS
    }

    private fun take(cues: Int, final: Boolean, nowMs: Long): Upload? {
        if (cues < MIN_CUES) return null
        sentBefore = sent
        sent = cues
        waitUntilMs = nowMs + STEP_MS
        return Upload(key, cues, durationMs, final)
    }

    companion object {
        /** Fewer captions than this help nobody. */
        const val MIN_CUES = 25

        /** The first upload of a title comes this long after its first caption, the next ones at least this far apart. */
        const val STEP_MS = 10 * 60_000L

        private const val NO_TRANSCRIPT = Int.MIN_VALUE
    }
}
