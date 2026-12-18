# Nuvio Sift handoff (read this first)

Context for any developer or AI agent picking up Sift. Last updated 2026-12-18.

Sift is an unofficial fork of Nuvio that adds family-friendly viewing. **This repo, `ZEKEyo/NuvioSift` (branch `dev`), holds every Sift app and every release.** It was the `NuvioTV-Sift` repo, renamed and turned into a monorepo on 2026-12-18; old links redirect here.

Older, per-app detail (feature history, file maps) lives in `NuvioTV/HANDOFF.md` and `NuvioMobile/HANDOFF.md`. The PC port is described in `NuvioDesktop/HANDOFF.md`.

## Layout
| Folder | App | Upstream | Release tags |
|---|---|---|---|
| `NuvioTV/` | Android TV (Android, Kotlin/Java) | `NuvioMedia/NuvioTV` (`dev`) | `sift-N` (marked latest) |
| `NuvioMobile/` | iPhone / iPad (Kotlin Multiplatform + Swift) | `NuvioMedia/NuvioMobile` (`cmp-rewrite`) | `ios-sift-N`, rolling `ios-latest` |
| `NuvioDesktop/` | Windows PC (Kotlin Multiplatform, Compose Desktop) | `NuvioMedia/NuvioDesktop` (`Dev`) | `desktop-sift-N` (pre-release), `desktop-runtime` (libmpv DLL) |
| `sift-addon/` | Website, subtitles addon, dubtitle cache, scene hub | none | Vercel project `sift-nuvio` |

Each app folder keeps its upstream's own files (including inert upstream `.github/` folders). The active CI is only the root `.github/workflows/`.

`NuvioMobile/` and `NuvioDesktop/` are the same Kotlin Multiplatform codebase at different upstream points. Sift code in `composeApp/src/commonMain/.../features/sift/` exists in both: **change it in both** until they are merged into one folder (see priorities).

## Flagship features
1. **Profanity filter.** Censors subtitles and mutes profanity word by word from on-device speech recognition. All apps.
2. **Dubtitles.** Finds the English subtitle that matches the English dub; AI Auto-Dubtitle / AI Live Captions; shared Vercel cache. All apps.
3. **Scene skipping.** Community hub (`sift-nuvio.vercel.app/scenes`), skip files, SDH clues, in-player flagging; Ask / Auto-skip / Hide & mute. All apps. Windows adds NudeNet visual detection and sends scenes to the hub and to a TV on the LAN (`POST :8787/scenes`).

## Working rules (from the owner)
- **Batch, then push.** Commit and push only when the owner says "push".
- **Keep this `HANDOFF.md` updated** whenever state, rules, or priorities change. Docs-only commits use `[skip ci]`.
- **Builds run per folder:** a push to `dev` builds only the apps whose folder changed. `[skip ci]` skips all of them.
- **Never say "CleanStream" or "Clean Stream".** The name is **Nuvio Sift** / **Sift**.
- **AI transcription on non-anime titles is called "AI Live Captions"**, never "dubtitle".
- **Testing is done by the owner** on an Android TV box, an iPhone 17 Pro and a Windows PC. Read the player logs and Sift diagnostics they share.
- **Ask before using ADB** on the owner's TV.
- **iPhone build rule:** after pushing a change to `NuvioMobile/`, check the `xcode-27` run about 15 minutes later. If it is still queued or never got a runner, cancel it if needed and **re-run that same run** (`POST /actions/runs/{id}/rerun`) instead of starting a new one, so build numbers don't skip.
- The owner prefers plain language and short answers.

