# Sift Android TV handoff

> **Monorepo note (2026-12-18):** this file now lives at `NuvioTV/HANDOFF.md` inside **`ZEKEyo/NuvioSift`** (the renamed `NuvioTV-Sift` repo). **Read the root `HANDOFF.md` first**: it has the current state, rules, CI and priorities. This file keeps the Android TV feature history and file map. Paths below are relative to `NuvioTV/`.

Sift is an unofficial fork of Nuvio. It adds family-friendly viewing to Nuvio.
- **`NuvioTV/` in `ZEKEyo/NuvioSift` (branch `dev`)** is the Android TV app.
- **`NuvioMobile/`** is the iPhone app and **`NuvioDesktop/`** is the Windows app. Each has its own `HANDOFF.md`.

## Flagship features
1. **Profanity filter.** Censors subtitle text and mutes profanity in the audio, with word-exact muting from on-device speech recognition. Shipped on Android TV & iPhone.
2. **Dubtitles.** Finds the English subtitle file that matches the English *dub* audio, plus AI Auto-Dubtitle & shared Vercel cache. Shipped on Android TV & iPhone.
3. **Nudity and sex scene skipping.** Live in `sift-27` / `ios-sift-28` (community hub, SDH clue clustering, in-player flagging, Ask/Auto-skip/Hide+Mute).

## Working rules (from the owner)
- **Batch, then push.** Keep fixes batched into one build locally. Commit and push only when the owner says "push".
- **Always keep `HANDOFF.md` updated in GitHub** whenever state, rules, or priorities change.
- **Docs need no build.** README and docs-only commits are pushed with `[skip ci]` in the message.
- **Every push to `dev` without `[skip ci]` builds a release.**
- **Don't say "CleanStream" or "Clean Stream" anywhere.** That was the old name. The GitHub repo description still says Clean Stream, and the owner has to change it by hand.
- **Testing is done by the owner** on an Android TV box and an iPhone 17 Pro. The owner saves player logs and shares them; read them to diagnose issues.
- ADB over the owner's computer link with scrcpy has been used for testing on the box. Ask before using it.
- The owner prefers plain language and short answers.

## Repo layout (Sift-specific parts)
**Profanity filter engine:** `app/src/main/java/com/nuvio/tv/ui/screens/player/sift/`
- Matching and cleanup: `SiftEngine`, `ProfanityMatcher`, `CleanCue`.
- Muting: `MuteSchedule`, `PcmMuter`, `MuteBufferRouter`, `SiftAudio`.
- Word timing: `WordLocator`, `HeardWord`, `SpeechBursts`, `EdgeSnapper`.

**Speech and timing (sherpa-onnx speech model, VAD, subtitle-to-audio alignment):** `ui/screens/player/audiosync/`.
- `AudioSubtitleSyncController.kt` drives scoring, embedded tracks, the progress meter and switching.
- `AudioSyncFallback.kt` holds `listenForDubtitles`.

**Dubtitles:** `ui/screens/player/dubtitle/`
- `DubtitleScorer.java` does offset voting and is unit tested.
- `DubtitleStatus.kt` holds scores, progress and the hunting flag.
- `DubtitleMemory.kt` remembers the pick per episode.
- `AutoDubtitle.kt` builds live captions from what the speech model heard.
- `DubtitleMeter.kt` is the small on-player meter.
- Raw ASS/SRT/VTT text for built-in tracks comes from `autosync/AutoSyncExtractorsFactory.kt`. `EmbeddedSubtitleCueStore` stores it.

**Source ordering:**
- `ui/screens/stream/SourceEpisodeMatcher.java` floats only the correct show and episode. It is unit tested.
- `StreamProviderGrouping.kt` holds `siftDubScore` (prefers "dual audio" and dub sources for anime) and floats the last used source.

**Last used (source and subtitle, carried episode to episode):** `core/sift/LastUsedMatcher.java` and `SiftLastUsed.kt` (SharedPreferences).

