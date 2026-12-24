package com.nuvio.app.features.livetv.stalker

import com.nuvio.app.features.livetv.data.CivilTime
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.data.LiveTvKeys
import com.nuvio.app.features.livetv.data.ZoneFinder
import com.nuvio.app.features.livetv.model.LiveTvClock
import com.nuvio.app.features.livetv.model.PlaylistSource
import com.nuvio.app.features.profiles.ProfilePinCrypto
import com.nuvio.stalker.*
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.atomicfu.atomic
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.livetv_stalker_err_account_blocked
import nuvio.composeapp.generated.resources.livetv_stalker_err_ambiguous_files
import nuvio.composeapp.generated.resources.livetv_stalker_err_auth_failed
import nuvio.composeapp.generated.resources.livetv_stalker_err_auth_required
import nuvio.composeapp.generated.resources.livetv_stalker_err_connection_failed_generic
import nuvio.composeapp.generated.resources.livetv_stalker_err_device_auth
import nuvio.composeapp.generated.resources.livetv_stalker_err_engine
import nuvio.composeapp.generated.resources.livetv_stalker_err_guide_timezone
import nuvio.composeapp.generated.resources.livetv_stalker_err_invalid_config
import nuvio.composeapp.generated.resources.livetv_stalker_err_invalid_response
import nuvio.composeapp.generated.resources.livetv_stalker_err_link_unavailable
import nuvio.composeapp.generated.resources.livetv_stalker_err_network
import nuvio.composeapp.generated.resources.livetv_stalker_err_pagination
import nuvio.composeapp.generated.resources.livetv_stalker_err_route_mismatch
import nuvio.composeapp.generated.resources.livetv_stalker_err_save_failed
import nuvio.composeapp.generated.resources.livetv_stalker_err_stale_session
import nuvio.composeapp.generated.resources.livetv_stalker_err_timed_out
import nuvio.composeapp.generated.resources.livetv_stalker_err_too_large
import nuvio.composeapp.generated.resources.livetv_stalker_err_unsupported
import nuvio.composeapp.generated.resources.livetv_stalker_err_update_failed
import nuvio.composeapp.generated.resources.livetv_stalker_err_vpn_protection
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import nuvio.composeapp.generated.resources.livetv_stalker_err_account_blocked
import nuvio.composeapp.generated.resources.livetv_stalker_err_ambiguous_files
import nuvio.composeapp.generated.resources.livetv_stalker_err_auth_failed
import nuvio.composeapp.generated.resources.livetv_stalker_err_auth_required
import nuvio.composeapp.generated.resources.livetv_stalker_err_connection_failed_generic
import nuvio.composeapp.generated.resources.livetv_stalker_err_device_auth
import nuvio.composeapp.generated.resources.livetv_stalker_err_engine
import nuvio.composeapp.generated.resources.livetv_stalker_err_guide_timezone
import nuvio.composeapp.generated.resources.livetv_stalker_err_invalid_config
import nuvio.composeapp.generated.resources.livetv_stalker_err_invalid_response
import nuvio.composeapp.generated.resources.livetv_stalker_err_link_unavailable
import nuvio.composeapp.generated.resources.livetv_stalker_err_network
import nuvio.composeapp.generated.resources.livetv_stalker_err_pagination
import nuvio.composeapp.generated.resources.livetv_stalker_err_route_mismatch
import nuvio.composeapp.generated.resources.livetv_stalker_err_save_failed
import nuvio.composeapp.generated.resources.livetv_stalker_err_stale_session
import nuvio.composeapp.generated.resources.livetv_stalker_err_timed_out
import nuvio.composeapp.generated.resources.livetv_stalker_err_too_large
import nuvio.composeapp.generated.resources.livetv_stalker_err_unsupported
import nuvio.composeapp.generated.resources.livetv_stalker_err_update_failed
import nuvio.composeapp.generated.resources.livetv_stalker_err_vpn_protection

/** One in-memory session per configured source and network route. Never stores temporary links. */
internal object StalkerGateway {
    private data class Session(val config: StalkerConfig, val route: String, val client: StalkerClient) {
        val active = atomic(true)
    }
    private val mutex = Mutex()
    private val sessions = mutableMapOf<String, Session>()

    /** Display wording for a Stalker failure, resolved to the user's language at the call site. */
    data class StalkerErrorText(val res: StringResource, val args: List<Any> = emptyList()) {
        suspend fun resolve(): String = if (args.isEmpty()) getString(res) else getString(res, *args.toTypedArray())
    }

