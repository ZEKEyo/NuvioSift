package com.nuvio.sift.core

/**
 * Call under the scene player's lock. Keep the last good list while refreshing, and ignore
 * responses for a previous episode or for a lookup the viewer switched off.
 */
class SiftSceneHub<T> {
    class Request internal constructor(val key: String)

    private val recent = linkedMapOf<String, List<T>>()
    private var selected: String? = null
    private var pending: Request? = null
    private var nextCheck = 0L
    private var retryDelay = FIRST_RETRY_MS

    val segments: List<T> get() = selected?.let { recent[it] }.orEmpty()

    fun select(key: String?, nowMs: Long): Request? {
        if (key != selected) {
            selected = key
            pending = null
            nextCheck = 0L
            retryDelay = FIRST_RETRY_MS
        }
        if (key == null || pending != null || nowMs < nextCheck) return null
        return Request(key).also { pending = it }
    }

    /** A null result means the request failed. An empty list is a valid answer. */
    fun finish(request: Request, result: List<T>?, nowMs: Long): Boolean {
        if (request !== pending) return false
        pending = null
        if (result == null) {
            nextCheck = nowMs + retryDelay
            retryDelay = (retryDelay * 2).coerceAtMost(REFRESH_MS)
            return false
        }
        nextCheck = nowMs + REFRESH_MS
        retryDelay = FIRST_RETRY_MS
        recent.remove(request.key)
        recent[request.key] = result
        if (recent.size > 60) recent.remove(recent.keys.first())
        return true
    }

    fun clear() {
        select(null, 0L)
        recent.clear()
    }

    companion object {
        const val FIRST_RETRY_MS = 15_000L
        const val REFRESH_MS = 5 * 60_000L
    }
}
