package com.nuvio.tv.core.sift

import android.os.SystemClock
import com.nuvio.sift.core.SiftCaptionUploads
import com.nuvio.tv.ui.screens.player.dubtitle.AutoDubtitle
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Sends captions made on this TV to the shared Sift captions (`https://sift-nuvio.vercel.app/dubtitle`),
 * so once an episode is transcribed anywhere, everybody who plays it later has them right away.
 * [SiftCaptionUploads] decides when.
 */
object SiftDubtitleCacheUploader {
    private const val ENDPOINT = "https://sift-nuvio.vercel.app/dubtitle"

    private val uploads = SiftCaptionUploads()
    private val uploadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Called while captions of [contentKey] are written. */
    fun onProgress(enabled: Boolean, contentKey: String?, durationMs: Long) {
        if (!enabled) return
        val number = AutoDubtitle.transcriptNumber()
        val cues = AutoDubtitle.recordedCueCount()
        val upload = synchronized(uploads) {
            uploads.progress(number, contentKey, cues, durationMs, SystemClock.elapsedRealtime())
        } ?: return
        send(upload)
    }

    /** Called when the player closes or opens something else, before the captions are cleared. */
    fun onFinished(enabled: Boolean) {
        if (!enabled) return
        val number = AutoDubtitle.transcriptNumber()
        val cues = AutoDubtitle.recordedCueCount()
        val upload = synchronized(uploads) { uploads.finish(number, cues, SystemClock.elapsedRealtime()) } ?: return
        send(upload)
    }

    private fun send(upload: SiftCaptionUploads.Upload) {
        val (srt, count) = AutoDubtitle.exportSrt()
        if (srt.isBlank() || count < SiftCaptionUploads.MIN_CUES) return
        val body = JSONObject()
            .put("contentKey", upload.key)
            .put("srt", srt)
            .put("cueCount", count)
            .put("durationMs", upload.durationMs)
            .put("final", upload.final)
            .toString()

        uploadScope.launch {
            val result = runCatching {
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
                    conn.responseCode
                } finally {
                    conn.disconnect()
                }
            }
            if (result.getOrNull() !in 200..299) {
                synchronized(uploads) { uploads.failed(upload, SystemClock.elapsedRealtime()) }
            }
            SiftDiagnostics.record(
                "DubtitleCache",
                result.fold(
                    onSuccess = { "uploaded $count cues for ${upload.key} (HTTP $it)" },
                    onFailure = { "upload skipped (${it.message ?: "network error"})" }
                )
            )
        }
    }
}
