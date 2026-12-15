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
}
