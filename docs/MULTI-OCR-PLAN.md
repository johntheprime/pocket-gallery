# Multi-OCR plan — implications beyond F72

F72 makes bundled **PaddleOCR PP-OCRv6 tiny** the universal default, keeps
**ML Kit Chinese** and **MIUI system OCR** (MIUI-only, rooted) as alternatives,
and lets users import custom PaddleOCR models. This document tracks the wider
consequences that are intentionally out of scope for the first ship.

## 1. Data model and mixed-engine results

- `ocr_lines.engine_version` already records the engine (`paddleocr-v6-tiny` (legacy rows: `paddleocr-v5-mobile`),
  `mlkit-*`, `miui-paddle-1`, or `paddleocr-custom-*`) with the watermark filter
  version. Treat it as `engineId + modelVersion + filterVersion`; keep the
  format stable so per-line provenance can be queried without a migration.
- `photos.ocrStatus` and `styleTag` are engine-agnostic. A photo re-OCR'd with a
  different engine has coherent rows, but a library can contain lines from
  multiple engines after partial manual overrides or model switches.
- Search FTS documents are replaced per photo after successful OCR. Mixed
  engines are therefore fine for search, but confidence-based ranking should
  normalize scores per engine: MIUI fragments, Paddle CTC averages and ML Kit
  confidences are not directly comparable.
- `OcrEngineAttributionParser` (`data/ocr/OcrEngineAttribution.kt`) parses
  `engine_version` into an engine/model attribution (custom Paddle models,
  ML Kit model version, MIUI Paddle, mixed-engine photos); photo Info surfaces
  it via `OcrInfoEngineRow`. Future search debug surfaces can reuse it.

## 2. Search, filters and ranking

- `/tmp`-style diagnostics and future filters can use `engine_version` to show
  "recognized by X" or "re-run with latest model".
- Confidence thresholds in future rule conditions or search snippets must be
  calibrated per engine. Store thresholds per engine rather than reusing one
  global cutoff.
- If exact search quality matters, consider a per-engine "dirty" flag when the
  active default model changes so users can see which photos were recognized by
  an older/custom model. Do not auto-re-OCR silently (battery/CPU).

## 3. Background work, memory and performance

- PaddleOCR sessions load ~21 MB of model bytes per worker (4 workers on
  normal devices, 2 on low-RAM). Measure RSS during `OcrScanWorker` scans on the
  Redmi/MIUI device and lower the Paddle worker count (or share sessions behind
  a pool) if memory pressure appears.
- Detection scales the image to max side 960 (aligned to 32); recognition caps
  crops at width 4096. Keep these as tunable constants and benchmark on
  low-RAM devices and large camera photos.
- ONNX Runtime sessions currently use 2 intra-op threads each; with parallel
  workers that can oversubscribe CPU. Consider 1 thread per worker or a shared
  session pool after profiling. Do not block the UI thread; the existing
  `Dispatchers.Default`/IO split is intentional.
- Model loading reads asset bytes into memory per session. If startup cost is
  high, cache loaded bundles in memory or use `OrtSession` creation from asset
  paths on a single long-lived session per worker.
- ML Kit remains useful as a fast fallback; keep its model bundled and never
  switch to downloadable variants (no `INTERNET`).

## 4. Custom PaddleOCR model lifecycle

- Current contract: a `.zip` with `det.onnx`, `rec.onnx`, `dict.txt` (root or
  single folder), size caps, dictionary parsing, ORT session validation,
  recognition input height 32 (legacy custom models with 48 are accepted), and class count = dictionary + 2 for standard 3-D CTC heads (compact ArgMax heads are also accepted); atomic
  replacement under `filesDir/paddleocr_custom/`; failed imports keep the
  previous model; reset returns to bundled PP-OCRv6 tiny.
- Future hardening: support explicit model metadata (label/version/author),
  checksum manifest, clearer validation errors localized in the UI, progress
  reporting for large archives and a background import worker for very large
  files. Keep exported/downloaded model instructions in docs; never add
  network fetching.
- Model changes must be reflected in `engine_version` (already derived from the
  custom version token) so users can re-run OCR selectively later.
- Document memory/performance expectations for larger custom models and guard
  against models that exceed device RAM (e.g. session creation failure should
  surface a snackbar and keep the prior model).
- A future model picker could support multiple named custom models with
  per-model DB rows instead of one active custom slot.

## 5. UX follow-ups

- Surface the active engine/model in Settings and make the engine sheet
  reachable from search empty states. (Photo Info already shows the saved
  result's engine/model via `OcrInfoEngineRow` as of F81.)
- Per-engine behavior hints: MIUI option is hidden on non-MIUI devices and
  resolves to Paddle if requested via an old preference, imported backup or
  worker input. Keep that invariant in all new call sites.
- Clarify in Viewer menu when OCR is replacing existing lines (currently a
  chooser hint) and consider a one-tap "re-recognize with default engine" for
  repeated use.
- Custom model sheet should show model file sizes and last import time; reset
  currently asks for confirmation. Consider exporting the active custom model
  or keeping the last imported zip for sharing.
- Rules (`OCR_TEXT` conditions, future OCR actions) currently ignore engine
  choice; decide whether a rule can specify an engine and whether rule re-runs
  overwrite manual OCR overrides.

## 6. Testing and release checklist

- Unit tests: pure processing math is covered in `PaddleOcrProcessingTest`;
  add engine-choice resolution tests (MIUI hidden/unavailable fallback) and
  custom zip validation tests with fake/real ONNX fixtures if feasible.
- On-device matrix: non-MIUI phone (Paddle default, no MIUI row), MIUI without
  root or missing ContentExtension (Paddle default, no MIUI row), rooted MIUI
  (MIUI optional, fallback works when unavailable).
- Manual flows: viewer re-OCR over existing text, multi-select engine chooser,
  re-run all with each engine, custom import (valid + malformed + mismatched
  dict/classes), reset to bundled, rotation/EXIF boxes, cancel during Paddle
  scan and memory/logcat check.
- Release checks: `aapt2 dump permissions` still has no `INTERNET` /
  `ACCESS_NETWORK_STATE`; R8 keep rules keep ONNX Runtime and helper classes;
  verify release APK size (~208 MB) and model assets are present in the APK.

## 7. Open questions

- Should the default engine be a single global preference or per-rule/per-work
  choice? F72 ships global default + per-manual-action chooser.
- Should custom model imports be allowed to change recognition height/class
  layout beyond the current 48-px / dictionary+2 contract, or require a
  versioned adapter?
- Do we want to keep ML Kit installed long-term if PaddleOCR proves better on
  all target devices, or offer a smaller APK build flavor without it?
