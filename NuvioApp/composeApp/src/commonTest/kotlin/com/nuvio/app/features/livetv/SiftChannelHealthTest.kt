package com.nuvio.app.features.livetv

import com.nuvio.sift.core.SiftChannelAnswer
import com.nuvio.sift.core.SiftChannelAnswer.DEAD
import com.nuvio.sift.core.SiftChannelAnswer.PLAYS
import com.nuvio.sift.core.SiftChannelAnswer.UNSURE
import com.nuvio.sift.core.SiftChannelCheck
import com.nuvio.sift.core.SiftChannelCheckProgress
import com.nuvio.sift.core.SiftChannelHealth
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SiftChannelHealthTest {
    private suspend fun check(channels: List<String>, good: String? = null, answer: (String) -> SiftChannelAnswer): Pair<Map<String, Boolean>, SiftChannelCheckProgress> {
        val found = mutableMapOf<String, Boolean>()
        var last = SiftChannelCheckProgress()
        SiftChannelCheck.run(channels, good, { answer(it) }, { channel, plays -> found[channel] = plays }, { last = it })
        return found to last
    }

    @Test fun `dead channels are found between ones that play`() = runTest {
        val (found, end) = check(listOf("a", "b", "c", "d")) { if (it == "b" || it == "d") DEAD else if (it == "c") UNSURE else PLAYS }
        assertEquals(mapOf("a" to true, "b" to false, "d" to false), found)
        assertEquals(SiftChannelCheckProgress(done = 4, total = 4, dead = 2), end)
    }

    @Test fun `a provider that is down hides nothing`() = runTest {
        var asked = 0
        val (found, end) = check(List(300) { "c$it" }) { asked++; DEAD }
        assertTrue(found.isEmpty())
        assertTrue(end.noAnswer)
        assertTrue(asked < 30, "stops early, asked $asked")
    }

    @Test fun `a provider that goes down halfway keeps what was found before`() = runTest {
        var asked = 0
        val (found, end) = check(List(100) { "c$it" }) { if (++asked <= 10) PLAYS else DEAD }
        assertEquals(10, found.size)
        assertTrue(found.values.all { it })
        assertTrue(end.noAnswer)
    }

    @Test fun `a long run of dead channels counts while one that plays still answers`() = runTest {
        val (found, end) = check(List(40) { "c$it" }, good = "good") { if (it == "good") PLAYS else DEAD }
        assertEquals(40, found.size)
        assertTrue(found.values.none { it })
        assertEquals(40, end.dead)
        assertFalse(end.noAnswer)
    }

    @Test fun `results are kept for three days`() {
        val id = SiftChannelHealth.idOf("key", "http://x/1")
        val health = SiftChannelHealth().with(id, false, 1_000).copy(hide = true)
        assertEquals(health, SiftChannelHealth.decode(health.encode()))
        assertTrue(health.dead(id, 1_000 + SiftChannelHealth.KEEP_MS - 1))
        assertFalse(health.dead(id, 1_000 + SiftChannelHealth.KEEP_MS))
        assertFalse(health.with(id, true, 2_000).dead(id, 3_000))
        assertEquals(SiftChannelHealth(), SiftChannelHealth.decode(null))
        assertEquals(SiftChannelHealth(), SiftChannelHealth.decode("junk\nmore junk here x"))
    }

    @Test fun `first bytes tell a stream from an error page`() {
        fun read(status: Int, text: String) = text.encodeToByteArray().let { SiftChannelCheck.read(status, it, it.size) }
        assertEquals(PLAYS, read(200, "G@video"))
        assertEquals(PLAYS, read(206, "#EXTM3U\n"))
        assertEquals(DEAD, read(200, ""))
        assertEquals(DEAD, read(200, "<!DOCTYPE html>"))
        assertEquals(DEAD, read(404, "x"))
        assertEquals(UNSURE, read(429, "x"))
        assertEquals(UNSURE, read(458, "x"))
    }

    @Test fun `links inside a list are followed`() {
        val from = "https://tv.example:8080/live/a/list.m3u8?t=a/b"
        assertEquals("https://tv.example:8080/live/a/low.m3u8", SiftChannelCheck.nextLink("#EXTM3U\n#EXT-X-STREAM-INF:B=1\nlow.m3u8\n#EXT-X-STREAM-INF:B=2\nhigh.m3u8", from))
        assertEquals("https://tv.example:8080/x/2.ts", SiftChannelCheck.nextLink("#EXTM3U\n#EXTINF:4\n/x/1.ts\n#EXTINF:4\n/x/2.ts\n", from))
        assertEquals("https://cdn.example/2.ts", SiftChannelCheck.nextLink("#EXTM3U\n//cdn.example/2.ts", from))
        assertEquals("http://tv.example/1.ts", SiftChannelCheck.nextLink("#EXTM3U\n1.ts", "http://tv.example?x=1"))
        assertNull(SiftChannelCheck.nextLink("#EXTM3U\n#EXT-X-ENDLIST", from))
    }
}
