package com.nuvio.app.features.player

import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.features.autosync.AutoSyncOverride
import com.nuvio.app.features.autosync.AutoSyncPlayerController
import com.nuvio.app.features.autosync.AutoSyncPreferencesRepository
import com.nuvio.app.features.sift.dubtitle.AutoDubtitle
import com.nuvio.app.features.sift.dubtitle.DubtitleStatus
import com.nuvio.app.features.sift.isSiftSpeechModelReady
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.player_subtitles_turned_off
import nuvio.composeapp.generated.resources.player_subtitles_turned_on
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

internal sealed interface SubtitleBeforeToggleOff {
    data class Internal(val index: Int) : SubtitleBeforeToggleOff
    data class Addon(val subtitle: AddonSubtitle) : SubtitleBeforeToggleOff
}

internal fun PlayerScreenRuntime.openSubtitleSyncPanel(subtitle: AddonSubtitle) {
    val controller = playerController as? AutoSyncPlayerController ?: return
    AutoSyncPreferencesRepository.ensureLoaded()
    if (!AutoSyncPreferencesRepository.preferredSubtitleAutoSyncOnStart.value) return
    if (selectedAddonSubtitle?.url != subtitle.url) return
    subtitleSyncPanel = SubtitleSyncPanelState(
        subtitleUrl = subtitle.url,
        audioSyncAvailable = controller.canSyncToAudio(subtitle.url),
        override = autoSyncOverrides[subtitle.url],
    )
}

internal fun PlayerScreenRuntime.applySubtitleSyncAction(action: SubtitleSyncAction) {
    val panel = subtitleSyncPanel ?: return
    subtitleSyncPanel = null
    val url = panel.subtitleUrl
    when (action) {
        SubtitleSyncAction.DISABLE -> autoSyncOverrides[url] = AutoSyncOverride.DISABLED
        SubtitleSyncAction.FORCE_AUDIO -> autoSyncOverrides[url] = AutoSyncOverride.AUDIO
        SubtitleSyncAction.USE_EMBEDDED,
        SubtitleSyncAction.ENABLE,
        -> autoSyncOverrides.remove(url)
    }
    playerController?.setAutoSyncOverrides(autoSyncOverrides.toMap())
    if (selectedAddonSubtitle?.url != url) return
    attachSelectedAddonSubtitleWithAutoSync(url)
}

internal val PlayerScreenRuntime.availableSubtitleTracks: List<SubtitleTrack>
    get() = serverSubtitleTracks.ifEmpty { subtitleTracks }

internal val PlayerScreenRuntime.activeSubtitleIndex: Int
    get() = if (serverSubtitleTracks.isEmpty()) {
        selectedSubtitleIndex
    } else {
        serverSubtitleTracks.firstOrNull { it.isSelected }?.index ?: -1
    }

internal fun PlayerScreenRuntime.selectBuiltInSubtitleByUser(index: Int) {
    if (serverSubtitleTracks.isNotEmpty() && index >= 0) {
        AutoDubtitle.active = false
        selectServerSubtitleTrack(index)
        return
    }
    val wasCustom = useCustomSubtitles
    AutoDubtitle.active = false
    isUserExplicitSubtitleSelection = true
    preferredSubtitleSelectionApplied = true
    selectedSubtitleIndex = index
    selectedAddonSubtitleId = null
    useCustomSubtitles = false
    persistInternalSubtitlePreference(subtitleTracks.firstOrNull { it.index == index })
    if (wasCustom) {
        playerController?.clearExternalSubtitleAndSelect(index)
    } else {
        playerController?.selectSubtitleTrack(index)
    }
    if (hasBurnedInServerSubtitle) clearServerSubtitleTrack()
}

internal fun PlayerScreenRuntime.selectAddonSubtitleByUser(addon: AddonSubtitle) {
    if (addon.url == AutoDubtitle.URL) {
        selectSiftAiCaptionsByUser()
        return
    }
    AutoDubtitle.active = false
    isUserExplicitSubtitleSelection = true
    selectedAddonSubtitleId = addon.selectionKey
    selectedSubtitleIndex = -1
    useCustomSubtitles = true
    preferredSubtitleSelectionApplied = true
    persistAddonSubtitlePreference(addon)
    attachSelectedAddonSubtitleWithAutoSync(addon.url) // AutoSync hook
    if (hasBurnedInServerSubtitle) clearServerSubtitleTrack()
}

internal fun PlayerScreenRuntime.toggleSubtitlesFromControls() {
    val selectedAddon = selectedAddonSubtitle?.takeIf { useCustomSubtitles }
    val selectedInternalIndex = activeSubtitleIndex
    if (selectedAddon != null || selectedInternalIndex >= 0) {
        subtitleBeforeToggleOff = selectedAddon?.let { SubtitleBeforeToggleOff.Addon(it) }
            ?: SubtitleBeforeToggleOff.Internal(selectedInternalIndex)
        selectBuiltInSubtitleByUser(-1)
        showSubtitleToggleToast(Res.string.player_subtitles_turned_off)
        return
    }
    val restored = when (val previous = subtitleBeforeToggleOff) {
        is SubtitleBeforeToggleOff.Addon -> (addonSubtitles + AutoDubtitle.addonSubtitle(DubtitleStatus.isAnimeContent))
            .firstOrNull { it.url == previous.subtitle.url }
            ?.also { selectAddonSubtitleByUser(it) } != null
        is SubtitleBeforeToggleOff.Internal -> availableSubtitleTracks
            .any { it.index == previous.index }
            .also { found -> if (found) selectBuiltInSubtitleByUser(previous.index) }
        null -> false
    }
    subtitleBeforeToggleOff = null
    if (restored) {
        showSubtitleToggleToast(Res.string.player_subtitles_turned_on)
    } else {
        refreshTracks()
        showSubtitleModal = true
    }
}

private fun PlayerScreenRuntime.showSubtitleToggleToast(message: StringResource) {
    scope.launch { NuvioToastController.show(getString(message)) }
}

/** Turns on AI Live Captions (non-anime) or the auto-generated dubtitle (anime) as the subtitle. */
internal fun PlayerScreenRuntime.selectSiftAiCaptionsByUser() {
    if (!isSiftSpeechModelReady()) {
        NuvioToastController.show("Download the English speech model in Settings → Nuvio Sift first")
        return
    }
    isUserExplicitSubtitleSelection = true
    selectedAddonSubtitleId = AutoDubtitle.addonSubtitle(DubtitleStatus.isAnimeContent).selectionKey
    selectedSubtitleIndex = -1
    useCustomSubtitles = true
    preferredSubtitleSelectionApplied = true
    AutoDubtitle.active = true
    playerController?.clearExternalSubtitleAndSelect(-1)
    if (hasBurnedInServerSubtitle) clearServerSubtitleTrack()
    NuvioToastController.show(
        if (DubtitleStatus.isAnimeContent) "Auto-generated dubtitle active (AI look-ahead)" else "AI Live Captions active (look-ahead)",
    )
}
