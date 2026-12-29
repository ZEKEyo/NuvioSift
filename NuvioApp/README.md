# Nuvio Sift for Windows (preview)

This folder is the Windows app of **Nuvio Sift**. It is based on [NuvioMedia/NuvioDesktop](https://github.com/NuvioMedia/NuvioDesktop) (Kotlin Multiplatform and Compose Desktop, playback through libmpv).

- **Download:** the newest `desktop-sift-*` release has `Nuvio-Sift-Windows-x64.msi`. See the [main README](../README.md).
- **Developer notes:** [HANDOFF.md](HANDOFF.md) and the root [HANDOFF.md](../HANDOFF.md).

## Run it from source (Windows)
From the repo root, in PowerShell:
```
scripts\run-desktop.ps1
```
It downloads `libmpv-2.dll`, `WebView2Loader.dll` and a prebuilt `player_bridge.dll` from the `desktop-runtime` release (checked by SHA-256), then runs `gradlew.bat :composeApp:run`. Java 25 is needed.

Tests: `cd NuvioDesktop` then `gradlew.bat :composeApp:desktopTest --no-configuration-cache`.

Only the Windows build is shipped. The macOS runtime libraries are not in this repo.

License: GPL-3.0 (see [LICENSE](LICENSE)).
