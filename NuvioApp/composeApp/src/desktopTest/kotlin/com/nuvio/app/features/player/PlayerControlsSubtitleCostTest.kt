package com.nuvio.app.features.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.TimeSource

/**
 * The native controls state is rebuilt on every playback tick (4x a second). A popular film brings
 * 1,400+ subtitles from add-ons, and rebuilding that menu each time froze the iPhone player for
 * 5-12 s at a stretch (owner's build 32 diagnostics) and loaded the UI thread on Windows.
 */
@OptIn(ExperimentalTestApi::class)
class PlayerControlsSubtitleCostTest {

    private val languages = listOf(
        "eng", "spa", "fre", "ger", "ita", "por", "pob", "rus", "pol", "tur", "ara", "heb", "gre", "dut", "swe",
        "nor", "dan", "fin", "cze", "slo", "hun", "rum", "bul", "hrv", "srp", "slv", "ukr", "chi", "jpn", "kor",
        "vie", "tha", "ind", "may", "per", "hin", "ben", "tam", "tel", "est", "lav", "lit", "ice", "mac", "alb",
    )

    private fun subtitles(count: Int): List<AddonSubtitle> = List(count) { i ->
        AddonSubtitle(
            id = "sub-$i",
            url = "https://subs.example.com/file/$i/The.Wolf.of.Wall.Street.2013.2160p.srt",
            language = if (i < 408) "eng" else languages[i % languages.size],
            display = "The.Wolf.of.Wall.Street.2013.2160p.BluRay.x265-$i",
            addonName = "Addon ${i % 6}",
        )
    }

    @Test
    fun subtitleMenuIsNotRebuiltOnEveryPlaybackTick() = runComposeUiTest {
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs()).apply { addonSubtitles = subtitles(1_417) }
        var tick by mutableStateOf(0)
        var composedMs = 0L
        var last: PlayerControlSubtitleSelection? = null
        var items = 0
        setContent {
            tick
            val start = TimeSource.Monotonic.markNow()
            items = runtime.buildPlayerControlAddonSubtitleItems().size
            last = runtime.buildPlayerControlSubtitleSelection()
            composedMs += start.elapsedNow().inWholeMilliseconds
        }
        waitForIdle()
        val firstMs = composedMs
        assertEquals(1_417, items)
        assertEquals(1_417, last!!.options.count { it.kind == "addon" })

        composedMs = 0L
        repeat(10) {
            tick++
            waitForIdle()
        }
        println("COST first=${firstMs}ms, per tick=${composedMs / 10.0}ms")
        assertTrue(composedMs < 100L, "10 ticks took $composedMs ms")
    }

    private fun testPlayerScreenArgs(subtitleExtras: SubtitleRequestExtras? = null) = PlayerScreenArgs(
        profileId = 1,
        title = "Title",
        sourceUrl = "https://example.com/video.mp4",
        sourceAudioUrl = null,
        sourceHeaders = emptyMap(),
        sourceResponseHeaders = emptyMap(),
        streamType = null,
        providerName = "Provider",
        streamTitle = "Source",
        streamSubtitle = null,
        initialBingeGroup = null,
        pauseDescription = null,
        onBack = {},
        onOpenInExternalPlayer = null,
        onOpenExternalUrl = null,
        modifier = Modifier,
        logo = null,
        poster = null,
        background = null,
        seasonNumber = null,
        episodeNumber = null,
        episodeTitle = null,
        episodeThumbnail = null,
        contentType = "movie",
        videoId = "tt1234567",
        parentMetaId = "tt1234567",
        parentMetaType = "movie",
        providerAddonId = null,
        torrentInfoHash = null,
        torrentFileIdx = null,
        torrentFilename = null,
        torrentTrackers = emptyList(),
        initialPositionMs = 0L,
        initialProgressFraction = null,
        subtitleExtras = subtitleExtras,
    )
}
