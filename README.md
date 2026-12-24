# PocketGallery

**Your photos, searchable by the words inside them — and by the moments they
look like.** A private, local-first gallery for Android.

PocketGallery reads the text in your screenshots, receipts and documents,
finds visually similar shots, and shrinks heavy photos without ever losing the
original. No account, no cloud, no `INTERNET` permission — OCR, embeddings and
compression all run on your phone.

**Try it before installing:** open the
[interactive UX prototype](docs/ux-prototype.html) in a browser — tap through
Photos, Compress, Search, the viewer and Settings with synthetic data.

Background and decisions: [docs/CONTEXT.md](docs/CONTEXT.md). Chinese README:
[中文](README-zh.md).

## What you can do

- **Search the text inside your photos.** Offline OCR indexes screenshots,
  receipts, notes and documents, so the receipt from last month is one query
  away. No tags to maintain.
- **See which engine read a photo — and compare.** Photo info shows the
  OCR engine and model; *Compare OCR engines* previews another engine against
  the saved text with highlighted differences before you apply it.
- **Find photos that look alike.** On-device image embeddings group similar
  shots, so "more like this" works without a single word of metadata.
- **Search once, get two answers.** Text matches and semantically related
  photos arrive side by side, ranked and ready to open.
- **Follow a thread of photos.** Open a photo, find similar ones grouped by
  confidence, then *link neighbor photos* to wander the surrounding library —
  and keep linking from there. Every hop is remembered by Back.
- **Select text straight from the picture.** Long-press the text itself on a
  photo and drag to extend the selection; Copy takes the exact characters.
- **Compress on your terms.** Start with the recommended text-heavy batch,
  compress everything eligible, or slice by month, folder or minimum text
  amount. Every run shows progress and can be cancelled mid-way.
- **Never lose the original.** Compression keeps full-quality copies in
  *PocketGallery Originals*. Browse them by month, year or folder, restore a
  batch, or release them once — with one explicit confirmation — to actually
  reclaim the space.
- **Made to be lived in.** Month-grouped library with fast scroll, tap-or-drag
  multi-select, a compact floating dock, a photo viewer that gives the picture
  the stage, instant language switching (English / 简体中文 / 繁體中文),
  five style presets and light/dark themes.
- **Private by design.** No `INTERNET` permission, bundled OCR models and
  on-device embeddings. Nothing is uploaded, ever.

## Status

Current release: **1.6.0**. See [docs/TODO.md](docs/TODO.md) for the per-item
build/commit trail and [docs/FIXES.md](docs/FIXES.md) for the fix log.

## Releases

Signed APKs are published by [`.github/workflows/release.yml`](.github/workflows/release.yml).
Push a tag matching `versionName` (for example `v1.4.1`) or run the workflow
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
docs/         background, ledgers and the interactive UX prototype
scripts/      adb-wireless.sh (Wi-Fi ADB), build-release.sh (signed release)
secrets/      keystore material, gitignored except README
```

## Conventions

- Kotlin + Jetpack Compose (Material 3, style presets + dark mode) + Room.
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
