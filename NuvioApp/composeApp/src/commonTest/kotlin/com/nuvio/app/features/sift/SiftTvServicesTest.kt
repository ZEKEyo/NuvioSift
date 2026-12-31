package com.nuvio.app.features.sift

import com.nuvio.sift.core.SiftTvServices
import com.nuvio.sift.core.SiftTvServices.Feed
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SiftTvServicesTest {
    private fun service(id: String) = assertNotNull(SiftTvServices.service(id))
    private fun plan(service: String, plan: String) = service(service).plans.first { it.id == plan }
    private fun names(service: String, plan: String) = SiftTvServices.lineup(service(service), plan(service, plan)).map { it.name }
    private fun feed(name: String, group: String = "US| ALL", favorite: Boolean = false, id: String? = null) = Feed(name, name, group, id, favorite)
    private fun match(vararg feeds: Feed, service: String = "directv", plan: String = "4") =
        SiftTvServices.match(service(service), plan(service, plan), feeds.toList()).matched.associate { it.spot.name to it.key }

    @Test
    fun plansHoldTheirChannels() {
        val small = names("directv", "1")
        val choice = names("directv", "2")
        assertTrue("ESPN" in small && "NFL Network" !in small && "HBO" !in small)
        assertTrue("NFL Network" in choice && choice.containsAll(small))
        assertTrue("HBO" in names("directv", "4"))
        assertTrue("ESPN" in names("youtubetv", "SN") && "Fox News" in names("youtubetv", "SN") && "HGTV" !in names("youtubetv", "SN"))
        // Every YouTube TV plan has the locals, and the main plan has everything the others do.
        for (p in service("youtubetv").plans) {
            assertTrue(names("youtubetv", p.id).containsAll(listOf("ABC", "CBS", "FOX", "NBC")), p.name)
            assertTrue(names("youtubetv", "y").containsAll(names("youtubetv", p.id)), p.name)
        }
        assertTrue("ESPN" in names("sling", "o") && "Fox News" !in names("sling", "o"))
        assertTrue("ESPN" !in names("philo", "p"))
        // No channel twice in any plan, and no plan is empty.
        for (s in SiftTvServices.services) for (p in s.plans) {
            val all = SiftTvServices.lineup(s, p).map { it.name }
            assertEquals(all.distinct(), all)
            assertTrue(all.size > 20, SiftTvServices.title(s, p))
        }
    }

    @Test
    fun numberedServicesGoByNumber() {
        val spots = SiftTvServices.lineup(service("directv"), plan("directv", "2"))
        assertEquals(206, spots.first { it.name == "ESPN" }.number)
        assertEquals("ABC", spots.first().name)
        assertNull(spots.first().number)
        val numbers = spots.mapNotNull { it.number }
        assertEquals(numbers.sorted(), numbers)
        assertEquals(140, SiftTvServices.lineup(service("dish"), plan("dish", "1")).first { it.name == "ESPN" }.number)
        assertTrue(SiftTvServices.lineup(service("philo"), plan("philo", "p")).all { it.number == null })
    }

    @Test
    fun readsPlaylistNames() {
        mapOf(
            "US: ESPN FHD" to "ESPN", "US| ESPN 2 HD" to "ESPN2", "USA NETWORK HD" to "USA Network", "US: USA" to "USA Network", "US: E!" to "E!", "US: A&E" to "A&E",
            "FOX SPORTS 1" to "FS1", "[US] MSNBC HD" to "MS NOW", "HISTORY CHANNEL (US)" to "History", "BBC AMERICA" to "BBC America",
            "Nick Jr. HD" to "Nick Jr.", "NAT GEO WILD" to "Nat Geo Wild", "Paramount Network East" to "Paramount Network", "TLC" to "TLC",
            "The Weather Channel" to "Weather Channel", "HBO East" to "HBO", "Galavisión" to "Galavisión", "Investigation Discovery HD" to "Investigation Discovery",
        ).forEach { (name, channel) -> assertEquals(channel, SiftTvServices.matchName(name), name) }
        listOf("HBO West", "ESPN+ 12", "NBA 04: Lakers at Celtics", "Discovery Science", "ESPN 8 The Ocho", "TNT Sports 1").forEach {
            assertNull(SiftTvServices.matchName(it), it)
        }
    }

    @Test
    fun picksTheRightFeed() {
        val found = match(
            feed("UK: Discovery Channel FHD", "UK| DOCS"), feed("US: Discovery Channel SD"), feed("US: Discovery Channel FHD"),
            feed("US: CNN HD", "US| 24/7"), feed("US: TNT PPV"), feed("CA: HGTV", "CA| ALL"), feed("AMC", "Movies"),
        )
        assertEquals("US: Discovery Channel FHD", found["Discovery Channel"])
        assertEquals("AMC", found["AMC"])
        assertTrue("CNN" !in found && "TNT" !in found && "HGTV" !in found)
    }

    @Test
    fun findsLocalStations() {
        val all = arrayOf(feed("US: FOX 53 Pittsburgh", "US| FOX LOCALS"), feed("US: ABC (WABC) New York HD", "US| LOCALS"), feed("US: NBC HD"),
            feed("US: Fox News HD"), feed("US: CBS Sports Network"), feed("US: NBC Sports Bay Area"))
        val found = match(*all)
        assertEquals("US: FOX 53 Pittsburgh", found["FOX"])
        assertEquals("US: ABC (WABC) New York HD", found["ABC"])
        assertEquals("US: NBC HD", found["NBC"])
        assertEquals("US: Fox News HD", found["Fox News"])
        assertTrue("CBS" !in found)
        // Your favorite station wins over a plainer name.
        assertEquals("US: NBC 6 Miami (WTVJ)", match(feed("US: NBC HD"), feed("US: NBC 6 Miami (WTVJ)", favorite = true))["NBC"])
    }

    @Test
    fun saysWhatIsMissing() {
        val s = service("hulu")
        val result = SiftTvServices.match(s, s.plans.single(), listOf(feed("US: ESPN")))
        assertEquals(1, result.matched.size)
        assertEquals(SiftTvServices.lineup(s, s.plans.single()).size, result.total)
        assertEquals("Hulu + Live TV", SiftTvServices.title(s, s.plans.single()))
    }
}
