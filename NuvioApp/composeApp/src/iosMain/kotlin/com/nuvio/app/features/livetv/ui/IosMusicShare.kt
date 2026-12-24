@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nuvio.app.features.livetv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.downloads.DownloadStatus
import com.nuvio.app.features.downloads.DownloadsRepository
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import nuvio.composeapp.generated.resources.Res
import org.jetbrains.compose.resources.ExperimentalResourceApi
import platform.Foundation.NSUUID
import platform.Foundation.NSURL
import platform.posix.SEEK_END
import platform.posix.SEEK_SET
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fseek
import platform.posix.ftell

internal data class IosMusicShareSnapshot(
    val starting: Boolean = false,
    val running: Boolean = false,
    val url: String? = null,
    val trackCount: Int = 0,
    val error: String? = null,
)

/** iOS foreground adaptation of Android's token-protected local Music share page. */
internal object IosMusicShareManager {
    private const val SHARE_PAGE_PATH = "files/ios_music_share.html"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = kotlinx.coroutines.flow.MutableStateFlow(IosMusicShareSnapshot())
    val state = _state

    private var server: EmbeddedServer<*, *>? = null
    private var startJob: Job? = null
    private var generation = 0
    private var sharingProfile: Int? = null

    @OptIn(ExperimentalResourceApi::class)
    fun start(profile: Int) {
        if (!MediaPages.available) {
            stop()
            return
        }
        stopUnlessProfile(profile)
        if (_state.value.running || _state.value.starting) return
        val attempt = ++generation
        sharingProfile = profile
        _state.value = IosMusicShareSnapshot(starting = true)
        startJob = scope.launch {
            var candidate: EmbeddedServer<*, *>? = null
            try {
                DownloadsRepository.ensureLoaded()
                val tracks = shareableTracks(profile)
                check(tracks.isNotEmpty()) { "Import or download music before sharing this library." }
                val pageTemplate = Res.readBytes(SHARE_PAGE_PATH).decodeToString()
                val trackJson = encodeTracks(tracks)
                val token = NSUUID().UUIDString.replace("-", "").take(12).lowercase()
                candidate = createServer(token, tracks, pageTemplate.replace("__NUVIO_TRACKS__", trackJson))
                candidate.start(wait = false)
                val port = candidate.engine.resolvedConnectors().firstOrNull()?.port
                    ?: error("The local Music sharing server did not open a port.")
                val ip = currentIosLanIpv4()
                if (attempt != generation) {
                    candidate.stopSuspend()
                    return@launch
                }
                server = candidate
                _state.value = IosMusicShareSnapshot(
                    running = true,
                    url = ip?.let { "http://$it:$port/m/$token/" },
                    trackCount = tracks.size,
                    error = if (ip == null) "Sharing is active, but Nuvio could not find this device's Wi-Fi address." else null,
                )
            } catch (cancelled: CancellationException) {
                candidate?.stopSuspend()
                throw cancelled
            } catch (failure: Exception) {
                candidate?.stopSuspend()
                if (attempt == generation) {
                    server = null
                    sharingProfile = null
                    _state.value = IosMusicShareSnapshot(error = failure.message ?: "Could not start Music sharing.")
                }
            } finally {
                if (attempt == generation) startJob = null
            }
        }
    }

    fun stop() {
        generation++
        startJob?.cancel()
        startJob = null
        val previous = server
        server = null
        sharingProfile = null
        scope.launch { runCatching { previous?.stopSuspend() } }
        _state.value = IosMusicShareSnapshot()
    }

    fun stopForProfile(profile: Int) {
        if (sharingProfile == profile) stop()
    }

    fun stopUnlessProfile(profile: Int) {
        val current = sharingProfile
        if (current != null && current != profile) stop()
    }

