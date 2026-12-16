package com.nuvio.tv.ui.screens.player.dubtitle

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Nuvio Sift: dubtitle scores remembered per episode (by title id), so resuming or rewatching shows
 * the labels and picks the dubtitle at once instead of listening again. Keeps the last [MAX] titles.
 */
internal object DubtitleMemory {
    private const val PREFS = "sift_dubtitles"
    private const val MAX = 200

    fun remember(context: Context, contentKey: String?, scores: Map<String, DubtitleScorer.Score>) {
        if (contentKey == null || scores.isEmpty()) return
        runCatching {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val entry = JSONObject().put("at", System.currentTimeMillis())
            val list = JSONObject()
            scores.forEach { (url, s) -> list.put(url, JSONArray().put(s.percent).put(s.offsetMs).put(s.heardWords)) }
            entry.put("scores", list)
            val editor = prefs.edit().putString(contentKey, entry.toString())
            if (prefs.all.size > MAX) {
                prefs.all.entries
                    .sortedBy { runCatching { JSONObject(it.value as String).optLong("at") }.getOrDefault(0L) }
                    .take(prefs.all.size - MAX)
                    .forEach { editor.remove(it.key) }
            }
            editor.apply()
        }
    }

    fun recall(context: Context, contentKey: String?): Map<String, DubtitleScorer.Score>? {
        if (contentKey == null) return null
        return runCatching {
            val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(contentKey, null)
                ?: return null
            val list = JSONObject(raw).getJSONObject("scores")
            list.keys().asSequence().associateWith { url ->
                val a = list.getJSONArray(url)
                DubtitleScorer.Score(a.getInt(0), a.getLong(1), a.getInt(2))
            }
        }.getOrNull()
    }

    fun storageStats(context: Context): Pair<Int, Long> = runCatching {
        val all = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all
        val bytes = all.entries.sumOf { (k, v) -> k.length.toLong() + (v?.toString()?.length?.toLong() ?: 0L) }
        all.size to bytes
    }.getOrDefault(0 to 0L)

    fun clearAll(context: Context) {
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        }
    }
}
