package com.nuvio.tv.core.sift

import com.nuvio.tv.ui.screens.player.dubtitle.AutoDubtitle
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Uploads completed/in-progress AI-generated dubtitle `.srt` transcripts to the shared
 * Sift Dubtitle Cache (`https://sift-nuvio.vercel.app/dubtitle`) so once an episode is
 * transcribed on any device, future watches on iPhone & Android TV receive it instantly.
 */
object SiftDubtitleCacheUploader {
    private const val ENDPOINT = "https://sift-nuvio.vercel.app/dubtitle"
    private const val MIN_CUES_TO_UPLOAD = 25
    private const val STEP_CUES_BETWEEN_UPLOADS = 35

    private val lock = Any()
    private val lastUploadedCues = HashMap<String, Int>()
    private val uploadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun maybeUpload(
        scope: CoroutineScope,
        enabled: Boolean,
        contentKey: String?,
        altKeys: List<String> = emptyList(),
        durationMs: Long = 0L,
        forceFinal: Boolean = false,
    ) {
        if (!enabled) return
        val key = contentKey?.trim()?.takeIf { it.isNotBlank() } ?: return
        val currentCount = AutoDubtitle.recordedCueCount()
        if (currentCount < MIN_CUES_TO_UPLOAD) return

        val prevCount = synchronized(lock) {
            if (lastUploadedCues.size > 64) lastUploadedCues.clear()
            val prev = lastUploadedCues[key] ?: 0
            val ok = if (forceFinal) currentCount > prev else currentCount >= prev + STEP_CUES_BETWEEN_UPLOADS || prev == 0
            if (ok) {
                lastUploadedCues[key] = currentCount
                prev
            } else {
                -1
            }
        }
        if (prevCount < 0) return

        val (srt, count) = AutoDubtitle.exportSrt()
        if (srt.isBlank() || count < MIN_CUES_TO_UPLOAD) {
            synchronized(lock) { lastUploadedCues[key] = prevCount }
            return
        }

        val body = JSONObject()
            .put("contentKey", key)
            .put("altKeys", JSONArray(altKeys.filter { it.isNotBlank() && it != key }.distinct()))
            .put("srt", srt)
            .put("cueCount", count)
            .put("durationMs", durationMs)
            .toString()

        val targetScope = if (forceFinal) uploadScope else scope
        targetScope.launch(Dispatchers.IO) {
            runCatching {
                val conn = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 5_000
                    readTimeout = 8_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("User-Agent", "NuvioSiftTV/1.2")
                }
                try {
                    conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                    val code = conn.responseCode
                    if (code !in 200..299) {
                        synchronized(lock) {
                            if (lastUploadedCues[key] == currentCount) lastUploadedCues[key] = prevCount
                        }
                    }
                    SiftDiagnostics.record("DubtitleCache", "uploaded $count cues for $key (HTTP $code)")
                } finally {
                    conn.disconnect()
                }
            }.onFailure { err ->
                synchronized(lock) {
                    if (lastUploadedCues[key] == currentCount) lastUploadedCues[key] = prevCount
                }
                SiftDiagnostics.record("DubtitleCache", "upload skipped (${err.message ?: "network error"})")
            }
        }
    }
}
