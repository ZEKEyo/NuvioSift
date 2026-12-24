package com.nuvio.app.features.livetv.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * How many player screens are open right now (Live TV channels, catch-up, movies and episodes
 * all use the same player). Heavy background work, like finding channels for Sports games,
 * waits while one is open so the video stays smooth.
 */
object VideoPlaying {
    private val liveTuneUntil = MutableStateFlow<TimeMark?>(null)

    /** Covers provider lookup and player setup, even before the player screen is mounted. */
    internal fun protectLiveTune() {
        liveTuneUntil.value = TimeSource.Monotonic.markNow() + 1_500.milliseconds
    }

    /** A single bounded wait at a safe boundary between optional update stages. */
    internal suspend fun awaitLiveTune() {
        val remainingMs = liveTuneUntil.value?.elapsedNow()?.inWholeMilliseconds ?: return
        if (remainingMs < 0) delay(-remainingMs)
    }

    private val _open = MutableStateFlow(0)
    val open: StateFlow<Int> = _open.asStateFlow()

    private val _movieOpen = MutableStateFlow(false)
    val movieOpen: StateFlow<Boolean> = _movieOpen.asStateFlow()

    fun opened() = _open.update { it + 1 }
    fun closed() = _open.update { (it - 1).coerceAtLeast(0) }

    /** A movie or episode (not a Live TV channel or recording) is open in the player (set from the app's navigation). */
    fun setMovieOpen(open: Boolean) { _movieOpen.value = open }

    /** Waits until no movie or episode is open. */
    suspend fun awaitNoMovie() { _movieOpen.first { !it } }
}