    /** Same classification as [safeUpdateError], but as a resource to resolve where shown. */
    fun safeUpdateErrorRes(failure: Throwable): StalkerErrorText {
        if (failure is StalkerException) return errorRes(failure.error)
        val msg = failure.message
        if (msg == StalkerPlaybackSupport.ROUTING) return StalkerErrorText(Res.string.livetv_stalker_err_vpn_protection)
        if (msg == StalkerPlaybackSupport.ROUTE_MISMATCH) return StalkerErrorText(Res.string.livetv_stalker_err_route_mismatch)
        if (msg == StalkerPlaybackSupport.ENGINE) return StalkerErrorText(Res.string.livetv_stalker_err_engine)
        val kind = failure::class.simpleName.orEmpty()
        return when {
            kind == "UnknownHostException" || kind == "ConnectException" || kind == "UnresolvedAddressException" ->
                StalkerErrorText(Res.string.livetv_stalker_err_network)
            kind.contains("Timeout") -> StalkerErrorText(Res.string.livetv_stalker_err_timed_out)
            kind == "FileNotFoundException" -> StalkerErrorText(Res.string.livetv_stalker_err_save_failed)
            kind.endsWith("IOException") || kind.endsWith("SocketException") -> StalkerErrorText(Res.string.livetv_stalker_err_connection_failed_generic)
            else -> StalkerErrorText(Res.string.livetv_stalker_err_update_failed, listOf(kind.ifBlank { "error" }))
        }
    }

    /** Same classification as [safeUpdateError], resolved now (call from a coroutine). */
    suspend fun safeUpdateErrorText(failure: Throwable): String = safeUpdateErrorRes(failure).resolve()

    private fun errorRes(error: StalkerError): StalkerErrorText = when (error) {
        StalkerError.INVALID_CONFIG -> StalkerErrorText(Res.string.livetv_stalker_err_invalid_config)
        StalkerError.NETWORK -> StalkerErrorText(Res.string.livetv_stalker_err_network)
        StalkerError.INVALID_RESPONSE -> StalkerErrorText(Res.string.livetv_stalker_err_invalid_response)
        StalkerError.AUTHENTICATION_REQUIRED -> StalkerErrorText(Res.string.livetv_stalker_err_auth_required)
        StalkerError.ACCOUNT_BLOCKED -> StalkerErrorText(Res.string.livetv_stalker_err_account_blocked)
        StalkerError.DEVICE_AUTH_REQUIRED -> StalkerErrorText(Res.string.livetv_stalker_err_device_auth)
        StalkerError.AUTHENTICATION_FAILED -> StalkerErrorText(Res.string.livetv_stalker_err_auth_failed)
        StalkerError.UNSUPPORTED -> StalkerErrorText(Res.string.livetv_stalker_err_unsupported)
        StalkerError.AMBIGUOUS_MEDIA_FILES -> StalkerErrorText(Res.string.livetv_stalker_err_ambiguous_files)
        StalkerError.PAGINATION_FAILED -> StalkerErrorText(Res.string.livetv_stalker_err_pagination)
        StalkerError.TOO_LARGE -> StalkerErrorText(Res.string.livetv_stalker_err_too_large)
        StalkerError.STALE_SESSION -> StalkerErrorText(Res.string.livetv_stalker_err_stale_session)
        StalkerError.LINK_UNAVAILABLE -> StalkerErrorText(Res.string.livetv_stalker_err_link_unavailable)
        StalkerError.GUIDE_TIMEZONE_UNSUPPORTED -> StalkerErrorText(Res.string.livetv_stalker_err_guide_timezone)
    }

    /**
     * What went wrong updating a Stalker portal (channels, guide, movies, series), safe to show
     * and share. Other errors can carry file names made from the account, web addresses or
     * server text, so only the portal's own fixed messages are passed through.
     */
    fun safeUpdateError(failure: Throwable): String {
        if (failure is StalkerException) return failure.message.orEmpty()
        val msg = failure.message
        if (msg == StalkerPlaybackSupport.ROUTING || msg == StalkerPlaybackSupport.ROUTE_MISMATCH ||
            msg == StalkerPlaybackSupport.ENGINE) return msg
        val kind = failure::class.simpleName.orEmpty()
        return when {
            kind == "UnknownHostException" || kind == "ConnectException" || kind == "UnresolvedAddressException" ->
                "The Stalker portal could not be reached."
            kind.contains("Timeout") -> "The Stalker portal took too long to answer. Try again later."
            kind == "FileNotFoundException" -> "The portal's data couldn't be saved on this device. Try again."
            kind.endsWith("IOException") || kind.endsWith("SocketException") -> "The connection to the Stalker portal failed. Try again."
            else -> "The Stalker portal couldn't be updated (${kind.ifBlank { "error" }}). Try again."
        }
    }