**UI and settings:**
- `SubtitleSelectionOverlay.kt` shows match %, "Last used", live labels and the progress line.
- `PlayerRuntimeControllerSift.kt` handles head start, version logging and `selectAutoDubtitle`.
- Settings live in `PlayerSettingsDataStore`, `PlaybackSettingsViewModel` and `PlaybackSubtitleSettings`: `siftDubtitles`, `siftDubtitleAutoSwitch`, `siftHeadStart`, `siftPreferDubSources`, `siftLastUsed`, and a double-check setting (off by default, which warns that it adds buffering on every seek).

**About screen:** shows the Nuvio fork version plus the Sift build and commit (`SIFT_BUILD` and `SIFT_COMMIT` buildConfigFields).

**Tests:** `app/src/test/java/com/nuvio/tv/...`. They cover `dubtitle/DubtitleScorerTest`, `core/sift/LastUsedMatcherTest`, `FilenameEpisodeMatcherTest`, `ServerMatcherTest` and the `audiosync/` tests.

**Sift addon (Stremio-style subtitle addon, Vercel project `sift-nuvio`):** `sift-addon/`
- `lib/home.js` is the site front page at https://sift-nuvio.vercel.app/, with a Get Sift table for every platform.
- `/configure` is the configure page.
- `lib/addon.js` maps Kitsu ids to IMDb through anime-kitsu.strem.fun.
- `lib/profanity.js` and `lib/clean.js` clean the subtitles.
- To deploy, use the Vercel MCP `create_deployment` with inline files. Changed files must be sent inline.

