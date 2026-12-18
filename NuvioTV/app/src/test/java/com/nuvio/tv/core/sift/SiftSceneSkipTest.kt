package com.nuvio.tv.core.sift

import com.nuvio.tv.ui.screens.player.sift.CleanCue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SiftSceneSkipTest {

    @Test
    fun detectsStrongSexualSdhAndIgnoresCombatPanting() {
        val cues = listOf(
            CleanCue(10_000_000L, 12_000_000L, "He's bleeding, grab the gun!"),
            CleanCue(13_000_000L, 15_000_000L, "[panting]"),
            CleanCue(16_000_000L, 18_000_000L, "[heavy breathing]"),
            CleanCue(19_000_000L, 21_000_000L, "Keep running, the enemy is behind us!"),
            CleanCue(120_000_000L, 123_000_000L, "[moaning softly]"),
            CleanCue(126_000_000L, 129_000_000L, "We have to leave town tomorrow."),
            CleanCue(132_000_000L, 136_000_000L, "[bed squeaking]"),
        )
        val detected = SiftSceneSkip.detectFromSubtitles(cues)
        assertEquals(1, detected.size)
        val seg = detected.first()
        assertTrue(seg.startMs in 117_000L..120_000L)
        assertTrue(seg.endMs >= 138_000L)
        assertEquals(SceneSkipCategory.SEX, seg.categoryEnum)
    }

    @Test
    fun parsesSkipFileAndRunsPromptHideAutoSkip() {
        val sample = "00:01:00 - 00:01:15 | Nudity | Test scene"
        val parsed = SiftSceneSkip.parseSkipFile(sample)
        assertEquals(1, parsed.size)
        assertEquals(60_000L, parsed[0].startMs)
        assertEquals(75_000L, parsed[0].endMs)
        assertEquals(SceneSkipCategory.NUDITY, parsed[0].categoryEnum)

        val cues = listOf(
            CleanCue(60_000_000L, 63_000_000L, "[moaning]"),
            CleanCue(64_000_000L, 68_000_000L, "Important secret line."),
        )
        SiftSceneSkip.setSubtitleCues(cues, detectClues = true)

        val prompt = SiftSceneSkip.tick(56_000L, enabled = true, actionId = SceneSkipAction.PROMPT.id)
        assertNotNull(prompt.upcomingPrompt)
        assertFalse(prompt.muteAudio)

        val hidden = SiftSceneSkip.tick(65_000L, enabled = true, actionId = SceneSkipAction.HIDE_MUTE.id)
        assertNotNull(hidden.hiddenScene)
        assertTrue(hidden.muteAudio)
        assertTrue(hidden.activeMissedDialogue.any { it.contains("Important secret line") })
    }

    @Test
    fun scenesUnder20SecondsApartMergeButSeparateScenesStaySeparate() {
        val a = SceneSkipSegment(id = "a", startMs = 600_000L, endMs = 630_000L, source = SceneSkipSource.COMMUNITY.id)
        val b = a.copy(id = "b", startMs = 640_000L, endMs = 660_000L) // 10 s after a: same scene
        val c = a.copy(id = "c", startMs = 700_000L, endMs = 720_000L) // 40 s after b: its own scene
        val merged = SiftSceneSkip.mergeSegments(listOf(c, a, b))
        assertEquals(2, merged.size)
        assertEquals(600_000L, merged[0].startMs)
        assertEquals(660_000L, merged[0].endMs)
        assertEquals(700_000L, merged[1].startMs)
        assertEquals(720_000L, merged[1].endMs)
    }
}
