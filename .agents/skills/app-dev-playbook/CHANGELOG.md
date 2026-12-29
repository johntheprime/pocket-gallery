# Changelog

Semantic versioning for this playbook:

- **PATCH** — fixes, clarifications, accuracy corrections.
- **MINOR** — new or changed workflow guidance or reference material (backward compatible).
- **MAJOR** — incompatible process changes requiring project profiles/ledgers to adapt.

Every edit to `SKILL.md` or any file in `references/` must bump `version` in
`SKILL.md` frontmatter and add an entry here.

## 0.7.1 — 2026-12-29

- Added the **no private information** rule to
  `references/code-and-refactoring.md` Security and privacy: do not commit
  personal details, device identifiers/models, home IPs/hostnames, local
  paths/usernames, or private repo names unless clearly requested; intentional
  public app identity (e.g. About author/project URL) is allowed.

## 0.7.0 — 2026-12-28

- Added the **release-notes roll-up** rule to
  `references/commits-and-versioning.md`: release notes cover every
  user-visible change since the last *published release* (check the forge's
  release list before tagging), not merely the previous version; roll up any
  intermediate versions that were never published.

## 0.6.1 — 2026-12-28

- Added the release-tag/idempotency guardrail to
  `references/testing-and-verification.md`: never move or re-push existing
  release tags (they retrigger tag-driven release workflows), and make those
  workflows skip already-published tags with success instead of failing.

## 0.6.0 — 2026-12-28

- Strengthened the **CI parity** rule in
  `references/testing-and-verification.md`: the local full verification gate
  must include every task CI runs (notably lint); a CI-only task is a gate gap
  to add to `AGENTS.md`, not something to leave for CI to catch.

## 0.5.0 — 2026-12-26

- Added the **pending is not empty** principle to `references/ui-ux.md`
  (decoding row, heuristic 12, anti-patterns): async/debounced views must
  model pending vs settled-empty explicitly, never render an empty or
  not-found state while the current input is still being resolved, and must
  not present data belonging to an earlier input.
- Added heuristic 13: programmatic fills of editable fields keep the caret at
  the end of the inserted text.

## 0.4.0 — 2026-12-24

- Changed the commit rule from "one commit per request" to **one commit per
  fix/feature**: a request bundling multiple fixes/features is split into one
  verified, version-bumped, ledger-recorded commit per fix/feature, with one
  docs-only hash follow-up for the whole batch. Updated `SKILL.md`,
  `references/commits-and-versioning.md`, and `references/workflow.md`.

## 0.3.0 — 2026-12-22

- Added `references/ui-ux.md`: a project-agnostic UI/UX design and
  improvement guide with the one-word trigger **`polish`** (request decoding,
  screen review heuristics, visual rules of thumb, process, anti-patterns).

## 0.2.0 — 2026-12-22

- Clarified that docs-only and other non-code changes (docs, CI, tooling,
  chore) skip the code/APK build, device install, and version bump.

## 0.1.0 — 2026-12-20

- Initial versioned import of the App Development Playbook.
- Made references project-agnostic: removed inherited project-specific test
  paths/tag examples and repo-specific claims about ledger filenames, language,
  and docs layout so each project's `AGENTS.md` maps exact files and commands.
- Clarified that device install after feature/fix commits applies when a phone
  is available and that release vs. debug signing choice follows `AGENTS.md`.