## CI and builds
- **Workflow:** the root `.github/workflows/sift-build.yml` (not `NuvioTV/.github/`, which is upstream's and inert). It runs on a push to `dev` that changes `NuvioTV/`, unless the message has `[skip ci]`.
- **Main APK:** the **full** flavor (`:app:assembleFullRelease`, lint and sentry tasks skipped), published as `nuvio-sift.apk`. A sed in the workflow sets the full flavor's `applicationId = "com.nuvio.app"` (installs as `com.nuvio.app.sift`) and `GITHUB_REPO` to `NuvioSift`.
- **Backup APK:** after the main release, the Play Store flavor builds as `playstore-backup-nuvio-sift.apk`. That step is continue-on-error, and the two editions build one after the other because both at once ran out of memory.
- **Releases:** tagged `sift-N`. Obtainium users get `nuvio-sift.apk`.
- **Session limits seen from Claude sessions:**
  - GitHub REST works. GraphQL (`gh release list` and similar) is blocked, so use `gh api repos/...`.
  - Repo settings writes and release edits were refused.

## Current state (2026-12-18)
- **Android TV: `sift-27` is LIVE** on `dev` (commit `7e35eae36`, run `50043107805`, `/releases/latest` for Obtainium).
- **iPhone: `ios-sift-28` is LIVE** on `cmp-rewrite` (commit `709f6575`, run `50199324359`, mirrored onto `ZEKEyo/NuvioTV-Sift` Releases as `ios-sift-28` + `ios-latest`).
- **Shipped in `sift-27` (Phases 1–4 + Continue Watching + ReSeq Companion Server — 100% parity with iPhone `ios-sift-28`):**
  - **Phase 1 — AI Live Captions for regular Movies & TV + Source Selector Sort & Multi-Badge AND Filter (`AutoDubtitle.kt`, `PlayerScreen.kt`, `PlayerRuntimeControllerSift.kt`, `SiftShowKnowledge.kt`, `SiftTvStreamSortFilter.kt`, `StreamScreen.kt`, `StreamSourcesSidePanel.kt`):**
    - Offers on-device AI transcription as **"AI Live Captions"** (never "dubtitle") on non-anime Movies & TV while anime keeps **"Auto-generated dubtitle (AI)"**, and seeds title proper nouns into Parakeet Pro hotwords.
    - D-pad focusable Sort chips (**Smart**, **Dual Audio**, **Quality**, **Size ↓**, **Size ↑**, **Most Badges**) + multi-select Badge chips (strict **AND** logic) on both the main Stream screen and in-player Sources side panel.
  - **Phase 2 (Flagship #3) — Adult Content Filter / Scene Skipping (`SiftSceneSkip.kt`, `SiftSceneSkipOverlay.kt`, `SiftSettingsContent.kt`, `PlayerRuntimeControllerSift.kt`, `PlayerScreen.kt`, `sift-addon/lib/cache.js`, `sift-addon/lib/addon.js`):**
    - 3-layer TV detection: (1) Community skip hub (`sift-nuvio.vercel.app/scenes` — zero-cost Vercel Blob with vote-averaged deduplication) + MovieContentFilter/VideoSkip skip-file parser; (2) SDH subtitle clue clustering with combat/injury guard; (3) Live in-player D-pad **Flag Scene** / **Flag Last 30s** saved locally & shared to hub.
    - 3 actions: **Ask to skip** (`Skip / Hide / Show` D-pad prompt 5 s ahead), **Auto-skip** (jumps past scene + post-skip missed-dialogue card + `Rewind & Show`), and **Hide screen & mute** (dark cinema shield + ExoPlayer/mpv mute + live censored dialogue).
  - **Phase 3 — Player Upgrades + Continue Watching Open-Details-First (`LayoutPreferenceDataStore.kt`, `HomeUiState.kt`, `AudioPassthroughPolicy.kt`, `PlaybackSpeedAwareAudioSink.kt`, `PlayerRuntimeControllerSourceFallback.kt`, `SiftTvSeekPreview.kt`, `PlayerScreen.kt`):**
    - **Continue Watching** opens Movie/Series Details on first click by default (`ContinueWatchingClickAction.DETAILS`), toggleable in settings.
    - **Lossless Surround Passthrough Stability** (`AudioPassthroughPolicy`, adapted from Nuvio Arc GPL-3.0): catches HDMI/ARC `AudioTrack` `InitializationException`/`WriteException` and automatically falls back to in-app FFmpeg 5.1 PCM decoding (100% compatible with Sift PCM profanity muter).
    - **Dead Link Skip** enabled for both manually picked and auto-selected dead links.
    - **TV Seek Preview Card (`SiftTvSeekPreview.kt`):** floating sync keyframe thumbnail + target timestamp + signed seek delta while D-pad scrubbing.
  - **Phase 4 — Unified Smart Search + Advanced Discover (`SiftTvSmartSearch.kt`, `SearchViewModel.kt`, `SearchDiscoverSection.kt`):**
    - Unified **"Best Match"** top row combining Movies + Series ranked by exact/prefix/fuzzy relevance + IMDb rating/votes across all addons.
    - Natural-language & actor/director smart search (TMDB filmography credits + `/discover` for `"anime"`, `"foreign"`, `"90s sci-fi"`, `"korean thriller"`, `"top rated"`, etc.).
    - D-pad **Advanced Discover** quick chips (`Shorter`, `Newer`, `Top rated`, `Anime`, `Foreign`, `90s`, `Hide watched`, `Save discovery`, `Reset`) + local **Saved Discoveries** presets.
  - **ReSeq 2.0 Local LAN Companion Server (`SiftCompanionServer.kt`, `MainActivity.kt`, `PlayerScreen.kt`, `SiftSettingsContent.kt`):**
    - Lightweight local HTTP JSON server on port `8787` (zero cloud servers, zero extra deps) exposing live Now Playing `/status` and `/control` (playback `play/pause/toggle/seek/seekBy/next/stop` + full D-pad `Up/Down/Left/Right/OK/Back/Home` key injection). TV's Wi-Fi IP (`192.168.x.x:8787`) is displayed under **Settings → Nuvio Sift → Phone Companion & TV Remote**.
- **Shipped in `sift-26` (100% parity with iPhone `ios-sift-26`, commit `e141f27c5`, run `50011936334`):**
  - **Per-stream neural hotword biasing in Parakeet Pro 0.6B v2 (`AsrHotwordEncoder.kt`, `SherpaSpeechToText.kt`, `SiftListener.kt`, `SpeechSegmenter.kt`):** encodes each show's AniList character cast, episode proper nouns, and anime jargon into Parakeet SentencePiece BPE pieces and biases `modified_beam_search` (`hotwords_score = 1.25`, `max_active_paths = 4`, zero model reload) via `createStream(hotwords)` (also applying `normalizeGain` on hotword streams). Raised `SpeechSegmenter` max segment to 14 s with a 10.5 s soft micro-pause cut.
  - **Coarse phonetic cast matching, echo repair, & clean clause splitting (`AutoDubtitle.kt`, `SiftSentenceRefiner.kt`):** coarse phonetic skeleton (`"Shamiti!"` → `"Shinichi!"`), recent-cue bigram echo repair (`"Lap rats."` → `"Lab rats."`), English derivational suffix shield (`-ness`/`-ment`/`-ful`/`-less`/`-able`/`-est`, fixing `"Sadness"` → `"sadness"`), case-insensitive `"super bowl haircut"`, `"Guys sense!"` → `"Guy Sensei!"`, `"Highly!"` → `"Hi, Lee!"`, `"That that's"` → `"That's"`, `"What you're doing"` → `"What are you doing"`, 2-word stutter collapse, dangling connector pull (`", or a"` moved to next cue), non-overlapping `exportSrt()`, and stricter `?!` reference punctuation gating.
  - **Upgraded Dubtitle `%` scoring accuracy (`DubtitleScorer.java`):** symmetrically normalizes contractions (`"don't"` ↔ `"do not"`), possessives (`"Alicia's"` ↔ `"Alicia"`), spoken numbers (`"520"` ↔ `"five hundred twenty"`), 1-char long-word ASR slips (`"Yuske"` ↔ `"Yusuke"`), and per-spot commercial-break timing shifts (`±2.5 s`) so genuine dubtitles score 94–100% instead of ~83%.
- **Shipped in `sift-25` (100% parity with iPhone `ios-sift-25`, commit `53cc96bff`, run `49984589439`):**
  - **Anime `"Sensei"` & frequency-ranked episode jargon engine + SRT polish (`SiftSentenceRefiner.kt`, `AutoDubtitle.kt`):** extracts frequency-ranked lowercase non-common episode jargon (`sensei`, `chunin`, `genin`, `jutsu`, `chakra`, etc.) from verified reference subtitles (including secondary tracks), repairs `"Sensei"` / `"Guy Sensei"` / `"Chunin exams"` / `"Genin"` / `"bushier eyebrows"` / `"good eye"` / `"super bowl haircut"`, fixes double trailing punctuation (`drops,.`, `Wait,.`, `turtle,…`), and collapses unpunctuated/clipped stutters (`rule rule`, `Kakai Kakashi`) while preserving natural repeats (`Now, now`, `There, there`, `Sasuke, Sasuke`) and plurals/possessives (`Hokage Hokages`, `Naruto Naruto's`).
- **Android TV: `sift-26` is the latest live release** on `dev` (commit `e141f27c5`, run `50011936334`, `/releases/latest` for Obtainium).
- **iPhone: `ios-sift-21` is the latest live release** on `cmp-rewrite` (commit `b4d028ba`, run #21 attempt #11 `49785049721`), mirrored onto `ZEKEyo/NuvioTV-Sift` Releases (`ios-sift-21` + `ios-latest`).
- **Shipped in `sift-24` (100% parity with iPhone `ios-sift-21`):**
  - **Common-word shield + Contextual "read-back" refiner (`SiftSentenceRefiner.kt`, `AutoDubtitle.kt`):** stops anime cast glossaries from overwriting ordinary English words (`got`≠`Gon`, `going`≠`Ging`, `amount`≠`Aunt`, `slowly`≠`Silva`, `matter`≠`Master`), fixes genuine misheard anime names (`kilo`→`Killua`, `netaro`→`Netero`), repairs clear grammar/homophone slips, and strips stray mid-sentence caps.
  - **Verified-only reference SFX seeding & meter auto-hide (`AudioSubtitleSyncController.kt`, `DubtitleMeter.kt`):** only seeds `AutoDubtitle` SFX/signs from verified `>= 45%` matching subtitles for the playing episode, and hides `DubtitleMeter` immediately when AI Auto-Dubtitle activates (plus 25 s UI safety fade).
  - **Updated default settings:** Audio Sampling = High, Show hero section OFF, Plugins disabled by default.
- **Android TV: `sift-23` is the latest live release** on `dev` (commit `976d089fa`, run `49756892137`, `/releases/latest` for Obtainium).
- **iPhone: `ios-sift-20` is the latest live release** on `cmp-rewrite` (commit `59877801`, run `49760794795`), mirrored onto `ZEKEyo/NuvioTV-Sift` Releases (`ios-sift-20` + `ios-latest`).
- **Shipped in `sift-23` (100% parity with iPhone `ios-sift-20`):**
  - **Parakeet TDT 0.6B v2 INT8 Pro speech model (631 MB, single unified model):** pinned commit `84b478d541cdbf0c296a7ab5f1e20a6f8f998114` (`nemo_transducer`), native punctuation & capitalization, 4-thread inference (auto-picks Compact 74 MB on 2 GB low-memory TVs), quiet-speech gain normalization (`k2-fsa/sherpa-onnx#4024`). Completely replaces Compact when installed.
  - **Fixed `.srt` left-edge shrinking-cue bug (`AutoDubtitle.kt`):** append-only `committedCues` / `committedUntilUs` prevents sliding-window duplicate shrinking cues.
  - **Acoustic speaker-change splitting + hysteresis VAD + "listen-back" anti-hallucination filter (`SiftVoiceProfile.kt`, `SpeechSegmenter.kt`, `SiftListener.kt`):** splits Person A vs Person B cleanly and catches short fight-grunt hallucinations.
  - **Explicit English subtitle coverage confirmation + CPU focus mode (`AudioSubtitleSyncController.kt`, `DubtitleStatus.kt`):** deduplicates identical downloaded subtitle bodies, shows `"Checked all X/Y English subs (Z non-English/dups)"`, and pauses external dubtitle scoring when AI Auto-Dubtitle is selected.
  - **100% free AniList cast glossary + 90–100% dubtitle self-learner (`SiftShowKnowledge.kt`):** caches character names per anime show and learns `(misheard -> trueWord)` ASR corrections whenever a 90–100% dubtitle match is found.
  - **Organized Sift Storage & Cache manager (`SiftStorage.kt`, `SiftSettingsContent.kt`, `SiftDiagnostics.kt`):** shows exact disk usage for Parakeet Pro, Zipformer Compact, temp subtitles, anime cast/learned glossaries, and dubtitle/last-used history with granular Delete/Clear buttons + **"Clear all Sift cache (keeps speech model)"**.
- **Android TV: `sift-22` is the latest live release** on `dev` (commit `fa116c48b`, run `49555113119`, `/releases/latest` for Obtainium).
- **iPhone: `ios-sift-18` is the latest live release** on `cmp-rewrite` (commit `dabe4978`, run `49565520744`), automatically mirrored onto `ZEKEyo/NuvioTV-Sift` Releases (`ios-sift-18` + rolling `ios-latest` SideStore tag).
- **Shipped in `sift-22` (100% parity with `ios-sift-18`):**
  - **Whole-line AI Auto-Dubtitle look-ahead (zero word-by-word pop-in):** deep 50 s look-ahead (`SiftAudioListener`), full heard-timeline pass (`posUs - 20 s .. MAX` instead of `+3 s`), cached cue building, completeness gate waiting for `coveredUntilUs`, and anti-mutation display lock (`AutoDubtitle.kt`).
  - **DubTitlerr-inspired AI Dubtitle accuracy & formatting:** richer dialogue-tuned VAD (`SpeechSegmenter` 0.38 threshold, 192 ms pre-roll/tail, 448 ms hangover, 128 ms min speech), automatic reference-to-dub offset estimation, 1-word & 2-word phonetic glossary matching (`"he soca"` → `"Hisoka"`, `"leaf village"` → `"Leaf Village"`), high-overlap reference snapping, internal clause commas, multi-speaker `- ` dashes, sound-effect (`[sighs]`, `♪`) & ASS on-screen sign preservation, and hallucination/overlap-word filtering.
  - **100% decoupled Dubtitles from Profanity Filter + clear Settings UI:** reference subtitle loading now runs even with Profanity Filter OFF (and Audio Sync OFF), with an explicit **Dubtitle status & requirements** row and direct **English speech model** row right in **Settings → Nuvio Sift** on both TV and iPhone.
  - **Cleanup & optimization pass:** O(1) heard-word pruning when profanity muting is off (`pruneHeardBefore`), skip burst/edge-snap overhead when profanity filter is off, ~45% leaner `DubtitleScorer` word map (skipping stop words), retry-safe `SiftDubtitleCacheUploader`, and expanded `SiftDiagnostics`.
  - **Single-repo GitHub release mirroring ready:** `NuvioMobile-Sift/.github/workflows/sift-ios-build.yml` now mirrors every `ios-sift-N` build + rolling `ios-latest` SideStore tag onto `ZEKEyo/NuvioTV-Sift` once `HUB_RELEASE_TOKEN` is added (without hijacking Android TV's `/releases/latest` for Obtainium).
- **Android TV: `sift-21` is the latest live release** on `dev` (published 2026-12-11 10:42 UTC; run `48763691319`, commit `643e8fa55`).
- **iPhone: `ios-sift-15` is the latest live release** on `cmp-rewrite` (published 2026-12-11 10:48 UTC; run `48763683458`, commit `8d1686db`).
- **Sift Addon & Dubtitle Hub (`https://sift-nuvio.vercel.app` v1.2.0):** deployed LIVE to production on Vercel (`dpl_5yXfU7nQMHDiMye1BJFyxhT1mNZo`) with Vercel Blob store `sift-dubtitles` (`store_JBmLmc4xd8VEyLeT`).
- **Shipped in `sift-21` (100% parity with `ios-sift-15` + `sift-addon` v1.2.0):**
  - **Upgraded `sift-addon/` (v1.2.0 — live on Vercel):** `lib/dubtitles.js` (ARM v2 Kitsu→IMDb/TMDB mapping, multi-source OpenSubtitles-v3 + optional SubDL `hi=1` + Wyzie CC/SDH ranking, pure-Node `.zip` extractor, raw uncensored dubtitle variant), `lib/cache.js` (Vercel Blob shared AI Dubtitle Cache `POST/GET /dubtitle`), updated `lib/configure.js`, `lib/home.js`, and `test.js`.
  - **AI Dubtitle `.srt` export & shared Vercel cache upload (`AutoDubtitle.kt`, `SiftDubtitleCacheUploader.kt`, `PlayerSettingsDataStore.kt`, `PlaybackSettingsViewModel.kt`, `SiftSettingsContent.kt`, `PlayerRuntimeControllerSift.kt`):** records formatted AI dubtitle cues into a full `.srt` transcript, automatically uploads completed episodes (`>= 25` cues) to `https://sift-nuvio.vercel.app/dubtitle` (controlled by **Save & share AI dubtitles**, ON by default), and adds **Copy last AI dubtitle (.srt)** under Diagnostics.
- **Shipped in `sift-20` (100% parity with `ios-sift-14`):**
  - **Upgraded AI Auto-generated dubtitle (`AutoDubtitle.kt`, `PlayerRuntimeControllerSift.kt`, `PlayerScreen.kt`):** look-ahead formatted 2-line captions with proper-noun/character-name & punctuation alignment from original episode subtitles, working even when "Disable profanity filter for anime" is ON.
  - **Dubtitle 80–100% instant lock & auto-switch (`DubtitleStatus.kt`, `AudioSubtitleSyncController.kt`):** lowers `AUTO_SWITCH_PERCENT` to 80%, locks cleanly even when duplicate addons tie at 100%, and dismisses the corner meter properly.
  - **Subtitle sort order (`SubtitleSelectionOverlay.kt`):** Built-in at top → Best match dubtitle → Auto-generated dubtitle (AI) → Sift subtitles → Last used → Other dubtitles → Rest.
  - **Last Used source updates immediately on switch (`SiftLastUsed.kt`, `StreamScreenViewModel.kt`, `PlayerRuntimeControllerPlaybackEvents.kt`):** adds reactive `SiftLastUsed.revision`, remembers source on in-player source/episode switch, and immediately re-sorts the stream list.
  - **±10 s skip pause fix (`PlayerRuntimeControllerSift.kt`), tighter non-Sift word estimation (`SiftEngine.java`), raw timestamp chapter title filter (`PlayerScreen.kt`), and matching default settings (`PlayerSettingsDataStore.kt`, `AudioSyncSettings.kt`, `SiftSettingsContent.kt`).**
- **Shipped in `sift-19` (full Mobile/TV parity):**
  - **Fixed profile picture syncing (`ServerConfigurationStore.kt`, `AvatarRepository.kt`):** falls back to `"$backendUrl/storage/v1/object/public/avatars"` when `BuildConfig.AVATAR_PUBLIC_BASE_URL` is blank (matching `NuvioMobile-Sift` so Supabase profile avatars load properly).
  - **Anime classifier + Anime-only Dubtitles + "Disable profanity filter for anime" (`SiftContentClassifier.kt`, `PlayerSettingsDataStore.kt`, `PlayerRuntimeControllerSift.kt`, `PlayerRuntimeControllerAutomaticSubtitleSync.kt`):** skips dubtitle hunting and the corner meter on live-action movies/shows, and adds **"Disable profanity filter for anime"** (turns off profanity censoring/muting on anime while keeping AudioSync & Dubtitles running).
  - **Subtitle accuracy, sorting, & badges (`SubtitleSelectionOverlay.kt`, `PlayerSettingsDataStore.kt`):**
    - Defaults **"Show only preferred languages"** to **ON**.
    - Floats **Sift subtitles** to the very top (above built-in tracks) whenever profanity filtering is active.
    - Filters presumed-incorrect episode/season subtitles (e.g. Naruto S08E200 on Ep 48) with a focusable **"Show presumed incorrect (N)"** toggle in the subtitle list.
    - Shows **`"shown/total"` (`"25/50"`)** count badges and moves Dubtitle `%` match line prominently above title/metadata.
  - **Unified top-level `"Nuvio Sift"` Settings tab + `"swears"` → `"profanity"` (`SettingsCatalog.kt`, `SettingsScreen.kt`, `SiftSettingsContent.kt`, `PlaybackSubtitleSettings.kt`):** moved all Sift settings into one top-level **Nuvio Sift** tab divided into 5 subcategories (Quick Setup, Profanity Filter, Dubtitles & Subtitles, Sources & Memory, Diagnostics + `SiftDiagnostics` copy button) and replaced all user-facing `"swear"`/`"swears"` text with `"profanity"`.
  - **UX & polish:** added **ZEKEyo** creator credit in About, **Copy URL** button on installed addon cards and Fusion badge web UI (`AddonManagerScreen.kt`, `StreamBadgeWebPage.kt`), and rolling marquee (`basicMarquee`) + focused subtitle expansion in `SettingsDesignSystem.kt` and `SubtitleSelectionOverlay.kt`.
- **iPhone: `ios-sift-12` is live** (NuvioMobile-Sift run #12, 2026-12-10 11:30 UTC; pushed as "ios-sift-11", but run #11 never got an `xcode-27` Mac runner). 100% parity, (plus iOS FFmpeg seek/ISO-639 fix, CoreAudio output-latency mute compensation, libmpv buffer controls, iOS/Android parallel chunk downloads, and cleaned-up GitHub/README).
- **The README** is the hub: flagship features, a Get Sift table (Android TV, iPhone test builds, Apple TV planned, addon), extra features and a planned list.

## Landed with the monorepo (2026-12-18, next build `sift-28`)
Scene-skip timing, `POST /scenes` (PC → TV scene sync), scene skipping on by default, smart-search fixes and the Dead Link Skip fix. The full list is in the root `HANDOFF.md`.

## Next priorities
See the root `HANDOFF.md`.

## Paused (don't start unless the owner asks)
- **Porting Nuvio Arc features into the current Sift.** The owner chose to port them rather than rebase on Arc. The list:
  - A memory-sized buffer.
  - Amlogic decoder fixes.
  - Auto speed-up.
  - Device assessment.
  - Seek thumbnails from a second copy (the seek preview card shipped in `sift-27`).

  These are why Arc runs well on weak boxes.
- **Apple TV.** The owner has no Apple TV to test on.
- **Dual subtitles, and playback work for budget boxes.**
