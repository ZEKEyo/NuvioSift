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
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.pointed
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.value
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import nuvio.composeapp.generated.resources.Res
import org.jetbrains.compose.resources.ExperimentalResourceApi
import platform.Foundation.NSUUID
import platform.darwin.freeifaddrs
import platform.darwin.getifaddrs
import platform.darwin.ifaddrs
import platform.posix.AF_INET
import platform.posix.IFF_LOOPBACK
import platform.posix.IFF_UP
import platform.posix.sockaddr_in

internal data class IosMusicPartyRequest(
    val id: String,
    val track: IosMusicTrack,
    val guestId: String,
    val guestName: String,
)

internal data class IosMusicPartySnapshot(
    val starting: Boolean = false,
    val running: Boolean = false,
    val url: String? = null,
    val locked: Boolean = false,
    val requireApproval: Boolean = false,
    val additions: Int = 0,
    val pending: List<IosMusicPartyRequest> = emptyList(),
    val error: String? = null,
)

private data class IosMusicPartyPlaybackSnapshot(
    val current: IosMusicTrack?,
    val positionMs: Long,
    val durationMs: Long,
    val isPlaying: Boolean,
    val queue: List<IosMusicTrack>,
    val index: Int,
)

/**
 * iOS foreground adaptation of Android's Music LAN Party server.
 *
 * The guest page and request protocol match Android. iOS has no foreground service for a custom
 * server, so the host remains reachable while Nuvio is active and can be suspended in background.
 */
internal object IosMusicPartyManager {
    private const val SKIP_VOTES_NEEDED = 2
    private const val PARTY_PAGE_PATH = "files/ios_music_party.html"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val gate = Mutex()
    private val _state = kotlinx.coroutines.flow.MutableStateFlow(IosMusicPartySnapshot())
    val state = _state

    private var server: EmbeddedServer<*, *>? = null
    private var startJob: Job? = null
    private var generation = 0
    private var hostProfile: Int? = null
    private var musicApi: IosYouTubeMusicApi? = null
    private val foundSongs = linkedMapOf<String, IosMusicTrack>()
    private val owners = linkedMapOf<String, String>()
    private val addedBy = linkedMapOf<String, String>()
    private val partySongIds = linkedSetOf<String>()
    private val pending = linkedMapOf<String, IosMusicPartyRequest>()
    private val skipVoters = linkedSetOf<String>()
    private var voteSongId: String? = null

    @OptIn(ExperimentalResourceApi::class)
    fun start(profile: Int, api: IosYouTubeMusicApi) {
        if (!MediaPages.available) {
            stop()
            return
        }
        if (_state.value.running || _state.value.starting) return
        val attempt = ++generation
        hostProfile = profile
        musicApi = api
        _state.value = IosMusicPartySnapshot(starting = true)
        startJob = scope.launch {
            var candidate: EmbeddedServer<*, *>? = null
            try {
                val html = Res.readBytes(PARTY_PAGE_PATH).decodeToString()
                val token = NSUUID().UUIDString.replace("-", "").take(12).lowercase()
                candidate = createServer(token, html)
                candidate.start(wait = false)
                val port = candidate.engine.resolvedConnectors().firstOrNull()?.port
                    ?: error("The local Music party server did not open a port.")
                val ip = currentIosLanIpv4()
                if (attempt != generation) {
                    candidate.stopSuspend()
                    return@launch
                }
                gate.withLock {
                    foundSongs.clear()
                    owners.clear()
                    addedBy.clear()
                    partySongIds.clear()
                    pending.clear()
                    skipVoters.clear()
                    voteSongId = null
                }
                server = candidate
                _state.value = IosMusicPartySnapshot(
                    running = true,
                    url = ip?.let { "http://" + it + ":" + port + "/party/" + token + "/" },
                    error = if (ip == null) "Party is active, but Nuvio could not find this device's Wi-Fi address." else null,
                )
            } catch (cancelled: CancellationException) {
                candidate?.stopSuspend()
                throw cancelled
            } catch (failure: Exception) {
                candidate?.stopSuspend()
                if (attempt == generation) {
                    server = null
                    hostProfile = null
                    musicApi = null
                    _state.value = IosMusicPartySnapshot(error = failure.message ?: "Could not start the Music party.")
                }
            } finally {
                if (attempt == generation) startJob = null
            }
        }
    }

