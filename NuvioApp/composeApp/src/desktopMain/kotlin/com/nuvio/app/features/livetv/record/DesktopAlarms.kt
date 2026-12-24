package com.nuvio.app.features.livetv.record

import com.nuvio.app.features.livetv.LiveTvAlarms
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Scheduled recordings and reminders while the app is open. The clock is looked at every few seconds
 * rather than slept towards: a PC that was asleep in between would otherwise be late by that long.
 */
internal class DesktopAlarms(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val now: () -> Long = System::currentTimeMillis,
    private val stepMs: Long = 10_000L,
    private val fire: (String) -> Unit = LiveTvAlarms::fire,
) {
    private val lock = Any()
    private val due = HashMap<String, Long>()
    private var ticker: Job? = null

    fun schedule(id: String, atMs: Long) {
        synchronized(lock) {
            due[id] = atMs
            // Started again so an earlier alarm isn't kept waiting by a later one.
            ticker?.cancel()
            ticker = scope.launch { run() }
        }
    }

    fun cancel(id: String) {
        synchronized(lock) { due.remove(id) }
    }

    fun retain(scope: LocalAlarmScope, desired: Set<String>) {
        synchronized(lock) { due.keys.removeAll { belongsTo(it, scope) && it !in desired } }
    }

    internal fun pending(): Map<String, Long> = synchronized(lock) { HashMap(due) }

    private suspend fun run() {
        while (true) {
            val at = now()
            val (ready, next) = synchronized(lock) {
                val ready = due.filterValues { it <= at }.keys.toList()
                due.keys.removeAll(ready.toSet())
                ready to due.values.minOrNull()
            }
            ready.forEach { id -> runCatching { fire(id) } }
            if (next == null) {
                // Nothing left; the next schedule() starts this again.
                if (synchronized(lock) { due.isEmpty() }) return
                continue
            }
            delay((next - now()).coerceIn(50L, stepMs))
        }
    }

    private fun belongsTo(id: String, scope: LocalAlarmScope): Boolean = when (scope) {
        LocalAlarmScope.RECORDING -> !id.startsWith(LiveTvAlarms.REMINDER) &&
            !id.startsWith(LiveTvAlarms.SPORTS) && !id.startsWith(LiveTvAlarms.LIVE)
        LocalAlarmScope.PROGRAMME_REMINDER -> id.startsWith(LiveTvAlarms.REMINDER)
        LocalAlarmScope.SPORTS_REMINDER -> id.startsWith(LiveTvAlarms.SPORTS)
        LocalAlarmScope.TEAM_KICKOFF -> id.startsWith(LiveTvAlarms.LIVE)
    }
}
