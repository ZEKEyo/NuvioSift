package com.nuvio.app.features.sift

import com.nuvio.sift.core.SiftRecent
import com.nuvio.sift.core.SiftRecentAnswer
import com.nuvio.sift.core.SiftRecentHost
import com.nuvio.sift.core.SiftRecentLedger
import com.nuvio.sift.core.SiftRecentSync
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class SiftRecentTest {
    private val minute = 60_000L
    private var now = 1_800_000_000_000L

    /** Like sift-addon/lib/recent.js. */
    private var saved: Map<String, SiftRecent.Item>? = null
    private var version = 0
    private var answerWith: Int? = null

    private inner class Device(private val old: List<Triple<String, String, String>> = emptyList()) : SiftRecentHost {
        var ledger = SiftRecentLedger()
        val calls = mutableListOf<String>()
        val sync = SiftRecentSync(this)
        override fun nowMs() = now
        override fun update(change: (SiftRecentLedger) -> SiftRecentLedger) = change(ledger).also { ledger = it }
        override fun history() = 1 to old
        override suspend fun call(account: String, tag: String, send: Map<String, SiftRecent.Item>?): SiftRecentAnswer {
            calls += if (send == null) "look" else "save"
            answerWith?.let { return SiftRecentAnswer(it) }
            if (send != null) {
                val merged = SiftRecent.trim(SiftRecent.merge(saved.orEmpty(), send), now)
                if (merged != saved) version++
                saved = merged
            }
            val items = saved ?: return SiftRecentAnswer(404)
            return if (send == null && tag == "v$version") SiftRecentAnswer(304) else SiftRecentAnswer(200, "v$version", items)
        }
        fun search(text: String) = update { it.with(SiftRecent.SEARCH, 1, text.lowercase(), text, now) }
        val searches get() = ledger.newest(SiftRecent.SEARCH, 1)
    }

    @Test
    fun `a search on the phone is in the PC's list, and a removal too`() = runBlocking {
        val phone = Device()
        val pc = Device()
        phone.search("Dune")
        phone.sync.round("a")
        pc.sync.round("a")
        assertEquals(listOf("Dune"), pc.searches)

        now += 10 * minute
        pc.update { it.with(SiftRecent.SEARCH, 1, "dune", null, now) }
        pc.search("Alien")
        assertEquals(0, pc.sync.round("a"))
        phone.sync.round("a")
        assertEquals(listOf("Alien"), phone.searches)
        assertTrue(phone.ledger.removed(SiftRecent.SEARCH, 1, "dune"))
        assertFalse(phone.ledger.unsaved)
    }

    @Test
    fun `saves are gathered and looking is not repeated`() = runBlocking {
        val phone = Device()
        phone.search("a1")
        phone.sync.round("a")
        now += minute
        phone.search("a2")
        val wait = phone.sync.round("a")
        assertEquals(4 * minute, wait)
        assertEquals(listOf("save", "look"), phone.calls)
        now += wait
        assertEquals(0, phone.sync.round("a"))
        assertEquals(listOf("save", "look", "save"), phone.calls)
        phone.sync.round("a")
        assertEquals(3, phone.calls.size)
        // The same choice again is no change.
        assertFalse(phone.search("a2").unsaved)
    }

    @Test
    fun `history from before counts as the oldest and never moves to another account`() = runBlocking {
        val phone = Device(listOf(Triple(SiftRecent.SEARCH, "old", "Old"), Triple(SiftRecent.SEARCH, "newer", "Newer")))
        phone.search("Now")
        phone.sync.round("a")
        assertEquals(listOf("Now", "Newer", "Old"), phone.searches)
        saved = null
        now += 10 * minute
        phone.sync.round("b")
        assertTrue(phone.searches.isEmpty())
        assertNull(saved)
    }

    @Test
    fun `a website without this yet is left alone`() = runBlocking {
        answerWith = 404
        val phone = Device()
        phone.search("Dune")
        phone.sync.round("a")
        now += 30 * minute
        phone.sync.round("a")
        assertEquals(listOf("save"), phone.calls)
        assertTrue(phone.ledger.unsaved)
        answerWith = null
        now += 31 * minute
        phone.sync.round("a")
        assertEquals("Dune", saved!!.getValue("search:1:dune").value)
    }

    @Test
    fun `limits keep the newest`() {
        var list = SiftRecentLedger()
        repeat(40) { list = list.with(SiftRecent.SEARCH, 1, "q$it", "q$it", now + it) }
        assertEquals(12, list.newest(SiftRecent.SEARCH, 1).size)
        assertEquals("q39", list.newest(SiftRecent.SEARCH, 1).first())
        list = list.with(SiftRecent.LINK, 1, "movie|tt1", "x", now)
        assertNull(SiftRecent.trim(list.items, now + 8 * 24 * 60 * minute)["link:1:movie|tt1"])
    }

    @Test
    fun `shows and links have the same name everywhere`() {
        assertEquals("tt12", SiftRecent.showKey("tmdb:9", "tt12:1:2"))
        assertEquals("kitsu:5", SiftRecent.showKey(null, "kitsu:5:3"))
        assertEquals("addon:show", SiftRecent.showKey("addon:show", "addon:show:1"))
        assertEquals("series|tt1:1:2", SiftRecent.linkName("Series", "tt1:1:2", "tt1", 1, 2))
        assertNull(SiftRecent.linkName("series", "odd", "odd", 1, 2))
        for (here in listOf("http://127.0.0.1:11470/x", "http://192.168.1.5/x", "http://10.0.0.2/x", "http://nas/x", "http://tv.local/x", "http://100.100.1.1/x", "magnet:?x", "", "http://[::1]/x")) {
            assertFalse(SiftRecent.travels(here), here)
        }
        for (far in listOf("https://cdn.example/x", "http://user:pw@8.8.8.8:80/x", "http://172.40.0.1/x")) assertTrue(SiftRecent.travels(far), far)
    }
}
