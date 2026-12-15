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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.core.sift.SiftDiagnostics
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
                    SettingsActionRow(
                        title = if (speechModel.sizeMb > 0) "English speech model (${speechModel.sizeMb} MB)" else "English speech model",
                        subtitle = when {
                            speechModel.downloading -> "Downloading speech model… ${(speechModel.progress * 100).toInt()}%"
                            speechModel.downloaded -> "Downloaded and ready for Dubtitles, AI Auto-Dubtitle, and word-exact profanity muting."
                            speechModel.error != null -> "Download failed (${speechModel.error}). Click to retry."
                            !speechModel.supported -> "Speech model not available on this device."
                            else -> "Required for Dubtitles, AI Auto-Dubtitle, and word-exact profanity muting."
                        },
                        value = when {
                            speechModel.downloading -> "${(speechModel.progress * 100).toInt()}%"
                            speechModel.downloaded -> "Delete"
                            else -> "Download"
                        },
                        enabled = enabled && speechModel.supported && !speechModel.downloading,
                        onClick = {
                            if (speechModel.downloaded) {
                                com.nuvio.tv.ui.screens.player.audiosync.SubtitleSyncStatus.modelActions?.delete()
                            } else {
                                com.nuvio.tv.ui.screens.player.audiosync.SubtitleSyncStatus.modelActions?.download()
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
                            speechModel.downloading -> "Downloading English speech model (${(speechModel.progress * 100).toInt()}%)… Profanity Filter is NOT required."
                            speechModel.downloaded -> "Ready: English speech model is installed. Works completely on its own — Profanity Filter and Audio Sync can both be OFF."
                            !speechModel.supported -> "Speech model not available on this device."
                            else -> "Only needs the English speech model (Profanity Filter and Audio Sync are NOT required). Click to download it now."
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

            // 5. Diagnostics
            item(key = "sift_diagnostics") {
                SettingsGroupCard(modifier = Modifier.fillMaxWidth(), title = "Diagnostics") {
                    SettingsActionRow(
                        title = "Copy Sift diagnostics",
                        subtitle = "Copies a short log of recent audio tracks, anime detection, dubtitle scores, and profanity filter state to the clipboard.",
                        value = "Copy",
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText("Nuvio Sift Diagnostics", SiftDiagnostics.dump(style)))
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
