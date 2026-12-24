package com.nuvio.app.features.home

import com.nuvio.app.core.time.parseZonedIsoDateTimeToEpochMs
import com.nuvio.app.features.watchprogress.CachedNextUpItem
import com.nuvio.app.features.watchprogress.parseReleaseDateToEpochMs

internal class CachedNextUpRelease(val item: CachedNextUpItem) {
    // Only an explicit offset is independent of the device timezone. Resolve local dates again
    // when Home rebuilds its projection, including after a timezone change.
    private val absoluteEpochMs = item.released?.let(::parseZonedIsoDateTimeToEpochMs)

    fun epochMs(): Long? = absoluteEpochMs ?: parseReleaseDateToEpochMs(item.released)
}