    suspend fun client(source: PlaylistSource): StalkerClient {
        ensureCurrent(source)
        val config = source.stalker?.takeIf { source.isStalker }
            ?: throw StalkerException(StalkerError.INVALID_CONFIG)
        val route = stalkerRouteIdentity()
        return mutex.withLock {
            ensureCurrent(source)
            sessions[source.id]?.let { old ->
                if (old.config == config && old.route == route) return@withLock old.client
                sessions.remove(source.id)
                if (sessions.values.none { it === old }) { old.active.value = false; old.client.invalidate() }
            }
            sessions.values.firstOrNull { it.config == config && it.route == route && it.active.value }?.let { shared ->
                sessions[source.id] = shared
                return@withLock shared.client
            }
            StalkerClient(config, object : StalkerStreamingGuideTransport {
                override suspend fun get(url: String, headers: Map<String, String>): StalkerHttpResponse {
                    ensureIdentityCurrent(config)
                    if (stalkerRouteIdentity() != route) throw StalkerException(StalkerError.STALE_SESSION)
                    return stalkerHttpGet(url, headers, route).also { ensureIdentityCurrent(config) }
                }

                override suspend fun getGuide(url: String, headers: Map<String, String>, onRow: (String?, StalkerGuideRow) -> Unit): StalkerGuideHttpResponse {
                    ensureIdentityCurrent(config)
                    if (stalkerRouteIdentity() != route) throw StalkerException(StalkerError.STALE_SESSION)
                    return stalkerHttpGuide(url, headers, route, onRow).also { ensureIdentityCurrent(config) }
                }
            }, LiveTvClock::nowMs, ::parsePortalTime).also {
                sessions[source.id] = Session(config, route, it)
            }
        }
    }

    /** Call before publishing changed/removed source data. A retired session cannot return links. */
    suspend fun invalidateSource(sourceId: String) = mutex.withLock {
        sessions.remove(sourceId)?.let { removed ->
            if (sessions.values.none { it === removed }) { removed.active.value = false; removed.client.invalidate() }
        }
        Unit
    }

    suspend fun sourceChanged(sourceId: String) = invalidateSource(sourceId)

    fun ensureCurrent(source: PlaylistSource) {
        val latest = LiveTvPreferences.currentPlaylists().firstOrNull { it.id == source.id && it.enabled && it.isStalker }
        if (latest?.stalker != source.stalker || latest == null) throw StalkerException(StalkerError.STALE_SESSION)
    }

    private fun ensureIdentityCurrent(config: StalkerConfig) {
        if (LiveTvPreferences.currentPlaylists().none { it.enabled && it.isStalker && it.stalker == config })
            throw StalkerException(StalkerError.STALE_SESSION)
    }

    fun sourceIdentity(source: PlaylistSource): String = source.stalker?.let {
        ProfilePinCrypto.sha256Hex(it.toJson().toString())
    } ?: throw StalkerException(StalkerError.INVALID_CONFIG)

    /** Resolve before MIME inference and the player's normal VPN gate; suitable for every player. */
    suspend fun resolve(sourceId: String, ref: StalkerStreamRef, probeMimeType: Boolean = true): StalkerPlaybackStream {
        val source = LiveTvPreferences.currentPlaylists().firstOrNull { it.id == sourceId && it.enabled && it.isStalker }
            ?: throw StalkerException(StalkerError.STALE_SESSION)
        val config = source.stalker ?: throw StalkerException(StalkerError.INVALID_CONFIG)
        checkPermission(source, ref)
        if (ref.sourceIdentity == null || ref.sourceIdentity != sourceIdentity(source)) throw StalkerException(StalkerError.STALE_SESSION)
        val client = client(source)
        val route = stalkerRouteIdentity()
        val stream = client.resolve(ref)
        val authorization = client.mediaAuthorization()
        val session = mutex.withLock { sessions[sourceId]?.takeIf { it.client === client } }
            ?: throw StalkerException(StalkerError.STALE_SESSION)
        val latest = LiveTvPreferences.currentPlaylists().firstOrNull { it.id == sourceId && it.enabled && it.isStalker }
        if (latest?.stalker != source.stalker || stalkerRouteIdentity() != route)
            throw StalkerException(StalkerError.STALE_SESSION)
        stalkerCheckMediaRoute(stream.url, route, config.portalUrl)
        ensureCurrent(source)
        LiveTvPreferences.currentPlaylists().firstOrNull { it.id == sourceId }?.let { checkPermission(it, ref) }
            ?: throw StalkerException(StalkerError.STALE_SESSION)
        val prepared = LiveTvPreferences.withCurrentPlaylist(source) {
        val lastVerifiedSources = atomic(LiveTvPreferences.rawData.value[LiveTvKeys.playlists])
        StalkerPlaybackStream(stream.url, stream.headers, StalkerMediaPolicy(authorization, route, config.portalUrl,
            requireHttps = stream.url.startsWith("https://", true)) {
            if (!session.active.value) false else {
                val currentSources = LiveTvPreferences.rawData.value[LiveTvKeys.playlists]
                if (currentSources == lastVerifiedSources.value) true else {
                    val allowed = LiveTvPreferences.currentPlaylists().any {
                        it.id == source.id && it.enabled && it.isStalker && it.stalker == source.stalker &&
                            (if (ref.kind == StalkerContentKind.LIVE || ref.kind == StalkerContentKind.ARCHIVE) it.importLive else it.importVod)
                    }
                    if (allowed) lastVerifiedSources.value = currentSources
                    allowed
                }
            }
        })
        }
        val streamType = if (probeMimeType) stalkerProbeStreamType(prepared.url, prepared.mediaPolicy) else null
        return LiveTvPreferences.withCurrentPlaylist(source) { prepared.copy(streamType = streamType) }
    }

