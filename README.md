# PocketGallery

Offline-first Android photo gallery with OCR indexing and rule-based compression.
A gallery manager, an offline OCR indexer, and a rule-based photo compressor in one.
**No network permission at all** — everything happens on-device.

Full background, decisions and research context: [docs/CONTEXT.md](docs/CONTEXT.md).
Build order / roadmap: [PLAN.md](PLAN.md).
Chinese README: [中文](README-zh.md).

## What it does

1. **Gallery** — month-grouped photo grid, multi-select, system buckets + custom
   albums, reversible archive synced to a system album, blocklist by folder.
   There is no in-app photo delete: the app never permanently removes photos.
2. **OCR** — ML Kit Chinese text recognition (bundled models, fully offline),
   manual "scan" button, aggressive watermark filter so date stamps don't pollute
   the index; per-photo text tab with tap-to-highlight bounding boxes.
3. **Compress** — WebP quality ladder + downscale toward a 100 KB target
   (configurable), floor at quality 40, original backed up first.
4. **Rules** — builder-UI rules (conditions: size / date / style / album / folder;
   actions: OCR / compress / album / archive), cumulative matching,
   manual "run now" only, dry-run preview before applying.
5. **Root, opt-in per feature** — silent-ops `su` fallback and an experimental
   MIUI-Paddle OCR engine; the app is fully functional without root.

## Status

See [docs/TODO.md](docs/TODO.md) for the per-item build/commit trail and the
current release version. Recent UI/phase 0–3 fixes are logged in
[docs/FIXES.md](docs/FIXES.md); pending feature requests in
[docs/FEATURES.md](docs/FEATURES.md).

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
- UI bilingual, default Chinese (`values/`), English in `values-en/`.
- One commit per topic; `./gradlew test assembleDebug` before every commit.
- Offline always: if a dependency might call the network, use its offline variant
  (ML Kit "bundled", never "latest"/"thin").

## i18n

The UI ships with Chinese (default) and English string sets. The README itself is
bilingual: this file is English; see [README-zh.md](README-zh.md) for the Chinese
version. Code keeps the two string directories in sync — one topic per commit.
