/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.settings.sharing

import kotlinx.serialization.json.*
import kotlin.test.*

class AccountSwitchesTest {
    private val option = SharingCatalog.byId.getValue("live/adaptive_live_buffer")
    private val old = setting(LOGINS_KEY, "old-playlists")
    private val new = setting(LOGINS_KEY, "new-playlists")

    private fun setting(key: String, value: Any) = JsonObject(mapOf(key to SharingValue.encode(value)))
    private fun wire(rules: SharingRules) = AccountSwitches.read(AccountSwitches.encode(rules))
    private fun install(rules: SharingRules) = SharingPolicy.install(rules.encode()) { true }
    private fun enabled(rules: SharingRules, candidate: JsonObject, local: JsonObject, remote: JsonObject) =
        AccountSwitches.enabledValues(rules, candidate, local, remote) { if (it == LOGINS_KEY) "LOGINS" else "BEHAVIOR" }

    @AfterTest fun reset() {
        SharingPolicy.legacyChoice = { null }
        install(SharingRules())
    }

    @Test fun offSwitchTravelsAloneAndOnSendsCurrentFalseValueEvenIfPeerMissedOff() {
        val on = AccountSwitches.choose(SharingRules(), option, 1, true)
        val first = AccountSwitches.acknowledge(on, wire(on))
        val off = AccountSwitches.choose(first, option, 1, false)
        val peer = AccountSwitches.receive(first, wire(off))
        val yes = setting(option.key, true)
        val no = setting(option.key, false)
        install(peer)
        assertFalse(peer.canSync(option, 1))
        assertEquals(yes, SharingTransfer.live(no, yes))
        assertTrue(SharingTransfer.live(no, strip = true).isEmpty())
        val back = AccountSwitches.choose(off, option, 1, true)
        val receive = AccountSwitches.receive(first, wire(back))
        install(receive)
        assertEquals(no, SharingTransfer.live(no, strip = true))
        assertEquals(no, enabled(back, yes, no, yes))
        assertEquals(no, enabled(receive, yes, yes, no))
        assertEquals(no, SharingTransfer.live(no, yes))
    }

    @Test fun seekSwitchUsesTheSamePortableValueOnBothPlatforms() {
        val field = SharingCatalog.fields.first { it.owner.endsWith(":seek_thumbnails") && it.key == "enabled" }
        val send = AccountSwitches.choose(SharingRules(), field, 1, true)
        val receive = AccountSwitches.receive(SharingRules(), wire(send))
        install(receive)
        assertTrue(receive.canSync(field, 1))
        val current = setting("seek_thumbs_enabled", false)
        val stale = JsonObject(current + (SharingTransfer.wire(field, 1) to
            SharingTransfer.entry(field, 1, SharingValue.encode(true))))
        assertEquals(current, SharingTransfer.live(stale, strip = true))
        assertTrue(AccountSwitches.encode(send).contains("shared:seek_thumbnails/enabled"))
    }

    @Test fun inFlightAcknowledgementCannotClearANewerSwitchChange() {
        val oldSwitch = AccountSwitches.choosePart(SharingRules(), "LOGINS", true)
        val off = AccountSwitches.choosePart(oldSwitch, "LOGINS", false)
        val latest = AccountSwitches.choosePart(off, "LOGINS", true)
        val pending = AccountSwitches.acknowledge(latest, wire(oldSwitch))
        assertEquals(new, enabled(pending, old, new, old))
    }

    @Test fun togglesSurviveRestartAndConcurrentEditsAreIndependent() {
        val sender = AccountSwitches.choosePart(SharingRules(), "LOOK", false)
        val local = AccountSwitches.choosePart(SharingRules(), "LOGINS", true)
        val pending = AccountSwitches.receive(SharingRules.decode(local.encode()), wire(sender))
        assertEquals(true, AccountSwitches.part(pending, "LOGINS"))
        assertEquals(false, AccountSwitches.part(pending, "LOOK"))
        assertEquals(new, enabled(AccountSwitches.acknowledge(pending, wire(sender)), old, new, old))
        val latest = AccountSwitches.choosePart(pending, "LOGINS", false)
        assertEquals(latest, AccountSwitches.receive(latest, wire(local)))
        assertEquals(null, AccountSwitches.part(SharingRules(), "LOGINS"))
    }

    private companion object {
        const val LOGINS_KEY = "playlists"
    }
}
