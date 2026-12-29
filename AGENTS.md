# Working rules

- Load the `app-dev-playbook` skill (`.agents/skills/app-dev-playbook/SKILL.md`, versioned via its `version` frontmatter and `CHANGELOG.md`) before any feature, fix, refactor, release, ledger, or docs change; follow its workflow and references. For UI/UX design or improvement requests, use the playbook's one-word trigger **`polish`** (`references/ui-ux.md`). This file is the project profile (there is no `docs/RULES.md`).
- Verify every change with `./gradlew testDebugUnitTest assembleDebug lintDebug` (same tasks as CI; never leave a CI-only task out of the local gate); build releases with `./scripts/build-release.sh`.
- Publish releases by pushing a `v<versionName>` tag (or manual dispatch); `.github/workflows/release.yml` builds the signed APK and creates the GitHub release with notes from `.github/release-notes/v<versionName>.md`. Signing secrets are documented in `secrets/README.md`.
- Never move, force-push, or re-push an existing `v*` release tag (including after a history rewrite): tag pushes retrigger release workflows. Keep release publishing idempotent — `.github/workflows/release.yml` skips tags whose GitHub release already exists.
- Release notes in `.github/release-notes/v<versionName>.md` must cover every user-visible change since the last **published GitHub release** (check `gh release list` before tagging), not just the previous version; when intermediate versions were not published, roll them up.
- Every shipped app change bumps `versionName`/`versionCode` in `app/build.gradle.kts`: **fix → patch** (0.6.22 → 0.6.23), **feature → minor** (0.6.22 → 0.7.0); `versionCode` always increments by 1. Docs/CI/tooling-only changes do not bump the app version.
- Ship TODO items one at a time (`docs/TODO.md`): implement → unit-test → verify → commit → install release on the phone when available → user verifies → check the box in a follow-up docs commit.
- Dev flow when the phone is available: after each app fix/feature commit, install the signed release for user testing (`./scripts/adb-wireless.sh status`, then `install-release`). If no phone/device is connected, skip installation and report it.
- Install with `./scripts/adb-wireless.sh install-debug` or `install-release`. Switching debug/release keys needs `ALLOW_UNINSTALL=1` (wipes app data).
- Never add `INTERNET`; use offline/bundled dependencies only.
- Never commit private info (personal details, real device model/serial, home IP/hostnames, local paths/usernames, private repo names, secrets/tokens) unless clearly requested; intentional public app identity (for example the author name and GitHub project URL shown in About) is allowed.
- Room `IN (...)` queries do not preserve argument order — reorder results to the caller's list.
- Compose: never nest a lazy scrollable inside `verticalScroll`; use one `LazyColumn` with `item`/`items`. Top/bottom bars need opaque backgrounds.
- Ledgers: fixes → `docs/FIXES.md` (newest first), features → `docs/FEATURES.md`, roadmap/TODO → `docs/TODO.md`, engineering review → `docs/PHASE4-REVIEW.md`. Update docs when behaviour changes.
- One topic per commit; keep all locales in sync (`values/`, `values-en/`, `values-zh-rCN/`, `values-zh-rTW/`).
