package com.nuvio.sift.core

/**
 * Which Live TV channels don't play, so the guide can leave them out. Nothing is checked by itself: a
 * playlist can have tens of thousands of channels and many providers allow one connection, so somebody
 * asks for a check of the list on screen, and it goes through it one channel at a time.
 *
 * Kept on the device only: what plays depends on its network. Only a number made from each channel is
 * stored, never its name or link.
 */
data class SiftChannelHealth(
    val seen: Map<Long, Seen> = emptyMap(),
    /** The guide's "Hide channels that don't play". */
    val hide: Boolean = false,
) {
    data class Seen(val plays: Boolean, val at: Long)

    /** A channel that is dead today may be back tomorrow, so a result only counts for a while. */
    private fun fresh(id: Long, nowMs: Long): Seen? = seen[id]?.takeIf { nowMs - it.at in 0 until KEEP_MS }

    fun dead(id: Long, nowMs: Long): Boolean = fresh(id, nowMs)?.plays == false
    fun plays(id: Long, nowMs: Long): Boolean = fresh(id, nowMs)?.plays == true
    fun known(id: Long, nowMs: Long): Boolean = fresh(id, nowMs) != null

    fun with(id: Long, plays: Boolean, nowMs: Long): SiftChannelHealth {
        val all = seen + (id to Seen(plays, nowMs))
        return copy(seen = if (all.size <= MAX) all else all.entries.sortedByDescending { it.value.at }.take(MAX * 9 / 10).associate { it.toPair() })
    }

    fun encode(): String = buildString {
        append(if (hide) "1" else "0")
        seen.forEach { (id, s) -> append('\n').append(id).append(' ').append(if (s.plays) '1' else '0').append(' ').append(s.at) }
    }

    companion object {
        const val KEEP_MS = 3 * 24 * 60 * 60_000L
        private const val MAX = 20_000

        /** The most channels one check goes through. */
        const val MAX_CHECK = 300

        fun decode(text: String?): SiftChannelHealth {
            val lines = text.orEmpty().lines()
            return SiftChannelHealth(
                hide = lines.first() == "1",
                seen = lines.drop(1).mapNotNull { line ->
                    val (id, plays, at) = line.split(' ').takeIf { it.size == 3 } ?: return@mapNotNull null
                    (id.toLongOrNull() ?: return@mapNotNull null) to Seen(plays == "1", at.toLongOrNull() ?: return@mapNotNull null)
                }.toMap(),
            )
        }

        fun idOf(key: String, url: String): Long = "$key\n$url".fold(-3750763034362895579L) { hash, c -> (hash xor c.code.toLong()) * 1099511628211L }
    }
}

enum class SiftChannelAnswer { PLAYS, DEAD, UNSURE }

/** What a check is doing, for the guide to show. */
data class SiftChannelCheckProgress(
    val done: Int = 0,
    val total: Int = 0,
    val dead: Int = 0,
    val running: Boolean = false,
    /** It ended early because nothing answered at all: the provider or this network is the problem, not the channels. */
    val noAnswer: Boolean = false,
)

object SiftChannelCheck {
    /** After this many silent channels in a row, one that worked is tried again before they are called dead. */
    private const val DOUBT_AFTER = 8

    /**
     * Goes through [channels] one by one. A channel only counts as dead once another one played after it:
     * a provider that is down (or has no free connection) must not empty the whole guide.
     */
    suspend fun <C> run(
        channels: List<C>,
        /** A channel that played before, to tell a dead channel from a dead provider. */
        knownGood: C?,
        ask: suspend (C) -> SiftChannelAnswer,
        found: (channel: C, plays: Boolean) -> Unit,
        progress: (SiftChannelCheckProgress) -> Unit,
    ) {
        var good = knownGood
        var dead = 0
        val silent = mutableListOf<C>()
        fun settle() {
            silent.forEach { found(it, false) }
            dead += silent.size
            silent.clear()
        }
        suspend fun providerAnswers(): Boolean = good?.let { ask(it) } == SiftChannelAnswer.PLAYS
        channels.forEachIndexed { index, channel ->
            progress(SiftChannelCheckProgress(index, channels.size, dead, running = true))
            when (ask(channel)) {
                SiftChannelAnswer.PLAYS -> {
                    settle()
                    found(channel, true)
                    good = channel
                }
                SiftChannelAnswer.DEAD -> {
                    silent += channel
                    // Without one that works there is nothing to compare with yet: look a little further for one.
                    if (silent.size % DOUBT_AFTER == 0 && (good != null || silent.size >= 3 * DOUBT_AFTER)) {
                        if (!providerAnswers()) return progress(SiftChannelCheckProgress(index + 1, channels.size, dead, noAnswer = true))
                        settle()
                    }
                }
                SiftChannelAnswer.UNSURE -> Unit
            }
        }
        val answers = silent.isEmpty() || providerAnswers()
        if (answers) settle()
        progress(SiftChannelCheckProgress(channels.size, channels.size, dead, noAnswer = !answers))
    }

    /** What the first bytes of a channel's link say. */
    fun read(status: Int, start: ByteArray, count: Int): SiftChannelAnswer {
        val text = start.decodeToString(0, count).trimStart('\uFEFF', ' ', '\r', '\n', '\t')
        return when {
            status in DEAD_STATUSES -> SiftChannelAnswer.DEAD
            status !in 200..299 -> SiftChannelAnswer.UNSURE
            count == 0 -> SiftChannelAnswer.DEAD
            text.startsWith("<!doctype", true) || text.startsWith("<html", true) || text.startsWith("{") -> SiftChannelAnswer.DEAD
            else -> SiftChannelAnswer.PLAYS
        }
    }

    // 458 and 429 mean "too many connections": that says nothing about the channel.
    private val DEAD_STATUSES = setOf(401, 403, 404, 406, 410, 500, 502, 503, 504, 511, 512, 520, 521, 522, 523, 524)

    /** The next link inside an HLS list (a quality, then a piece of video), or null when the list is empty. */
    fun nextLink(playlist: String, from: String): String? {
        val lines = playlist.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        val link = (if ("#EXT-X-STREAM-INF" in playlist) lines.firstOrNull() else lines.lastOrNull()) ?: return null
        val site = from.substringBefore("://") + "://" + from.substringAfter("://").substringBefore('/').substringBefore('?')
        return when {
            "://" in link -> link
            link.startsWith("//") -> from.substringBefore("://") + ":" + link
            link.startsWith("/") -> site + link
            else -> from.substringBefore('?').let { if (it.length > site.length) it.substringBeforeLast('/') else site } + "/" + link
        }
    }
}
