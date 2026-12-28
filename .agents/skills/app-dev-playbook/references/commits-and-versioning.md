# Commits and versioning

## One fix/feature, one commit

- **Each distinct fix or feature gets its own commit.** A single user request that
  bundles multiple fixes and/or features is split into one commit per fix and
  per feature; never bundle them into one combined commit.
- Every commit must pass the full verification gate on its own, bump the version
  according to its own change type (fix → PATCH, feature → MINOR,
  behavior-preserving refactor → PATCH), and add its own ledger row (fix ledger
  for fixes, feature ledger for features).
- Order split commits so each one compiles and passes verification on its own
  (shared infrastructure lands with the first commit that needs it, or in a
  small behavior-preserving prerequisite commit with its own gate).
- Localization strings belonging to a fix/feature ship in that same commit.
- Do not bundle unrelated cleanup, refactors, dependency bumps, or documentation
  rewrites into a feature/fix commit.
- A behavior-preserving refactor requested on its own is its own commit; if a
  refactor is required to implement a feature, keep it as small as possible
  inside that change or ask before splitting.
- Commit only after verification is green. Never commit a red build.
- Never commit `local.properties`, `secrets/*`, keystores, passwords, `.env` files, generated build output, or local tool artifacts.

### Ledger hash follow-up

A commit cannot contain its own hash. The repository convention is:

1. Each feature/fix commit adds its own ledger row with `PENDING` in the hash position.
2. A follow-up docs-only commit titled `docs: record <topics> hash` replaces the
   `PENDING` placeholders with the corresponding short commit hashes.

This follow-up is the only sanctioned extra commit for a batch of split commits;
it changes only the hash placeholders. Docs-only requests still use the same
convention when they add a ledger row.

## Commit messages

Use lower-case, imperative, conventional-style subjects:

```text
feat: <user-visible capability> (F-xxx, x.y.z)
fix: <what is corrected> (x.y.z)
refactor: <behavior-preserving change>
docs: record <topic> hash
docs: <documentation-only change>
ci: <workflow or tooling change>
chore: <maintenance>
```

- Keep the subject concise and specific; explain the why in the body only when the subject is not enough.
- For shipping app changes, include the feature/fix ID and version in the subject as shown above.
- New apps using this playbook may use the same `<type>(optional scope): <summary>` pattern with their own ID scheme.

## Versioning

Semantic versioning for apps: `versionName = MAJOR.MINOR.PATCH`; `versionCode` is a monotonically increasing integer build number.

| Change | `versionName` | `versionCode` |
|---|---|---|
| New user-facing feature / capability | MINOR (`1.2.0` → `1.3.0`) | +1 |
| Patch / fix / small correction (no new capability) | PATCH (`1.2.0` → `1.2.1`) | +1 |
| Breaking or coordinated major release | MAJOR (`1.2.0` → `2.0.0`) | +1 |
| Docs-only, CI-only, tooling-only (no app behavior change) | unchanged | unchanged |

- Rule of thumb: if release notes call it a feature, bump MINOR; if they call it a fix, bump PATCH. When a mixed change adds any user-visible capability, prefer MINOR.
- Every shippable app change bumps `versionCode` by 1 so signed builds upgrade in place. Same signing key is required; debug and release signatures cannot upgrade over each other.
- Keep `versionName` and `versionCode` as single-line literals in the project's version file (see `AGENTS.md`) because CI, release scripts, and tags parse them mechanically (`v<versionName>`). Update only that file unless another file documents the same numbers.
- Non-Android apps should use the equivalent package version + build number defined in their project profile, following the same semantics.
- Do not bump a version for a docs-only, CI-only, or tooling-only commit unless the project's release contract explicitly requires it.

## Pushing, tagging, releasing

- Never `git push`, create tags, or publish releases unless the user explicitly asks.
- When asked to release, use the project's release workflow (see `AGENTS.md`). If it is tag-driven, tag `v<versionName>` (must match `versionName` exactly, e.g. `v1.2.0` for `1.2.0`); manual dispatch is the alternative where configured.
- Release notes cover every user-visible change since the last **published release** (check the forge's release list before tagging), not merely the previous version: if intermediate versions were never published, roll them up so the new release is a complete delta from the last published one.
- Run the release build locally before handing off release/signing/build/CI changes.
