package com.nuvio.app.features.sift

import com.nuvio.sift.core.SiftCountries
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SiftCountriesTest {
    private fun country(name: String, group: String = "", id: String? = null) = SiftCountries.detect(name, group, id)

    @Test
    fun readsTagsInNames() {
        listOf("US: ESPN", "|US| ESPN HD", "[US] ESPN", "USA | ESPN", "ESPN (US)", "ESPN | US FHD", "ESPN US HD", "★ US ★ ESPN", "US ESPN").forEach {
            assertEquals("US", country(it), it)
        }
        assertEquals("GB", country("UK: Sky Sports Main Event"))
        assertEquals("GB", country("GB| BBC One"))
        assertEquals("CA", country("[CAN] TSN 1"))
        assertEquals("FR", country("FR - Canal+"))
        assertEquals("DE", country("DE: Das Erste"))
        assertEquals("NL", country("Netherlands | Ziggo Sport"))
    }

    @Test
    fun readsGroupsAndGuideIds() {
        assertEquals("US", country("ESPN", "US| SPORTS"))
        assertEquals("US", country("ESPN", "USA SPORTS HD"))
        assertEquals("GB", country("Dave", "ENTERTAINMENT UK HD"))
        assertEquals("CA", country("TSN 1", "Canadian Channels"))
        assertEquals("BR", country("Globo SP", "Brasil - Abertos"))
        assertEquals("US", country("ESPN", "Sports", "ESPN.us"))
        assertEquals("US", country("ABC 7", "Locals", "KABC-DT.us_locals1"))
        assertEquals("GB", country("BBC One", "", "BBCOne.uk@HD"))
        // The channel's own tag beats its group.
        assertEquals("CA", country("CA: CTV", "US| ENTERTAINMENT"))
    }

    @Test
    fun neverGuesses() {
        listOf("ESPN", "BBC America", "beIN Sports", "NO SIGNAL", "IN THE NIGHT GARDEN", "AR: MBC 1", "TV 5", "HD: Movie Time",
            "NHL: Bruins at Rangers (BOS)", "NBA: Pacers (IND)", "A&E", "E!").forEach { assertNull(country(it), it) }
        assertNull(country("Movies 1", "VIP MOVIES", "movies1.com"))
        assertNull(country("Show", "Arabic"))
    }

    @Test
    fun filtersAndCounts() {
        val channels = listOf("US: A&E", "US: AMC", "UK: Dave", "Mystery")
        val found = SiftCountries.detectAll(channels, { it }, { it }, { "" }, { null })
        assertEquals(listOf("US" to 2, "GB" to 1, SiftCountries.UNKNOWN to 1), SiftCountries.choices(found, channels.size))
        assertTrue(SiftCountries.matches("", null))
        assertTrue(SiftCountries.matches("US", "US"))
        assertFalse(SiftCountries.matches("US", null))
        assertTrue(SiftCountries.matches(SiftCountries.UNKNOWN, null))
        assertFalse(SiftCountries.matches(SiftCountries.UNKNOWN, "US"))
        assertEquals("United States", SiftCountries.name("US"))
    }
}