    private fun checkPermission(source: PlaylistSource, ref: StalkerStreamRef) {
        val allowed = when (ref.kind) {
            StalkerContentKind.LIVE, StalkerContentKind.ARCHIVE -> source.importLive
            StalkerContentKind.VOD, StalkerContentKind.SERIES -> source.importVod
        }
        if (!source.enabled || !allowed) throw StalkerException(StalkerError.STALE_SESSION)
    }

    /** Cache locator only. Commands and account identity never appear in generic player URLs. */
    fun locator(sourceId: String, ref: StalkerStreamRef): String =
        "stalker://${sourceId.encodeURLParameter()}/${ref.kind.name.lowercase()}/${ref.providerId.encodeURLParameter()}"

    fun isLocator(url: String): Boolean = url.startsWith("stalker:", ignoreCase = true)

    internal fun parsePortalTime(text: String, timezone: String): Long? {
        if (!ZoneFinder.isKnown(timezone)) return null
        val values = PORTAL_TIME
            .matchEntire(text.trim())?.groupValues?.drop(1)?.map { it.toIntOrNull() ?: return null } ?: return null
        val (year, month, day, hour, minute) = values
        val second = values[5]
        if (month !in 1..12 || day !in 1..31 || hour !in 0..23 || minute !in 0..59 || second !in 0..59) return null
        val epoch = CivilTime.toEpochMs(year, month, day, hour, minute, second, timezone)
        return epoch.takeIf { CivilTime.at(it, timezone) == CivilTime(year, month, day, hour, minute, second) }
    }

    private val PORTAL_TIME = Regex("""^(\d{4})-(\d{2})-(\d{2})[ T](\d{2}):(\d{2}):(\d{2})$""")
}

/** Android implements these with the existing fail-closed VPN transport, never a direct fallback. */
internal expect suspend fun stalkerRouteIdentity(): String
internal expect suspend fun stalkerHttpGet(url: String, headers: Map<String, String>, route: String): StalkerHttpResponse
internal expect suspend fun stalkerHttpGuide(url: String, headers: Map<String, String>, route: String, onRow: (String?, StalkerGuideRow) -> Unit): StalkerGuideHttpResponse
internal expect suspend fun stalkerCheckMediaRoute(url: String, route: String, portalUrl: String)
internal expect fun stalkerCheckRouteNow(route: String, portalUrl: String?, actualUrl: String)
internal expect suspend fun stalkerProbeStreamType(url: String, policy: StalkerMediaPolicy): String?

/** Ephemeral request context, passed separately from headers and never persisted or exported. */
class StalkerMediaPolicy internal constructor(
    private val authorization: StalkerMediaAuthorization,
    private val route: String,
    private val portalUrl: String? = null,
    private val requireHttps: Boolean = false,
    private val stillCurrent: () -> Boolean,
) {
    /** Android installs one protected connection pool per context, never per HLS piece. */
    internal val platformTransport = atomic<Any?>(null)
    override fun toString(): String = "StalkerMediaPolicy(<redacted>)"
    fun headersFor(actualUrl: String): Map<String, String> {
        if (requireHttps && !actualUrl.startsWith("https://", true)) throw StalkerException(StalkerError.LINK_UNAVAILABLE)
        if (!stillCurrent()) throw StalkerException(StalkerError.STALE_SESSION)
        stalkerCheckRouteNow(route, portalUrl, actualUrl)
        return authorization.headersFor(actualUrl)
    }
}

internal data class StalkerPlaybackStream(val url: String, val headers: Map<String, String>, val mediaPolicy: StalkerMediaPolicy, val streamType: String? = null) {
    override fun toString(): String = "StalkerPlaybackStream(<redacted>)"
}
