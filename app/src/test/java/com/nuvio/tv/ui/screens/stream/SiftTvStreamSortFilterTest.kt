package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.core.sift.SiftShowKnowledge
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBadge
import com.nuvio.tv.domain.model.StreamBehaviorHints
import com.nuvio.tv.domain.model.StreamDebridCacheState
import com.nuvio.tv.domain.model.StreamDebridCacheStatus
import com.nuvio.tv.ui.screens.player.dubtitle.AutoDubtitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SiftTvStreamSortFilterTest {

    private fun makeStream(
        name: String,
        description: String = "",
        sizeBytes: Long? = null,
        cached: Boolean = false,
        badges: List<String> = emptyList(),
    ): Stream = Stream(
        name = name,
        title = name,
        description = description,
        url = "https://example.com/${name.hashCode()}",
        ytId = null,
        infoHash = null,
        fileIdx = null,
        externalUrl = null,
        behaviorHints = StreamBehaviorHints(
            notWebReady = false,
            bingeGroup = null,
            countryWhitelist = null,
            proxyHeaders = null,
            videoSize = sizeBytes,
            filename = name,
        ),
        addonName = "Torrentio",
        addonLogo = null,
        debridCacheStatus = if (cached) {
            StreamDebridCacheStatus(providerId = "rd", providerName = "RD", state = StreamDebridCacheState.CACHED)
        } else {
            null
        },
        badges = badges.map { StreamBadge(name = it) },
    )

    @Test
    fun aiCaptionsUsesNonDubtitleNameForMoviesAndTv() {
        val movieSub = AutoDubtitle.subtitleFor(isAnime = false)
        assertEquals("AI Live Captions", movieSub.label)
        assertFalse(movieSub.label.orEmpty().contains("dubtitle", ignoreCase = true))
        assertEquals(AutoDubtitle.URL, movieSub.url)

        val animeSub = AutoDubtitle.subtitleFor(isAnime = true)
        assertTrue(animeSub.label.orEmpty().contains("dubtitle", ignoreCase = true))
    }

    @Test
    fun titleGlossaryExtractsProperNounsForNonAnimeHotwords() {
        val terms = SiftShowKnowledge.extractTitleGlossaryTerms("Andor: The Rebellion (2025)")
        assertTrue("Andor" in terms)
        assertTrue("Rebellion" in terms)
        assertFalse("The" in terms)
    }

    @Test
    fun sortByDualAudioQualitySizeAndMostBadges() {
        val s1 = makeStream("Show.1080p.Dual.Audio.mkv", description = "2.5 GB", cached = true, badges = listOf("1080p", "Dual Audio"))
        val s2 = makeStream("Show.2160p.REMUX.DV.Atmos.mkv", description = "48.0 GB", cached = true, badges = listOf("4K", "REMUX", "DV", "Atmos", "Cached"))
        val s3 = makeStream("Show.720p.WEBRip.mkv", description = "600 MB", badges = listOf("720p"))
        val s4 = makeStream("Show.UnknownSize.mkv", description = "No size", badges = listOf("LAST USED"))
        val all = listOf(s4, s3, s1, s2)

        val byDual = SiftTvStreamSortFilter.apply(all, SiftStreamSort.DUAL_AUDIO, emptySet())
        assertEquals("Show.1080p.Dual.Audio.mkv", byDual.first().name)

        val byQuality = SiftTvStreamSortFilter.apply(all, SiftStreamSort.QUALITY, emptySet())
        assertEquals("Show.2160p.REMUX.DV.Atmos.mkv", byQuality.first().name)

        val bySizeDesc = SiftTvStreamSortFilter.apply(all, SiftStreamSort.SIZE_DESC, emptySet())
        assertEquals("Show.2160p.REMUX.DV.Atmos.mkv", bySizeDesc.first().name)
        assertEquals("Show.UnknownSize.mkv", bySizeDesc.last().name)

        val bySizeAsc = SiftTvStreamSortFilter.apply(all, SiftStreamSort.SIZE_ASC, emptySet())
        assertEquals("Show.720p.WEBRip.mkv", bySizeAsc.first().name)
        assertEquals("Show.UnknownSize.mkv", bySizeAsc.last().name)

        val byBadges = SiftTvStreamSortFilter.apply(all, SiftStreamSort.MOST_BADGES, emptySet())
        assertEquals("Show.2160p.REMUX.DV.Atmos.mkv", byBadges.first().name)
        assertEquals("Show.UnknownSize.mkv", byBadges.last().name)
    }

    @Test
    fun multiBadgeFilterUsesStrictAndLogic() {
        val match = makeStream("Film.2160p.DV.Dual.Audio.mkv", cached = true, badges = listOf("4K", "DV", "Dual Audio"))
        val partial1 = makeStream("Film.2160p.DV.mkv", cached = true, badges = listOf("4K", "DV"))
        val partial2 = makeStream("Film.1080p.Dual.Audio.mkv", cached = true, badges = listOf("1080p", "Dual Audio"))

        val filtered = SiftTvStreamSortFilter.apply(
            streams = listOf(partial1, partial2, match),
            sortMode = SiftStreamSort.DEFAULT,
            selectedBadges = setOf("4k", "dv", "dual audio", "cached"),
        )
        assertEquals(listOf("Film.2160p.DV.Dual.Audio.mkv"), filtered.map { it.name })
    }
}
