package com.nuvio.tv.core.sift

import android.content.Context
import com.nuvio.tv.ui.screens.player.audiosync.asr.AsrModel
import com.nuvio.tv.ui.screens.player.dubtitle.DubtitleMemory
import java.io.File

/**
 * Organized Sift Storage & Cache inspector and cleaner for Android TV.
 * Lets users see exact disk usage for each Sift bucket and clear caches without losing speech models.
 */
object SiftStorage {
    data class Snapshot(
        val parakeetBytes: Long = 0L,
        val compactBytes: Long = 0L,
        val tempSubtitleFiles: Int = 0,
        val tempSubtitleBytes: Long = 0L,
        val knowledgeShows: Int = 0,
        val knowledgeTerms: Int = 0,
        val knowledgeBytes: Long = 0L,
        val memoryEpisodes: Int = 0,
        val memoryBytes: Long = 0L,
        val lastUsedEntries: Int = 0,
        val lastUsedBytes: Long = 0L,
    ) {
        val totalCacheBytes: Long
            get() = tempSubtitleBytes + knowledgeBytes + memoryBytes + lastUsedBytes

        val totalBytes: Long
            get() = parakeetBytes + compactBytes + totalCacheBytes
    }

    fun snapshot(context: Context): Snapshot {
        val app = context.applicationContext
        val (pro, compact, _) = runCatching { AsrModel.diskUsageBytes(app) }.getOrDefault(Triple(0L, 0L, 0L))
        var subFiles = 0
        var subBytes = 0L
        tempSubtitleFiles(app).forEach {
            subFiles++
            subBytes += it.length()
        }
        val (kShows, kTerms, kBytes) = runCatching { SiftShowKnowledge.storageStats(app) }.getOrDefault(Triple(0, 0, 0L))
        val (mEpisodes, mBytes) = runCatching { DubtitleMemory.storageStats(app) }.getOrDefault(0 to 0L)
        val (lEntries, lBytes) = runCatching { SiftLastUsed.storageStats(app) }.getOrDefault(0 to 0L)
        return Snapshot(
            parakeetBytes = pro,
            compactBytes = compact,
            tempSubtitleFiles = subFiles,
            tempSubtitleBytes = subBytes,
            knowledgeShows = kShows,
            knowledgeTerms = kTerms,
            knowledgeBytes = kBytes,
            memoryEpisodes = mEpisodes,
            memoryBytes = mBytes,
            lastUsedEntries = lEntries,
            lastUsedBytes = lBytes,
        )
    }

    fun clearTempSubtitles(context: Context): Int {
        var removed = 0
        tempSubtitleFiles(context.applicationContext).forEach {
            if (it.delete()) removed++
        }
        return removed
    }

    fun clearHistory(context: Context) {
        val app = context.applicationContext
        DubtitleMemory.clearAll(app)
        SiftLastUsed.clearAll(app)
    }

    fun clearAllCacheKeepingModels(context: Context) {
        val app = context.applicationContext
        clearTempSubtitles(app)
        SiftShowKnowledge.clearAll(app)
        clearHistory(app)
        SiftDiagnostics.record("Storage", "cleared all Sift cache (kept speech models)")
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = bytes / 1024.0
        if (kb < 1.0) return "$bytes B"
        val mb = kb / 1024.0
        if (mb < 1.0) return "${kb.toInt()} KB"
        val tenths = ((mb * 10.0) + 0.5).toLong()
        return if (tenths >= 100L) "${tenths / 10} MB" else "${tenths / 10}.${tenths % 10} MB"
    }

    private fun tempSubtitleFiles(context: Context): List<File> {
        val out = ArrayList<File>()
        val subDir = File(context.cacheDir, "subtitles")
        if (subDir.exists()) {
            subDir.walkTopDown().filter { it.isFile }.forEach(out::add)
        }
        context.cacheDir.listFiles()?.forEach { file ->
            if (file.isFile) {
                val n = file.name.lowercase()
                if (n.endsWith(".srt") || n.endsWith(".vtt") || n.endsWith(".ass") || n.startsWith("sift_")) {
                    out.add(file)
                }
            }
        }
        return out
    }
}
