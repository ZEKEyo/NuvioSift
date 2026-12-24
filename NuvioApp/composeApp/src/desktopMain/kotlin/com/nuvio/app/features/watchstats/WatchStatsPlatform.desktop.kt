package com.nuvio.app.features.watchstats

import com.nuvio.app.core.storage.DesktopStorage
import java.time.Instant
import java.time.ZoneId

internal actual object WatchStatsStorage : WatchStatsStore {
    private val store = DesktopStorage.store("nuvio_watch_stats")

    actual override fun keys(): Set<String> = store.keys()
    actual override fun load(key: String): String? = store.getString(key)
    actual override fun save(key: String, value: String) = store.putString(key, value)
    actual override fun remove(key: String) = store.remove(key)
}

internal actual fun watchStatsLocalDay(epochMs: Long): WatchStatsDay {
    val zone = ZoneId.systemDefault()
    val day = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()
    return WatchStatsDay(
        day.toString(),
        day.dayOfWeek.value,
        day.atStartOfDay(zone).toInstant().toEpochMilli(),
        day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
    )
}
