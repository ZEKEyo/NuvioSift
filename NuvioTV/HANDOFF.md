# Sift Android TV handoff

> **Monorepo note (2026-12-18):** this file now lives at `NuvioTV/HANDOFF.md` inside **`ZEKEyo/NuvioSift`** (the renamed `NuvioTV-Sift` repo). **Read the root `HANDOFF.md` first**: it has the current state, rules, CI and priorities. This file keeps the Android TV file map. Paths below are relative to `NuvioTV/`.

Sift is an unofficial fork of Nuvio. It adds family-friendly viewing to Nuvio.
- **`NuvioTV/` in `ZEKEyo/NuvioSift` (branch `dev`)** is the Android TV app.
- **`NuvioApp/`** is the iPhone and Windows app. It has its own `HANDOFF.md`.

## Flagship features
1. **Profanity filter.** Censors subtitle text and mutes profanity in the audio, with word-exact muting from on-device speech recognition. Shipped on Android TV & iPhone.
2. **Dubtitles.** Finds the English subtitle file that matches the English *dub* audio, plus AI Auto-Dubtitle & shared Vercel cache. Shipped on Android TV & iPhone.
3. **Nudity and sex scene skipping.** Live in `sift-27` / `ios-sift-28` (community hub, SDH clue clustering, in-player flagging, Ask/Auto-skip/Hide+Mute).

## Working rules (from the owner)
- **Batch, then push.** Keep fixes batched into one build locally. Commit and push only when the owner says "push".
- **Keep `HANDOFF.md` updated** whenever state, rules, or priorities change.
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
- **Workflow:** the root `.github/workflows/sift-build.yml` (not `NuvioTV/.github/`, which is upstream's and inert). `sift-release.yml` calls it on a push to `dev` that changes any app, unless the message has `[skip ci]`.
- **Main APK:** the **full** flavor (`:app:assembleFullRelease`, lint and sentry tasks skipped), published as `nuvio-sift.apk`. A sed in the workflow sets the full flavor's `applicationId = "com.nuvio.app"` (installs as `com.nuvio.app.sift`) and `GITHUB_REPO` to `NuvioSift`.
- **Backup APK:** after the main release, the Play Store flavor builds as `playstore-backup-nuvio-sift.apk`. That step is continue-on-error, and the two editions build one after the other because both at once ran out of memory.
- **Releases:** tagged `sift-N`. Obtainium users get `nuvio-sift.apk`.
- **Session limits seen from Claude sessions:**
  - GitHub REST works. GraphQL (`gh release list` and similar) is blocked, so use `gh api repos/...`.
  - Repo settings writes and release edits were refused.

## Current state and past builds
The live release state is in the root `HANDOFF.md`. What shipped in `sift-19` to `sift-28` is in `HANDOFF-history.md`.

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
