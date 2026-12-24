package com.nuvio.app.features.livetv.player

import com.nuvio.app.features.livetv.model.LiveChannel
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class LiveTvTsFallbackTest {
    @Test
    fun aFailedSpeculativeTsLinkNeverBecomesThePreferredSource() = runTest {
        val channel = channel("unplayed-ts")
        val original = LiveTvPlayback.launchFor(channel, 1).sourceUrl
        val ts = requireNotNull(LiveTvPlayback.fallbackFor(original)).request.url

        assertEquals(channel.url, LiveTvPlayback.requestFor(channel).url)
        assertEquals(original, LiveTvPlayback.fallbackFor(ts)?.request?.url)
        assertEquals(original, LiveTvPlayback.launchFor(channel, 1).sourceUrl)
    }

    @Test
    fun aPlayingAlternateIsPreferredUntilItFails() = runTest {
        val channel = channel("played-ts")
        val original = LiveTvPlayback.launchFor(channel, 1).sourceUrl
        val ts = requireNotNull(LiveTvPlayback.fallbackFor(original)).request.url
        LiveTvPlayback.onPlaying(ts)

        assertEquals(ts, LiveTvPlayback.requestFor(channel).url)
        assertEquals(ts, LiveTvPlayback.launchFor(channel, 1).sourceUrl)
        assertEquals(original, LiveTvPlayback.fallbackFor(ts)?.request?.url)
        assertEquals(original, LiveTvPlayback.requestFor(channel).url)
    }

    private fun channel(key: String) = LiveChannel(
        key = key, sourceId = "fixture", sourceName = "Local fixture", name = key,
        tvgId = null, tvgName = null, logo = null, groupId = "fixture", group = "Fixture", number = 1,
        url = "https://fixture.invalid/$key/live/viewer/password/123.m3u8",
    )
}
