# AGENTS.md: Nuvio Sift monorepo

Technical instructions for AI coding agents working on `ZEKEyo/NuvioSift` (branch `dev`).

## Start here
1. **Read `HANDOFF.md` first.** It holds the live release state, rules, open issues and priorities.
2. For deeper per-app history, read `NuvioTV/HANDOFF.md`, `NuvioMobile/HANDOFF.md` or `NuvioDesktop/HANDOFF.md`.
3. Older chat history lives outside the repo in the owner's chats folder (`C:\Users\zeket\Projects\Chats\projects\nuvio\`).

## Layout
- `NuvioTV/`: Android TV app. Gradle root is `NuvioTV/`. Sift code: `app/src/main/java/com/nuvio/tv/core/sift/` and `ui/screens/player/{sift,dubtitle,audiosync}/`.
- `NuvioMobile/`: iPhone app (Kotlin Multiplatform). Gradle root is `NuvioMobile/`. Sift code: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/sift/`; iOS bridges in `iosApp/` and `composeApp/src/iosMain/`.
- `NuvioDesktop/`: Windows app (same KMP codebase as mobile, newer upstream). Gradle root is `NuvioDesktop/`. Desktop-only Sift code: `composeApp/src/desktopMain/kotlin/com/nuvio/app/features/sift/`.
- `sift-addon/`: Node addon and website on Vercel (project `sift-nuvio`, deployed by hand, not from git).
- `.github/workflows/`: the only active CI. `sift-release.yml` runs on every push that changes an app and builds all three with one shared build number by calling `sift-build.yml` (TV), `sift-ios-build.yml` (iPhone) and `sift-desktop-build.yml` (Windows). The `.github/` folders inside each app are upstream leftovers and do nothing.

## Rules
- **Batch, then push.** Commit and push only when the owner asks.
- **Parity:** a Sift feature or fix goes into all three apps. Mobile and desktop are separate copies of the same KMP code, so change both.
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
- **Mobile:** `cd NuvioMobile && ./gradlew :composeApp:testAndroidHostTest --no-daemon`. iOS compiles only on the `xcode-27` CI runner.
- **Desktop:** `scripts/fetch-desktop-runtime.ps1 -LocalDev` once, then with `JAVA_TOOL_OPTIONS=-Djava.net.preferIPv4Stack=true`:
  `cd NuvioDesktop && ./gradlew :composeApp:desktopTest --no-daemon --no-configuration-cache`. Run the app with `scripts/run-desktop.ps1`.
- Known Windows-only test failures are listed in `HANDOFF.md`; anything else failing is new.

## Communication
Plain English, short answers, answer first.
