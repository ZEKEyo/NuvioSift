package com.nuvio.app.features.sift

import com.nuvio.sift.core.SiftSceneHub
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SiftSceneHubTest {
    @Test
    fun failuresAreRetriedWithoutDiscardingTheLastGoodList() {
        val hub = SiftSceneHub<String>()
        val first = assertNotNull(hub.select("film", 0))
        assertNull(hub.select("film", 1))
        assertFalse(hub.finish(first, null, 1))
        assertNull(hub.select("film", 15_000))
        val retry = assertNotNull(hub.select("film", 15_001))
        assertTrue(hub.finish(retry, listOf("scene"), 15_002))
        assertNull(hub.select("film", 315_001))
        val refresh = assertNotNull(hub.select("film", 315_002))
        assertFalse(hub.finish(refresh, null, 315_003))
        assertEquals(listOf("scene"), hub.segments)
        val next = assertNotNull(hub.select("film", 330_003))
        assertTrue(hub.finish(next, emptyList(), 330_004))
        assertTrue(hub.segments.isEmpty())
    }

    @Test
    fun switchingEpisodesOrDisablingTheHubInvalidatesLateResponses() {
        val hub = SiftSceneHub<String>()
        val first = assertNotNull(hub.select("one", 0))
        val second = assertNotNull(hub.select("two", 1))
        assertFalse(hub.finish(first, listOf("wrong"), 2))
        assertTrue(hub.finish(second, listOf("right"), 3))
        assertNull(hub.select(null, 4))
        assertTrue(hub.segments.isEmpty())
        val reload = assertNotNull(hub.select("two", 5))
        assertEquals(listOf("right"), hub.segments)
        hub.clear()
        assertFalse(hub.finish(reload, listOf("late"), 6))
        assertTrue(hub.segments.isEmpty())
    }
}
