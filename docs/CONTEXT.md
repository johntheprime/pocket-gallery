# CONTEXT.md — everything behind PocketGallery

Written up-front so future sessions never need to re-ask anything. Companion to
`README.md` (what it is) and `PLAN.md` (build order). Companion repo notes live in
`companion device-experiment notes` (device experiments) and
`a local desktop screenshot pipeline` (the pipeline this app reimplements on-device).

## 1. Why this app exists

The target device is a rooted Android phone running a China ROM (Android 13,
with a root manager). The use case is a screenshot-heavy photo collection
(Chinese technical content) previously organized with a local desktop pipeline (macOS Vision OCR → normalize → rule
classify → dHash dedupe → static gallery + FTS-ish search). That pipeline proved
the concept; this app is the same idea running entirely on the phone:

1. **Manage photos** like a gallery app: archive, albums.
2. **OCR photos** — detect whether meaningful text exists (a date watermark does
   NOT count), extract it, store it for future search.
3. **Resize photos** toward ~100 KB to reclaim space on text-heavy images
   (approximate target, not a hard limit).
4. **Configurable processing** — what gets processed is driven by rules based on
   size, date (month/year/range), and style (text-heavy vs not).
5. Anything else worth doing: dedupe, search, backups (see §6).

Hard constraint: **fully offline**. China ROM, no Play Services guarantee at
runtime; the manifest declares no network permission at all.

## 2. Locked decisions (from the up-front grilling — do not re-ask)

