package com.nuvio.tv.core.sift

import com.nuvio.tv.data.local.SubtitleStyleSettings
import com.nuvio.tv.ui.screens.player.dubtitle.AutoDubtitle
import com.nuvio.tv.ui.screens.player.dubtitle.DubtitleStatus
import com.nuvio.tv.ui.screens.player.sift.CleanCue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SiftContentClassifierTest {

    @Test
    fun wolfOfWallStreetIsNotAnime() {
        assertFalse(
            SiftContentClassifier.isAnime(
                contentType = "movie",
                videoId = "tt0993846",
                parentMetaId = "tt0993846",
                genres = listOf("Biography", "Comedy", "Crime", "Drama"),
                streamText = "The.Wolf.of.Wall.Street.2013.2160p.BluRay",
                audioLanguages = listOf("en"),
            )
        )
    }

    @Test
    fun narutoWithJapaneseTrackOrDualAudioIsAnime() {
        assertTrue(
            SiftContentClassifier.isAnime(
                contentType = "series",
                videoId = "tt0409591:1:48",
                parentMetaId = "tt0409591",
                streamText = "[Judas] Naruto - 048 [Dual Audio]",
                audioLanguages = listOf("jpn", "eng"),
            )
        )
        assertTrue(
            SiftContentClassifier.isAnime(
                contentType = "series",
                videoId = "kitsu:11:48",
            )
        )
    }

    @Test
    fun subtitleStyleEffectiveHelpersRespectAnimeToggles() {
        val style = SubtitleStyleSettings(
            cleanSwears = true,
            siftDisableProfanityForAnime = true,
            siftDubtitles = true,
            siftDubtitlesAnimeOnly = true,
        )
        assertTrue(style.effectiveCleanProfanity(isAnime = false))
        assertFalse(style.effectiveDubtitles(isAnime = false))
        assertFalse(style.effectiveCleanProfanity(isAnime = true))
        assertTrue(style.effectiveDubtitles(isAnime = true))
        assertTrue(style.showOnlyPreferredLanguages)
    }

    @Test
    fun defaultTestingSettingsAndAutoDubtitleFormattingMatchMobile() {
        val defaults = SubtitleStyleSettings()
        assertTrue(defaults.cleanSwears)
        assertTrue(defaults.cleanSwearsListen)
        assertTrue(defaults.cleanSwearsListenAll)
        assertFalse(defaults.siftNoisyWholeLine)
        assertTrue(defaults.siftHeadStart)
        assertTrue(defaults.siftDisableProfanityForAnime)
        assertTrue(defaults.siftDubtitles)
        assertTrue(defaults.siftDubtitlesAnimeOnly)
        assertTrue(defaults.siftDubtitleAutoSwitch)
        assertEquals(0, defaults.subtitlesPerAddon)
        assertEquals(80, DubtitleStatus.AUTO_SWITCH_PERCENT)

        AutoDubtitle.clearReference()
        AutoDubtitle.setReferenceCues(
            listOf(CleanCue(10_000_000L, 14_000_000L, "Hey Gon, where is Killua?"))
        )
        val formatted = AutoDubtitle.formatCue(
            words = listOf(
                Triple(10_200_000L, 10_400_000L, "dont"),
                Triple(10_500_000L, 10_800_000L, "leave"),
                Triple(10_900_000L, 11_300_000L, "kilua"),
            ),
            startUs = 10_200_000L,
            endUs = 11_300_000L,
        )
        assertTrue(formatted, formatted.startsWith("Don't leave"))
        assertTrue(formatted, formatted.contains("Killua"))
        AutoDubtitle.clearReference()

        AutoDubtitle.clearTranscript()
        AutoDubtitle.active = true
        AutoDubtitle.update(
            words = listOf(
                Triple(1_000_000L, 1_300_000L, "lets"),
                Triple(1_400_000L, 1_800_000L, "go"),
            ),
            playheadUs = 1_500_000L,
        )
        val (srt, count) = AutoDubtitle.exportSrt()
        assertEquals(1, count)
        assertTrue(srt, srt.contains("00:00:01,000 -->"))
        assertTrue(srt, srt.contains("Let's go."))
        AutoDubtitle.active = false
        AutoDubtitle.clearTranscript()
    }
}