    fun stop() {
        generation++
        val stopGeneration = generation
        startJob?.cancel()
        startJob = null
        val previous = server
        server = null
        hostProfile = null
        musicApi = null
        scope.launch { runCatching { previous?.stopSuspend() } }
        scope.launch {
            gate.withLock {
                if (generation != stopGeneration) return@withLock
                foundSongs.clear()
                owners.clear()
                addedBy.clear()
                partySongIds.clear()
                pending.clear()
                skipVoters.clear()
                voteSongId = null
            }
        }
        _state.value = IosMusicPartySnapshot()
    }

    fun stopForProfile(profile: Int) {
        if (hostProfile == profile) stop()
    }

    fun stopUnlessProfile(profile: Int) {
        val current = hostProfile
        if (current != null && current != profile) stop()
    }

    fun setLocked(locked: Boolean) {
        _state.value = _state.value.copy(locked = locked)
    }

    fun setRequireApproval(required: Boolean) {
        _state.value = _state.value.copy(requireApproval = required)
    }

    fun approve(id: String) {
        scope.launch {
            val request = gate.withLock { pending.remove(id) } ?: return@launch
            try {
                val host = hostProfile ?: return@launch
                withContext(Dispatchers.Main) {
                    IosMusicPlayback.enqueue(host, request.track, IosMusicSources(host))
                }
                gate.withLock {
                    recordAddition(request.track.partyVideoId(), request.guestName, request.guestId)
                    publishPending()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                gate.withLock { publishPending() }
            }
        }
    }

    fun reject(id: String) {
        scope.launch {
            gate.withLock {
                pending.remove(id)
                publishPending()
            }
        }
    }

    private fun createServer(token: String, html: String): EmbeddedServer<*, *> =
        embeddedServer(CIO, host = "0.0.0.0", port = 0) {
            routing {
                route("/party/" + token) {
                    get {
                        call.response.headers.append("Cache-Control", "no-store")
                        call.respondText(html, ContentType.Text.Html)
                    }
                    get("/") {
                        call.response.headers.append("Cache-Control", "no-store")
                        call.respondText(html, ContentType.Text.Html)
                    }
                    get("/api/state") {
                        call.respondPartyJson(
                            stateJson(call.request.queryParameters["guestId"].orEmpty().take(64)),
                        )
                    }
                    get("/api/search") {
                        val query = call.request.queryParameters["q"].orEmpty()
                        try {
                            call.respondPartyJson(searchJson(query))
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            call.respondPartyJson(partyError("search_failed"), HttpStatusCode.InternalServerError)
                        }
                    }
                    post("/api/add") { call.respondPartyJson(addJson(call.receiveJsonObject())) }
                    post("/api/remove") { call.respondPartyJson(removeJson(call.receiveJsonObject())) }
                    post("/api/vote") { call.respondPartyJson(voteJson(call.receiveJsonObject())) }
                }
            }
        }

    private suspend fun ApplicationCall.respondPartyJson(
        value: JsonObject,
        status: HttpStatusCode = HttpStatusCode.OK,
    ) {
        response.headers.append("Cache-Control", "no-store")
        response.headers.append("X-Content-Type-Options", "nosniff")
        respondText(value.toString(), ContentType.Application.Json, status)
    }

    private suspend fun ApplicationCall.receiveJsonObject(): JsonObject =
        try {
            Json.parseToJsonElement(receiveText()).jsonObject
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            JsonObject(emptyMap())
        }

    private suspend fun stateJson(guestId: String): JsonObject = gate.withLock {
        val playback = withContext(Dispatchers.Main) {
            val snapshot = IosMusicPlayback.state.snapshot
            IosMusicPartyPlaybackSnapshot(
                current = IosMusicPlayback.current,
                positionMs = snapshot.positionMs,
                durationMs = snapshot.durationMs,
                isPlaying = snapshot.isPlaying,
                queue = IosMusicPlayback.queue.toList(),
                index = IosMusicPlayback.index,
            )
        }
        syncVotes(playback.current?.partyVideoId())
        val upcoming = if (playback.index in playback.queue.indices) {
            playback.queue.drop(playback.index + 1).take(40)
        } else emptyList()
        buildJsonObject {
            put("running", _state.value.running)
            put("locked", _state.value.locked)
            put("requireApproval", _state.value.requireApproval)
            put("pendingCount", pending.size)
            put("device", "this iPhone or iPad")
            put("additions", partySongIds.size)
            put("now", playback.current?.let { songJson(it, guestId) } ?: JsonNull)
            put("positionMs", playback.positionMs)
            put("durationMs", playback.durationMs)
            put("isPlaying", playback.isPlaying)
            put("skipVotes", skipVoters.size)
            put("skipVotesNeeded", SKIP_VOTES_NEEDED)
            put("voted", guestId.isNotBlank() && guestId in skipVoters)
            put("queue", buildJsonArray { upcoming.forEach { add(songJson(it, guestId)) } })
        }
    }

    private suspend fun searchJson(query: String): JsonObject {
        val clean = query.trim().take(180)
        if (clean.isBlank()) return buildJsonObject {
            put("ok", true)
            put("songs", JsonArray(emptyList()))
        }
        val api = musicApi ?: error("The Music party has ended.")
        val found = withTimeout(15_000L) { api.search(clean) }
            .filter { it.uri.startsWith("youtube:") && it.partyVideoId().isNotBlank() }
            .distinctBy { it.partyVideoId() }
            .take(24)
        return gate.withLock {
            found.forEach { track ->
                foundSongs[track.partyVideoId()] = track
                if (foundSongs.size > 300) foundSongs.remove(foundSongs.keys.first())
            }
            buildJsonObject {
                put("ok", true)
                put("songs", buildJsonArray { found.forEach { add(songJson(it)) } })
            }
        }
    }

    private suspend fun addJson(payload: JsonObject): JsonObject = gate.withLock {
        val videoId = payload.value("videoId").take(128)
        val guestId = payload.value("guestId").take(64)
        val name = payload.value("name").trim().take(24)
        if (_state.value.locked) return@withLock partyError("locked")
        val track = foundSongs[videoId] ?: return@withLock partyError("unknown")
        if (guestId.isBlank()) return@withLock partyError("invalid")
        if (_state.value.requireApproval) {
            val id = NSUUID().UUIDString.take(12)
            pending[id] = IosMusicPartyRequest(id, track, guestId, name)
            publishPending()
            return@withLock buildJsonObject {
                put("ok", true)
                put("status", "pending")
                put("id", id)
            }
        }
        val host = hostProfile ?: return@withLock partyError("stopped")
        val added = withContext(Dispatchers.Main) {
            if (IosMusicPlayback.queue.any { it.uri == track.uri }) {
                false
            } else {
                IosMusicPlayback.enqueue(host, track, IosMusicSources(host))
                true
            }
        }
        if (!added) return@withLock buildJsonObject {
            put("ok", true)
            put("status", "duplicate")
        }
        recordAddition(videoId, name, guestId)
        buildJsonObject {
            put("ok", true)
            put("status", "added")
        }
    }

    private suspend fun removeJson(payload: JsonObject): JsonObject = gate.withLock {
        val videoId = payload.value("videoId").take(128)
        val guestId = payload.value("guestId").take(64)
        if (guestId.isBlank() || owners[videoId] != guestId) return@withLock partyError("denied")
        val removed = withContext(Dispatchers.Main) {
            val queue = IosMusicPlayback.queue
            val index = queue.indices.firstOrNull {
                it > IosMusicPlayback.index && queue[it].partyVideoId() == videoId
            } ?: return@withContext false
            IosMusicPlayback.removeQueued(index)
            true
        }
        if (!removed) return@withLock partyError("not_removable")
        forgetAddition(videoId)
        buildJsonObject {
            put("ok", true)
            put("status", "removed")
        }
    }

    private suspend fun voteJson(payload: JsonObject): JsonObject = gate.withLock {
        val guestId = payload.value("guestId").take(64)
        if (guestId.isBlank()) return@withLock partyError("invalid")
        val current = withContext(Dispatchers.Main) { IosMusicPlayback.current }
            ?: return@withLock partyError("no_track")
        syncVotes(current.partyVideoId())
        if (!skipVoters.add(guestId)) return@withLock buildJsonObject {
            put("ok", true)
            put("status", "already")
            put("votes", skipVoters.size)
            put("needed", SKIP_VOTES_NEEDED)
        }
        val votes = skipVoters.size
        val skipped = if (votes >= SKIP_VOTES_NEEDED) {
            val host = hostProfile
            if (host != null) withContext(Dispatchers.Main) {
                IosMusicPlayback.next(IosMusicSources(host))
                true
            } else false
        } else false
        if (skipped) skipVoters.clear()
        buildJsonObject {
            put("ok", true)
            put("status", if (skipped) "skipped" else "voted")
            put("votes", votes)
            put("needed", SKIP_VOTES_NEEDED)
        }
    }

    private fun songJson(track: IosMusicTrack, guestId: String = ""): JsonObject =
        buildJsonObject {
            put("videoId", track.partyVideoId())
            put("title", track.title)
            put("artist", track.artist)
            put("album", track.albumName.orEmpty())
            put("thumb", track.thumbnailUrl)
            put("durationText", track.duration)
            put("addedBy", addedBy[track.partyVideoId()].orEmpty())
            put("mine", guestId.isNotBlank() && owners[track.partyVideoId()] == guestId)
        }

    private fun recordAddition(videoId: String, name: String, guestId: String) {
        partySongIds += videoId
        if (name.isNotBlank()) addedBy[videoId] = name
        if (guestId.isNotBlank()) owners[videoId] = guestId
        _state.value = _state.value.copy(additions = partySongIds.size)
    }

    private fun forgetAddition(videoId: String) {
        partySongIds.remove(videoId)
        addedBy.remove(videoId)
        owners.remove(videoId)
        _state.value = _state.value.copy(additions = partySongIds.size)
    }

    private fun publishPending() {
        _state.value = _state.value.copy(pending = pending.values.toList())
    }

    private fun syncVotes(currentId: String?) {
        if (currentId == null || voteSongId != currentId) {
            voteSongId = currentId
            skipVoters.clear()
        }
    }

    private fun partyError(status: String): JsonObject = buildJsonObject {
        put("ok", false)
        put("status", status)
    }

    private fun JsonObject.value(name: String): String =
        this[name]?.jsonPrimitive?.contentOrNull.orEmpty()

    private fun IosMusicTrack.partyVideoId(): String =
        if (uri.startsWith("youtube:")) uri.removePrefix("youtube:") else id
}

@OptIn(ExperimentalForeignApi::class)
internal fun currentIosLanIpv4(): String? = memScoped {
    val head = alloc<CPointerVar<ifaddrs>>()
    if (getifaddrs(head.ptr) != 0) return null
    val first = head.value ?: return null
    try {
        var item = first
        var result: String? = null
        while (true) {
            val address = item.pointed
            val flags = address.ifa_flags.toInt()
            val socketAddress = address.ifa_addr
            if (
                result == null &&
                (flags and IFF_UP) != 0 &&
                (flags and IFF_LOOPBACK) == 0 &&
                socketAddress != null &&
                socketAddress.pointed.sa_family.toInt() == AF_INET
            ) {
                val addressBits = socketAddress.reinterpret<sockaddr_in>().pointed.sin_addr.s_addr
                    .toULong() and 0xffff_ffffuL
                // iOS device and simulator targets use little-endian ARM64, so the four network-order
                // address bytes are read from the low byte first in the in_addr integer.
                val ipv4 = (0..3).joinToString(".") { byteIndex ->
                    ((addressBits shr (byteIndex * 8)) and 0xffuL).toString()
                }
                result = ipv4.takeIf { it.isNotBlank() && !it.startsWith("127.") }
            }
            item = address.ifa_next ?: break
        }
        result
    } finally {
        freeifaddrs(first)
    }
}

@Composable
internal fun IosMusicPartyPanel(
    profile: Int,
    api: IosYouTubeMusicApi,
    onDismiss: () -> Unit,
) {
    val party by IosMusicPartyManager.state.collectAsStateWithLifecycle()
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
                    Text("Music Party", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Let guests on your local network request songs. Share the link only with people you trust.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onDismiss) { Text("Done") }
            }
            Text(
                "Keep Nuvio open while hosting. iOS can suspend the LAN page when this app moves to the background.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            party.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (!party.running) {
                Button(
                    enabled = !party.starting,
                    onClick = { IosMusicPartyManager.start(profile, api) },
                ) { Text(if (party.starting) "Starting party…" else "Start party") }
            } else {
                party.url?.let { url ->
                    Text(url, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    OutlinedButton(onClick = { clipboard.setText(AnnotatedString(url)) }) {
                        Text("Copy guest link")
                    }
                }
                IosMediaSwitchRow("Lock song requests", party.locked) {
                    IosMusicPartyManager.setLocked(it)
                }
                IosMediaSwitchRow("Approve each request", party.requireApproval) {
                    IosMusicPartyManager.setRequireApproval(it)
                }
                Text(party.additions.toString() + " songs added by guests", style = MaterialTheme.typography.bodySmall)
                party.pending.forEach { request ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            listOf(request.guestName, request.track.title)
                                .filter(String::isNotBlank)
                                .joinToString(" · "),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { IosMusicPartyManager.approve(request.id) }) { Text("Approve") }
                            TextButton(onClick = { IosMusicPartyManager.reject(request.id) }) { Text("Decline") }
                        }
                    }
                }
                TextButton(onClick = { IosMusicPartyManager.stop() }) { Text("End party") }
            }
        }
    }
}
