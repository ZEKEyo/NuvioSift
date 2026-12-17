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

    @Test
    fun repairsAnimeSenseiJargonDoublePunctuationAndPrefixStutters() {
        AutoDubtitle.active = true
        val jargon = setOf("sensei", "chunin", "genin")
        assertEquals(
            "And what about the Chunin exams?",
            SiftSentenceRefiner.refine("And what about the tuning exams?", episodeJargon = jargon),
        )
        assertEquals(
            "I am the best Genin here.",
            SiftSentenceRefiner.refine("I am the best guinea in here.", episodeJargon = jargon),
        )
        assertEquals(
            "Guy Sensei!",
            SiftSentenceRefiner.refine("Guys and safe!", episodeJargon = jargon),
        )
        assertEquals(
            "I am sorry, Sensei.",
            SiftSentenceRefiner.refine("I am sorry, since it's.", episodeJargon = jargon),
        )
        assertEquals(
            "Could that be his sensei?",
            SiftSentenceRefiner.refine("Could that be isense?", episodeJargon = jargon),
        )
        assertEquals(
            "Same super bowl haircut and even bushier eyebrows.",
            SiftSentenceRefiner.refine("Same super Bowl haircut and even pushier eyebrows."),
        )
        assertEquals(
            "Good eye.",
            SiftSentenceRefiner.refine("Good aye."),
        )
        assertEquals(
            "Next time I'll drive him to his knees.",
            SiftSentenceRefiner.refine("Next time time I'll drive him to his knees."),
        )
        assertEquals("Now, now, calm down.", SiftSentenceRefiner.refine("Now, now, calm down."))
        assertEquals("There, there.", SiftSentenceRefiner.refine("There, there."))
        assertEquals("Well, well, well.", SiftSentenceRefiner.refine("Well, well, well."))
        assertEquals("Bye bye!", SiftSentenceRefiner.refine("Bye bye!"))
        assertEquals(
            "Sasuke, Sasuke, wake up!",
            SiftSentenceRefiner.refine("Sasuke, Sasuke, wake up!", allowedProperNounsLower = setOf("sasuke")),
        )

        val words = listOf(
            Triple(20_000_000L, 20_200_000L, "This"),
            Triple(20_250_000L, 20_450_000L, "is"),
            Triple(20_500_000L, 20_750_000L, "Kakai"),
            Triple(20_800_000L, 21_200_000L, "Kakashi"),
            Triple(21_250_000L, 21_600_000L, "drops,"),
        )
        AutoDubtitle.update(words, playheadUs = 20_400_000L, coveredUntilUs = 30_000_000L)
        assertEquals("This is Kakashi drops.", AutoDubtitle.line.value)

        val preservedWords = listOf(
            Triple(30_000_000L, 30_200_000L, "Now,"),
            Triple(30_250_000L, 30_450_000L, "now,"),
            Triple(30_500_000L, 30_750_000L, "Hokage"),
            Triple(30_800_000L, 31_100_000L, "Hokages"),
            Triple(31_150_000L, 31_400_000L, "and"),
            Triple(31_450_000L, 31_700_000L, "Naruto"),
            Triple(31_750_000L, 32_100_000L, "Naruto's."),
        )
        AutoDubtitle.update(preservedWords, playheadUs = 30_300_000L, coveredUntilUs = 40_000_000L)
        assertEquals("Now, now, Hokage Hokages and Naruto Naruto's.", AutoDubtitle.line.value?.replace('\n', ' '))

        AutoDubtitle.setReferenceCues(
            listOf(
                CleanCue(40_000_000L, 43_000_000L, "- Wait.\n- What?"),
            ),
            replaceExisting = true,
        )
        val twoSpeakerCue = AutoDubtitle.formatCue(
            words = listOf(
                Triple(40_000_000L, 40_300_000L, "wait,"),
                Triple(40_350_000L, 40_600_000L, "hold"),
                Triple(41_000_000L, 41_300_000L, "what"),
                Triple(41_350_000L, 41_700_000L, "now"),
            ),
            startUs = 40_000_000L,
            endUs = 41_700_000L,
        )
        assertTrue(!twoSpeakerCue.contains(",."))

        AutoDubtitle.setReferenceCues(
            listOf(
                CleanCue(1_000_000L, 2_000_000L, "Hello there."),
                CleanCue(3_000_000L, 4_000_000L, "How are you?"),
            ),
            replaceExisting = true,
        )
        AutoDubtitle.setReferenceCues(
            listOf(
                CleanCue(1_000_000L, 2_000_000L, "the chunin exam begins soon"),
            ),
            replaceExisting = false,
        )
        val mergedJargonCue = AutoDubtitle.formatCue(
            words = listOf(
                Triple(50_000_000L, 50_300_000L, "about"),
                Triple(50_350_000L, 50_600_000L, "the"),
                Triple(50_650_000L, 50_950_000L, "tuning"),
                Triple(51_000_000L, 51_400_000L, "exams?"),
            ),
            startUs = 50_000_000L,
            endUs = 51_400_000L,
        )
        assertEquals("About the Chunin exams?", mergedJargonCue)
    }

    @Test
    fun realNarutoAndParasyteTranscriptEdgeCasesAreFixedDeterministically() {
        AutoDubtitle.clearTranscript()
        AutoDubtitle.clearReference()
        AutoDubtitle.active = true
        AutoDubtitle.setShowGlossary(listOf("Shinichi", "Izumi", "Migi", "Kana", "Lee", "Kakashi"))

        val shamiti = AutoDubtitle.formatCue(
            words = listOf(Triple(10_000_000L, 10_600_000L, "Shamiti!")),
            startUs = 10_000_000L,
            endUs = 10_600_000L,
        )
        assertEquals("Shinichi!", shamiti)

        assertEquals("Don't want to forget what sadness feels like.", SiftSentenceRefiner.refine("Don't want to forget what Sadness feels like."))
        assertEquals(
            "Same super bowl haircut and even bushier eyebrows.",
            SiftSentenceRefiner.refine("Same Super Bowl haircut and even pushier eyebrows."),
        )
        assertEquals("Guy Sensei!", SiftSentenceRefiner.refine("Guys sense!", episodeJargon = setOf("sensei")))
        assertEquals("Hi, Lee!", SiftSentenceRefiner.refine("Highly!", allowedProperNounsLower = setOf("lee")))
        assertEquals("That's where Lee gets it from.", SiftSentenceRefiner.refine("That that's where Lee gets it from."))
        assertEquals("If that man turns out to be a police officer or someone", SiftSentenceRefiner.refine("If that man turns out to be a police officer, officer or someone"))
        assertEquals("What are you doing, brat!", SiftSentenceRefiner.refine("What you're doing, brat!"))

        val echoWords = listOf(
            Triple(20_000_000L, 20_300_000L, "We'll"),
            Triple(20_350_000L, 20_550_000L, "be"),
            Triple(20_600_000L, 20_850_000L, "made"),
            Triple(20_900_000L, 21_100_000L, "into"),
            Triple(21_150_000L, 21_400_000L, "lab"),
            Triple(21_450_000L, 21_800_000L, "rats."),
            Triple(22_600_000L, 22_900_000L, "Lap"),
            Triple(22_950_000L, 23_350_000L, "rats."),
        )
        AutoDubtitle.update(echoWords, playheadUs = 22_700_000L, coveredUntilUs = 30_000_000L)
        assertEquals("Lab rats.", AutoDubtitle.line.value)

        val stutterWords = listOf(
            Triple(30_000_000L, 30_200_000L, "I"),
            Triple(30_250_000L, 30_450_000L, "need"),
            Triple(30_500_000L, 30_700_000L, "the"),
            Triple(30_750_000L, 31_000_000L, "body"),
            Triple(31_050_000L, 31_250_000L, "the"),
            Triple(31_300_000L, 31_550_000L, "body"),
            Triple(31_600_000L, 31_950_000L, "mass."),
        )
        AutoDubtitle.update(stutterWords, playheadUs = 30_300_000L, coveredUntilUs = 40_000_000L)
        assertEquals("I need the body mass.", AutoDubtitle.line.value)

        val sampleVocab = setOf("\u2581J", "ir", "a", "i", "y", "\u2581T", "s", "un", "ade", "\u2581R", "in", "ne", "gan")
        val encoder = com.nuvio.tv.ui.screens.player.audiosync.asr.AsrHotwordEncoder(sampleVocab)
        assertEquals("\u2581J ir a i y a", encoder.encodePhrase("Jiraiya"))
        assertEquals("\u2581T s un ade/\u2581R in ne gan", encoder.encode(listOf("Tsunade", "Rinnegan")))
        assertTrue("Shinichi" in AutoDubtitle.currentAsrHotwords())
    }
}
