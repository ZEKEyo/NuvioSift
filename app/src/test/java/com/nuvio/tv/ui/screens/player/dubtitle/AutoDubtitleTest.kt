package com.nuvio.tv.ui.screens.player.dubtitle

import com.nuvio.tv.ui.screens.player.sift.CleanCue
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AutoDubtitleTest {

    @Before
    fun setUp() {
        AutoDubtitle.active = false
        AutoDubtitle.clearReference()
        AutoDubtitle.clearTranscript()
    }

    @After
    fun tearDown() {
        AutoDubtitle.active = false
        AutoDubtitle.clearReference()
        AutoDubtitle.clearTranscript()
    }

    @Test
    fun wholeLineLookAheadNeverPopsWordByWord() {
        AutoDubtitle.active = true
        val partialWords = listOf(
            Triple(10_000_000L, 10_250_000L, "we"),
            Triple(10_300_000L, 10_600_000L, "have"),
        )
        AutoDubtitle.update(partialWords, playheadUs = 10_050_000L, coveredUntilUs = 10_700_000L)
        assertNull(AutoDubtitle.line.value)

        val fullWords = partialWords + listOf(
            Triple(10_650_000L, 10_850_000L, "to"),
            Triple(10_900_000L, 11_300_000L, "hurry"),
        )
        AutoDubtitle.update(fullWords, playheadUs = 10_200_000L, coveredUntilUs = 15_000_000L)
        assertEquals("We have to hurry.", AutoDubtitle.line.value)

        val withLateWord = fullWords + Triple(11_400_000L, 11_650_000L, "now")
        AutoDubtitle.update(withLateWord, playheadUs = 10_500_000L, coveredUntilUs = 16_000_000L)
        assertEquals("We have to hurry.", AutoDubtitle.line.value)
    }

    @Test
    fun restoresTwoWordPhoneticNamesAndMultiWordGlossary() {
        AutoDubtitle.setReferenceCues(
            listOf(
                CleanCue(10_000_000L, 14_000_000L, "Watch out for Hisoka in the Leaf Village!"),
            ),
        )
        val formatted = AutoDubtitle.formatCue(
            words = listOf(
                Triple(10_200_000L, 10_400_000L, "hey"),
                Triple(10_500_000L, 10_700_000L, "he"),
                Triple(10_720_000L, 10_950_000L, "soca"),
                Triple(11_000_000L, 11_200_000L, "left"),
                Triple(11_250_000L, 11_450_000L, "leaf"),
                Triple(11_500_000L, 11_800_000L, "village"),
            ),
            startUs = 10_200_000L,
            endUs = 11_800_000L,
        )
        assertTrue(formatted, formatted.contains("Hisoka"))
        assertTrue(formatted, formatted.contains("Leaf Village"))
        assertTrue(formatted, formatted.startsWith("Hey,"))
        assertTrue(formatted, formatted.endsWith("!"))
    }

    @Test
    fun snapsHighOverlapLinesAndSurfacesSoundEffectsAndSigns() {
        AutoDubtitle.active = true
        AutoDubtitle.setReferenceCues(
            listOf(
                CleanCue(2_000_000L, 4_000_000L, "{\\an8}HIDDEN LEAF VILLAGE"),
                CleanCue(6_000_000L, 7_500_000L, "[sighs]"),
                CleanCue(10_000_000L, 13_000_000L, "I'll never give up on becoming Hokage!"),
            ),
        )
        val snapped = AutoDubtitle.formatCue(
            words = listOf(
                Triple(10_100_000L, 10_300_000L, "ill"),
                Triple(10_350_000L, 10_600_000L, "never"),
                Triple(10_650_000L, 10_900_000L, "give"),
                Triple(10_950_000L, 11_100_000L, "up"),
                Triple(11_200_000L, 11_600_000L, "becoming"),
                Triple(11_700_000L, 12_200_000L, "hokage"),
            ),
            startUs = 10_100_000L,
            endUs = 12_200_000L,
        )
        assertEquals("I'll never give up on becoming Hokage!", snapped)

        AutoDubtitle.update(emptyList(), playheadUs = 6_500_000L, coveredUntilUs = 20_000_000L)
        assertEquals("[sighs]", AutoDubtitle.line.value)

        AutoDubtitle.update(emptyList(), playheadUs = 2_500_000L, coveredUntilUs = 20_000_000L)
        assertEquals("[HIDDEN LEAF VILLAGE]", AutoDubtitle.line.value)
    }

    @Test
    fun filtersHallucinationLoopsAndDeduplicatesOverlapWords() {
        AutoDubtitle.active = true
        val noisyWords = listOf(
            Triple(5_000_000L, 5_200_000L, "the"),
            Triple(5_050_000L, 5_220_000L, "the"),
            Triple(5_250_000L, 5_400_000L, "the"),
            Triple(5_450_000L, 5_600_000L, "the"),
            Triple(5_650_000L, 5_900_000L, "door"),
            Triple(5_950_000L, 6_200_000L, "opened"),
        )
        AutoDubtitle.update(noisyWords, playheadUs = 5_100_000L, coveredUntilUs = 12_000_000L)
        assertEquals("The door opened.", AutoDubtitle.line.value)
    }

    @Test
    fun slidingWindowNeverEmitsShrinkingDuplicateSrtCues() {
        AutoDubtitle.active = true
        val sentence = listOf(
            Triple(25_280_000L, 25_600_000L, "Damn,"),
            Triple(25_650_000L, 25_950_000L, "his"),
            Triple(26_000_000L, 26_300_000L, "legs"),
            Triple(26_350_000L, 26_650_000L, "are"),
            Triple(26_700_000L, 26_950_000L, "as"),
            Triple(27_000_000L, 27_350_000L, "hard"),
            Triple(27_400_000L, 27_650_000L, "as"),
            Triple(27_700_000L, 28_130_000L, "iron."),
        )
        AutoDubtitle.update(sentence, playheadUs = 25_500_000L, coveredUntilUs = 35_000_000L)
        assertEquals("Damn, his legs are as hard as iron.", AutoDubtitle.line.value)

        for (drop in 1 until sentence.size) {
            AutoDubtitle.update(
                sentence.drop(drop),
                playheadUs = 45_000_000L + drop * 500_000L,
                coveredUntilUs = 60_000_000L,
            )
        }
        val (srt, count) = AutoDubtitle.exportSrt()
        assertEquals("Expected 1 SRT cue, got $count:\n$srt", 1, count)
        assertTrue(srt.contains("Damn, his legs are as hard as iron."))
    }

    @Test
    fun speakerChangeBreakSplitsDifferentCharactersIntoSeparateCues() {
        AutoDubtitle.active = true
        AutoDubtitle.recordSpeakerBreak(11_100_000L)
        val dialogue = listOf(
            Triple(10_000_000L, 10_300_000L, "Are"),
            Triple(10_350_000L, 10_600_000L, "you"),
            Triple(10_650_000L, 11_000_000L, "ready?"),
            Triple(11_200_000L, 11_550_000L, "Always"),
            Triple(11_600_000L, 12_000_000L, "ready."),
        )
        AutoDubtitle.update(dialogue, playheadUs = 10_200_000L, coveredUntilUs = 20_000_000L)
        assertEquals("Are you ready?", AutoDubtitle.line.value)

        AutoDubtitle.update(dialogue, playheadUs = 11_400_000L, coveredUntilUs = 20_000_000L)
        assertEquals("Always ready.", AutoDubtitle.line.value)
    }

    @Test
    fun suppressesShortGruntHallucinationsAndAppliesShowGlossaryAndCorrections() {
        AutoDubtitle.active = true
        AutoDubtitle.setShowGlossary(listOf("Killua", "Netero"))
        AutoDubtitle.setLearnedCorrections(mapOf("kelua" to "Killua", "natural" to "Netero"))

        val words = listOf(
            Triple(12_367_000L, 12_572_000L, "a"),
            Triple(13_472_000L, 13_732_000L, "us"),
            Triple(15_000_000L, 15_400_000L, "kelua"),
            Triple(15_450_000L, 15_800_000L, "watched"),
            Triple(15_850_000L, 16_300_000L, "natural"),
        )
        AutoDubtitle.update(words, playheadUs = 12_400_000L, coveredUntilUs = 25_000_000L)
        assertNull(AutoDubtitle.line.value)

        AutoDubtitle.update(words, playheadUs = 15_200_000L, coveredUntilUs = 25_000_000L)
        assertEquals("Killua watched Netero.", AutoDubtitle.line.value)
    }

    @Test
    fun voiceProfileDetectsDifferentSpeakersAndValidatesReCheck() {
        fun sine(freqHz: Double, seconds: Double = 0.5): FloatArray {
            val sr = 16_000
            val n = (sr * seconds).toInt()
            return FloatArray(n) { i ->
                (0.5 * kotlin.math.sin(2.0 * kotlin.math.PI * freqHz * i / sr)).toFloat()
            }
        }
        val lowVoice = com.nuvio.tv.ui.screens.player.sift.SiftVoiceProfile.analyze(sine(120.0))
        val highVoice = com.nuvio.tv.ui.screens.player.sift.SiftVoiceProfile.analyze(sine(260.0))
        assertTrue(com.nuvio.tv.ui.screens.player.sift.SiftVoiceProfile.isDifferentSpeaker(lowVoice, highVoice))
        assertTrue(!com.nuvio.tv.ui.screens.player.sift.SiftVoiceProfile.isDifferentSpeaker(lowVoice, lowVoice))
        assertTrue(!com.nuvio.tv.ui.screens.player.sift.SiftVoiceProfile.reCheckConfirms(listOf("fish"), listOf("uh")))
        assertTrue(com.nuvio.tv.ui.screens.player.sift.SiftVoiceProfile.reCheckConfirms(listOf("okay"), listOf("okay")))
    }

    @Test
    fun commonEnglishWordsAreNeverReplacedByAnimeCharacterNames() {
        AutoDubtitle.setShowGlossary(listOf("Gon", "Ging", "Killua", "Netero", "Silva", "Aunt", "Kite", "Palm"))
        val cue1 = AutoDubtitle.formatCue(
            words = listOf(
                Triple(1_000_000L, 1_200_000L, "We"),
                Triple(1_250_000L, 1_450_000L, "still"),
                Triple(1_500_000L, 1_750_000L, "got"),
                Triple(1_800_000L, 2_000_000L, "lots"),
                Triple(2_050_000L, 2_200_000L, "of"),
                Triple(2_250_000L, 2_500_000L, "time."),
            ),
            startUs = 1_000_000L,
            endUs = 2_500_000L,
        )
        assertEquals("We still got lots of time.", cue1)

        val cue2 = AutoDubtitle.formatCue(
            words = listOf(
                Triple(3_000_000L, 3_200_000L, "I'm"),
                Triple(3_250_000L, 3_550_000L, "going"),
                Triple(3_600_000L, 3_750_000L, "to"),
                Triple(3_800_000L, 4_100_000L, "bed."),
            ),
            startUs = 3_000_000L,
            endUs = 4_100_000L,
        )
        assertEquals("I'm going to bed.", cue2)

        val cue3 = AutoDubtitle.formatCue(
            words = listOf(
                Triple(5_000_000L, 5_300_000L, "Oh"),
                Triple(5_350_000L, 5_600_000L, "Man,"),
                Triple(5_650_000L, 5_950_000L, "kilo"),
                Triple(6_000_000L, 6_300_000L, "and"),
                Triple(6_350_000L, 6_700_000L, "netaro"),
                Triple(6_750_000L, 7_000_000L, "helped"),
                Triple(7_050_000L, 7_300_000L, "gon."),
            ),
            startUs = 5_000_000L,
            endUs = 7_300_000L,
        )
        assertEquals("Oh man, Killua and Netero helped Gon.", cue3)
    }

    @Test
    fun sentenceRefinerRepairsGrammarHomophonesAndStrayCaps() {
        assertEquals("You'll never get the ball from him.", SiftSentenceRefiner.refine("You're never get the ball from him."))
        assertEquals("We've only used half of the time limit.", SiftSentenceRefiner.refine("We're only used half of the time limit."))
        assertEquals(
            "He's feinting for the ball, but he's really going for my stomach!",
            SiftSentenceRefiner.refine("He's fainting for the ball, but he's really going for my stomach!"),
        )
        assertEquals(
            "As a matter of fact, where are your manners, old man?",
            SiftSentenceRefiner.refine("As a Master of fact, where Are your manners, old Man?"),
        )
    }
}