| Topic | Decision |
|---|---|
| Repo / id | New repo `<project-root>`; `applicationId = com.pocketgallery`; launcher name "PocketGallery" |
| Project shape | Single `:app` module, Kotlin + Jetpack Compose Material 3 + Room, mirroring `an earlier Android template project` |
| Toolchain | Gradle 8.5, AGP 8.3.0, Kotlin 1.9.20, compileSdk/targetSdk 34, **minSdk 31** (phone is Android 13; simplifies MANAGE_MEDIA + photo picker) |
| Theme | Material You dynamic color + dark theme |
| Strings | Bilingual, Chinese default (`values/`), English in `values-en/`; every user-visible string in both |
| Versioning | Start `0.1.0` / versionCode 1; bump versionCode per shippable change |
| Git flow | Direct to main, one commit per topic, `./gradlew test assembleDebug` before every commit; lightweight docs only (README/PLAN/CONTEXT, no FEATURE/FIX ledgers) |
| Signing | Fresh keystore generated into `secrets/` (gitignored, earlier Android template's layout: `secrets/keystore.properties` + relative storeFile) + `scripts/build-release.sh` |
| Videos | Read-only in the grid (badge, viewer, album) — never OCR'd or compressed |
| Scan scope | Index everything in MediaStore images + folder blocklist in Settings; skip `.nomedia` dirs even though root could see them |
| Albums | User-defined custom albums removed in 0.33.0 (F45); system buckets are still indexed for search docs and rules |
| Multi-select | All actions: archive / album / OCR / compress / apply-rules |
| Archive | Photo is moved into a real system gallery album ("archived", or "pg-archived"
          if the system already owns an "archived" album) so archived photos surface
          in the system gallery too; the Room `archived` flag still filters the grid
          and the move is reversible via unarchive |
| OCR engines | `OcrEngine` interface. **Default = bundled PaddleOCR PP-OCRv5 mobile** on ONNX Runtime (`assets/paddleocr/`, ~21.5 MB APK increase). Optional alternatives: bundled **ML Kit Chinese** (`com.google.mlkit:text-recognition-chinese:16.0.1`, ~20–40 MB) and rooted **MIUI system OCR** via ContentExtension when available (hidden on non-MIUI devices). Custom PaddleOCR models can be imported as validated `.zip` bundles in Advanced settings. Tesseract deferred. |
| OCR trigger | **Manual only**: a scan button processes all photos lacking OCR results (resumable, progress screen); per-photo OCR from detail view. Never automatic background OCR |
| OCR scope | OCR everything, filter after (no cheap pre-screening that could miss text) |
| Watermark filter | **Aggressive**: drop date/time patterns, punctuation-only fragments, low-confidence lines, corner-band text unless enough other lines exist |
| OCR storage | Per-line text + bounding box + confidence in Room; `engine_version` on rows; detail "text tab" with tap-to-highlight overlay |
| Compression | WebP output; quality ladder + downscale; target **100 KB global default, per-rule override**; **floor at quality 40** (readability beats the size target); EXIF orientation/date preserved |
| Compress originals | By default the pre-compression bytes are published as a real image in the `PocketGallery Originals` system album; the estimate's opt-in "remove original directly" tick skips that copy. No automatic purge — kept until the user explicitly restores or discards it |
| Rules | Builder UI (condition/action pickers); conditions: size / date (month, year, range) / style tag / album / folder; actions: OCR / compress (per-rule KB) / move to album / archive |
| Rule matching | **Cumulative** — all matching rules apply in display order; a photo can be OCR'd by rule A and compressed by rule B |
| Rule execution | **Manual "run now"** per rule or all; optional scheduling explicitly not wanted for now |
| Rule safety | Dry-run preview before applying (what would change, then confirm) |
| Root usage | **Opt-in per feature**, each with its own toggle: (a) silent-ops `su` fallback for album ops; (b) experimental MIUI-Paddle OCR engine. App fully functional without root via `MANAGE_MEDIA` + SAF |
| Root OCR engine | **MIUI-only optional engine** via the existing `app_process` helper; PaddleOCR is the universal default and ML Kit remains selectable. A device without MIUI ContentExtension never sees or runs MIUI OCR. |
| Search | FTS5 schema (CJK bigram tokenization) built in phase 1, **search UI deferred to phase 5** |
| Network | Manifest has **no INTERNET permission**. ML Kit must be the "bundled" variant, never "latest"/"thin" (those download models at runtime) |

## 3. OCR engine research (from the device, 2026-11-13)

Full write-up: `companion device-experiment notes`
(committed in that repo). Summary:

- The phone's system OCR engines are **not reusable** from a normal app:
  - `libmiocr*.so` inside MIUI Gallery — no public API, no JNI contract.
  - `libpaddle_light_api_shared.so` inside `com.miui.contentextension` (传送门) —
    Paddle Lite is a documented C++ API, so **with root** we can extract the `.so`
    (and converted PP-OCR models) and drive it through our own thin NDK JNI
    wrapper. This is the experimental engine #3: genuinely "the phone's own
    framework", but zero upstream guarantee.
  - `libtess.so`/`liblept.so` in `/system_ext/priv-app/Settings` — system-internal.
  - ML Kit OCR libs are bundled inside preinstalled system apps on China ROMs — **proves ML Kit works offline on China ROMs
    without Play Services**. That's why bundled ML Kit is engine #1.
- Termux could run Tesseract but that's a separate sandbox, not an in-app engine.
- Root manager on the test phone: a `ksud`-style root manager. earlier Android template hit su-compat
  issues (a banking app forced `su_compat` off because `/system/bin/su` leaked) — batch
  root ops through ONE persistent root shell, never `su -c` per file, and never
  touch `/system/bin/su` state from this app.

## 4. What each reference project contributes

- Bundle PaddleOCR PP-OCRv5 mobile in-app (F72) so mixed Chinese/English
  screenshots work offline on every phone; MIUI ContentExtension remains an
  optional rooted accelerator on MIUI only, and custom model zips can replace
  the bundled set in Advanced settings.
- **`an earlier Android template project`** — the Android template: Gradle setup,
  JBR fallback on macOS (`export JAVA_HOME="/Applications/Android Studio.app/…"`;
  bare `./gradlew` fails to find Java there), bash-3.2-compatible scripts,
  signing layout, Compose/Room/Repository patterns, and the whole
  `scripts/adb-wireless.sh` Wi-Fi ADB workflow (copied verbatim; it also auto-falls
  back to Android Studio's JBR for gradle installs).
- **`a local desktop screenshot pipeline`** — the pipeline this app reimplements: OCR
  everything → normalize → **rule-based classification** (`tools/taxonomy.yml`
  keyword scoring — the design ancestor of this app's rule engine) → dHash
  dedupe (deferred) → gallery/search. Reuse its ideas: incremental OCR with a
  done-marker keyed on (size, mtime), resumable batches, dHash clustering,
  compressed WebP gallery copies (~1/10 size).
- **`companion device-experiment notes`** — device facts and experiments:
  OCR engine map (§3), FLAG_SECURE work, adb-wireless.sh.

## 5. Architecture sketch

- `MainActivity` + manual navigation (Compose `when`-based like earlier Android template;
  no NavHost).
- `GalleryRepository` wraps Room DAOs + MediaStore; screen ViewModels expose
  `StateFlow`.
- Room v1 entities: `photos` (MediaStore `_ID`, bucket, size, taken/modified
  dates, mime, relative path, style tag, ocr status, archive flag),
  `albums`, `album_members`, `ocr_lines` (photo, line index, text, bounding
  box, confidence, language), `rules` (ordered conditions+actions JSON),
  FTS5 `search_index` (bigram-segmented CJK + ASCII words).
- `OcrEngine` interface: `suspend fun recognize(input: OcrInput): OcrResult`
  with implementations `PaddleOcrEngine` (default), `MlKitOcrEngine` and
  `MiuiSystemOcrEngine` (MIUI-only option). Default engine is persisted in
  DataStore Settings; manual OCR and bulk re-runs can choose an engine per
  action. Custom PaddleOCR models live under `filesDir/paddleocr_custom/`.
- `WatermarkFilter` (aggressive): date/time regex (e.g. `2022/10/01 12:00`,
  MIUI watermark formats), punctuation-only fragment + low-confidence +
  corner-band heuristics;
  a photo whose every line is filtered gets status `WATERMARK_ONLY`.
- `Compressor`: decode → EXIF-fix → downscale (max-dimension ladder) → WebP
  quality ladder 95→40 floor → stop at ≤ target else keep q40 result →
  publish the original into the `PocketGallery Originals` MediaStore album
  with normalised EXIF capture date tags (unless the user opted to remove it
  directly) → overwrite in place via
  MediaStore `ContentResolver`, keeping the compressed row's `_ID`, folder,
  dates, OCR and albums. The app-private copy is only a short-lived staging
  file.
- `RuleEngine`: ordered rule list, cumulative matching, dry-run evaluator that
  produces the change-set for preview before execution.
- Background work: WorkManager for scans/compress batches (resumable,
  progress via foreground notification), throttled; runs only when the user
  triggers them.

## 6. Extra considerations baked into the design

- **Dry-run preview before destructive rule runs** (the one safety feature that
  was non-negotiable).
- Originals are visible and recoverable: compressed photos link to a real
  MediaStore original that can be restored over them or discarded explicitly;
  re-compressing a compressed photo is a no-op so the pristine original is
  never replaced by a lossy copy.
- `engine_version` on OCR rows so old indexes can be lazily re-OCRed when an
  engine or filter improves.
- Style tags (`HEAVY_TEXT`, `WATERMARK_ONLY`, `PLAIN_PHOTO`, `SCREENSHOT-ish`)
  double as rule conditions and search facets.
- Incremental indexing tracks `MediaStore._ID` + `DATE_MODIFIED`; deleted rows
  are detected on resync.
- Bounding boxes kept so future search can jump-to-highlight (like MIUI Gallery).
- CJK bigram FTS tokenization (vanilla FTS5 can't segment Chinese; bigrams keep
  recall high with zero tokenizer dependencies).

## 7. Environment cheatsheet

```bash
# one-time
cp earlier Android template-style local.properties:  sdk.dir=<android-sdk>
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"

./gradlew test assembleDebug       # required verification before each commit
./scripts/build-release.sh         # signed per-ABI APKs → copies to dist/
./scripts/build-release.sh --adb   # signed per-ABI APK → adb install -r + launch
./scripts/adb-wireless.sh connect  # Wi-Fi ADB, auto-discovers dynamic port
./scripts/adb-wireless.sh install-debug|install-release|logcat|crash
```

Keystore: `secrets/keystore.properties` (gitignored) — see `secrets/README.md`;
`build-release.sh` refuses to run unsigned if material is missing.
