package com.nuvio.sift.core

/**
 * How the apps talk to Sift's account sync (`sift-addon/lib/setup.js`): one saved setup per Nuvio account.
 *
 * The service stays free because the apps save rarely and only ask "anything new?" with the tag of the
 * copy they already have. Its answers can be up to a minute old, so every device remembers the newest
 * copy it has seen ([SeenSetup]) and never takes an older one for news.
 */
object SiftSetupSync {
    const val PATH = "/v1/setup"
    const val PREVIOUS_PATH = "/v1/setup/previous"

    /** Request headers: the tag and the revision of the copy this device saw last. */
    const val TAG_HEADER = "If-None-Match"
    const val REVISION_HEADER = "X-Setup-Revision"

    /** A change is saved this long after the last one, so a visit to Settings is one save. */
    const val SAVE_AFTER_MS = 45_000L

    /** While the app is open it looks for news this often… */
    const val LOOK_EVERY_MS = 30 * 60_000L

    /** …and when somebody comes back to it, unless it looked just before. */
    const val LOOK_AGAIN_AFTER_MS = 2 * 60_000L

    /** Waits before trying again when another device saved first: an answer can be a minute old. */
    val CONFLICT_WAITS_MS = listOf(2_000L, 25_000L, 45_000L)

    /** The largest answer the service gives (it accepts setups up to 3 MB), with room to spare. */
    const val MAX_ANSWER_BYTES = 6 * 1024 * 1024

    /** After this long an older answer isn't a late one any more: the service has the last word again. */
    private const val TRUST_OWN_COPY_MS = 10 * 60_000L

    enum class Answer { NEW_COPY, SAME_COPY, NOTHING_SAVED, FAILED }

    /** What an answer to "give me the saved setup" means for a device that last saw [seen]. */
    fun read(seen: SeenSetup?, status: Int, revision: Int, hasData: Boolean, nowMs: Long): Answer = when {
        status == 200 && hasData && revision > 0 -> when {
            seen == null || revision > seen.revision -> Answer.NEW_COPY
            revision == seen.revision -> Answer.SAME_COPY
            // Older than what this device saw (or saved) itself.
            trustsOwnCopy(seen, nowMs) -> Answer.SAME_COPY
            else -> Answer.NEW_COPY
        }
        status == 304 && seen != null -> Answer.SAME_COPY
        status == 404 -> Answer.NOTHING_SAVED
        else -> Answer.FAILED
    }

    /** The headers that let the service answer "nothing new" to a device that last saw [seen]. */
    fun headers(seen: SeenSetup?, nowMs: Long): Map<String, String> {
        if (seen == null || seen.tag.isEmpty()) return emptyMap()
        return buildMap {
            put(TAG_HEADER, seen.tag)
            if (trustsOwnCopy(seen, nowMs)) put(REVISION_HEADER, seen.revision.toString())
        }
    }

    private fun trustsOwnCopy(seen: SeenSetup, nowMs: Long): Boolean = nowMs - seen.atMs in 0 until TRUST_OWN_COPY_MS
}

/** The newest saved setup this device has seen for [account]: received, or saved from here. Its data is kept in a file. */
class SeenSetup(val account: String, val revision: Int, val tag: String, val atMs: Long) {
    fun encode(): String = listOf(revision.toString(), atMs.toString(), tag, account).joinToString(" ")

    companion object {
        /** Null when nothing was remembered, or when it was for another account. */
        fun decode(text: String?, account: String): SeenSetup? {
            val parts = text?.split(' ', limit = 4)?.takeIf { it.size == 4 && it[3] == account } ?: return null
            val revision = parts[0].toIntOrNull()?.takeIf { it > 0 } ?: return null
            return SeenSetup(account, revision, parts[2], parts[1].toLongOrNull() ?: return null)
        }
    }
}
