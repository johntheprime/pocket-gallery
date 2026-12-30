# PocketGallery

**Your photos, searchable by the words inside them — and by the moments they
look like.** A private, local-first gallery for Android.

PocketGallery reads the text in your screenshots, receipts and documents,
finds visually similar shots, and shrinks heavy photos without ever losing the
original. No account, no cloud, no `INTERNET` permission — OCR, embeddings and
compression all run on your phone.

**Try it before installing:** open the
[interactive UX prototype](docs/ux-prototype.html) in a browser — fully aligned
with shipped **v1.41.1** (`versionCode 219`), covering Photos, Compress,
Search, the viewer (OCR compare, inline similar Compare, Link), Settings
(including the 4-card Advanced panel), all 5 themes × light/dark, and 3
languages using synthetic data only.

Background and decisions: [docs/CONTEXT.md](docs/CONTEXT.md). Chinese README:
[中文](README-zh.md).

## What you can do

- **Search the text inside your photos.** Offline OCR indexes screenshots,
  receipts, notes and documents, so the receipt from last month is one query
  away. No tags to maintain. Combine conditions with commas (for example
  `red, metallic glasses`) and every one must match; *Add condition* refines
  from the results.
- **See which engine read a photo — and compare.** Photo info shows the
  OCR engine and model; *Compare OCR engines* previews another engine against
  the saved text with highlighted differences before you apply it.
- **Find photos that look alike.** On-device image embeddings group similar
  shots, so "more like this" works without a single word of metadata.
- **Search once, get up to three clear groups.** Text matches (OCR, filename
  and album), semantically related photos (MobileCLIP-S0), and optional
  on-device detected objects (user-imported YOLO) stay separated and ranked;
  optional filename badges can be shown on search thumbnails and opened hits.
- **Compare & follow a thread of photos.** Open a photo, find similar ones
  grouped in similarity bands (with an adjustable 50–99% threshold), compare
  the original and similar shot inline (stacked in portrait, side by side in
  landscape, with swipe paging and pinch zoom), or tap *Link* to jump between
  the original and surrounding library neighbors. Every hop is remembered by
  Back.
- **Select text straight from the picture.** Long-press the text itself on a
  photo and drag to extend the selection; Copy takes the exact characters.
- **Compress on your terms.** Combine a minimum recognized text amount,
  months and folders into one flexible batch — a photo must match every active
  condition. Start from the recommended text-heavy default or compress all
  eligible photos; every run shows progress and can be cancelled mid-way.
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

Current release: **1.41.1** (`versionCode 219`). See [docs/TODO.md](docs/TODO.md) for the per-item
build/commit trail and [docs/FIXES.md](docs/FIXES.md) for the fix log.

## Releases

Signed per-ABI APKs (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`) are published
by [`.github/workflows/release.yml`](.github/workflows/release.yml). Push a tag
matching `versionName` (for example `v1.29.0`) or run the workflow manually;
pick the APK for your phone (most modern phones use `arm64-v8a`). Release notes
live in `.github/release-notes/v<version>.md`. Signing secrets are documented
in [secrets/README.md](secrets/README.md).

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

## Architecture

PocketGallery is a single-module Kotlin app: Jetpack Compose Material 3 UI over
Room + MediaStore, all inference on-device.

- **OCR.** The default engine is bundled **PaddleOCR PP-OCRv6 tiny**
  (`assets/paddleocr/`: `det.onnx`, `rec.onnx`, `dict.txt`) running on ONNX
  Runtime — fully offline, best for mixed Chinese/English. Alternatives:
  bundled **ML Kit Chinese** text recognition, and an experimental rooted
  **MIUI system Paddle OCR** engine (MIUI ContentExtension only). Custom
  PaddleOCR model `.zip`s can be imported from Advanced settings.
- **Semantic / similar-photo & object search.** A bundled MobileCLIP-S0
  image-text model (ONNX) produces on-device embeddings for "visually similar"
  grouping, inline comparison, and natural-language search (custom MobileCLIP
  and optional YOLO object-detector `.zip` bundles can be imported from
  Advanced settings).
- **Compression.** WebP output via a downscale + quality ladder (floor 40,
  ~100 KB default target); originals are kept in the *PocketGallery
  Originals* album and can be restored or released explicitly.
- **Storage.** Room (schema v12): `photos`, `ocr_lines` (text + bounding
  boxes), `search_doc` + `search_index` (FTS4 with CJK bigram tokenization),
  `photo_embeddings`, `embedding_failures`, `photo_objects`, and
  `photo_object_scans`. WorkManager drives resumable scan/embed/compress
  batches.

## i18n

The UI ships with English, Simplified Chinese and Traditional Chinese string
sets. The README itself is bilingual: this file is English; see
[README-zh.md](README-zh.md) for the Chinese version. Code keeps the locale
directories in sync — one topic per commit.

## License

This project is licensed under the **MIT License** — see [LICENSE](LICENSE).

Bundled model licences (see [LICENSE](LICENSE) for the full notices):

- **PaddleOCR PP-OCRv6 tiny** (`det.onnx`, `rec.onnx`, `dict.txt`) —
  Apache License 2.0, Copyright (c) PaddlePaddle Authors
  (https://github.com/PaddlePaddle/PaddleOCR). Bundled under the terms of the
  Apache-2.0 license.
- **MobileCLIP-S0** embedding model — Apple ML Research Model License
  (https://github.com/apple/ml-mobileclip/blob/main/LICENSE_MODELS).
- **ONNX Runtime** — MIT License, Copyright (c) Microsoft Corporation.
- **ML Kit Chinese text recognition** — Google ML Kit Terms of Service
  (https://developers.google.com/ml-kit/terms); bundled (offline) variant.

Other dependencies (Kotlin stdlib, Jetpack Compose, Room, WorkManager,
Gson, Coil, kotlinx-coroutines) are Apache License 2.0 / MIT as published by
their authors. Apache-2.0 redistributions must retain the original license
and attribution notices (https://www.apache.org/licenses/LICENSE-2.0).