    private fun shareableTracks(profile: Int): List<IosMusicTrack> {
        val imported = IosMediaStorage.readMusic(profile).filter { track -> localFilePath(track.uri) != null }
        val downloaded = DownloadsRepository.shownState.value.items.asSequence()
            .filter { it.contentType.equals("music", ignoreCase = true) && it.status == DownloadStatus.Completed }
            .mapNotNull { item ->
                val uri = DownloadsRepository.playableLocalFileUri(item) ?: return@mapNotNull null
                if (localFilePath(uri) == null) return@mapNotNull null
                IosMusicTrack(
                    id = "shared-download:${item.id}",
                    title = item.title.ifBlank { item.fileName.substringBeforeLast('.') },
                    uri = uri,
                    artist = item.streamTitle.ifBlank { item.providerName.ifBlank { "Music" } },
                    albumName = item.streamSubtitle,
                    duration = "",
                    thumbnailUrl = item.poster.orEmpty().ifBlank { item.logo.orEmpty() },
                    sourceName = item.providerName.takeIf(String::isNotBlank),
                    fileExtension = item.fileName.substringAfterLast('.', "").lowercase().takeIf(String::isNotBlank),
                )
            }
            .toList()
        return (imported + downloaded).distinctBy { it.uri }.take(2_000)
    }

    private fun encodeTracks(tracks: List<IosMusicTrack>): String = buildJsonArray {
        tracks.forEachIndexed { index, track ->
            add(buildJsonObject {
                put("index", index)
                put("title", track.title)
                put("artist", track.artist)
                put("album", track.albumName.orEmpty())
                put("duration", track.duration)
                put("extension", track.fileExtension.orEmpty().ifBlank { "mp3" })
                put("file", "file/$index")
                put("art", if (localFilePath(track.thumbnailUrl) != null) "art/$index" else "")
            })
        }
    }.toString().replace("</", "<\\/")

    private fun createServer(token: String, tracks: List<IosMusicTrack>, html: String): EmbeddedServer<*, *> =
        embeddedServer(CIO, host = "0.0.0.0", port = 0) {
            routing {
                route("/m/$token") {
                    get {
                        call.response.headers.append(HttpHeaders.CacheControl, "no-store")
                        call.respondText(html, ContentType.Text.Html)
                    }
                    get("/") {
                        call.response.headers.append(HttpHeaders.CacheControl, "no-store")
                        call.respondText(html, ContentType.Text.Html)
                    }
                    get("/file/{index}") {
                        val index = call.parameters["index"]?.toIntOrNull()
                        val track = index?.let(tracks::getOrNull)
                        val path = track?.uri?.let(::localFilePath)
                        if (track == null || path == null) {
                            call.respondText("Not found.", status = HttpStatusCode.NotFound)
                        } else {
                            try {
                                call.respondLocalFile(
                                    path,
                                    track.fileExtension,
                                    call.request.headers[HttpHeaders.Range],
                                    fileName = track.title + "." + track.fileExtension.orEmpty().ifBlank { "mp3" },
                                    attachment = call.request.queryParameters["download"] == "1",
                                )
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                call.respondText(
                                    failure.message ?: "Could not read this local track.",
                                    status = HttpStatusCode.InternalServerError,
                                )
                            }
                        }
                    }
                    get("/art/{index}") {
                        val index = call.parameters["index"]?.toIntOrNull()
                        val path = index?.let(tracks::getOrNull)?.thumbnailUrl?.let(::localFilePath)
                        if (path == null) call.respondText("Not found.", status = HttpStatusCode.NotFound)
                        else try {
                            call.respondLocalFile(path, path.substringAfterLast('.', "jpg"), null, attachment = false)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            call.respondText("Could not read this artwork.", status = HttpStatusCode.InternalServerError)
                        }
                    }
                }
            }
        }

    private fun localFilePath(uri: String): String? =
        if (uri.startsWith("file:")) NSURL.URLWithString(uri)?.path?.takeIf(String::isNotBlank) else null

    private data class LocalRange(val start: Long, val end: Long, val total: Long)

    private fun parseRange(header: String?, total: Long): LocalRange? {
        if (header == null || total <= 0L || !header.startsWith("bytes=")) return null
        val spec = header.removePrefix("bytes=").substringBefore(',').trim()
        val startText = spec.substringBefore('-').trim()
        val endText = spec.substringAfter('-', "").trim()
        val maxBytes = 128L * 1024L * 1024L
        return if (startText.isBlank()) {
            val suffix = endText.toLongOrNull()?.takeIf { it > 0L } ?: return null
            val start = (total - minOf(suffix, maxBytes)).coerceAtLeast(0L)
            LocalRange(start, total - 1L, total)
        } else {
            val start = startText.toLongOrNull()?.takeIf { it in 0 until total } ?: return null
            val requestedEnd = endText.toLongOrNull()?.coerceIn(start, total - 1L) ?: total - 1L
            LocalRange(start, minOf(requestedEnd, start + maxBytes - 1L), total)
        }
    }

