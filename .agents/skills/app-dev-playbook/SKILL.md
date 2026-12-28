---
name: App Development Playbook
description: Canonical workflow for developing, fixing, refactoring, documenting, testing, versioning, committing, and shipping app changes in this project or a new app bootstrapped from this playbook. Load before any feature, fix, refactor, release, ledger/doc update, or UI/UX design request (one-word trigger: polish).
version: 0.7.0
---

# App Development Playbook

Index for the canonical development process. Load only the reference files needed for the current job. Project-specific facts (stack, commands, paths, version file, standing rules, architecture policy) live in `AGENTS.md` and `docs/RULES.md`; this skill stays project-agnostic so it can be copied into a similar app.

The canonical copy lives in the tool-neutral `.agents/skills/app-dev-playbook/` directory and uses standard `SKILL.md` frontmatter (`name`, `description`). Tools that auto-discover `.agents/skills` load it directly; every other tool should be pointed here from `AGENTS.md` or a tool-local rule stub. Tool-local state directories (such as `.kilo/`, `.workbuddy/`, `.opencode/`) are temporary scratch only and must hold pointers/links to project docs, never canonical rules or memory.

| Current job | Read |
|---|---|
| Run any request end to end (plan → implement → verify → record → commit), handle a mixed fix+feature, finish a session | [`references/workflow.md`](references/workflow.md) |
| Write a commit, respect the one-commit rule, pick a version bump, record the commit hash, know push/tag rules | [`references/commits-and-versioning.md`](references/commits-and-versioning.md) |
| Write a feature, fix, or engineering-review entry, keep the document map clean, do a docs-only change | [`references/documentation.md`](references/documentation.md) |
| Choose tests, run the verification gate, handle build caching, check release/CI, install and test on a device | [`references/testing-and-verification.md`](references/testing-and-verification.md) |
| Make a code change or refactor: minimal diff, architecture/state/data safety, backward compatibility, security, dependencies, UI localization | [`references/code-and-refactoring.md`](references/code-and-refactoring.md) |
| UI/UX design or improvement requests, or the one-word trigger **`polish`** (calm/beautiful/confusing/ugly/slow/one-hand) | [`references/ui-ux.md`](references/ui-ux.md) |
| Reuse this playbook for a new app, bootstrap `AGENTS.md`/`docs/`/CI, evolve the playbook | [`references/bootstrap-new-app.md`](references/bootstrap-new-app.md) |

Default loop: **Plan → Implement → Verify → Record → Commit** (plus device install when the project requires it). One fix/feature = one commit, each with its own green verification, version bump, and ledger row. A green verification precedes every commit. User-visible app changes bump the version and update the ledger; docs/CI/tooling-only (non-code) changes do not bump the version and do not need an APK build or device install. Never commit secrets, local config, or generated build output. Never push or tag unless the user asks. Update the single owning document instead of copying rules into multiple files.

## Playbook version

Current version: **0.7.0** (`version` in `SKILL.md` frontmatter), tracked in [`CHANGELOG.md`](CHANGELOG.md). This skill follows semantic versioning: **PATCH** for fixes/clarifications, **MINOR** for new or changed workflow guidance, **MAJOR** for incompatible process changes. Any edit to `SKILL.md` or `references/` must bump this version and add a changelog entry.
