# AGENTS.md: Nuvio Sift monorepo

Technical instructions for AI coding agents working on `ZEKEyo/NuvioSift` (branch `dev`).

## Start here
1. **Read `HANDOFF.md` first.** It holds the live release state, rules, open issues and priorities.
2. For deeper per-app history, read `NuvioTV/HANDOFF.md`, `NuvioApp/HANDOFF.md` or `NuvioApp/HANDOFF-iPhone-history.md`. Notes for past builds are in `HANDOFF-history.md` and `NuvioTV/HANDOFF-history.md`; open them only when you need an old decision.
3. Older chat history lives outside the repo in the owner's chats folder (`C:\Users\zeket\Projects\Chats\projects\nuvio\`).

## Layout
- `NuvioTV/`: Android TV app. Gradle root is `NuvioTV/`. Sift code: `app/src/main/java/com/nuvio/tv/core/sift/` and `ui/screens/player/{sift,dubtitle,audiosync}/`.
- `NuvioApp/`: iPhone **and** Windows app, one Kotlin Multiplatform codebase (upstream `NuvioMedia/NuvioDesktop`). Gradle root is `NuvioApp/`. Sift code: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/sift/`; iOS bridges in `iosApp/` and `composeApp/src/iosMain/`; Windows-only Sift code in `composeApp/src/desktopMain/kotlin/com/nuvio/app/features/sift/`.
- `sift-core/`: Sift logic shared by all three apps (package `com.nuvio.sift.core`, plain Kotlin only). Compiled into both builds as extra source; see `sift-core/README.md`.
- Live TV, Sports, multiview and backups live under `NuvioApp/composeApp/src/{commonMain,iosMain,desktopMain,windowsDesktopMain}/kotlin/com/nuvio/app/features/livetv/` and `NuvioTV/app/src/main/java/com/nuvio/tv/livetv/`. Setup Sync clients are in each app's `livetv/sync/`. Keep additional player connections off for single-connection IPTV playback.
- `sift-addon/` contains the Node addon, website, scene hub and Setup Sync service. The Vercel project is `sift-nuvio` and deploys separately from Git. Use the local test server with fake accounts and storage for sync tests.
- `.github/workflows/`: the only active CI. `sift-release.yml` runs on every push that changes an app and builds all three with one shared build number by calling `sift-build.yml` (TV), `sift-ios-build.yml` (iPhone) and `sift-desktop-build.yml` (Windows). The `.github/` folders inside each app are upstream leftovers and do nothing.

## Rules
- **Batch, then push.** Commit and push only when the owner asks.
- **Parity:** a Sift feature or fix goes into all three apps. iPhone and Windows share `NuvioApp/`; logic TV also needs belongs in `sift-core/` when possible, otherwise change `NuvioTV/` too.
- **Risky iPhone changes:** push a `ci-test/<name>` branch first. It runs all three builds without publishing.
- **Docs-only commits** use `[skip ci]`.
- **Naming:** always **Nuvio Sift** / **Sift**. Never the old name.
- **Bundle and package ids:** keep Sift installable next to regular Nuvio (`com.nuvio.app.sift` on iOS, `.sift` suffix on Android TV, "Nuvio Sift" MSI with its own upgrade id on Windows).
- **Releases:** only TV releases may be marked latest. iPhone and desktop releases use `--latest=false`.
- **One build number:** TV, iPhone and Windows always ship the same N. Never start a single app's workflow on its own; re-run failed jobs of the `Sift release` run instead.
- **No Git LFS.** Large binaries go on a release (see `scripts/fetch-desktop-runtime.ps1`).
- **Upstream merges:** `git merge -X subtree=<Folder> <upstream>/<branch>`; see `HANDOFF.md`.
- Keep `HANDOFF.md` updated when state, rules or priorities change, and this file when the layout or build rules change.

## Building and testing locally (Windows)
- **TV:** needs `NuvioTV/local.properties` with `sdk.dir=...`. Run Gradle with `--no-daemon` (the daemon fails with "Permission denied: getsockopt" on the owner's PC):
  `cd NuvioTV && ./gradlew :app:compileFullReleaseKotlin :app:testFullReleaseUnitTest --tests "com.nuvio.tv.core.sift.*" --no-daemon`
- **iPhone:** iOS compiles only on the `xcode-27` CI runner. Shared Sift tests run with the Windows tests below.
- **Desktop:** `scripts/fetch-desktop-runtime.ps1 -LocalDev` once, then with `JAVA_TOOL_OPTIONS=-Djava.net.preferIPv4Stack=true`:
  `cd NuvioApp && ./gradlew :composeApp:desktopTest --no-daemon --no-configuration-cache`. Run the app with `scripts/run-desktop.ps1`.
- Run the two Gradle builds one at a time. Their shared cache can lock up during simultaneous builds.
- Website and sync tests run with `npm test` from `sift-addon/`. To test the app against that handler, start `node test-sync.js --serve`, set `SIFT_SYNC_TEST_URL` to the printed loopback address in the Gradle environment, and run `:composeApp:desktopTest --tests "*AccountSyncTest"`.
- Known Windows-only test failures are listed in `HANDOFF.md`. Investigate other failures.

## Communication
Plain English, short answers, answer first.
