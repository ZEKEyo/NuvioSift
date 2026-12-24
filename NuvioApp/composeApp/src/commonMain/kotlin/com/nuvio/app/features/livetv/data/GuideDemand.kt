/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.app.features.livetv.data

/** Set once before any repository starts. A small heap can be the limit even on a larger tablet. */
internal object GuideDemand {
    var compact: Boolean = false
        private set

    fun constrained(lowRam: Boolean, physicalBytes: Long, heapBytes: Long): Boolean =
        lowRam || physicalBytes in 1..(3072L shl 20) || heapBytes in 1..(256L shl 20)

    fun configure(lowRam: Boolean, physicalBytes: Long, heapBytes: Long) {
        compact = constrained(lowRam, physicalBytes, heapBytes)
    }
}
