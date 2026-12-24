package com.nuvio.app.features.livetv.ui

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LiveTvInitialEmptyStateTest {
    @Test
    fun waitsForConfiguredPlaylistsAndTheirFirstProjection() {
        assertTrue(waitingForLiveTvChannels(true, true, false, false, 0))
        assertTrue(waitingForLiveTvChannels(true, true, true, true, 0))
    }

    @Test
    fun showsSavedSectionsWithoutWaitingForGuideRefresh() {
        assertFalse(waitingForLiveTvChannels(true, false, false, true, 20))
    }

    @Test
    fun allowsGenuineEmptyAndHiddenChannelStates() {
        assertFalse(waitingForLiveTvChannels(true, true, true, false, 0))
        assertFalse(waitingForLiveTvChannels(true, true, true, true, 20))
        assertFalse(waitingForLiveTvChannels(false, true, false, false, 0))
    }
}
