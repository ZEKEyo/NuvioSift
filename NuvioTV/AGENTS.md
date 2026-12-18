# AGENTS.md: Nuvio Sift Android TV (`NuvioTV/`)

> **Monorepo note (2026-12-18):** this folder is part of **`ZEKEyo/NuvioSift`** (branch `dev`). **Read the root `AGENTS.md` and `HANDOFF.md` first.** They override anything below about repos, CI or releases. Paths below are relative to `NuvioTV/`.

## Start Here
1. **Read `HANDOFF.md` first** — it holds the current live release state, architecture map (`sift/`, `audiosync/`, `dubtitle/`, `sift-addon/`), CI details, and prioritized next steps.
2. When making changes that also affect iPhone or Windows parity, change `../NuvioMobile/` and `../NuvioDesktop/` too.

## Core Working Rules
- **Batch, then push:** Keep fixes batched locally; commit and push only when the owner asks to push.
- **Keep `HANDOFF.md` & `AGENTS.md` updated:** Update `HANDOFF.md` whenever release state, architecture, or priorities change, and update `AGENTS.md` whenever a major new feature, folder, or build/release rule is added (skip for small bugfixes or routine version bumps).
- **Docs need no build:** Always include `[skip ci]` in commit messages for docs-only commits (every push to `dev` that changes `NuvioTV/` without `[skip ci]` triggers the root `.github/workflows/sift-build.yml`).
- **Naming rule:** Always call the project **Nuvio Sift** / **Sift** — never use the old legacy name in code, UI, or docs.
- **Communication:** Plain English and concise summaries.
