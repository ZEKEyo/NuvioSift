package com.nuvio.app.features.livetv.record

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** Recordings kept on a shared network folder aren't read on the PC yet. */
internal actual object NetworkLibraryPlatform {
    private fun unsupported(): Nothing = throw UnsupportedOperationException("Network folders aren't available on this PC yet")

    actual val available: Boolean = false
    actual suspend fun list(config: NetworkFolderConfig): Map<String, String> = unsupported()
    actual fun playUrl(config: NetworkFolderConfig, id: String): String = unsupported()
    actual suspend fun delete(config: NetworkFolderConfig, id: String): Unit = unsupported()
    actual suspend fun rename(config: NetworkFolderConfig, rec: LiveTvRecording, title: String, isCurrent: () -> Boolean): String =
        unsupported()
    actual fun configChanged(config: NetworkFolderConfig?) = Unit
    actual fun describe(e: Throwable, config: NetworkFolderConfig): String = e.message ?: "The network folder can't be reached"
    actual suspend fun test(config: NetworkFolderConfig, onVpnWait: () -> Unit): String? =
        "Network folders aren't available on this PC yet"
    actual fun search(): Flow<NetworkSearchState> = emptyFlow()
    actual suspend fun letPastVpn(host: String, onVpnWait: () -> Unit) = Unit
    actual suspend fun shares(host: String, username: String, password: String): List<SmbShare> = unsupported()
    actual suspend fun folders(config: NetworkFolderConfig): List<String> = unsupported()
    actual suspend fun makeFolder(config: NetworkFolderConfig, name: String): Unit = unsupported()
    actual suspend fun publish(
        config: NetworkFolderConfig,
        rec: LiveTvRecording,
        localPath: String,
        onProgress: (Float) -> Unit,
    ): String = unsupported()
}
