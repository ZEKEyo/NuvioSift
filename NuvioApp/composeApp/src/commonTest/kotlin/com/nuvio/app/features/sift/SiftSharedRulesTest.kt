package com.nuvio.app.features.sift

import com.nuvio.sift.core.SeenSetup
import com.nuvio.sift.core.SiftCaptionUploads
import com.nuvio.sift.core.SiftSetupSync
import com.nuvio.sift.core.SiftSetupSync.Answer
import com.nuvio.sift.core.SiftSyncedSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The rules in `sift-core` that every app follows. */
class SiftSharedRulesTest {
    private val now = 1_700_000_000_000L
    private val minute = 60_000L

    // ------------------------------------------------------------------ account sync

    @Test
    fun anAnswerOlderThanTheCopySeenHereIsNotNews() {
        val seen = SeenSetup("me", revision = 20, tag = "\"tag-20\"", atMs = now)
        assertEquals(Answer.NEW_COPY, SiftSetupSync.read(null, 200, 19, true, now))
        assertEquals(Answer.NEW_COPY, SiftSetupSync.read(seen, 200, 21, true, now))
        assertEquals(Answer.SAME_COPY, SiftSetupSync.read(seen, 200, 20, true, now))
        assertEquals(Answer.SAME_COPY, SiftSetupSync.read(seen, 200, 19, true, now + minute))
        assertEquals(Answer.SAME_COPY, SiftSetupSync.read(seen, 304, 0, false, now + minute))
        // Long after, the service has the last word again (somebody deleted the copy and started over).
        assertEquals(Answer.NEW_COPY, SiftSetupSync.read(seen, 200, 19, true, now + 60 * minute))
    }

    @Test
    fun brokenAnswersNeverCountAsNothingSaved() {
        val seen = SeenSetup("me", 20, "\"tag-20\"", now)
        assertEquals(Answer.NOTHING_SAVED, SiftSetupSync.read(seen, 404, 0, false, now))
        for (status in listOf(0, 401, 429, 500, 503)) assertEquals(Answer.FAILED, SiftSetupSync.read(seen, status, 0, false, now))
        assertEquals(Answer.FAILED, SiftSetupSync.read(null, 304, 0, false, now))
        assertEquals(Answer.FAILED, SiftSetupSync.read(null, 200, 0, true, now))
        assertEquals(Answer.FAILED, SiftSetupSync.read(null, 200, 5, false, now))
    }

    @Test
    fun onlyAnswersAboutARecentCopyMayBeOlder() {
        assertTrue(SiftSetupSync.headers(null, now).isEmpty())
        assertTrue(SiftSetupSync.headers(SeenSetup("me", 20, "", now), now).isEmpty())
        val seen = SeenSetup("me", 20, "\"tag-20\"", now)
        assertEquals(mapOf("If-None-Match" to "\"tag-20\"", "X-Setup-Revision" to "20"), SiftSetupSync.headers(seen, now + minute))
        assertEquals(mapOf("If-None-Match" to "\"tag-20\""), SiftSetupSync.headers(seen, now + 60 * minute))
        assertEquals(mapOf("If-None-Match" to "\"tag-20\""), SiftSetupSync.headers(seen, now - minute)) // The clock was set back.
    }

    @Test
    fun theSeenCopyIsRememberedForItsOwnAccountOnly() {
        for (tag in listOf("\"tag-20\"", "")) {
            val text = SeenSetup("me", 20, tag, now).encode()
            val seen = assertNotNull(SeenSetup.decode(text, "me"))
            assertEquals(listOf<Any>(20, tag, now), listOf<Any>(seen.revision, seen.tag, seen.atMs))
            assertNull(SeenSetup.decode(text, "somebody else"))
        }
        for (text in listOf(null, "", "20", "x 5 tag me", "0 5 tag me", "20 x tag me")) assertNull(SeenSetup.decode(text, "me"))
    }

    // ------------------------------------------------------------------ Sift's own settings

