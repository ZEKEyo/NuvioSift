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
- `SiftSceneRules` merges scene intervals with a 20-second gap, or 60 seconds for confirmed visual hits.
- `SiftSubtitleScenes` identifies caption stage directions and filters out injury and action cues.
- `SiftSceneHub` keeps the last successful lookup, schedules retries and ignores stale results.
- `SiftSetupSync` and `SiftSyncedSettings` define account sync timing, response handling, setting names and value checks.
- `SiftRecent` holds searches, last used sources and subtitles, and last played links, and decides when they are sent to and read from the account.
- `SiftChannelHealth` and `SiftChannelCheck` find Live TV channels that don't play, without blaming channels when the provider is down.
- `SiftCountries` reads a channel's country from its name, group or guide id, for the Live TV country filter.
- `SiftTvServices` holds the channel lineups of US TV services and matches a playlist to one plan. Lineups change; update the table here.
- `SiftCaptionUploads` tracks which title owns each transcript and when to upload changes.

Move more shared Sift logic here over time (profanity lists, dubtitle scoring, smart-search parsing)
when its TV and app versions match.