## CI and releases
- `sift-build.yml` (TV): ubuntu, Java 17, `:app:assembleFullRelease`, then the Play Store backup APK. Release `sift-N`, `--latest`, keeps 5. The file name is unchanged so numbering carries on from `sift-27`.
- `sift-ios-build.yml` (iPhone): `xcode-27` runner, Debug configuration, build number = newest `ios-sift-N` release + 1 (failed runs never use up a number; any run can be re-run). Builds with the newest stable Xcode, but resolves Swift packages with Xcode 27.2.0 first, because Xcode 27.3's SwiftPM can't unpack the onnxruntime-libs zips on an empty cache. Releases `ios-sift-N` (not latest, keeps 5) and updates `ios-latest` with `nuvio-sift.ipa` + `sidestore.json`.
- `sift-desktop-build.yml` (Windows): `windows-2022`, Java 25, WebView2 SDK from NuGet, `:composeApp:packageReleaseMsi`. Package version `1.0.N` so Windows Installer upgrades. Pre-release `desktop-sift-N` with `NuvioSift-Windows-x64.msi`, keeps 5.
- **`/releases/latest` must always be a TV release** (Obtainium and the TV updater read it). Every iPhone and desktop release uses `--latest=false`.
- Optional repo secret **`TMDB_API_KEY`** feeds all three builds (smart search, discover, actor credits). **Not set yet**: the owner needs to add one (free key from themoviedb.org) with `gh secret set TMDB_API_KEY -R ZEKEyo/NuvioSift`.
- Desktop runtime: `libmpv-2.dll` (115 MB) is not in git. CI downloads it from the `desktop-runtime` release (`scripts/fetch-desktop-runtime.ps1`, SHA-256 checked). For local runs, `scripts/fetch-desktop-runtime.ps1 -LocalDev` also gets a prebuilt `player_bridge.dll` and `WebView2Loader.dll`.
- No Git LFS in this repo. Old upstream desktop commits contain LFS pointer files; check them out with `GIT_LFS_SKIP_SMUDGE=1`.
- **If a push fails with "can not upload new objects to public fork"**, git-lfs hooks are installed in your clone (`git lfs install` puts them in `.git/hooks`). Delete `.git/hooks/pre-push`, `post-checkout`, `post-commit` and `post-merge` (they only run git-lfs), then push again. Expect this after merging upstream NuvioDesktop commits.
- Session limits seen from Claude cloud sessions: GitHub REST works, GraphQL (`gh release list`) is blocked, so use `gh api repos/...`.

## Taking upstream updates
Each folder keeps its upstream history, so upstream merges work with the subtree option, for example:
```
git remote add upstream-tv https://github.com/NuvioMedia/NuvioTV.git
git fetch upstream-tv dev
git merge -X subtree=NuvioTV upstream-tv/dev
```
Same for `NuvioMobile` (`NuvioMedia/NuvioMobile`, `cmp-rewrite`) and `NuvioDesktop` (`NuvioMedia/NuvioDesktop`, `Dev`). Use `GIT_LFS_SKIP_SMUDGE=1` for desktop merges.

