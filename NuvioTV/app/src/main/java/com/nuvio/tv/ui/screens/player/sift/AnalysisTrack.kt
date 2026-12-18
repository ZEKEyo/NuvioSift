@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.tv.ui.screens.player.sift

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Tracks
import com.nuvio.tv.ui.screens.player.audiosync.selectedAudioFormat

/**
 * The audio track Sift should listen to: the cheapest-to-decode track in the same language
 * as the one playing (not commentary or description), or the playing one if nothing is lighter.
 */
internal fun Tracks.siftAnalysisFormat(): Format? {
    val playing = selectedAudioFormat()
    val language = playing?.language?.takeUnless { it == C.LANGUAGE_UNDETERMINED }
    val candidates = ArrayList<Format>()
    for (group in groups) {
        if (group.type != C.TRACK_TYPE_AUDIO) continue
        for (index in 0 until group.length) {
            val format = group.getTrackFormat(index)
            val commentary = (format.roleFlags and (C.ROLE_FLAG_COMMENTARY or C.ROLE_FLAG_DESCRIBES_VIDEO)) != 0 ||
                AudioTrackCost.isCommentaryLabel(format.label)
            if (commentary) continue
            val sameLanguage = language == null || format.language == null ||
                format.language == C.LANGUAGE_UNDETERMINED || format.language == language
            if (sameLanguage) candidates += format
        }
    }
    val cheapest = candidates.minByOrNull { AudioTrackCost.cost(it.sampleMimeType, it.channelCount) } ?: return playing
    if (playing == null) return cheapest
    return if (AudioTrackCost.cost(cheapest.sampleMimeType, cheapest.channelCount) <
        AudioTrackCost.cost(playing.sampleMimeType, playing.channelCount)) cheapest else playing
}
