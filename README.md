# PocketGallery

**Local-first photo management. Search the text inside your photos and the
photos that look like them — in one private, on-device search.**

PocketGallery is an Android photo manager that combines offline OCR, visual
similarity and safe compression in one calm app. No account, no cloud, no
`INTERNET` permission — your library stays on your phone.

Full background, decisions and research context: [docs/CONTEXT.md](docs/CONTEXT.md).
Build order / roadmap: [PLAN.md](PLAN.md).
Chinese README: [中文](README-zh.md).

## What it does

1. **Search inside your photos** — Offline OCR finds the text in screenshots,
   receipts, notes and documents. No manual tagging.
2. **Find visually similar photos** — On-device embeddings surface related
   shots and lookalikes, so you can explore by what a photo looks like.
3. **One search, both signals** — Text matches and visual similarity meet in
   the same result set, ready when you are.
4. **Compress without the fear** — Shrink photos while keeping full-quality
   originals in `PocketGallery Originals`. Restore any time; release originals
   only after one explicit confirmation.
5. **Private by design** — No `INTERNET` permission, bundled OCR models and
   on-device embeddings. Nothing is uploaded, ever.
6. **Built for real libraries** — Month-grouped browsing, fast scroll,
   multi-select, three calm spaces (Photos, Compress, Search), instant language
   switching and light/dark themes.

## Status

Current release: **1.0.0**. See [docs/TODO.md](docs/TODO.md) for the per-item
build/commit trail and [docs/FIXES.md](docs/FIXES.md) for the fix log.

## Releases

Signed APKs are published by [`.github/workflows/release.yml`](.github/workflows/release.yml).
Push a tag matching `versionName` (for example `v1.0.0`) or run the workflow
manually; release notes live in `.github/release-notes/v<version>.md`.
Signing secrets are documented in [secrets/README.md](secrets/README.md).

## Build

JDK 17 (macOS: Android Studio's bundled JBR), Android SDK 34, Gradle 8.5,
AGP 8.3.0, Kotlin 1.9.20.

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"  # macOS direct gradle only

./gradlew test assembleDebug      # verify
./scripts/build-release.sh        # signed release (needs secrets/keystore.properties)
./scripts/build-release.sh --adb  # build + install directly on a connected ADB device
./scripts/adb-wireless.sh connect # auto-discover the phone over Wi-Fi
./scripts/adb-wireless.sh install-debug    # build + install over Wi-Fi
./scripts/adb-wireless.sh install-release
./scripts/adb-wireless.sh logcat  # or: crash
```

`local.properties` is gitignored and needs `sdk.dir=…`.

## Layout

```
app/          the app (Kotlin + Compose M3 + Room, single module)
docs/         CONTEXT.md (all background/decisions), PLAN.md lives at root
scripts/      adb-wireless.sh (Wi-Fi ADB), build-release.sh (signed release)
secrets/      keystore material, gitignored except README
```

## Conventions

- Kotlin + Jetpack Compose (Material 3, Material You dynamic color + dark) + Room.
- UI localized in English, Simplified Chinese, Traditional Chinese and default
  Chinese (`values/`).
- One commit per topic; `./gradlew testDebugUnitTest assembleDebug` before every
  commit.
- Offline always: if a dependency might call the network, use its offline variant
  (ML Kit "bundled", never "latest"/"thin").

## i18n

The UI ships with English, Simplified Chinese and Traditional Chinese string
sets. The README itself is bilingual: this file is English; see
[README-zh.md](README-zh.md) for the Chinese version. Code keeps the locale
directories in sync — one topic per commit.
