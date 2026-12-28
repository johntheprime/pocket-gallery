# Testing and verification

The project profile (`AGENTS.md`) owns the exact commands. The matrix below guides what to test and when.

## Test selection by change type

| Change | Minimum test evidence |
|---|---|
| Pure logic / formatting / parsing / input clipping | Unit test for normal, boundary, and invalid inputs. |
| Database entity/DAO/repository behavior, transactions, migrations | In-memory/real-engine data tests (using the project's existing test stack) covering round-trips, rollback on failure, and old-format compatibility. |
| Persisted/exported format (JSON/ZIP/backup) | Round-trip test writing every field and reading it back; import test for older versions with missing optional fields. Add a field to **every** export/import path. |
| Untrusted input (archives, file names, huge payloads) | Security/limits test: path traversal rejection, size caps, truncated/missing-file inputs. |
| Localization | Key-parity test across all locale resource directories; spot-check user-visible strings and accessibility labels. |
| Timers/alarms/notifications | Tests for scheduling/id uniqueness/restore rules where possible; device permission and delivery behavior manually. |
| Gestures, rendering, PDF/PNG export, audio, keyboard/IME, dialogs | Device-level verification or Robolectric approximations where meaningful. Do not trust a blank/broken render from a test environment that cannot draw text; note what needs real-device testing. |
| Bug fix | Regression test when feasible; if not feasible (device/system-only), record the manual verification in the fix row. |
| Docs-only or other non-code (docs/CI/tooling/chore) | Link/path/reference/config check; no code build, APK build, or device install needed. |

Test hygiene:

- Tests must be deterministic and assert behaviour, not re-implement the code under test (avoid tautological format tests).
- Prefer a few high-value tests around the risk without bloating runtime.
- Never delete or weaken a meaningful test to go green unless the behaviour was intentionally removed; then update the coverage accordingly and note it.
- Keep new lint warnings out of changed files; avoid expanding a baseline to hide real issues.
- Known stack caveat (Android/Robolectric): Robolectric's `PdfDocument`/Canvas does not render text/PDF output visually, so verify PDF/PNG export appearance, gestures, audio, and notifications on a real device; record what was only developer-environment-tested.

## Verification gates

Run the exact commands from the project's `AGENTS.md`. For a typical Android
project that means a focused unit test while iterating (for example
`./gradlew :app:testDebugUnitTest --tests '<your.test.Class>'`) and the
project's full pre-commit gate before every feature/fix/refactor commit (often
`./gradlew test lint assembleDebug`). Run the project's release/release-build
check as well when touching release/signing, build scripts, dependencies, or CI.

- Build caching: Gradle tasks can report `UP-TO-DATE` immediately after edits; if the compile result looks stale, rerun the task with `--rerun-tasks`.
- CI parity: the local full gate must run every task CI runs (tests, assemble, lint, and any other configured check). A task that exists only in CI is a gate gap — add it to the project's `AGENTS.md` verification command instead of relying on CI to catch lint/format issues. Keep the CI workflow steps and the `AGENTS.md` gate in sync; a green local full gate is required even if CI runs a different subset.
- For workflow-file changes run `actionlint` (when available) plus the build if release behavior changed.
- Fix failures before committing. Report the exact command and outcome; do not claim a pass without observed output.
- Release/signing notes belong in the project's ledger/doc location named by `AGENTS.md` (keystore secrets, local release script, CI signing).

## Device install and manual QA

- If the project requires it (see `AGENTS.md`), install the new build on a connected device/phone after every feature/fix commit when a device is available. Docs-only and other non-code commits are excluded; no APK build or device install is needed for them.
- Use the project's device helper commands from `AGENTS.md` (for example `connect`, then `install-debug` or `install-release`). Use `install-release` when the phone already has a release-signed build; debug and release signatures cannot upgrade over each other.
- The user normally tests manually and reports issues; do not claim manual UI/gesture/notification verification you did not perform.
- Screenshots: never capture a release build. Some projects forbid device screenshots entirely; check `AGENTS.md` before capturing anything. If allowed, use a side-by-side debug build with a distinct `applicationId` suffix so the user's release install stays untouched.
- If no device is connected, report that installation was skipped and why.

## Release and push guardrails

- Do not push or tag unless the user asks.
- If the project uses tag-driven releases, tags match `versionName` (`v<versionName>`) or use manual dispatch; pushing `main` runs CI only. Check `AGENTS.md` for the project's release workflow.
- Never move, force-push, or re-push an existing release tag (for example after a history rewrite): tag pushes retrigger tag-driven release workflows. Make the release workflow idempotent — check for an existing GitHub release for the tag and skip the build/publish with success instead of failing with "already exists".
- Never commit signing secrets or local properties; verify `.gitignore` protects them before adding build/signing changes.
