# Nuvio Sift handoff (read this first)

Context for any developer or AI agent picking up Sift. Last updated 2026-12-24.

Sift is an unofficial fork of Nuvio that adds family-friendly viewing. **This repo, `ZEKEyo/NuvioSift` (branch `dev`), holds every Sift app and every release.** It was the `NuvioTV-Sift` repo, renamed and turned into a monorepo on 2026-12-18; old links redirect here.

Older, per-app detail (feature history, file maps) lives in `NuvioTV/HANDOFF.md`, `NuvioApp/HANDOFF.md` (the iPhone + Windows app) and `NuvioApp/HANDOFF-iPhone-history.md` (the old iPhone folder's notes).

## Layout
| Folder | App | Upstream | Release tags |
|---|---|---|---|
| `NuvioTV/` | Android TV (Android, Kotlin/Java) | `NuvioMedia/NuvioTV` (`dev`) | `sift-N` (marked latest) |
| `NuvioApp/` | iPhone / iPad **and** Windows PC: one Kotlin Multiplatform codebase (+ Swift for iOS) | `NuvioMedia/NuvioDesktop` (`Dev`), which builds iOS too | `ios-sift-N` + rolling `ios-latest`; `desktop-sift-N` (pre-release), `desktop-runtime` (libmpv DLL) |
| `sift-core/` | Sift logic shared by all three apps (plain Kotlin, compiled into both builds) | none | none |
| `sift-addon/` | Website, subtitles addon, caption cache, scene hub, Setup Sync | none | Vercel project `sift-nuvio` |

Each app folder keeps its upstream's own files (including inert upstream `.github/` folders). The active CI is only the root `.github/workflows/`.

**Merged 2026-12-18:** the iPhone and Windows apps are one folder, `NuvioApp/` (formerly `NuvioDesktop/`, the newer upstream that already had the iPhone Sift wiring). `NuvioMobile/` was removed; its history stays in git. Sift code for both lives once in `NuvioApp/composeApp/src/commonMain/kotlin/com/nuvio/app/features/sift/`.

**`sift-core/`** holds logic all three apps share. Both builds compile it as extra source (no library to publish). It starts with the scene-skip merge rule (`SiftSceneRules`); move more Sift logic there when the TV and app versions match. Change shared logic there, not in each app.

## Flagship features
1. **Profanity filter.** Censors subtitles and mutes profanity word by word from on-device speech recognition. All apps.
2. **Dubtitles.** Finds the English subtitle that matches the English dub; AI Auto-Dubtitle / AI Live Captions; shared Vercel cache. All apps.
3. **Scene skipping.** Community hub (`sift-nuvio.vercel.app/scenes`), skip files, SDH clues, in-player flagging; Ask / Auto-skip / Hide & mute. All apps. Windows adds NudeNet visual detection and sends scenes to the hub and to a TV on the LAN (`POST :8787/scenes`).

## Working rules (from the owner)
- **Batch, then push.** Commit and push only when the owner says "push".
- **Keep this `HANDOFF.md` updated** whenever state, rules, or priorities change. Docs-only commits use `[skip ci]`.
- **One build number for every app (owner's rule, 2026-12-18).** No app is ever ahead of or behind the others. A push to `dev` that changes any app folder builds all three apps with the same number N (`sift-release.yml`). `[skip ci]` skips all of them.
- **Never say "CleanStream" or "Clean Stream".** The name is **Nuvio Sift** / **Sift**.
- **AI transcription on non-anime titles is called "AI Live Captions"**, never "dubtitle".
- **Testing is done by the owner** on an Android TV box, an iPhone 17 Pro and a Windows PC. Read the player logs and Sift diagnostics they share.
- **Ask before using ADB** on the owner's TV.
- **iPhone build rule:** after any push that builds the apps, check the `Sift release` run's iPhone job about 15 minutes later. If it is still queued or never got a runner, cancel the run if needed and **re-run its failed jobs** (`POST /actions/runs/{id}/rerun-failed-jobs`) instead of starting a new run. The number is tied to the commit, so the iPhone build keeps the same N as TV and Windows. Since 2026-12-23 `retry-mac-build.yml` does these re-runs; still check that it is working.
- The owner prefers plain language and short answers.

## CI and releases
- `sift-release.yml` is the only workflow a push starts. It picks N = the highest `sift-N` / `ios-sift-N` / `desktop-sift-N` number + 1 (a commit that already has a Sift release reuses its number, so re-runs keep N), then calls the three app workflows below with that N. The first shared number is **30** (the last per-app numbers were `sift-28`, `ios-sift-29`, `desktop-sift-1`). Publishing is safe to repeat: an existing release gets its files replaced.
- `retry-mac-build.yml` starts when a `Sift release` run ends without success. If GitHub had no Mac for the iPhone job ("not acquired by Runner"), it re-runs only that job on the same run until it gets one (stops at try 45; GitHub allows 50). It leaves real failures, hand-cancelled builds and runs with a newer one on the same branch alone. Start it by hand: `gh workflow run retry-mac-build.yml -f run_id=<run>`.
- Every build saves its files on the run page, test branches included: `nuvio-sift-apk`, `nuvio-sift-windows-msi`, `nuvio-sift-ipa`. If `dev` can't get a Mac but the same commit passed on a `ci-test/` branch, that iPhone file can be released by hand as `ios-sift-N` (check that its build number is N).
- `sift-build.yml` (TV): ubuntu, Java 17, `:app:assembleFullRelease`, then the Play Store backup APK. Release `sift-N`, `--latest`, keeps 5.
- `sift-ios-build.yml` (iPhone): `xcode-27` runner, Debug configuration, Builds with the newest stable Xcode, but resolves Swift packages with Xcode 27.2.0 first, because Xcode 27.3's SwiftPM can't unpack the onnxruntime-libs zips on an empty cache. Releases `ios-sift-N` (not latest, keeps 5) and updates `ios-latest` with `nuvio-sift.ipa` + `sidestore.json`.
- `sift-desktop-build.yml` (Windows): `windows-2022`, Java 25, WebView2 SDK from NuGet, `:composeApp:packageReleaseMsi`. Package version `1.0.N` so Windows Installer upgrades. Pre-release `desktop-sift-N` with `NuvioSift-Windows-x64.msi`, keeps 5.
- **`/releases/latest` must always be a TV release** (Obtainium and the TV updater read it). Every iPhone and desktop release uses `--latest=false`.
- Optional repo secret **`TMDB_API_KEY`** feeds all three builds (smart search, discover, actor credits). **Set 2026-12-18**; builds from then on have it. To replace it: `gh secret set TMDB_API_KEY -R ZEKEyo/NuvioSift`.
- Desktop runtime: `libmpv-2.dll` (115 MB) is not in git. CI downloads it from the `desktop-runtime` release (`scripts/fetch-desktop-runtime.ps1`, SHA-256 checked). For local runs, `scripts/fetch-desktop-runtime.ps1 -LocalDev` also gets a prebuilt `player_bridge.dll` and `WebView2Loader.dll`.
- No Git LFS in this repo. Old upstream desktop commits contain LFS pointer files; check them out with `GIT_LFS_SKIP_SMUDGE=1`.
- **If a push fails with "can not upload new objects to public fork"**, git-lfs hooks are installed in your clone (`git lfs install` puts them in `.git/hooks`). Delete `.git/hooks/pre-push`, `post-checkout`, `post-commit` and `post-merge` (they only run git-lfs), then push again. Expect this after merging upstream NuvioDesktop commits into `NuvioApp/`.
- Session limits seen from Claude cloud sessions: GitHub REST works, GraphQL (`gh release list`) is blocked, so use `gh api repos/...`.

## Taking upstream updates
Each folder keeps its upstream history, so upstream merges work with the subtree option, for example:
```
git remote add upstream-tv https://github.com/NuvioMedia/NuvioTV.git
git fetch upstream-tv dev
git merge -X subtree=NuvioTV upstream-tv/dev
```
Same for `NuvioApp` from `NuvioMedia/NuvioDesktop` (`Dev`): `git merge -X subtree=NuvioApp upstream-desktop/Dev`, with `GIT_LFS_SKIP_SMUDGE=1`. (`NuvioMedia/NuvioMobile` is no longer merged; NuvioDesktop carries the same iOS app.)

## Current state (2026-12-24)
- **Build 33 is live on all three apps.** The owner reports normal iPhone playback and on-time PC muting. The 4K HEVC log shows VideoToolbox, nominal temperature and no multi-second main-thread stalls in the three-minute sample.
- **Build 34 is releasing from `dev` (2026-12-24):** Live TV, Sports, recordings, multiview, Setup Sync, upstream updates and better scene skipping. All three apps passed on `ci-test/build34` (run `51616581936`) first. Check the `Sift release` run on `dev`; the iPhone may wait hours for a Mac. No real playlist, device or real-account sync has been tried yet.
- `ZEKEyo/NuvioMobile-Sift` is **archived**; its old SideStore source gets nothing newer than `ios-sift-29`.
- Notes for builds 28 to 31 are in `HANDOFF-history.md`.

## Facts that still apply from earlier builds
- **Local test limitations** are listed under verification below. `compileAndroidMain` fails on clean upstream too (`PointerButton` in commonMain), so `NuvioApp` Android host tests can't run; shared Sift tests run through `desktopTest`.
- **Scene hub votes:** one vote per device per scene. The hub keys a vote on the app's `voterId` if sent, else a hash of the sender's IP; a repeat PC sync adds nothing (`alreadyVoted`). Hashes are never returned by `GET /scenes`. Works with every app already installed. Optional env `SCENE_VOTER_SALT` on Vercel.
- **Scene merge gap 90 s → 20 s** in all three apps (`SCENE_COALESCE_GAP_MS`). The merge also runs when saving your own flags, so 90 s used to glue separate scenes together for good. Exception: the Windows/iPhone visual detector's own frame hits join across 60 s (`VISUAL_HIT_GAP_MS`), because sampled frames of one scene leave gaps (Wolf of Wall Street: 22 s).
- **Windows Sift has its own folders:** `%APPDATA%\Nuvio Sift` and `%LOCALAPPDATA%\Nuvio Sift\Cache` (was `Nuvio`, shared with regular Nuvio Desktop). On first start it copies the top-level settings files from `%APPDATA%\Nuvio` once and hard-links the `audiosync`, `sift` and `subtitle-fonts` model folders (no re-download, no extra disk space). Downloads and caches stay put; the old folder is never changed. The app-icon setting now changes only `Nuvio Sift.lnk` shortcuts (it used to re-icon regular Nuvio's `Nuvio.lnk`).
- **Website** (`sift-addon/`): version 1.3.1, the vote fix, and the home page says "Scene Skipping" (git had wrongly said "Parallel Streaming"). **Live from git since 2026-12-19** (production deployment `dpl_HdEMaYtMN75YT1sUPd8FKxssEsPm`; all 12 file hashes match commit `1c60e38e3`). Vercel is not connected to GitHub, so a website change is deployed by uploading `sift-addon/` files (Vercel CLI from `sift-addon/`, or the Vercel connector's `create_deployment` with the files, then a production redeploy).
- **NuvioApp's shared code now builds for iPhone too.** Windows code in `commonMain` had used Java-only calls (`System.currentTimeMillis`, `synchronized`, `@Volatile`, `@Synchronized`, `Dispatchers.IO`). Use the common versions instead: `WatchProgressClock.nowEpochMs()`, atomicfu `SynchronizedObject`/`synchronized`, `kotlin.concurrent.Volatile`, `Dispatchers.Default`. A local `compileKotlinDesktop` does not catch these; only the iPhone CI build does, so test NuvioApp changes on a `ci-test/` branch.
- **Visual nudity detection off by default** on Windows too (new pref key `sift_scene_skip_visual_v2`, so everyone starts off). The NudeNet ONNX session is now freed when playback ends.

## Next build in progress (local)
- Official updates integrated from `upstream-tv/dev` at `d96970ca74` and `upstream-desktop/Dev` at `1d282e566d`. These include keeping the selected subtitle after player rebuilds, keeping TV QR sign-in buttons visible and limiting Windows installer cleanup. The earlier upstream check found no newer Nuvio Enhanced changes to port.
- IPTV sources are `iptv-tv/dev` at `8a4084a5bc` and `iptv-ios/main` at `be0e6afd22`. The iPhone fork supplies common Kotlin. Windows has its own database, file, playback and recording implementations. The IPTV work covers playlists, guide, live playback, Sports, multiview, recordings, on-demand content and backups. VPN, music and YouTube pages are outside this merge. The TV updater reads Sift build numbers, and the Windows workflow tests upgrades and uninstall on a runner.
- Windows multiview uses one libmpv renderer per visible channel. Use ordinary web streams and a provider with enough simultaneous connections. Portal logins and DRM channels require the main player. Closing, hiding or losing access to a pane releases its player.
- **Setup Sync** uses the official Nuvio sign-in and the Sift website's `/v1/setup` and `/v1/setup/previous` routes. It offers backup, restore and combine choices. Device-specific performance choices such as visual scanning stay local. The TV's personal TMDB key uses provider credential sync. Captions upload in batches and on completion. First sign-in ignores the automatic VOD group label default. When changing users, compare the local setup with the last successful local snapshot. This avoids mistaking fields added while reading a playlist for unsaved changes.
- **Setup Sync is live since 2026-12-24** (production deployment `dpl_7b7af3wQyaRn8SRrPB5j3AAEYJc2`, files from `131d9d1612`; roll back to `dpl_HdEMaYtMN75YT1sUPd8FKxssEsPm`). Storage is Vercel Blob, no Redis. `SIFT_SETUP_KEY` is set for production as a sensitive variable that Vercel cannot show again; the only copy is `~/.nuvio-sift/SIFT_SETUP_KEY.txt` on the owner's PC. **Never change or lose it:** every saved setup becomes unreadable. Do not switch the store to Redis without migrating the records. Create, conflict, update and delete were checked on the real Blob store with a made-up account. To deploy again: run `npm test`, then `vercel deploy --prod --skip-domain` from a copy of `sift-addon/`, check that link, then `vercel promote`.
- **Scene skipping** retries a failed community lookup after 15 seconds, backs off up to five minutes and refreshes successful results after five minutes. Captions support speaker labels and descriptive nudity tags. A rewind directly into a skipped scene triggers it again. On Windows the opt-in scanner checks actual sample times and verifies weaker detections with neighbors. Full scans sample every two seconds, can be stopped and can use significant bandwidth. They cannot guarantee detection of all scenes. Use Send Skips to Phone & TV to share results.
- Keep the iPhone controls optimization from build 33. The shared controls state is still built only inside `if (isDesktop)`. For the first push use a `ci-test/` branch and verify the iOS build and installer before releasing.

## Local verification for the next build (2026-12-24)
- Full Windows desktop run with `SIFT_SYNC_TEST_URL` pointed at the local Sift handler and fake sign-in/storage returned 3,691 passed, 16 skipped and 5 failed out of 3,712. All 13 account tests, both multiview tests, all seven scanner checks, scene rules, resource and cache tests passed. A separate run using an in-memory service also passed all 24 account, scanner, multiview and cache tests. The local handler was stopped afterwards.
- `HomePrefetchTest` was a real bug, now fixed in `HomePrefetch.desktop.kt`: after one slow first row, Compose's average cost stayed over the 4 ms budget, so the next row was skipped for 24 frames and dropped. A waiting row now gets up to 64 ms. Windows still fails three `LinuxUpdateInstallTest` path assertions and two upstream `UpdateFilesTest` cases (creating symbolic links requires a privilege this account lacks). The previous `DesktopCacheTest` failures were fixed by closing URL and JAR resources. The installer scripts parse and retain the Sift upgrade ID. Verify the MSI on CI.
- The full TV suite was re-run on the final TV code: 6,644 tests, 6 skipped, 4 failed. Three are `ProfileDataStoreFactoryStartupIoTest`: `File.renameTo` replaces an existing file on Android but not on Windows, so they always fail here. The fourth, `SubtitleCredentialScopeTest` (hostname verification redirect), came from running the suite in three processes (`maxParallelForks = 3` in a temporary init script, 4.5 minutes instead of 8.5): another test's Conscrypt provider mixed with Java's desktop TLS code, which Android does not have. It passes on its own and in a single-process run.
- Website and Setup Sync tests passed with local storage and fake accounts. No production credentials or deployment were used. Both Windows playback panes rendered separate streams in the loopback test. The scanner also read a non-keyframe from a stream requiring a user agent, referrer and two custom headers. Keep list fields intact with libmpv's `change-list` command.
- **Checking iPhone Kotlin on Windows:** `:composeApp:compileCommonMainKotlinMetadata` checks the shared code. For `iosMain`, temporarily skip the `cinterops { }` block in `NuvioApp/composeApp/build.gradle.kts` and run `:composeApp:compileKotlinIosArm64` (about 4 minutes), then undo it. Errors in the files that use those links (`IosSqlite`, `*Crypto*`, `CC_*` hashes, `AppIconPlatform.ios`) are expected; any other error is real. Swift and linking still need the Mac. On 2026-12-24 only the expected errors were left.
- iPhone still needs Mac CI. Live TV platform declarations and iOS property lists were checked locally. Real playlists, devices, visual detector accuracy, installer upgrades and cross-device sync still need verification.

## Build 33 (released: `sift-33` and `desktop-sift-33` 2026-12-22, `ios-sift-33` 2026-12-23, run `51076335667`; all three builds checked first on `ci-test/build33-player`, run `51053794918`)
From the owner's build-32 test: iPhone player still very slow (20-30 s to load, sound from the start and then a jump to the resume point, controls up to 30 s late, timestamps stuck, sound after force-close); Windows mutes swears slightly late.
- **iPhone cause:** `RenderPlayerRuntimeUi` rebuilt the whole `PlayerControlsState` on every playback tick (4x/s) on the main thread. Only the Windows player uses it; the iPhone threw it away. It came with the app merge (`1c60e38e3`) and includes every subtitle, source and episode. The owner's film had 1,417 subtitles, and diagnostics showed the main thread blocked 5-12 s at a time, even paused. Now `buildPlayerControlsState()` runs only when `isDesktop`. **Never build it on iPhone again.**
- **Subtitle menu (Windows too):** built only when an input changes. `PlayerControlsSubtitleCostTest` (1,417 subtitles): 30.2 ms → 0.7 ms per tick on the dev PC. `visibleAddonSubtitles` is now a `derivedStateOf`. The subtitle and sources panels are composed only while open (`ComposeWhileShown`).
- **iPhone resume:** mpv opens the file at the resume point (`start`, new `startPositionMs` on the bridge). Until playback starts, the player reports the resume point, not 0. Retry uses the last played position. Percent-only resume still seeks after loading.
- **iPhone, smaller:** dubtitle candidate sorting runs on `siftLane`; no head-start pause on a stream too heavy to listen to; the player mutes and pauses on `willTerminate`.
- **Windows mute timing:** its own loop off the UI thread, reading `audio-pts`, muting 100 ms early and unmuting 40 ms early (`MuteSchedule.decide`, `SIFT_MUTE_LEAD_US` / `SIFT_UNMUTE_LEAD_US` in `PlayerEngine.desktop.kt`). It was one step of the 100 ms UI loop with no lead. `setSiftMuted` no longer takes the controller lock.
- **Diagnostics:** iPhone `[Health]` lines add "player screen rebuilds: Nx, avg, worst ms". If the main thread still blocks while that is low, the cause is outside the player screen.
- **Your own TMDB key (all three apps):** Settings > TMDB. The key is checked with TMDB before it is saved, then the app asks "Use your key for better search?"; a toggle ("Use my key for smart search") stays under the key. No key = the built-in one, as before. iPhone/Windows: `TmdbSettingsRepository.effectiveApiKey()` (metadata) and `searchApiKey()` (smart search, Discover). TV (new there): `core/tmdb/TmdbApiKeys` replaces every direct `BuildConfig.TMDB_API_KEY`. On TV the key stays on the device: it is in `credentialProfileSettingsKeys`, so the account settings upload skips it. Moving it between devices is Phase 5 work.
- Checked: full `desktopTest`, 2,597 tests, only the 6 known failures; TV Sift, sync and TMDB tests, 129 passed; the iPhone and Swift code compiled on CI. The owner later confirmed iPhone playback and PC mute timing.
- Gotchas: since 2026-12-22 GitHub often gives the iPhone job no `xcode-27` Mac (17 of 19 tries for this build; other projects report the same, see actions/runner-images#15291). The job is then cancelled after 15 minutes with no runner and no steps; re-run failed jobs until it gets one. Since 2026-12-23 GitHub does this itself (`retry-mac-build.yml`). Locally, do not run the NuvioApp and NuvioTV Gradle builds at the same time: the second one fails with "Timeout waiting to lock journal cache".

## Build 32 (released 2026-12-20: `sift-32`, `ios-sift-32`, `desktop-sift-32`, run `50571965885`; iPhone code checked first on `ci-test/build32-iphone`, run `50570183731`)
From the owner's build-31 test: startup animation still says only "nuvio"; iPhone search closes the keyboard after one letter; iPhone still "extreme lag and player issues" (heat not tested long enough).
- **Startup animation:** the iPhone/Windows intro is `NuvioApp/composeApp/src/commonMain/composeResources/files/splash*.json` (Lottie, vector letters), not the wordmark PNG. All 7 variants now move "nuvio" up 66 px and fade in S, I, F, T underneath (Arial Bold outlines fitted to the PNG letters, gradient from each variant's PNG), frames 48-70; length 1.2 s → 1.4 s. `SplashAnimationResourcesTest` (desktop) parses and draws all 7.
- **Search regression (build 31):** the keyboard closed on `listState.isScrollInProgress`, but the field is in the list's sticky header, so each keystroke's cursor bring-into-view counted as a scroll. Now only a finger drag (`DragInteraction.Start` on `listState.interactionSource`) closes it.
- **iPhone lag (partial):** with no subtitles loaded, build 31 still listened to the whole soundtrack on a heavy stream, i.e. downloaded the film twice. Now, on iPhone only, a heavy stream (>= 2.5 MB/s) or a hot phone with no subtitles pauses word muting (guided mode resumes when subtitles load; AI Live Captions still runs if the user turns it on). Diagnostics line: "... word muting paused so the film isn't downloaded twice".
- **iPhone player freezes (owner, build 31, Wolf of Wall Street):** controls stay on screen, play button stuck, audio starts before video, every button ~10 s late, sound keeps going a few seconds after force-closing, phone hot; menus fine; "started with Phases 1-4 and NudeNet". All of that points at a blocked main thread. Sift work that ran on the main thread, now fixed:
  - Every subtitle pick (including each automatic dubtitle switch) parsed, indexed (`AutoDubtitle.setReferenceCues`, `SiftSceneSkip.setSubtitleCues`, `SiftEngine.setCues`) and censored (`SiftSubtitleCensor.censorFile`) the whole film's subtitles on the main thread. Now on one serial background lane (`siftLane` in `PlayerEngine.ios.kt`), as are `setCues(null)`, `setSubtitleDelayMs` and the visible-line mute.
  - The 250 ms player loop also ran Sift's tick (`SiftEngine.tick/onSeek/heardBetween`, `AutoDubtitle.update`) on the main thread; `SiftEngine`'s single lock is shared with the listener thread, so the main thread waited on it. Split into a main-thread loop (player state only) and a Sift loop on `siftLane`.
  - `PlatformPlayerSurface` read the whole `SiftSceneSkip.state` (new object every tick since Phases 1-4), so the whole player view recomposed 4x/s. It now reads only `muteAudio` (mapped + `distinctUntilChanged`).
  - Seek thumbnails (Phases 1-4): each scrub step started a new grab (new connection + 4K keyframe software decode) while earlier ones still ran. Now one at a time (`siftGrabSeekThumbnailBitmap`, Mutex), none when the phone is hot.
  - "Ends at" clock made a new `NSDateFormatter` per redraw; now one shared. `AVAudioSession.outputLatency` read every 2 s instead of every 250 ms.
- **Diagnostics now survive a force-close:** `SiftDiagnostics` saves its events every 5 s (iPhone: Caches/`sift_diagnostics.log`; Windows: cache dir) and the export adds "previous app session". Events carry a UTC clock. New `[Health]` lines every 15 s while a file is open: mpv `hwdec-current`, codec/size, fps, dropped frames, cache seconds, network Mbit/s, thermal state, app memory (`phys_footprint`), proxy on/off, and the worst main-thread delay; plus "main thread blocked N ms" when the player loop is 2 s+ late. Use these to confirm the fix or find what's left (e.g. hwdec not VideoToolbox, memory pressure).

## Open issues
- iPhone users who added the old `NuvioMobile-Sift` SideStore source must re-add the new one (`.../NuvioSift/releases/download/ios-latest/sidestore.json`). The old `NuvioTV-Sift/.../ios-latest/sidestore.json` URL keeps working through GitHub's redirect.
- The repo still shows "forked from NuvioMedia/NuvioTV"; only GitHub Support can detach it.

## Next priorities, in order
1. Confirm that build 34 published on all three apps (`sift-34`, `desktop-sift-34`, `ios-sift-34`) and fix anything the owner reports from it.
2. On devices, use a test account and export a backup first. Import a playlist, open the guide and a Sports event, switch channels, try supported multiview sources and make a short recording. Check sync from phone to TV and PC, a second-account sign-in, restore and delete. Confirm playhead, mute and subtitle behavior after changing sources.
3. Still worth testing from builds 30–33 are resume and force-close audio on iPhone, Settings Back, personal TMDB key and smart search, dead-link fallback, TV scrolling, PC cold start and CPU/RAM, scene timing and PC-to-TV scene sharing. Startup branding, keyboard behavior, iPhone player responsiveness and PC mute timing were already confirmed.
4. Move matching profanity lists, caption scoring and smart-search parsing into `sift-core/` over time. The Rust player comparison remains on hold.

## Paused (don't start unless the owner asks)
- **Apple TV.** The owner has no Apple TV to test on.
- **Dual subtitles, and playback work for budget boxes.**
- **macOS and Linux desktop builds** (the Sift desktop build ships Windows only; the macOS runtime libraries are not in this repo).
