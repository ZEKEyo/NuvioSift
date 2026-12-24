package com.nuvio.app.features.livetv.sports

import com.nuvio.app.features.livetv.data.LiveTvDirs
import com.nuvio.app.features.livetv.data.LiveTvFiles
import com.nuvio.app.features.livetv.model.LiveChannel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The channel a game last played on, per profile (as on the TV): coming back to the same game
 * (from a card, the game page's Watch or the player) tries that channel first, as long as it's
 * still one of the game's channels and still allowed. Kept on this phone only, the last 64 games.
 */
internal object SportsGameChannels {
    private const val LIMIT = 64
    private val lock = Mutex()
    private val loaded = HashMap<Int, LinkedHashMap<String, String>>()

    private fun fileName(profile: Int) = "game_channels_$profile.txt"

    private suspend fun games(profile: Int): LinkedHashMap<String, String> = loaded.getOrPut(profile) {
        val text = withContext(Dispatchers.IO) { runCatching { LiveTvFiles.readSmall(LiveTvDirs.SPORTS, fileName(profile)) }.getOrNull() }
        LinkedHashMap<String, String>().also { map ->
            text?.lineSequence()?.forEach { line ->
                val tab = line.indexOf('\t')
                if (tab > 0 && tab < line.length - 1) map[line.substring(0, tab)] = line.substring(tab + 1)
            }
        }
    }

    /** Like [last], without waiting: only what's already been read (null before the first read). */
    fun lastLoaded(profile: Int, eventId: String): String? = if (lock.tryLock()) {
        try { loaded[profile]?.get(eventId) } finally { lock.unlock() }
    } else null

    /** The channel key [eventId] last played on for [profile], if any. */
    suspend fun last(profile: Int, eventId: String): String? = lock.withLock { games(profile)[eventId] }

    /** [channelKey] is playing [eventId] for [profile]: remember it (the newest 64 games are kept). */
    suspend fun remember(profile: Int, eventId: String, channelKey: String) {
        val text = lock.withLock {
            val map = games(profile)
            if (map[eventId] == channelKey) return
            map.remove(eventId)
            map[eventId] = channelKey
            while (map.size > LIMIT) map.remove(map.keys.first())
            map.entries.joinToString("\n") { "${it.key}\t${it.value}" }
        }
        withContext(Dispatchers.IO) { runCatching { LiveTvFiles.writeSmall(LiveTvDirs.SPORTS, fileName(profile), text) } }
    }

    /** [channels] with the one [eventId] last played on moved to the front (order otherwise kept). */
    suspend fun first(profile: Int, eventId: String, channels: List<LiveChannel>): List<LiveChannel> {
        val saved = last(profile, eventId) ?: return channels
        val hit = channels.firstOrNull { it.key == saved } ?: return channels
        return listOf(hit) + channels.filter { it !== hit }
    }
}