## Current state (2026-12-18)
- **Monorepo created 2026-12-18:** `ZEKEyo/NuvioTV-Sift` renamed to `ZEKEyo/NuvioSift`; the iPhone and Windows apps were merged in with their full history (commit `3cce37855`). `ZEKEyo/NuvioMobile-Sift` shows a "moved" notice; archive it once `ios-sift-29` exists (first upload that build's `sidestore.json` to its latest release, so the old SideStore source reaches the new build).
- **Live:**
  - Android TV **`sift-28`** (run `50333235712`, `/releases/latest`).
  - Windows **`desktop-sift-1`** (run `50333235722`, pre-release, `NuvioSift-Windows-x64.msi`, 356 MB). First Sift Windows build.
  - iPhone: still **`ios-sift-28`** (old repo build). Run `50333235487` (run #1) never built: 16 attempts got no `xcode-27` runner, and attempt 17 failed because Xcode 27.3 RC can't unpack onnxruntime-libs on an empty SwiftPM cache. Run #2 failed the same way on stable Xcode 27.3.0. The workflow now resolves packages with Xcode 27.2.0 first (as the old repo's cache did) and numbers builds from the newest release, so the next successful run is **`ios-sift-29`**.
- **In the first monorepo push (all three apps):**
  - Scene skip timing: Ask prompt 12 s ahead; Auto-skip starts 2.5 s early and hides the screen while the seek lands; Hide & mute starts 2 s early and holds 1.5 s after; scenes less than 90 s apart merge into one; Scene skipping is on by default.
  - Fixed: a rewound or replayed scene that was already auto-skipped is skipped again (it used to stay blacked out for its whole length).
  - Fixed: re-opening the same title no longer resets the scene-skip screen state.
  - TV: new `POST /scenes` on the companion server (port 8787) imports scenes sent from the PC; they are kept apart from the hub's scenes so a late hub reply can't erase them.
  - Smart search: structured queries ("korean thriller", "90s sci-fi") show a pure "Best Match · …" discover row; "foreign" now searches 3 pages of TMDB discover and filters out English titles (TMDB ignores `without_original_language`, so the filter is done in the app).
  - Fixed **Dead Link Skip** on all three apps: with the default Manual source selection it never found a next source (it showed "trying next link" and then the error), and on TV a source the user picked that took more than 15 s to start was cut off with an error. Now a failed source moves on to the next source in list order (at least 3 tries), and a slow start is never cut off unless the upstream auto-play fallback is on.
  - Windows: the in-app updater now reads only `desktop-sift-*` releases from this repo (it used to read upstream Nuvio Desktop, which would have replaced Sift). The installer is named **Nuvio Sift** with its own upgrade id, so it installs next to regular Nuvio Desktop.
  - Windows: NudeNet model downloads are checked against pinned SHA-256 hashes.
- **Known test failures that are not Sift bugs** (Windows dev machine): desktop `DesktopCacheTest` ×2, `HomePrefetchTest` ×1, `LinuxUpdateInstallTest` ×3 (fail on clean upstream too). Mobile: Robolectric needs Java 21 for one test, `DownloadSubtitlesTest` ×2 and `SubtitleFontImportTest` fail on Windows, and `SettingsNavigationTest` / `SettingsPagesTest` / `PlaybackAvailabilityTest` still describe upstream defaults that Sift changed on purpose (Buffer settings shown on iOS, plugins off by default).

## Open issues
- **The live website (`sift-nuvio.vercel.app`) does not match `sift-addon/` in git.** On 2026-12-18 the live `lib/addon.js`, `dubtitles.js`, `profanity.js`, `subs.js` and `home.js` matched no committed version (deployed from outside git), and `clean.js` was one commit older than git. Its home page still links the archived `NuvioMobile-Sift` (old SideStore source) and `NuvioTV-Sift` (redirects). The fixed links are in git (`sift-addon/lib/home.js`). Before the next deploy, find which code is right, commit it, then deploy all of `sift-addon/` from git.
- **TMDB key** missing from CI builds (see above).
- The hub (`POST /scenes`) counts a repeated PC sync of the same scene as extra votes.
- The 90 s scene-merge gap can join two separate short scenes into one long skip; tune it if owners report over-skipping.
- iPhone users who added the old `NuvioMobile-Sift` SideStore source must re-add the new one (`.../NuvioSift/releases/download/ios-latest/sidestore.json`). The old `NuvioTV-Sift/.../ios-latest/sidestore.json` URL keeps working through GitHub's redirect.
- The repo still shows "forked from NuvioMedia/NuvioTV"; only GitHub Support can detach it.
- Desktop shares `%APPDATA%\Nuvio` with regular Nuvio Desktop (settings are shared if both are installed).

## Next priorities, in order
1. **Test the first monorepo builds** (`sift-28`, `ios-sift-29`, `desktop-sift-1`): scene-skip timing, Dead Link Skip, PC → TV scene sync, smart search.
2. **Add the `TMDB_API_KEY` secret.**
3. **Merge `NuvioMobile/` and `NuvioDesktop/` into one Kotlin Multiplatform folder**, so Sift code exists once.
4. **Phase 5:** Enhanced Account Sync.
5. **Phase 6:** Full Nuvio + IPTV merge (`NuvioPlusIPTV` / `NuvioPlusIPTV-IOS` reference forks).

## Paused (don't start unless the owner asks)
- **Apple TV.** The owner has no Apple TV to test on.
- **Dual subtitles, and playback work for budget boxes.**
- **macOS and Linux desktop builds** (the Sift desktop build ships Windows only; the macOS runtime libraries are not in this repo).