    private suspend fun io.ktor.server.application.ApplicationCall.respondLocalFile(
        path: String,
        extension: String?,
        rangeHeader: String?,
        fileName: String = path.substringAfterLast('/'),
        attachment: Boolean = false,
    ) {
        val result = withContext(Dispatchers.Default) { readLocalFileRange(path, rangeHeader) }
        response.headers.append(HttpHeaders.AcceptRanges, "bytes")
        response.headers.append(HttpHeaders.CacheControl, "no-store")
        if (result.range != null) {
            response.headers.append(HttpHeaders.ContentRange, "bytes ${result.range.start}-${result.range.end}/${result.range.total}")
        }
        if (attachment) {
            val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(120).ifBlank { "music" }
            response.headers.append(HttpHeaders.ContentDisposition, "attachment; filename=\"$safeName\"")
        }
        val type = contentTypeFor(extension)
        respondBytes(
            result.bytes,
            type,
            if (result.range != null) HttpStatusCode.PartialContent else HttpStatusCode.OK,
        )
    }

    private data class LocalFileRead(val bytes: ByteArray, val range: LocalRange?)

    private fun readLocalFileRange(path: String, rangeHeader: String?): LocalFileRead {
        val file = fopen(path, "rb") ?: error("The shared music file is no longer available.")
        try {
            check(fseek(file, 0, SEEK_END) == 0) { "Could not read the shared music file." }
            val total = ftell(file)
            check(total > 0L) { "The shared music file is empty." }
            val range = parseRange(rangeHeader, total)
            val start = range?.start ?: 0L
            val length = range?.let { it.end - it.start + 1L } ?: total
            check(length <= 128L * 1024L * 1024L) { "This track is over the 128 MB per-request iOS share limit." }
            check(length <= Int.MAX_VALUE) { "This shared track is too large to serve from iOS." }
            check(fseek(file, start, SEEK_SET) == 0) { "Could not seek in the shared music file." }
            val bytes = ByteArray(length.toInt())
            val read = bytes.usePinned { pinned -> fread(pinned.addressOf(0), 1.convert(), bytes.size.convert(), file).toLong() }
            check(read == bytes.size.toLong()) { "Could not read the shared music file." }
            return LocalFileRead(bytes, range)
        } finally {
            fclose(file)
        }
    }

    private fun contentTypeFor(extension: String?): ContentType = when (extension?.lowercase()) {
        "m4a", "mp4" -> ContentType.parse("audio/mp4")
        "aac" -> ContentType.parse("audio/aac")
        "flac" -> ContentType.parse("audio/flac")
        "ogg", "oga" -> ContentType.parse("audio/ogg")
        "opus" -> ContentType.parse("audio/opus")
        "wav" -> ContentType.parse("audio/wav")
        "aiff", "aif" -> ContentType.parse("audio/aiff")
        "png" -> ContentType.Image.PNG
        "webp" -> ContentType.parse("image/webp")
        "jpg", "jpeg" -> ContentType.Image.JPEG
        else -> ContentType.Audio.MPEG
    }
}

@Composable
internal fun IosMusicSharePanel(profile: Int, onDismiss: () -> Unit) {
    val share by IosMusicShareManager.state.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier.padding(22.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Share local Music", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Let a trusted device on your Wi-Fi browse, play and download imported or downloaded tracks.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onDismiss) { Text("Done") }
            }
            Text(
                "Keep Nuvio open while sharing. The private link works only while this iOS app is active. Anyone with the link can access the shared tracks.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            share.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (!share.running) {
                Button(
                    enabled = !share.starting,
                    onClick = { IosMusicShareManager.start(profile) },
                ) { Text(if (share.starting) "Starting sharing…" else "Start sharing") }
            } else {
                share.url?.let { url ->
                    Text(url, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    OutlinedButton(onClick = { clipboard.setText(AnnotatedString(url)) }) { Text("Copy private link") }
                }
                Text("${share.trackCount} local tracks", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { IosMusicShareManager.stop() }) { Text("Stop sharing") }
            }
        }
    }
}
