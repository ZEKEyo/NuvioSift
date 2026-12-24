package com.nuvio.app.features.home

import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.LocalPlatformPrefetchScheduler
import androidx.compose.ui.platform.PlatformPrefetchRequest
import androidx.compose.ui.platform.PlatformPrefetchRequestScope
import androidx.compose.ui.platform.PlatformPrefetchScheduler
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.LocalListCacheWindow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

private const val PrefetchBudgetNanos = 4_000_000L
private const val MaxDeferredFrames = 24
private const val PatientFrames = 8
private const val MaxBudgetDoublings = 4

/**
 * Compose skips a step whose average cost is over the budget, and the average only updates when the step runs.
 * One slow first row could therefore be skipped until it was dropped, so a waiting row gets more time (up to 64 ms).
 */
private fun prefetchBudgetNanos(deferrals: Int): Long =
    PrefetchBudgetNanos shl (deferrals - PatientFrames + 1).coerceIn(0, MaxBudgetDoublings)

private val HomeCacheWindow = LazyLayoutCacheWindow(ahead = 360.dp, behind = 100.dp, isNonScrollCachingEnabled = true)

@OptIn(InternalComposeUiApi::class)
@Composable
internal actual fun ProvideHomePrefetch(content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val scheduler = remember(scope) { RowPrefetchScheduler(scope) }
    CompositionLocalProvider(
        LocalPlatformPrefetchScheduler provides scheduler,
        LocalListCacheWindow provides HomeCacheWindow,
        content = content,
    )
}

@OptIn(InternalComposeUiApi::class)
private class RowPrefetchScheduler(private val scope: CoroutineScope) : PlatformPrefetchScheduler, PlatformPrefetchRequestScope {
    private val pending = ArrayDeque<PlatformPrefetchRequest>()
    private var running = false
    private var deadline = 0L

    override fun availableTimeNanos() = (deadline - System.nanoTime()).coerceAtLeast(0L)

    override fun scheduleHighPriorityPrefetch(request: PlatformPrefetchRequest) {
        pending.addFirst(request)
        schedule()
    }

    override fun scheduleLowPriorityPrefetch(request: PlatformPrefetchRequest) {
        pending.addLast(request)
        schedule()
    }

    private fun schedule() {
        if (running) return
        running = true
        scope.launch {
            var deferred: PlatformPrefetchRequest? = null
            var deferrals = 0
            while (pending.isNotEmpty()) {
                withFrameNanos { }
                yield()
                val waited = if (pending.firstOrNull() === deferred) deferrals else 0
                deadline = System.nanoTime() + prefetchBudgetNanos(waited)
                while (pending.isNotEmpty() && availableTimeNanos() > 0) {
                    val request = pending.removeFirst()
                    if (with(request) { this@RowPrefetchScheduler.execute() }) {
                        deferrals = if (request === deferred) deferrals + 1 else 1
                        deferred = request
                        if (deferrals < MaxDeferredFrames) pending.addFirst(request)
                        break
                    }
                    // The extra time is only for the row that waited.
                    if (waited >= PatientFrames) break
                }
            }
            running = false
        }
    }
}
