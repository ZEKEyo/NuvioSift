package com.nuvio.app.features.livetv

import com.nuvio.app.features.livetv.model.ChannelGroup
import com.nuvio.app.features.livetv.model.LiveChannel
import com.nuvio.app.features.livetv.ui.LiveGroupSection
import com.nuvio.app.features.livetv.ui.LiveTvListState
import com.nuvio.app.features.livetv.ui.onlyCountry
import com.nuvio.app.features.livetv.ui.pinnedTitleShift
import com.nuvio.sift.core.SiftCountries
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LiveTvCountryFilterTest {
    private fun channel(name: String, number: Int, key: String = name) =
        LiveChannel(key, "pl", "Playlist", name, null, null, null, "g", "g", number, "http://h/$name.ts")

    private fun section(id: String, vararg channels: LiveChannel) =
        LiveGroupSection(ChannelGroup(id, id, channels.size), channels.toList())

    private val us = channel("US: ESPN", 1)
    private val uk = channel("UK: Dave", 2)
    private val plain = channel("Mystery", 3)
    private val countries = SiftCountries.detectAll(listOf(us, uk, plain), { it.key }, { it.name }, { it.group }, { it.tvgId })
    private val state = LiveTvListState(
        sections = listOf(section("mixed", us, uk, plain), section("british", uk), section("empty")),
        visible = listOf(us, uk, plain),
        favorites = listOf(uk),
    )

    @Test
    fun keepsOnlyThePickedCountry() {
        val shown = state.onlyCountry("US", countries)
        assertEquals(listOf(us), shown.visible)
        // A group with nothing left goes; one that was empty to begin with (locked) stays.
        assertEquals(listOf("mixed", "empty"), shown.sections.map { it.group.id })
        assertEquals(1, shown.sections.first().group.count)
        assertEquals(listOf(uk), shown.favorites)
        assertEquals(listOf(plain), state.onlyCountry(SiftCountries.UNKNOWN, countries).visible)
    }

    @Test
    fun copiedChannelsFollowTheirOriginal() {
        val copy = channel("ESPN", 206, key = us.key + "\ncopy:custom:tvservice-directv")
        val shown = LiveTvListState(sections = listOf(section("custom:tvservice-directv", copy))).onlyCountry("US", countries)
        assertEquals(listOf(copy), shown.sections.single().channels)
    }

    @Test
    fun renumbersWhenNumbersFollowTheOrder() {
        assertEquals(listOf(1), state.onlyCountry("GB", countries, renumber = true).sections.first().channels.map { it.number })
    }

    @Test
    fun titleFollowsTheEdgeOfTheGuide() {
        // Block from 100 to 500, title keeps at least 64.
        assertEquals(0, pinnedTitleShift(scroll = 0, x = 100, width = 400, minVisible = 64))
        assertEquals(0, pinnedTitleShift(scroll = 100, x = 100, width = 400, minVisible = 64))
        assertEquals(150, pinnedTitleShift(scroll = 250, x = 100, width = 400, minVisible = 64))
        assertEquals(336, pinnedTitleShift(scroll = 490, x = 100, width = 400, minVisible = 64))
        assertEquals(0, pinnedTitleShift(scroll = 490, x = 100, width = 40, minVisible = 64))
        // It never moves against the scroll, so nothing jumps.
        val shifts = (0..600).map { pinnedTitleShift(it, 100, 400, 64) }
        assertTrue(shifts.zipWithNext().all { (a, b) -> b - a in 0..1 })
    }
}
