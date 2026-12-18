# AGENTS.md: Nuvio Sift iPhone (`NuvioMobile/`)

> **Monorepo note (2026-12-18):** this folder is part of **`ZEKEyo/NuvioSift`** (branch `dev`). **Read the root `AGENTS.md` and `HANDOFF.md` first.** They override anything below about repos, branches, CI or releases. Paths below are relative to `NuvioMobile/`.

## Start Here
1. **Read `HANDOFF.md` first** — it holds the current live release state, KMP/Compose Multiplatform + iOS Swift (`iosApp/`, `MPVKit/`) architecture, CI workflow (`.github/workflows/sift-ios-build.yml`), and priorities.
2. **Work on branch `dev` of `ZEKEyo/NuvioSift`.** Keep parity with `../NuvioTV/` and `../NuvioDesktop/` (desktop has its own copy of the same Sift KMP code).

## Core Working Rules
- **Batch, then push:** Keep fixes batched locally; commit and push only when the owner asks to push.
- **Keep `HANDOFF.md` & `AGENTS.md` updated:** Update `HANDOFF.md` whenever release state, architecture, or priorities change, and update `AGENTS.md` whenever a major new feature, folder, or build/release rule is added (skip for small bugfixes or routine version bumps).
- **Docs need no build:** Always include `[skip ci]` in commit messages for docs-only commits (every push to `dev` that changes `NuvioMobile/` without `[skip ci]` triggers a long `xcode-27` IPA build).
- **Bundle ID:** Preserve the separate `com.nuvio.app.sift` bundle identifier so Sift installs cleanly alongside regular Nuvio on iOS.
- **Naming rule:** Always call the project **Nuvio Sift** / **Sift** — never use the old legacy name in code, UI, or docs.
- **Communication:** Plain English and concise summaries.
