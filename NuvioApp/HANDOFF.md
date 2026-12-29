# Nuvio Sift for Windows: handoff

Read the root `HANDOFF.md` first. This file covers only the PC port. Last updated 2026-12-18.

## What it is
`NuvioApp/` (named `NuvioDesktop/` until 2026-12-18) is `NuvioMedia/NuvioDesktop` (branch `Dev`, upstream commit `5e5ed53`, 2026-12-17) with the Sift code from the old iPhone folder ported in. It builds **both** the Windows app and the iPhone app (the old `NuvioMobile/` folder was merged into it and removed; its notes are in `HANDOFF-iPhone-history.md`).

Only the **Windows** build is released (`desktop-sift-N`, pre-release, `Nuvio-Sift-Windows-x64.msi`). macOS and Linux packaging is upstream code that Sift does not build or test.

## Desktop-only Sift pieces
- `desktopMain/.../features/sift/DesktopNudeNetScanner.kt`: optional on-device visual nudity detection with NudeNet ONNX models (onnxruntime 1.21). Models download on first use to `%APPDATA%\Nuvio Sift\sift\nudenet\` and are checked against pinned SHA-256 hashes.
- `SiftSceneSkip.syncActiveScenesToHubAndLan()` (commonMain): sends user, visual and online-database scenes to the hub (`sift-nuvio.vercel.app/scenes`) and to a Sift TV's companion server (`http://<tv-ip>:8787/scenes`).
- `desktopMain/resources/player-ui/sift.js` and `sift.css`: Sift overlays (scene prompt, scene shield, missed-dialogue summary, dubtitle meter, AI captions, finish time) in the WebView2 player UI.
- `SiftPreferencesDesktop.kt`, `SiftPlatform.desktop.kt`: settings storage and platform hooks.
- Tests: `desktopTest/.../sift/DesktopSiftLivePipelineTest.kt` (live hub and pipeline checks) plus the shared `commonTest/.../sift/` tests.

## Sift changes to upstream files
- `composeApp/build.gradle.kts`: `SIFT_BUILD` / `SIFT_COMMIT` in the generated version config; installer named **Nuvio Sift**, vendor "Nuvio Sift (ZEKEyo)", its own MSI upgrade id; `NUVIO_DESKTOP_PACKAGE_VERSION` override (CI passes `1.0.N`); a prebuilt `player_bridge.dll` is used when the WebView2 SDK or Visual C++ is missing (local runs only); onnxruntime dependency.
- `features/updater/`: updates come only from `desktop-sift-*` releases of `ZEKEyo/NuvioSift`, compared by build number; local runs (`SIFT_BUILD=local`) never offer updates.
- Sift defaults that differ from upstream: plugins off, "show only preferred subtitle languages" on, Buffer settings visible.

## Running from source
From the repo root in PowerShell: `scripts\run-desktop.ps1`. It downloads the runtime DLLs from the `desktop-runtime` release (SHA-256 checked) and runs `gradlew.bat :composeApp:run --no-configuration-cache` with `JAVA_TOOL_OPTIONS=-Djava.net.preferIPv4Stack=true` (needed on the owner's PC). Gradle provisions Java 25.

## Tests
`./gradlew :composeApp:desktopTest --no-daemon --no-configuration-cache`. On the owner's PC, 5 upstream tests fail: `LinuxUpdateInstallTest` ×3 (Linux paths) and `UpdateFilesTest` ×2 (no permission to create symbolic links). `DesktopCacheTest` and `HomePrefetchTest` were fixed on 2026-12-24.

The Android target does not compile in this folder (`:composeApp:compileAndroidMain` fails on upstream's desktop-only pointer code such as `PointerButton`), so `testAndroidHostTest` cannot run here. Shared logic is covered by `commonTest`, which runs as part of `desktopTest`.
