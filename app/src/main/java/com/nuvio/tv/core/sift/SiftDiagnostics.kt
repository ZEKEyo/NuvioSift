package com.nuvio.tv.core.sift

import com.nuvio.tv.BuildConfig
import com.nuvio.tv.data.local.SubtitleStyleSettings
import com.nuvio.tv.ui.screens.player.dubtitle.DubtitleStatus

/**
 * Lightweight in-memory ring buffer of recent Nuvio Sift events (dubtitle scoring, audio track
 * selection, speech listening, profanity detections, and mute ranges). Mirrors Mobile's
 * SiftDiagnostics so both TV and iOS provide identical troubleshooting logs.
 */
object SiftDiagnostics {
    private const val MAX_LINES = 180

    private val lock = Any()
    private val lines = ArrayDeque<String>(MAX_LINES)
    private var seq = 0L

    fun record(tag: String, message: String) {
        synchronized(lock) {
            if (lines.size >= MAX_LINES) lines.removeFirst()
            lines.addLast("#${++seq} [$tag] $message")
        }
    }

    fun clear() {
        synchronized(lock) {
            lines.clear()
        }
    }

    fun dump(style: SubtitleStyleSettings? = null): String = synchronized(lock) {
        buildString {
            appendLine("=== Nuvio Sift Diagnostics (TV) ===")
            appendLine(
                "version: Sift build ${BuildConfig.SIFT_BUILD} (${BuildConfig.SIFT_COMMIT.take(7)}) " +
                    "/ Nuvio ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            )
            if (style != null) {
                appendLine(
                    "settings: profanity=${style.cleanSwears}, listen=${style.cleanSwearsListen}, " +
                        "listenAll=${style.cleanSwearsListenAll}, noisySafe=${style.siftNoisyWholeLine}, " +
                        "headStart=${style.siftHeadStart}, animeProfanityOff=${style.siftDisableProfanityForAnime}, " +
                        "dubtitles=${style.siftDubtitles}, dubAnimeOnly=${style.siftDubtitlesAnimeOnly}, " +
                        "autoSwitch=${style.siftDubtitleAutoSwitch}, preferDub=${style.siftPreferDubSources}, " +
                        "lastUsed=${style.siftLastUsed}, subsPerAddon=${style.subtitlesPerAddon}, " +
                        "showIncorrectSubs=${style.siftShowPresumedIncorrectSubtitles}",
                )
            }
            appendLine(
                "session: isAnime=${DubtitleStatus.isAnimeContent}, title=${DubtitleStatus.showTitle ?: "-"}, " +
                    "S${DubtitleStatus.season ?: "-"}E${DubtitleStatus.episode ?: "-"}, " +
                    "scores=${DubtitleStatus.scores.value.size}, " +
                    "autoDubActive=${com.nuvio.tv.ui.screens.player.dubtitle.AutoDubtitle.active}, " +
                    "autoDubRef=${com.nuvio.tv.ui.screens.player.dubtitle.AutoDubtitle.hasReference()}, " +
                    "autoDubCues=${com.nuvio.tv.ui.screens.player.dubtitle.AutoDubtitle.recordedCueCount()}",
            )
            appendLine("events (${lines.size}):")
            if (lines.isEmpty()) {
                appendLine("  (no playback events recorded yet)")
            } else {
                for (line in lines) appendLine("  $line")
            }
        }
    }
}
