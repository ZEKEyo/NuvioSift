package com.nuvio.tv.core.sift

import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.ContinueWatchingClickAction
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.core.player.AudioPassthroughPolicy
import com.nuvio.tv.ui.screens.home.HomeUiState
import com.nuvio.tv.ui.screens.player.sift.formatSeekClock
import com.nuvio.tv.ui.screens.player.sift.formatSeekDelta
import com.nuvio.tv.ui.screens.search.SiftTvSmartSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SiftPhase3And4Test {

    @Test
    fun continueWatchingDefaultsToDetails() {
        assertEquals(ContinueWatchingClickAction.DETAILS, HomeUiState().continueWatchingClickAction)
    }

    @Test
    fun audioPassthroughPolicyDeniesFailedCodecGroupAndResets() {
        AudioPassthroughPolicy.reset()
        val mime = "audio/true-hd"
        assertFalse(AudioPassthroughPolicy.isDenied(mime))

        assertTrue(AudioPassthroughPolicy.recordPassthroughFailure(mime))
        assertEquals(AudioPassthroughPolicy.Group.TRUEHD, AudioPassthroughPolicy.groupOf(mime))
        assertTrue(AudioPassthroughPolicy.isDenied(mime))

        AudioPassthroughPolicy.reset()
        assertFalse(AudioPassthroughPolicy.isDenied(mime))
    }

    @Test
    fun seekPreviewFormattingHandlesHoursAndDeltas() {
        assertEquals("01:05", formatSeekClock(65_000L))
        assertEquals("1:02:03", formatSeekClock(3_723_000L))
        assertEquals("+30s", formatSeekDelta(30_000L))
        assertEquals("-1m 30s", formatSeekDelta(-90_000L))
        assertNull(formatSeekDelta(500L))
    }

    @Test
    fun smartSearchParsesNaturalQueriesAndRanksBestMatch() {
        val intent = SiftTvSmartSearch.parseSmartQuery("90s foreign sci-fi movie")
        assertEquals("movie", intent.filter.mediaType)
        assertEquals("foreign", intent.filter.language)
        assertEquals("sci-fi", intent.filter.genreKey)
        assertEquals("1990s", intent.filter.decade)
        assertTrue(intent.isStructuredDiscovery)

        val movieRow = CatalogRow(
            addonId = "cinemeta",
            addonName = "Cinemeta",
            addonBaseUrl = "",
            catalogId = "movies",
            catalogName = "Movies",
            type = ContentType.MOVIE,
            items = listOf(
                meta("tt1", ContentType.MOVIE, "The Matrix Reloaded", 7.2f),
                meta("tt2", ContentType.MOVIE, "The Matrix", 8.7f),
            ),
        )
        val seriesRow = CatalogRow(
            addonId = "cinemeta",
            addonName = "Cinemeta",
            addonBaseUrl = "",
            catalogId = "series",
            catalogName = "Series",
            type = ContentType.SERIES,
            items = listOf(
                meta("tt3", ContentType.SERIES, "The Matrix Chronicles", 7.0f),
            ),
        )

        val best = SiftTvSmartSearch.buildUnifiedBestMatchRow("the matrix", listOf(movieRow, seriesRow))
        assertNotNull(best)
        assertEquals("Best Match", best!!.catalogName)
        assertEquals("The Matrix", best.items.first().name)
        assertEquals(3, best.items.size)
        assertTrue(best.items.any { it.type == ContentType.SERIES })
    }

    @Test
    fun companionServerParsesQueryAndJsonCommands() {
        val fromQuery = SiftCompanionServer.parseControlCommand("action=seekBy&value=30000", "")
        assertNotNull(fromQuery)
        assertEquals("seekby", fromQuery!!.action)
        assertEquals(30000L, fromQuery.value)

        val fromJson = SiftCompanionServer.parseControlCommand("", """{"action":"dpad_ok","value":0}""")
        assertNotNull(fromJson)
        assertEquals("dpad_ok", fromJson!!.action)
    }

    private fun meta(id: String, type: ContentType, name: String, rating: Float) = MetaPreview(
        id = id,
        type = type,
        name = name,
        poster = "https://img/p.jpg",
        posterShape = PosterShape.POSTER,
        background = null,
        logo = null,
        description = null,
        releaseInfo = "1999",
        imdbRating = rating,
        genres = listOf("Sci-Fi"),
    )
}