    @Test
    fun everySettingHasOneNamePerProfile() {
        for (setting in SiftSyncedSettings.all) {
            for (profile in listOf(1, 2, 6)) {
                val key = SiftSyncedSettings.key(setting.name, profile)
                assertTrue(SiftSyncedSettings.isKey(key))
                assertEquals(setting to profile, SiftSyncedSettings.parse(key))
            }
        }
        assertEquals(SiftSyncedSettings.all.size, SiftSyncedSettings.all.map { it.name }.toSet().size)
        for (key in listOf("dubtitles", "sift_setting_v1_", "sift_setting_v1_unknown", "sift_setting_v1_dubtitles_p1", "sift_setting_v1_dubtitles_p0", "sift_setting_v1_dubtitles_px")) {
            assertNull(SiftSyncedSettings.parse(key), key)
        }
    }

    @Test
    fun onlyValuesASettingCanHaveAreAccepted() {
        fun accepts(name: String, value: Any?) = SiftSyncedSettings.named(name)!!.accepts(value)
        assertTrue(accepts("dubtitles", false))
        assertFalse(accepts("dubtitles", "false"))
        assertTrue(accepts("subtitles_per_addon", 50))
        assertFalse(accepts("subtitles_per_addon", 51))
        assertTrue(accepts("scene_skip_action", "auto_skip"))
        assertFalse(accepts("scene_skip_action", "delete everything"))
        assertFalse(accepts("scene_skip_action", null))
    }

    // ------------------------------------------------------------------ shared captions

    @Test
    fun aTitleSendsItsCaptionsInAFewBigSteps() {
        val uploads = SiftCaptionUploads()
        val sent = mutableListOf<Pair<Long, Int>>()
        // A two-hour film with 12 captions a minute, asked four times a second.
        for (second in 0..7_200) {
            val at = now + second * 1_000L
            uploads.progress(1, "film", cues = second / 5, durationMs = 7_200_000L, nowMs = at)?.let { sent += (second / 60L) to it.cues }
        }
        assertTrue(sent.size in 3..5, sent.toString())
        assertTrue(sent.first().first in 9..11, sent.toString())
        val last = assertNotNull(uploads.finish(1, 1_440, now + 7_201_000L))
        assertTrue(last.final)
        assertEquals("film", last.key)
        assertEquals(7_200_000L, last.durationMs)
        assertNull(uploads.finish(1, 1_440, now + 7_202_000L))
    }

    @Test
    fun captionsStayWithTheTitleTheyWereMadeFor() {
        val uploads = SiftCaptionUploads()
        assertNull(uploads.progress(1, "episode 1", 40, 1_500_000L, now))
        // The player already names the next episode while the old captions are still there.
        assertNull(uploads.progress(1, "episode 2", 200, 1_600_000L, now + minute))
        val done = assertNotNull(uploads.finish(1, 200, now + minute))
        assertEquals("episode 1", done.key)
        assertEquals(1_500_000L, done.durationMs)
        // The next transcript belongs to the next episode. An unknown title sends nothing.
        assertNull(uploads.progress(2, null, 5, 0L, now + 2 * minute))
        assertNull(uploads.finish(2, 60, now + 3 * minute))
        assertNull(uploads.progress(2, "episode 2", 60, 0L, now + 3 * minute))
        assertEquals("episode 2", uploads.finish(2, 61, now + 4 * minute)?.key)
    }

    @Test
    fun aFailedUploadIsTriedAgainLaterNotAtOnce() {
        val uploads = SiftCaptionUploads()
        uploads.progress(1, "film", 30, 0L, now)
        val first = assertNotNull(uploads.progress(1, "film", 120, 0L, now + 11 * minute))
        uploads.failed(first, now + 11 * minute)
        assertNull(uploads.progress(1, "film", 121, 0L, now + 12 * minute))
        val second = assertNotNull(uploads.progress(1, "film", 130, 0L, now + 22 * minute))
        assertNull(uploads.progress(1, "film", 131, 0L, now + 33 * minute)) // Hardly anything new.
        // An old failure says nothing about the newer upload.
        uploads.failed(first, now + 33 * minute)
        assertNull(uploads.finish(1, second.cues, now + 34 * minute))
        assertNull(uploads.finish(1, 20, now + 34 * minute))
    }
}
