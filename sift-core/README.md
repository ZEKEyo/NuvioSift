# sift-core

Sift logic shared by every app: Android TV (`NuvioTV/`) and iPhone + Windows (`NuvioApp/`).

Both builds compile `src/commonMain/kotlin` directly as extra source (`java.srcDir` in
`NuvioTV/app/build.gradle.kts`, `commonMain.kotlin.srcDir` in `NuvioApp/composeApp/build.gradle.kts`),
so there is no separate library or version to publish. Change a file here and all three apps get it.

Rules:
- Plain Kotlin only (no Android, JVM or iOS APIs), so it compiles for TV, Windows and iPhone.
- Package `com.nuvio.sift.core`.
- Tests live in each app (`SiftSceneSkipTest`) and run against this code.

What's here now:
- `SiftSceneRules`: scene-skip merge rule, gaps (20 s, 60 s for visual-detector hits) and the hub URL.

Move more shared Sift logic here over time (profanity lists, dubtitle scoring, smart-search parsing)
when its TV and app versions match.
