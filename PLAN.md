# PLAN.md — build order

Each phase ends with a green `./gradlew test assembleDebug` and a commit.
Everything below was decided up-front with the user (see docs/CONTEXT.md for the
full rationale); no open questions remain.

## Phase 0 — scaffold (this commit range)
- [x] Git repo, docs (README / PLAN / CONTEXT), .gitignore
- [x] Gradle project mirroring earlier Android template (AGP 8.3.0, Kotlin 1.9.20, Gradle 8.5,
      compileSdk/targetSdk 34, minSdk 31)
- [x] Minimal Compose app that builds + unit-test stub
- [x] scripts/adb-wireless.sh (from rooted-phone), scripts/build-release.sh
- [x] Keystore generated into secrets/ (gitignored), secrets/README.md

## Phase 1 — indexing + data layer
- Room schema v1: `photos` (MediaStore `_ID`, bucket, size, date taken/modified,
  mime, path, style tag, ocr status, archive flag, albums), `albums`,
  `album_members`, `ocr_lines` (line text + bounding box + confidence),
  `rules`, plus an FTS5 `search_index` table (CJK bigram tokenization) — schema
  now, search UI in phase 5.
- MediaStore indexer: incremental (`_ID` + `DATE_MODIFIED`), blocklist folders,
  skip `.nomedia` dirs, videos flagged read-only.

## Phase 2 — gallery UI
- Month-grouped grid (photos + read-only video badges), Material You + dark.
- Multi-select: archive (system-album synced) / album / OCR / compress /
  apply-rules. No photo delete: the app must never cause permanent loss.
- Detail viewer; system buckets + custom albums; folder blocklist in Settings.

## Phase 3 — OCR engine + pipeline
- `OcrEngine` interface; ML Kit `text-recognition-chinese` **bundled** as engine #1
  (offline on China ROMs; ~20–40 MB APK — accepted).
- Manual-only trigger: "scan" processes all photos lacking OCR results
  (resumable, progress screen) + per-photo OCR in detail view.
- Aggressive watermark filter after OCR: date/time regex, short lines,
  low-confidence lines, corner-band text unless enough other lines exist.
- Persist lines + bounding boxes; `engine_version` on every row.
- Detail "text tab" with tap-to-highlight overlay.

## Phase 4 — compression + rules
- WebP quality ladder + downscale → target 100 KB global default, per-rule
  override; floor at quality 40; EXIF orientation/date preserved.
- Original backed up to app-private dir before overwrite; purge after N days.
- Rule engine: builder UI, cumulative matching in display order, manual "run
  now" per rule or all, mandatory dry-run preview before applying.

## Phase 5 — root extras + search
- Root toggles (each opt-in): silent-ops `su` fallback (batched through ONE root
  shell; mind earlier Android template's su-compat lessons) and the experimental MIUI-Paddle
  engine: dlopen `libpaddle_light_api_shared.so` via an NDK JNI wrapper of
  Paddle Lite's C++ API + converted PP-OCR models. **Attempt, cut guilt-free if
  stuck** — ML Kit is the real default.
- FTS5 search screen across OCR text + album + filename with hit highlighting.

## Deferred (not scheduled)
- Tesseract bundled engine, dHash dedup (technique proven in a local desktop screenshot pipeline),
  video processing beyond read-only.
