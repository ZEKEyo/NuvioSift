# Nuvio Sift handoff (read this first)

Context for any developer or AI agent picking up Sift. Last updated 2026-12-18.

Sift is an unofficial fork of Nuvio that adds family-friendly viewing. **This repo, `ZEKEyo/NuvioSift` (branch `dev`), holds every Sift app and every release.** It was the `NuvioTV-Sift` repo, renamed and turned into a monorepo on 2026-12-18; old links redirect here.

Older, per-app detail (feature history, file maps) lives in `NuvioTV/HANDOFF.md`, `NuvioApp/HANDOFF.md` (the iPhone + Windows app) and `NuvioApp/HANDOFF-iPhone-history.md` (the old iPhone folder's notes).

## Layout
| Folder | App | Upstream | Release tags |
|---|---|---|---|
| `NuvioTV/` | Android TV (Android, Kotlin/Java) | `NuvioMedia/NuvioTV` (`dev`) | `sift-N` (marked latest) |
| `NuvioApp/` | iPhone / iPad **and** Windows PC: one Kotlin Multiplatform codebase (+ Swift for iOS) | `NuvioMedia/NuvioDesktop` (`Dev`), which builds iOS too | `ios-sift-N` + rolling `ios-latest`; `desktop-sift-N` (pre-release), `desktop-runtime` (libmpv DLL) |
| `sift-core/` | Sift logic shared by all three apps (plain Kotlin, compiled into both builds) | none | none |
| `sift-addon/` | Website, subtitles addon, dubtitle cache, scene hub | none | Vercel project `sift-nuvio` |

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
- **iPhone build rule:** after any push that builds the apps, check the `Sift release` run's iPhone job about 15 minutes later. If it is still queued or never got a runner, cancel the run if needed and **re-run its failed jobs** (`POST /actions/runs/{id}/rerun-failed-jobs`) instead of starting a new run. The number is tied to the commit, so the iPhone build keeps the same N as TV and Windows.
- The owner prefers plain language and short answers.

## CI and releases
- `sift-release.yml` is the only workflow a push starts. It picks N = the highest `sift-N` / `ios-sift-N` / `desktop-sift-N` number + 1 (a commit that already has a Sift release reuses its number, so re-runs keep N), then calls the three app workflows below with that N. The first shared number is **30** (the last per-app numbers were `sift-28`, `ios-sift-29`, `desktop-sift-1`). Publishing is safe to repeat: an existing release gets its files replaced.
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

## Current state (2026-12-18)
- **Monorepo created 2026-12-18:** `ZEKEyo/NuvioTV-Sift` renamed to `ZEKEyo/NuvioSift`; the iPhone and Windows apps were merged in with their full history (commit `3cce37855`). `ZEKEyo/NuvioMobile-Sift` is **archived** with a "moved" notice. Its old SideStore source (on its `ios-sift-28` release) was updated once to offer `ios-sift-29` from this repo; it gets nothing newer.
- **Live:**
  - Android TV **`sift-28`** (run `50333235712`, `/releases/latest`).
  - Windows **`desktop-sift-1`** (run `50333235722`, pre-release, `NuvioSift-Windows-x64.msi`, 356 MB). First Sift Windows build.
  - iPhone **`ios-sift-29`** (run `50381582849`, also on `ios-latest`). Getting there: run #1 waited through 16 attempts with no `xcode-27` runner, then it and run #2 failed because Xcode 27.3's SwiftPM can't unpack onnxruntime-libs on an empty cache. Fixed by resolving packages with Xcode 27.2.0 first.
- **In the first monorepo push (all three apps):**
  - Scene skip timing: Ask prompt 12 s ahead; Auto-skip starts 2.5 s early and hides the screen while the seek lands; Hide & mute starts 2 s early and holds 1.5 s after; scenes less than 90 s apart merge into one; Scene skipping is on by default.
  - Fixed: a rewound or replayed scene that was already auto-skipped is skipped again (it used to stay blacked out for its whole length).
  - Fixed: re-opening the same title no longer resets the scene-skip screen state.
  - TV: new `POST /scenes` on the companion server (port 8787) imports scenes sent from the PC; they are kept apart from the hub's scenes so a late hub reply can't erase them.
  - Smart search: structured queries ("korean thriller", "90s sci-fi") show a pure "Best Match · …" discover row; "foreign" now searches 3 pages of TMDB discover and filters out English titles (TMDB ignores `without_original_language`, so the filter is done in the app).
  - Fixed **Dead Link Skip** on all three apps: with the default Manual source selection it never found a next source (it showed "trying next link" and then the error), and on TV a source the user picked that took more than 15 s to start was cut off with an error. Now a failed source moves on to the next source in list order (at least 3 tries), and a slow start is never cut off unless the upstream auto-play fallback is on.
  - Windows: the in-app updater now reads only `desktop-sift-*` releases from this repo (it used to read upstream Nuvio Desktop, which would have replaced Sift). The installer is named **Nuvio Sift** with its own upgrade id, so it installs next to regular Nuvio Desktop.
  - Windows: NudeNet model downloads are checked against pinned SHA-256 hashes.
- **Known test failures that are not Sift bugs** (Windows dev machine): desktop `DesktopCacheTest` ×2, `HomePrefetchTest` ×1, `LinuxUpdateInstallTest` ×3 (fail on clean upstream too). `compileAndroidMain` fails on clean upstream too (`PointerButton` in commonMain), so `NuvioApp` Android host tests can't run; shared Sift tests run through `desktopTest`.

## Build 30 (2026-12-18)
- **iPhone + Windows merged into `NuvioApp/`; `sift-core/` shared with TV** (see Layout). Checked first with a no-publish `ci-test/` run.
- **Scene hub votes:** one vote per device per scene. The hub keys a vote on the app's `voterId` if sent, else a hash of the sender's IP; a repeat PC sync adds nothing (`alreadyVoted`). Hashes are never returned by `GET /scenes`. Works with every app already installed. Optional env `SCENE_VOTER_SALT` on Vercel.
- **Scene merge gap 90 s → 20 s** in all three apps (`SCENE_COALESCE_GAP_MS`). The merge also runs when saving your own flags, so 90 s used to glue separate scenes together for good. Exception: the Windows/iPhone visual detector's own frame hits join across 60 s (`VISUAL_HIT_GAP_MS`), because sampled frames of one scene leave gaps (Wolf of Wall Street: 22 s).
- **Windows Sift has its own folders:** `%APPDATA%\Nuvio Sift` and `%LOCALAPPDATA%\Nuvio Sift\Cache` (was `Nuvio`, shared with regular Nuvio Desktop). On first start it copies the top-level settings files from `%APPDATA%\Nuvio` once and hard-links the `audiosync`, `sift` and `subtitle-fonts` model folders (no re-download, no extra disk space). Downloads and caches stay put; the old folder is never changed. The app-icon setting now changes only `Nuvio Sift.lnk` shortcuts (it used to re-icon regular Nuvio's `Nuvio.lnk`).
- **One build number for all apps** (`sift-release.yml`, see CI).
- **Website** (`sift-addon/`): version 1.3.1, the vote fix, and the home page says "Scene Skipping" (git had wrongly said "Parallel Streaming"). **Live from git since 2026-12-19** (production deployment `dpl_HdEMaYtMN75YT1sUPd8FKxssEsPm`; all 12 file hashes match commit `1c60e38e3`). Vercel is not connected to GitHub, so a website change is deployed by uploading `sift-addon/` files (Vercel CLI from `sift-addon/`, or the Vercel connector's `create_deployment` with the files, then a production redeploy).
- **NuvioApp's shared code now builds for iPhone too.** Windows code in `commonMain` had used Java-only calls (`System.currentTimeMillis`, `synchronized`, `@Volatile`, `@Synchronized`, `Dispatchers.IO`). Use the common versions instead: `WatchProgressClock.nowEpochMs()`, atomicfu `SynchronizedObject`/`synchronized`, `kotlin.concurrent.Volatile`, `Dispatchers.Default`. A local `compileKotlinDesktop` does not catch these; only the iPhone CI build does, so test NuvioApp changes on a `ci-test/` branch.
- CI test runs now upload the APK/MSI from the build folder (they used to look for a file only the publish step makes).

## Build 31 (released 2026-12-19: `sift-31`, `ios-sift-31`, `desktop-sift-31`, run `50481705412`)
From the owner's build-30 iPhone test (Wolf of Wall Street 40-90 GB: extreme lag, hot phone; Windows 1.3 GB idle, 2.5-3 GB and 10-30% CPU playing).
- **iPhone heat causes found (all Sift-added):**
  1. The profanity listener ("Listen to everything", on by default) re-opens the file over its own connection for every 28 s of audio. Audio is interleaved with video, so on a 4K remux it downloads the whole movie a second time next to mpv (~2x network, plus TrueHD decode and ASR). **Fix:** once a read shows >= 2.5 MB/s (`HEAVY_STREAM_BYTES_PER_SEC`), or iOS reports thermal state serious, it listens only around subtitle swear lines (guided mode) when subtitles are known. Without subtitles it still listens to everything. TV is not affected: it copies the audio ExoPlayer already demuxed.
  2. The iPhone "visual nudity scan" (skin-colour heuristic) software-decoded 4K keyframes from a second download every 6 s, and it was on by default. **Removed** from iPhone (the Swift `SiftVisualSceneScanner` is now unused).
  3. The word-mute timer read two mpv properties on the main thread every 10 ms for the whole film. **Now adaptive:** 250 ms, 10 ms only near a mute edge.
  4. Parallel range proxy: a dropped connection left a truncated chunk marked complete (stalls on re-request); chunk Data grew without reserved capacity; a 200 reply (range ignored) would have buffered the whole file. All fixed.
- **Visual nudity detection off by default** on Windows too (new pref key `sift_scene_skip_visual_v2`, so everyone starts off). The NudeNet ONNX session is now freed when playback ends.
- Windows storyboard (seek previews) grabs spaced 600 ms apart (was 90 ms) to stop CPU spikes at film start.
- **iPhone search:** keyboard now closes on Search and when results are scrolled (the field's focus was captured, so `clearFocus()` was ignored).
- **iPhone settings Back:** sub-pages (Playback > Player, Layout > Streams, About > Licenses, Integrations > TMDB, Usenet > Sorting, Media Servers > server) opened in place inside one nav entry, so Back jumped two levels. `SettingsRootDestination` now pushes each sub-page as its own route.
- **Logos:** every `app_logo_wordmark*.png` (NuvioApp and TV) now reads "nuvio / SIFT" (generated from the originals; the SIFT colour matches each icon variant). Used by sign-in, headers and the TV splash. (Not the iPhone/Windows startup animation: that is a Lottie file, fixed in build 32.)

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
1. **Check build 32 on iPhone:** owner plays Wolf of Wall Street for ~1 minute (pause, skip) and exports Sift diagnostics; the previous session is included even after a force-close. Read the `[Health]` lines: `hwdec` should be `videotoolbox`, "main thread blocked" should be gone, and watch `appMemory`/`thermal`. Also confirm the startup logo and search keyboard. Still to test from build 31: settings Back, TV smoothness, Windows CPU/RAM while playing. Still untested from build 30: scene-skip timing, Windows first start, Dead Link Skip, PC → TV scene sync, smart search.
   - Gotcha from build 31: `NSProcessInfo.thermalState` is not visible to Kotlin/Native; Swift reads it (`AudioSyncNativeBridge.isDeviceHot()`).
   - Idea on hold: a one-session Rust + libmpv Windows player spike to compare RAM/CPU with the Java app (owner asked about a Rust rewrite; full rewrite is ~700k lines, not recommended).
2. **Grow `sift-core/`:** move profanity lists, dubtitle scoring and smart-search parsing there once the TV and app versions are made to match.
3. **Phase 5:** Enhanced Account Sync.
4. **Phase 6:** Full Nuvio + IPTV merge (`NuvioPlusIPTV` / `NuvioPlusIPTV-IOS` reference forks).

## Paused (don't start unless the owner asks)
- **Apple TV.** The owner has no Apple TV to test on.
- **Dual subtitles, and playback work for budget boxes.**
- **macOS and Linux desktop builds** (the Sift desktop build ships Windows only; the macOS runtime libraries are not in this repo).
