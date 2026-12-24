package com.nuvio.app.features.sift

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SiftSceneSkipTest {

    @Test
    fun detectsDescriptiveCaptionsWithoutTreatingDialogueOrInjuriesAsScenes() {
        fun cue(second: Long, text: String) = CleanCue(second * 1_000_000L, (second + 2) * 1_000_000L, text)
        val cues = listOf(
            cue(1, "This movie contains nudity. She is naked."),
            cue(4, "[CPR]"),
            cue(13, "[WOMAN MOANING]"),
            cue(40, "[panting]"),
            cue(40, "(heavy breathing)"),
            cue(90, "[Brief full-frontal nudity]"),
            cue(150, "(WOMAN: moaning softly)"),
            cue(200, "[kissing]"),
            cue(207, "(breathing heavily)"),
        ) + (5L..12L).map { cue(it, "Hold on.") }
        val detected = SiftSceneSkip.detectFromSubtitles(cues.reversed())
        assertEquals(listOf("nudity", "sex", "intimate"), detected.map { it.category })
        assertEquals(88_000L, detected.first().startMs)
        assertEquals(212_000L, detected.last().endMs)
    }

    @Test
    fun detectsStrongSexualSdhAndIgnoresCombatPanting() {
        val cues = listOf(
            // Combat scene with [panting] -> MUST NOT trigger!
            CleanCue(10_000_000L, 12_000_000L, "He's bleeding, grab the gun!"),
            CleanCue(13_000_000L, 15_000_000L, "[panting]"),
            CleanCue(16_000_000L, 18_000_000L, "[heavy breathing]"),
            CleanCue(19_000_000L, 21_000_000L, "Keep running, the enemy is behind us!"),
            // Genuine adult scene SDH -> MUST trigger!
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
    fun parsesMovieContentFilterAndVideoSkipLines() {
        val sample = """
            # MovieContentFilter sample
            00:12:34 - 00:13:18 | Nudity | Brief shower scene
            01:02:10.500 --> 01:03:05.000, sex
        """.trimIndent()
        val parsed = SiftSceneSkip.parseSkipFile(sample)
        assertEquals(2, parsed.size)
        assertEquals(SceneSkipCategory.NUDITY, parsed[0].categoryEnum)
        assertEquals(754_000L, parsed[0].startMs)
        assertEquals(798_000L, parsed[0].endMs)
        assertEquals("Brief shower scene", parsed[0].note)
        assertEquals(SceneSkipCategory.SEX, parsed[1].categoryEnum)
    }

    @Test
    fun promptAutoSkipAndHideMuteModesWorkWithMissedDialogue() {
        com.nuvio.app.features.sift.dubtitle.DubtitleStatus.isAnimeContent = false
        SiftSceneSkip.clearAll()
        SiftSceneSkip.prepareForContent("tt9999999", fetchCommunity = false)
        val cues = listOf(
            CleanCue(60_000_000L, 63_000_000L, "[moaning]"),
            CleanCue(64_000_000L, 68_000_000L, "Meet me at the docks at midnight."),
            CleanCue(70_000_000L, 73_000_000L, "[kissing passionately]"),
        )
        SiftSceneSkip.setSubtitleCues(cues, detectClues = true)

        // 1. Prompt mode: 3 s before start shows upcoming prompt
        val promptSettings = SiftSettingsSnapshot(
            sceneSkipEnabled = true,
            sceneSkipAction = SceneSkipAction.PROMPT.id,
            sceneSkipAiSummary = false,
        )
        val leadState = SiftSceneSkip.tick(55_500L, promptSettings)
        assertNotNull(leadState.upcomingPrompt)
        assertFalse(leadState.muteAudio)

        // 2. Hide + Mute mode: inside scene activates dark shield, mutes audio, and surfaces missed dialogue
        val hideSettings = promptSettings.copy(sceneSkipAction = SceneSkipAction.HIDE_MUTE.id)
        val hideState = SiftSceneSkip.tick(65_000L, hideSettings)
        assertNotNull(hideState.hiddenScene)
        assertTrue(hideState.muteAudio)
        assertTrue(hideState.activeMissedDialogue.any { it.contains("docks at midnight") })

        // 3. Auto-skip mode: seeks past endMs and displays post-skip summary card
        val autoSettings = promptSettings.copy(sceneSkipAction = SceneSkipAction.AUTO_SKIP.id)
        val autoState = SiftSceneSkip.tick(62_000L, autoSettings)
        assertNotNull(autoState.pendingAutoSeekMs)
        assertTrue(autoState.pendingAutoSeekMs!! >= 76_000L)
        assertNotNull(autoState.skippedSummaryCard)
        assertTrue(autoState.skippedSummaryCard!!.missedDialogue.any { it.contains("docks at midnight") })
        assertNotNull(SiftSceneSkip.consumePendingAutoSeek())
        assertNull(SiftSceneSkip.consumePendingAutoSeek())

        SiftSceneSkip.clearAll()
    }

    @Test
    fun manualClockParsingCrudAndDefaultSettingsWork() {
        assertEquals(3_480_000L, SiftSceneSkip.parseClockMs("58:00"))
        assertEquals(3_735_000L, SiftSceneSkip.parseClockMs("1:02:15"))
        assertEquals(45_000L, SiftSceneSkip.parseClockMs("45"))
        assertNull(SiftSceneSkip.parseClockMs("58:99"))
        assertNull(SiftSceneSkip.parseClockMs(""))

        val defaults = SiftSettingsSnapshot()
        assertTrue(defaults.sceneSkipEnabled)
        assertTrue(defaults.sceneSkipDisableOnAnime)
        assertFalse(defaults.sceneSkipVisualExperimental)
        assertFalse(defaults.sceneSkipSubtitleClues)
        assertTrue(defaults.sceneSkipCommunity)
        assertTrue(defaults.sceneSkipAiSummary)
        assertTrue(defaults.aiLiveCaptionsEnabled)

        SiftSceneSkip.clearAll()
        SiftSceneSkip.prepareForContent("tt0993846", fetchCommunity = false)
        val saved = SiftSceneSkip.flagRange(
            startMs = 3_480_000L,
            endMs = 3_525_000L,
            category = SceneSkipCategory.NUDITY,
            note = "Wolf scene",
            shareToCommunity = false,
        )
        assertEquals(1, SiftSceneSkip.allSavedUserSegments()["tt0993846"]?.size)
        assertTrue(
            SiftSceneSkip.updateUserSegment(
                contentKey = "tt0993846",
                segmentId = saved.id,
                startMs = 3_475_000L,
                endMs = 3_530_000L,
                category = SceneSkipCategory.SEX,
                note = "Updated",
            ),
        )
        val updated = SiftSceneSkip.allSavedUserSegments()["tt0993846"]?.firstOrNull()
        assertNotNull(updated)
        assertEquals(3_475_000L, updated.startMs)
        assertEquals(SceneSkipCategory.SEX, updated.categoryEnum)
        assertTrue(SiftSceneSkip.deleteUserSegment("tt0993846", updated.id))
        assertTrue(SiftSceneSkip.allSavedUserSegments()["tt0993846"].isNullOrEmpty())
        SiftSceneSkip.clearAll()
    }

    @Test
    fun autoSkipStartsEarlyHidesDuringTheSeekAndRearmsAfterARewind() {
        SiftSceneSkip.clearAll()
        SiftSceneSkip.prepareForContent("tt7777777", fetchCommunity = false)
        assertEquals(1, SiftSceneSkip.importSkipText("00:10:00 - 00:11:00 | Nudity"))
        val auto = SiftSettingsSnapshot(
            sceneSkipEnabled = true,
            sceneSkipAction = SceneSkipAction.AUTO_SKIP.id,
            sceneSkipAiSummary = false,
        )
        // 2 s before the scene it is already hidden and seeking to 0.5 s past its end.
        val early = SiftSceneSkip.tick(598_000L, auto, isAnime = false)
        assertNotNull(early.hiddenScene)
        assertEquals(660_500L, early.pendingAutoSeekMs)
        assertEquals(660_500L, SiftSceneSkip.consumePendingAutoSeek())
        // While the seek is pending, keep hiding but don't issue it twice.
        assertNull(SiftSceneSkip.tick(599_000L, auto, isAnime = false).pendingAutoSeekMs)
        SiftSceneSkip.tick(660_500L, auto, isAnime = false)
        assertEquals(660_500L, SiftSceneSkip.tick(625_000L, auto, isAnime = false).pendingAutoSeekMs)
        // Once the seek lands the scene is over.
        assertNull(SiftSceneSkip.tick(661_000L, auto, isAnime = false).hiddenScene)
        assertNull(SiftSceneSkip.consumePendingAutoSeek())
        // Rewinding well before the scene re-arms it, so playing into it skips again.
        SiftSceneSkip.tick(500_000L, auto, isAnime = false)
        assertEquals(660_500L, SiftSceneSkip.tick(599_000L, auto, isAnime = false).pendingAutoSeekMs)
        SiftSceneSkip.clearAll()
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
