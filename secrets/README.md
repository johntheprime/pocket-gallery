# secrets/ — signing material (gitignored)

This directory holds the release-signing material and is **not committed**
except this README. Layout mirrors `~/projects/frontend/pocket_weibo/secrets/`:

```
keystore.properties     storeFile=pocketgallery.keystore  (relative to this dir)
                        storePassword=…
                        keyAlias=pocketgallery
                        keyPassword=…
pocketgallery.keystore  the keystore itself (rotated 2026-12-23)
```

`app/build.gradle.kts` resolves `storeFile` relative to the properties file's
directory; `scripts/build-release.sh` refuses to produce a signed APK if these
are missing.

Lost keystore = no in-place upgrades on the phone. Back this directory up
outside git.

## GitHub Actions release signing

`.github/workflows/release.yml` builds the signed per-ABI APKs in CI from two
repository secrets:

| Secret | Value |
|---|---|
| `KEYSTORE_BASE64` | base64-encoded contents of `secrets/pocketgallery.keystore` |
| `KEYSTORE_PROPERTIES` | full contents of `secrets/keystore.properties` (keep `storeFile=pocketgallery.keystore` relative) |

Set them with the GitHub CLI:

```bash
base64 < secrets/pocketgallery.keystore | gh secret set KEYSTORE_BASE64
gh secret set KEYSTORE_PROPERTIES < secrets/keystore.properties
```

The workflow writes these files only inside the ephemeral runner and never
commits them. Releases are published by pushing a `v<versionName>` tag (or via
manual workflow dispatch); the release body comes from
`.github/release-notes/v<versionName>.md`.
