package com.nuvio.app.features.audiosync

import co.touchlab.kermit.Logger
import com.nuvio.app.features.autosync.AutoSyncMpvAudioFallback
import com.nuvio.app.features.autosync.DesktopAutoSyncMpvPlatform
import com.nuvio.app.features.player.desktop.NativePlayerController
import kotlinx.coroutines.CoroutineScope

private val audioSyncLog = Logger.withTag("NuvioAudioSync")
private val audioSyncUrl = Regex("""https?://[^\s]+""")

internal fun createDesktopAudioSyncFallback(
    scope: CoroutineScope,
    controller: NativePlayerController,
    sourceUrl: String,
    sourceHeaders: Map<String, String>,
    getSubtitleHeaders: (String) -> Map<String, String>,
    // Not the player directly: these go through Sift, which censors the text and mutes by it.
    showSubtitle: (String) -> Unit,
    setDelayMs: (Int) -> Unit,
): AutoSyncMpvAudioFallback? {
    ensureAudioSyncInitialized()
    if (!AudioSyncSettings.fallbackEnabled.value) return null
    val host = object : MpvSpotAudioSyncHost {
        override fun positionMs(): Long = controller.snapshot().positionMs

        override fun durationMs(): Long = controller.snapshot().durationMs

        override fun isPlaying(): Boolean = controller.snapshot().isPlaying

        override fun selectedAudioLanguage(): String? =
            controller.getAudioTracks().firstOrNull { it.isSelected }?.language?.takeIf { it.isNotBlank() }

        override fun replaceSubtitle(replacedUrl: String, path: String) {
            showSubtitle(path)
        }

        override fun setSubtitleDelayMs(delayMs: Int) {
            setDelayMs(delayMs)
        }

        override suspend fun writeSubtitleFile(fileName: String, stalePrefix: String, content: String): String? =
            DesktopAutoSyncMpvPlatform.writeSubtitleFile(fileName, stalePrefix, content)
    }
    return MpvSpotAudioSyncFallback(
        scope = scope,
        host = host,
        reader = LibmpvSpotReader,
        recognizers = DesktopAudioSyncRecognizers,
        sourceUrl = sourceUrl,
        sourceHeaders = sourceHeaders,
        getSubtitleHeaders = getSubtitleHeaders,
        log = { message -> audioSyncLog.d { audioSyncUrl.replace(message, "<url>") } },
    )
}
