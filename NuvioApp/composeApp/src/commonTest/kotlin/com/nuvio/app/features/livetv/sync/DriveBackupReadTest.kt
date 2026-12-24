/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv.sync

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DriveBackupReadTest {
    @Test fun onlyConfirmedAbsenceAllowsCreation() = runTest {
        assertNull(DriveBackupRead.fileId("""{"files":[]}"""))
        assertNull(DriveBackupRead.read(null) { error("unexpected download") })
        for (invalid in listOf("{", "{}", """{"files":[{}]}""", """{"files":[{"id":42}]}""")) {
            assertTrue(runCatching { DriveBackupRead.fileId(invalid) }.isFailure)
        }
        val id = DriveBackupRead.fileId("""{"files":[{"id":"existing"}]}""")
        assertEquals("existing", id)
        assertNotNull(DriveBackupRead.read(id) { """{"format":1,"data":{}}""" })
        Unit
    }

    @Test fun failedReadStopsBackupInsteadOfUsingAnEmptyRemote() = runTest {
        var writes = 0
        for (invalid in listOf(null, "{", "{}", """{"data":[]}""")) {
            val result = runCatching {
                DriveBackupRead.read("existing") { invalid ?: error("HTTP 503") }
                writes++
            }
            assertTrue(result.isFailure)
        }
        assertEquals(0, writes)
    }
}
