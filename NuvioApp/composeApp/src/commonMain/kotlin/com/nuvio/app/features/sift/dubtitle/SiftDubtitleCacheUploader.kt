package com.nuvio.app.features.sift.dubtitle

import com.nuvio.app.core.network.createApiHttpClient
import com.nuvio.app.features.sift.SiftDiagnostics
import com.nuvio.app.features.sift.SiftPreferencesRepository
import com.nuvio.sift.core.SiftCaptionUploads
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.time.TimeSource

/**
 * Sends captions made on this device to the shared Sift captions (`https://sift-nuvio.vercel.app/dubtitle`),
 * so once an episode is transcribed anywhere, everybody who plays it later has them right away.
 * [SiftCaptionUploads] decides when.
 */
internal object SiftDubtitleCacheUploader {
    private const val ENDPOINT = "https://sift-nuvio.vercel.app/dubtitle"

    private val lock = SynchronizedObject()
    private val uploads = SiftCaptionUploads()
    private val started = TimeSource.Monotonic.markNow()
    private val json = Json { encodeDefaults = true }
    private val http by lazy { createApiHttpClient() }
    private val uploadScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Serializable
    private data class UploadPayload(
        val contentKey: String,
        val srt: String,
        val cueCount: Int,
        val durationMs: Long = 0L,
        /** The title ended or the player closed: no more of this transcript follows. */
        val final: Boolean = false,
    )

    private fun nowMs(): Long = started.elapsedNow().inWholeMilliseconds

    /** Called while captions of [contentKey] are written. */
    fun onProgress(contentKey: String?, durationMs: Long) {
        if (!SiftPreferencesRepository.settings.value.shareAiDubtitles) return
        val number = AutoDubtitle.transcriptNumber()
        val cues = AutoDubtitle.recordedCueCount()
        val upload = synchronized(lock) { uploads.progress(number, contentKey, cues, durationMs, nowMs()) } ?: return
        send(upload)
    }

    /** Called when the player closes or opens something else, before the captions are cleared. */
    fun onFinished() {
        if (!SiftPreferencesRepository.settings.value.shareAiDubtitles) return
        val number = AutoDubtitle.transcriptNumber()
        val cues = AutoDubtitle.recordedCueCount()
        val upload = synchronized(lock) { uploads.finish(number, cues, nowMs()) } ?: return
        send(upload)
    }

    private fun send(upload: SiftCaptionUploads.Upload) {
        val (srt, count) = AutoDubtitle.exportSrt()
        if (srt.isBlank() || count < SiftCaptionUploads.MIN_CUES) return
        val payload = UploadPayload(
            contentKey = upload.key,
            srt = srt,
            cueCount = count,
            durationMs = upload.durationMs,
            final = upload.final,
        )
        uploadScope.launch {
            val result = runCatching {
                http.post(ENDPOINT) {
                    contentType(ContentType.Application.Json)
                    setBody(json.encodeToString(payload))
                }.status.value
            }
            if (result.getOrNull() !in 200..299) synchronized(lock) { uploads.failed(upload, nowMs()) }
            SiftDiagnostics.record(
                "DubtitleCache",
                result.fold(
                    onSuccess = { "uploaded $count cues for ${upload.key} (HTTP $it)" },
                    onFailure = { "upload skipped (${it.message ?: "network error"})" },
                ),
            )
        }
    }
}
