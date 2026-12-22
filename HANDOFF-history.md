# Nuvio Sift: past builds (monorepo creation to build 31)

History only. "Live" below means live at that time. The current state is in `HANDOFF.md`.

## State as of 2026-12-18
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
