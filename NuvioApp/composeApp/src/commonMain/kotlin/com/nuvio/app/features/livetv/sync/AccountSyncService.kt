package com.nuvio.app.features.livetv.sync

import com.nuvio.app.core.network.ServerConfigurationRepository
import com.nuvio.app.core.network.SupabaseProvider
import com.nuvio.app.features.addons.RawHttpResponse
import com.nuvio.app.features.addons.httpRequestRaw
import com.nuvio.app.features.livetv.ForkService
import com.nuvio.sift.core.SiftSetupSync
import io.github.jan.supabase.auth.auth

/** The Nuvio sign-in and Sift's sync service, as [LiveTvCloudSync] uses them. Tests bring their own. */
internal interface AccountSyncService {
    /** The access token of [uid], or null when somebody else (or nobody) is signed in. */
    fun tokenFor(uid: String): String?

    /** Renews a sign-in that has just expired. */
    suspend fun renewSignIn(): Boolean

    suspend fun request(method: String, path: String, headers: Map<String, String>, body: String): RawHttpResponse
}

/** The real ones: the app's own sign-in, sent to `sift-addon/lib/setup.js`. */
internal object NuvioAccountSync : AccountSyncService {
    /** Only the official Nuvio server: that is the sign-in the sync service checks. */
    fun isOfficialServer(): Boolean {
        val config = ServerConfigurationRepository.active.value
        if (config.isCustom) return false
        val host = config.backendUrl.substringAfter("://").substringBefore('/').substringBefore(':')
        return host.equals("api.nuvio.tv", ignoreCase = true)
    }

    // Take the token and its owner from one session snapshot. A round that started for the
    // previous account cannot acquire the next account's token, including on a refresh retry.
    override fun tokenFor(uid: String): String? {
        if (!isOfficialServer()) return null
        val session = SupabaseProvider.client.auth.currentSessionOrNull() ?: return null
        return session.accessToken.takeIf { session.user?.id == uid && it.isNotBlank() }
    }

    override suspend fun renewSignIn(): Boolean = runCatching { SupabaseProvider.client.auth.refreshCurrentSession() }.isSuccess

    override suspend fun request(method: String, path: String, headers: Map<String, String>, body: String): RawHttpResponse =
        httpRequestRaw(
            method = method,
            url = ForkService.URL + ForkService.syncPath(path),
            headers = headers + ("apikey" to ServerConfigurationRepository.active.value.publishableKey),
            body = body,
            followRedirects = false,
            maxResponseBodyBytes = SiftSetupSync.MAX_ANSWER_BYTES,
        )
}
