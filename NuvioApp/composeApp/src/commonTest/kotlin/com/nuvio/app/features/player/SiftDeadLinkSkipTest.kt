package com.nuvio.app.features.player

import com.nuvio.app.features.streams.StreamAutoPlayMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SiftDeadLinkSkipTest {
    private val manual = PlayerSettingsUiState(streamAutoPlayMode = StreamAutoPlayMode.MANUAL)
    private val autoPlay = PlayerSettingsUiState(
        streamAutoPlayMode = StreamAutoPlayMode.FIRST_STREAM,
        streamAutoPlayFallbackOnFailure = true,
        streamAutoPlayFallbackMaxSources = 2,
    )

    @Test
    fun aSourceTheUserPickedMovesOnWhenItFails() {
        assertEquals(
            SourceFallbackKind.SIFT_DEAD_LINK,
            sourceFallbackKind(manual, "https://a", null, siftDeadLinkSkip = true, startupTimeout = false),
        )
    }

    @Test
    fun aSlowStartIsNeverTreatedAsADeadLink() {
        assertNull(sourceFallbackKind(manual, "https://a", null, siftDeadLinkSkip = true, startupTimeout = true))
        // The upstream auto-play fallback still replaces a slow auto-selected source.
        assertEquals(
            SourceFallbackKind.AUTO_PLAY,
            sourceFallbackKind(autoPlay, "https://a", "https://a", siftDeadLinkSkip = true, startupTimeout = true),
        )
    }

    @Test
    fun turningDeadLinkSkipOffRestoresTheUpstreamRules() {
        assertNull(sourceFallbackKind(manual, "https://a", null, siftDeadLinkSkip = false, startupTimeout = false))
        assertNull(sourceFallbackKind(autoPlay, "https://a", "https://b", siftDeadLinkSkip = false, startupTimeout = false))
        assertEquals(
            SourceFallbackKind.AUTO_PLAY,
            sourceFallbackKind(autoPlay, "https://a", "https://a", siftDeadLinkSkip = false, startupTimeout = false),
        )
    }

    @Test
    fun eachFallbackKeepsItsOwnLimit() {
        assertEquals(2, sourceFallbackMaxAttempts(SourceFallbackKind.AUTO_PLAY, autoPlay))
        assertEquals(SIFT_DEAD_LINK_MIN_SOURCES, sourceFallbackMaxAttempts(SourceFallbackKind.SIFT_DEAD_LINK, autoPlay))
        assertEquals(
            5,
            sourceFallbackMaxAttempts(SourceFallbackKind.SIFT_DEAD_LINK, autoPlay.copy(streamAutoPlayFallbackMaxSources = 5)),
        )
    }

    @Test
    fun manualSelectionFallsBackInListOrder() {
        assertEquals(StreamAutoPlayMode.FIRST_STREAM, manual.forSourceFallback(SourceFallbackKind.SIFT_DEAD_LINK).streamAutoPlayMode)
        assertEquals(StreamAutoPlayMode.MANUAL, manual.forSourceFallback(SourceFallbackKind.AUTO_PLAY).streamAutoPlayMode)
        val regex = manual.copy(streamAutoPlayMode = StreamAutoPlayMode.REGEX_MATCH)
        assertEquals(StreamAutoPlayMode.REGEX_MATCH, regex.forSourceFallback(SourceFallbackKind.SIFT_DEAD_LINK).streamAutoPlayMode)
    }
}
