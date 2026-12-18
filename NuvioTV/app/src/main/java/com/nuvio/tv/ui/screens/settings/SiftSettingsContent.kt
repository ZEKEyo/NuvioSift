package com.nuvio.tv.ui.screens.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.core.sift.SiftDiagnostics
import com.nuvio.tv.core.sift.SiftShowKnowledge
import com.nuvio.tv.core.sift.SiftStorage
import com.nuvio.tv.data.local.PlayerPreference
import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.launch

@Composable
fun SiftSettingsContent(
    initialFocusRequester: FocusRequester? = null,
    viewModel: PlaybackSettingsViewModel = hiltViewModel()
) {
    val playerSettings by viewModel.playerSettings.collectAsStateWithLifecycle(initialValue = PlayerSettings())
    val style = playerSettings.subtitleStyle
    val enabled = playerSettings.playerPreference != PlayerPreference.EXTERNAL
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    com.nuvio.tv.ui.screens.player.audiosync.AudioSyncFallback.initialize(context)
    val speechModel by com.nuvio.tv.ui.screens.player.audiosync.SubtitleSyncStatus.speechModel.collectAsStateWithLifecycle()
    var storageRefresh by remember { mutableIntStateOf(0) }
    val storage = remember(storageRefresh, speechModel.proDownloaded, speechModel.compactDownloaded, speechModel.downloading) {
        SiftStorage.snapshot(context)
    }
    val onUpdate: PlaybackSettingsUpdate = remember(viewModel, coroutineScope) {
        { block -> coroutineScope.launch { viewModel.block() } }
    }
    val listState = rememberLazyListState()

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
        ) {
            item(key = "sift_header") {
                SettingsDetailHeader(
                    title = "Nuvio Sift",
                    subtitle = "Profanity filter, Dubtitles, anime dub sources, and diagnostics"
                )
            }

            // 1. Quick Setup
            item(key = "sift_quick_setup") {
                SettingsGroupCard(modifier = Modifier.fillMaxWidth(), title = "Quick Setup") {
                    SettingsActionRow(
                        title = "Use recommended settings",
                        subtitle = "Turns on Remove Profanity, Listen to everything, Head start, anime profanity off, " +
                            "anime-only dubtitles (80%+ auto-switch), anime dub sources, last-used memory, and audio subtitle sync.",
                        onClick = {
                            com.nuvio.tv.ui.screens.player.audiosync.AudioSyncSettings.setFallbackEnabled(true)
                            com.nuvio.tv.ui.screens.player.audiosync.AudioSyncSettings.setSamplingMode(
                                com.nuvio.tv.ui.screens.player.audiosync.AudioSamplingMode.HIGH,
                            )
                            onUpdate {
                                setCleanSwears(true)
                                setCleanSwearsListen(true)
                                setCleanSwearsListenAll(true)
                                setSiftExpectSwears(true)
                                setSiftNoisyWholeLine(false)
                                setSiftVerifyMutes(false)
                                setSiftHeadStart(true)
                                setSiftDisableProfanityForAnime(true)
                                setSubtitlesPerAddon(0)
                                setSiftDubtitles(true)
                                setSiftDubtitlesAnimeOnly(true)
                                setSiftDubtitleAutoSwitch(true)
                                setSiftShareAiDubtitles(true)
                                setSiftPreferDubSources(true)
                                setSiftLastUsed(true)
                                setSiftShowPresumedIncorrectSubtitles(false)
                            }
                            Toast.makeText(context, "Recommended Nuvio Sift settings applied", Toast.LENGTH_SHORT).show()
                        },
                        enabled = enabled,
                        modifier = if (initialFocusRequester != null) {
                            Modifier.focusRequester(initialFocusRequester)
                        } else {
                            Modifier
                        }
                    )
                    val proDownloading = speechModel.downloading && speechModel.downloadingTier == "pro"
                    SettingsActionRow(
                        title = "Parakeet Pro speech model (${speechModel.proSizeMb} MB · Recommended)",
                        subtitle = when {
                            proDownloading -> "Downloading Parakeet Pro… ${(speechModel.progress * 100).toInt()}%"
                            speechModel.proDownloaded -> "Active unified model with native punctuation & high accuracy. Replaces the 74 MB Compact model completely."
                            speechModel.error != null && speechModel.downloadingTier == null -> "Last download failed (${speechModel.error}). Click to retry."
                            !speechModel.supported -> "Speech model not available on this device."
                            else -> "Single unified model for AI dubtitles, dubtitle matching, and profanity muting. Native punctuation & capitalization."
                        },
                        value = when {
                            proDownloading -> "${(speechModel.progress * 100).toInt()}%"
                            speechModel.proDownloaded -> "Active · Delete"
                            else -> "Download"
                        },
                        enabled = enabled && speechModel.supported && !speechModel.downloading,
                        onClick = {
                            if (speechModel.proDownloaded) {
                                com.nuvio.tv.ui.screens.player.audiosync.SubtitleSyncStatus.modelActions?.deletePro()
                                storageRefresh++
                            } else {
                                com.nuvio.tv.ui.screens.player.audiosync.SubtitleSyncStatus.modelActions?.downloadPro()
                            }
                        }
                    )
                    val compactDownloading = speechModel.downloading && speechModel.downloadingTier == "compact"
                    SettingsActionRow(
                        title = "Zipformer Compact speech model (${speechModel.compactSizeMb} MB · Lightweight)",
                        subtitle = when {
                            compactDownloading -> "Downloading Compact model… ${(speechModel.progress * 100).toInt()}%"
                            speechModel.compactDownloaded && speechModel.proDownloaded -> "Installed, but unused while Parakeet Pro is active. Safe to delete to free 74 MB."
                            speechModel.compactDownloaded -> "Active lightweight fallback model (best for 2 GB TV boxes). Upgrade to Parakeet Pro above for much better AI dubtitles."
                            !speechModel.supported -> "Speech model not available on this device."
                            else -> "Smaller fallback model for 2 GB TV boxes. Not needed if Parakeet Pro is installed."
                        },
                        value = when {
                            compactDownloading -> "${(speechModel.progress * 100).toInt()}%"
                            speechModel.compactDownloaded && !speechModel.proDownloaded -> "Active · Delete"
                            speechModel.compactDownloaded -> "Delete"
                            else -> "Download"
                        },
                        enabled = enabled && speechModel.supported && !speechModel.downloading,
                        onClick = {
                            if (speechModel.compactDownloaded) {
                                com.nuvio.tv.ui.screens.player.audiosync.SubtitleSyncStatus.modelActions?.deleteCompact()
                                storageRefresh++
                            } else {
                                com.nuvio.tv.ui.screens.player.audiosync.SubtitleSyncStatus.modelActions?.downloadCompact()
                            }
                        }
                    )
                }
            }

            // 2. Profanity Filter
            item(key = "sift_profanity") {
                SettingsGroupCard(modifier = Modifier.fillMaxWidth(), title = "Profanity Filter") {
                    SettingsToggleRow(
                        title = "Remove Profanity",
                        subtitle = "Shows profanity in any subtitle as **** and mutes it in the audio. " +
                            "Without the options below, the whole subtitle line is muted. Recommended: on.",
                        checked = style.cleanSwears,
                        onToggle = { onUpdate { setCleanSwears(!style.cleanSwears) } },
                        enabled = enabled
                    )
                    SettingsToggleRow(
                        title = "Listen to the audio",
                        subtitle = "Listens a few seconds ahead on the TV itself and mutes only the profanity word, not the whole " +
                            "line. Needs the English speech model (Audio sync). Recommended: on. Moderate processing.",
                        checked = style.cleanSwearsListen,
                        onToggle = { onUpdate { setCleanSwearsListen(!style.cleanSwearsListen) } },
                        enabled = enabled && style.cleanSwears
                    )
                    SettingsToggleRow(
                        title = "Listen to everything",
                        subtitle = "Transcribes all dialogue, so it also mutes profanity the subtitles leave out and works with " +
                            "subtitles off. Heavy: may cause stutter on 2 GB devices. Recommended: off unless needed.",
                        checked = style.cleanSwearsListenAll,
                        onToggle = { onUpdate { setCleanSwearsListenAll(!style.cleanSwearsListenAll) } },
                        enabled = enabled && style.cleanSwears && style.cleanSwearsListen
                    )
                    SettingsToggleRow(
                        title = "Listen for expected profanity",
                        subtitle = "Tells the speech model which profanity the subtitle says is coming, so shouted or noisy ones are " +
                            "caught. Slightly more processing. Recommended: on; turn off if playback struggles. Applies next video.",
                        checked = style.siftExpectSwears,
                        onToggle = { onUpdate { setSiftExpectSwears(!style.siftExpectSwears) } },
                        enabled = enabled && style.cleanSwears && style.cleanSwearsListen
                    )
                    SettingsToggleRow(
                        title = "Play it safe in noisy scenes",
                        subtitle = "When a crowd or loud music hides where profanity lands, mutes the whole short line so nothing " +
                            "slips through. Off: mutes a best guess, keeping more words but sometimes missing. Recommended: on.",
                        checked = style.siftNoisyWholeLine,
                        onToggle = { onUpdate { setSiftNoisyWholeLine(!style.siftNoisyWholeLine) } },
                        enabled = enabled && style.cleanSwears && style.cleanSwearsListen
                    )
                    SettingsToggleRow(
                        title = "Double-check mutes",
                        subtitle = "Listens again to each muted spot with the mute applied: profanity still heard gets muted, " +
                            "a cut-off neighbouring word is kept. Very heavy: doubles speech work; may fall behind in " +
                            "profanity-heavy films on 2-3 GB devices. Recommended: off. Applies next video.",
                        checked = style.siftVerifyMutes,
                        onToggle = { onUpdate { setSiftVerifyMutes(!style.siftVerifyMutes) } },
                        enabled = enabled && style.cleanSwears && style.cleanSwearsListen
                    )
                    SettingsToggleRow(
                        title = "Give Sift a head start",
                        subtitle = "After you press play, skip or seek, waits up to 8 s before playing so Sift has heard the " +
                            "next few lines; profanity right after a jump is then caught instead of guessed. Warning: adds that " +
                            "wait every time you move around in the video. Recommended: off.",
                        checked = style.siftHeadStart,
                        onToggle = { onUpdate { setSiftHeadStart(!style.siftHeadStart) } },
                        enabled = enabled && style.cleanSwears && style.cleanSwearsListen
                    )
                    SettingsToggleRow(
                        title = "Disable profanity filter for anime",
                        subtitle = "Turns off profanity censoring and muting on anime. Dubtitles and AI Auto-Dubtitle run independently and are never affected by profanity settings.",
                        checked = style.siftDisableProfanityForAnime,
                        onToggle = { onUpdate { setSiftDisableProfanityForAnime(!style.siftDisableProfanityForAnime) } },
                        enabled = enabled && style.cleanSwears
                    )
                }
            }

            // 3. Dubtitles & Subtitles
            item(key = "sift_dubtitles") {
                SettingsGroupCard(modifier = Modifier.fillMaxWidth(), title = "Dubtitles & Subtitles") {
                    SettingsActionRow(
                        title = "Dubtitle status & requirements",
                        subtitle = when {
                            speechModel.downloading -> "Downloading speech model (${(speechModel.progress * 100).toInt()}%)… Profanity Filter is NOT required."
                            speechModel.downloaded -> "Ready (${speechModel.activeModelName}). Works completely on its own — Profanity Filter and Audio Sync can both be OFF."
                            !speechModel.supported -> "Speech model not available on this device."
                            else -> "Only needs a speech model (Profanity Filter and Audio Sync are NOT required). Click to download now."
                        },
                        value = when {
                            speechModel.downloading -> "${(speechModel.progress * 100).toInt()}%"
                            speechModel.downloaded -> "Ready"
                            else -> "Download"
                        },
                        enabled = enabled && speechModel.supported && !speechModel.downloading && !speechModel.downloaded,
                        onClick = {
                            if (!speechModel.downloaded) {
                                com.nuvio.tv.ui.screens.player.audiosync.SubtitleSyncStatus.modelActions?.download()
                            }
                        }
                    )
                    SettingsToggleRow(
                        title = "Find dubtitles",
                        subtitle = "With English audio (a dub), compares built-in and addon English subtitles against spoken dialogue (plus enables AI Auto-generated dubtitle). Independent of Profanity Filter.",
                        checked = style.siftDubtitles,
                        onToggle = { onUpdate { setSiftDubtitles(!style.siftDubtitles) } },
                        enabled = enabled
                    )
                    SettingsToggleRow(
                        title = "Only match dubtitles on anime",
                        subtitle = "Skips dubtitle hunting and the corner progress meter on live-action movies and non-anime shows. Recommended: on.",
                        checked = style.siftDubtitlesAnimeOnly,
                        onToggle = { onUpdate { setSiftDubtitlesAnimeOnly(!style.siftDubtitlesAnimeOnly) } },
                        enabled = enabled && style.siftDubtitles
                    )
                    SettingsToggleRow(
                        title = "Auto-switch to best dubtitle",
                        subtitle = "When a subtitle matches the dub at 80% or more, switches " +
                            "to it and fixes its timing, with a notice. Pick another subtitle to go back. Recommended: on.",
                        checked = style.siftDubtitleAutoSwitch,
                        onToggle = { onUpdate { setSiftDubtitleAutoSwitch(!style.siftDubtitleAutoSwitch) } },
                        enabled = enabled && style.siftDubtitles
                    )
                    SettingsToggleRow(
                        title = "Save & share AI dubtitles",
                        subtitle = "Automatically saves completed AI dubtitles to the shared Sift Dubtitle Cache so future watches get instant dubtitles.",
                        checked = style.siftShareAiDubtitles,
                        onToggle = { onUpdate { setSiftShareAiDubtitles(!style.siftShareAiDubtitles) } },
                        enabled = enabled && style.siftDubtitles
                    )
                    SliderSettingsItem(
                        title = "Subtitles per addon",
                        subtitle = "How many subtitles each addon may list per language, best first. Built-in, Sift, Last used, " +
                            "and matched dubtitles always show. Recommended: 3.",
                        values = SIFT_SUBTITLES_PER_ADDON_VALUES,
                        selected = style.subtitlesPerAddon,
                        valueText = if (style.subtitlesPerAddon == 0) "All" else style.subtitlesPerAddon.toString(),
                        onValueChange = { count -> onUpdate { setSubtitlesPerAddon(count) } },
                        enabled = enabled
                    )
                    SettingsToggleRow(
                        title = "Show presumed incorrect subtitles",
                        subtitle = "Off by default: hides addon subtitles whose episode or season does not appear to match the playing episode.",
                        checked = style.siftShowPresumedIncorrectSubtitles,
                        onToggle = { onUpdate { setSiftShowPresumedIncorrectSubtitles(!style.siftShowPresumedIncorrectSubtitles) } },
                        enabled = enabled
                    )
                }
            }

            // 3b. Scene Skipping (Adult Content — Flagship #3)
            item(key = "sift_scene_skip") {
                SettingsGroupCard(modifier = Modifier.fillMaxWidth(), title = "Scene Skipping (Adult Content)") {
                    SettingsToggleRow(
                        title = "Filter adult & nudity scenes",
                        subtitle = "Skips or hides nudity and sex scenes using community timestamps, subtitle SDH clues, and your own in-player scene flags.",
                        checked = style.siftSceneSkipEnabled,
                        onToggle = { onUpdate { setSiftSceneSkipEnabled(!style.siftSceneSkipEnabled) } },
                        enabled = enabled
                    )
                    val actionOptions = com.nuvio.tv.core.sift.SceneSkipAction.entries
                    val currentAction = com.nuvio.tv.core.sift.SceneSkipAction.fromId(style.siftSceneSkipAction)
                    SliderSettingsItem(
                        title = "When an adult scene starts",
                        subtitle = "Choose between an on-screen Skip/Hide/Show prompt, auto-skip with missed dialogue, or a dark muted shield.",
                        values = actionOptions.indices.toList(),
                        selected = actionOptions.indexOf(currentAction).coerceAtLeast(0),
                        valueText = currentAction.label,
                        onValueChange = { idx ->
                            val next = actionOptions.getOrNull(idx) ?: com.nuvio.tv.core.sift.SceneSkipAction.PROMPT
                            onUpdate { setSiftSceneSkipAction(next.id) }
                        },
                        enabled = enabled && style.siftSceneSkipEnabled
                    )
                    SettingsToggleRow(
                        title = "Detect from subtitle clues (SDH)",
                        subtitle = "Scans loaded subtitles for adult audio cues ([moaning], etc.) while ignoring combat or injury scenes.",
                        checked = style.siftSceneSkipSubtitleClues,
                        onToggle = { onUpdate { setSiftSceneSkipSubtitleClues(!style.siftSceneSkipSubtitleClues) } },
                        enabled = enabled && style.siftSceneSkipEnabled
                    )
                    SettingsToggleRow(
                        title = "Community scene timestamps",
                        subtitle = "Fetches and shares scene timestamps via the free Sift community hub so flagged scenes sync across your devices.",
                        checked = style.siftSceneSkipCommunity,
                        onToggle = { onUpdate { setSiftSceneSkipCommunity(!style.siftSceneSkipCommunity) } },
                        enabled = enabled && style.siftSceneSkipEnabled
                    )
                }
            }

            // 4. Sources & Memory
            item(key = "sift_sources") {
                SettingsGroupCard(modifier = Modifier.fillMaxWidth(), title = "Sources & Memory") {
                    SettingsToggleRow(
                        title = "Prefer English dub sources for anime",
                        subtitle = "In the source list for anime, sources named \"Dual Audio\", \"Dub\" or multi-audio come first " +
                            "in each addon, those that also mention English subtitles first of all. Only changes the order. Recommended: on.",
                        checked = style.siftPreferDubSources,
                        onToggle = { onUpdate { setSiftPreferDubSources(!style.siftPreferDubSources) } },
                        enabled = enabled
                    )
                    SettingsToggleRow(
                        title = "Remember last used source and subtitle",
                        subtitle = "For each show, the release you played last (same addon, release group and quality) and " +
                            "the subtitle you picked are listed first on the next episode, marked \"Last used\". Recommended: on.",
                        checked = style.siftLastUsed,
                        onToggle = { onUpdate { setSiftLastUsed(!style.siftLastUsed) } },
                        enabled = enabled
                    )
                }
            }

            // 5. Storage & Cache
            item(key = "sift_storage") {
                val historyItems = storage.memoryEpisodes + storage.lastUsedEntries
                val historyBytes = storage.memoryBytes + storage.lastUsedBytes
                SettingsGroupCard(
                    modifier = Modifier.fillMaxWidth(),
                    title = "Storage & Cache (${SiftStorage.formatBytes(storage.totalBytes)})"
                ) {
                    SettingsActionRow(
                        title = "Parakeet Pro speech model",
                        subtitle = if (storage.parakeetBytes > 0L) {
                            "Using ${SiftStorage.formatBytes(storage.parakeetBytes)} · Active high-accuracy model."
                        } else {
                            "Not downloaded (${speechModel.proSizeMb} MB when installed)."
                        },
                        value = if (storage.parakeetBytes > 0L) "Delete" else "0 B",
                        enabled = !speechModel.downloading && storage.parakeetBytes > 0L,
                        onClick = {
                            com.nuvio.tv.ui.screens.player.audiosync.SubtitleSyncStatus.modelActions?.deletePro()
                            storageRefresh++
                            Toast.makeText(context, "Parakeet Pro model deleted", Toast.LENGTH_SHORT).show()
                        }
                    )
                    SettingsActionRow(
                        title = "Zipformer Compact speech model",
                        subtitle = if (storage.compactBytes > 0L) {
                            val extra = if (speechModel.proDownloaded) " Unused while Parakeet Pro is installed." else ""
                            "Using ${SiftStorage.formatBytes(storage.compactBytes)}.$extra"
                        } else {
                            "Not downloaded (${speechModel.compactSizeMb} MB lightweight fallback)."
                        },
                        value = if (storage.compactBytes > 0L) "Delete" else "0 B",
                        enabled = !speechModel.downloading && storage.compactBytes > 0L,
                        onClick = {
                            com.nuvio.tv.ui.screens.player.audiosync.SubtitleSyncStatus.modelActions?.deleteCompact()
                            storageRefresh++
                            Toast.makeText(context, "Zipformer Compact model deleted", Toast.LENGTH_SHORT).show()
                        }
                    )
                    SettingsActionRow(
                        title = "Temp subtitle files",
                        subtitle = "${storage.tempSubtitleFiles} cached files (${SiftStorage.formatBytes(storage.tempSubtitleBytes)}). Censored & retimed temp files.",
                        value = if (storage.tempSubtitleFiles > 0) "Clear" else "Empty",
                        enabled = storage.tempSubtitleFiles > 0,
                        onClick = {
                            val removed = SiftStorage.clearTempSubtitles(context)
                            storageRefresh++
                            Toast.makeText(context, "Cleared $removed temp subtitle files", Toast.LENGTH_SHORT).show()
                        }
                    )
                    SettingsActionRow(
                        title = "Anime cast & learned glossaries",
                        subtitle = "${storage.knowledgeShows} shows · ${storage.knowledgeTerms} character names & learned dubtitle corrections (${SiftStorage.formatBytes(storage.knowledgeBytes)}).",
                        value = if (storage.knowledgeShows > 0) "Clear" else "Empty",
                        enabled = storage.knowledgeShows > 0 || storage.knowledgeBytes > 0L,
                        onClick = {
                            SiftShowKnowledge.clearAll(context)
                            storageRefresh++
                            Toast.makeText(context, "Cleared anime cast & learned glossaries", Toast.LENGTH_SHORT).show()
                        }
                    )
                    SettingsActionRow(
                        title = "Dubtitle scores & last-used history",
                        subtitle = "${storage.memoryEpisodes} episode scores · ${storage.lastUsedEntries} last-used picks (${SiftStorage.formatBytes(historyBytes)}).",
                        value = if (historyItems > 0) "Clear" else "Empty",
                        enabled = historyItems > 0 || historyBytes > 0L,
                        onClick = {
                            SiftStorage.clearHistory(context)
                            storageRefresh++
                            Toast.makeText(context, "Cleared dubtitle scores & last-used history", Toast.LENGTH_SHORT).show()
                        }
                    )
                    SettingsActionRow(
                        title = "Clear all Sift cache (keeps speech model)",
                        subtitle = "Clears temp subtitles, cast glossaries, dubtitle scores, and last-used history (${SiftStorage.formatBytes(storage.totalCacheBytes)}). Keeps your downloaded speech model.",
                        value = "Clear all",
                        enabled = storage.totalCacheBytes > 0L || storage.tempSubtitleFiles > 0 || historyItems > 0 || storage.knowledgeShows > 0,
                        onClick = {
                            SiftStorage.clearAllCacheKeepingModels(context)
                            storageRefresh++
                            Toast.makeText(context, "Cleared all Sift cache (kept speech model)", Toast.LENGTH_SHORT).show()
                        }
                    )
                }
            }

            // 6. Diagnostics & Companion Remote
            item(key = "sift_companion") {
                val address = remember { com.nuvio.tv.core.sift.SiftCompanionServer.currentAddressLabel() }
                val running = com.nuvio.tv.core.sift.SiftCompanionServer.isRunning()
                SettingsGroupCard(modifier = Modifier.fillMaxWidth(), title = "Phone Companion & TV Remote") {
                    SettingsActionRow(
                        title = "Local LAN Remote Server",
                        subtitle = "Connect from Nuvio Mobile Sift on the same Wi-Fi using this address to view Now Playing and use the D-pad remote.",
                        value = if (running) address else "Starting…",
                        onClick = {
                            if (!com.nuvio.tv.core.sift.SiftCompanionServer.isRunning()) {
                                com.nuvio.tv.core.sift.SiftCompanionServer.start()
                            }
                            Toast.makeText(context, "TV address: $address", Toast.LENGTH_LONG).show()
                        },
                        enabled = true
                    )
                }
            }

            // 7. Diagnostics
            item(key = "sift_diagnostics") {
                SettingsGroupCard(modifier = Modifier.fillMaxWidth(), title = "Diagnostics") {
                    SettingsActionRow(
                        title = "Copy Sift diagnostics",
                        subtitle = "Copies a short log of recent audio tracks, anime detection, dubtitle scores, and profanity filter state to the clipboard.",
                        value = "Copy",
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText("Nuvio Sift Diagnostics", SiftDiagnostics.dump(style, context)))
                            Toast.makeText(context, "Sift diagnostics copied to clipboard", Toast.LENGTH_SHORT).show()
                        },
                        enabled = true
                    )
                    val lastAiSrt = com.nuvio.tv.ui.screens.player.dubtitle.AutoDubtitle.lastExportedSrt
                    SettingsActionRow(
                        title = "Copy last AI dubtitle (.srt)",
                        subtitle = if (lastAiSrt != null) {
                            "Copies the last generated AI dubtitle SRT transcript to the clipboard."
                        } else {
                            "Watch an episode with Auto-generated dubtitle (AI) enabled to capture an SRT file."
                        },
                        value = if (lastAiSrt != null) "Copy SRT" else "None",
                        onClick = {
                            val srt = com.nuvio.tv.ui.screens.player.dubtitle.AutoDubtitle.lastExportedSrt
                                ?: com.nuvio.tv.ui.screens.player.dubtitle.AutoDubtitle.exportSrt().first.takeIf { it.isNotBlank() }
                            if (srt != null) {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                clipboard?.setPrimaryClip(ClipData.newPlainText("Nuvio Sift AI Dubtitle", srt))
                                Toast.makeText(context, "AI dubtitle (.srt) copied to clipboard", Toast.LENGTH_SHORT).show()
                            }
                        },
                        enabled = lastAiSrt != null
                    )
                }
            }
        }
    }
}

private val SIFT_SUBTITLES_PER_ADDON_VALUES = (1..10).toList() + 0
