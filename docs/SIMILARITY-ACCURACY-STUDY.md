# Visual Similarity Accuracy Study (`F104`, `1.42.0`)

**Date:** 2026-12-30  
**Baseline:** `v1.41.1` (`versionCode 219`, commit `31594fa`, `mobileclip-s0-136-v7`, 512d INT8 QDQ center-crop)  
**Selected Architecture:** Two-stage offline retrieval — unmodified MobileCLIP-S0 (`mobileclip-s0-136-v8`) global embeddings for stage-1 bounded recall + pure-Kotlin `128d` canonical foreground-ROI shape sidecar (`canonical-hog-v1`) with foreground-confidence gated hybrid reranking (`HybridSimilarityScorer`).

---

## 1. Problem Statement & Root-Cause Diagnosis

Users reported that **Find similar** ranked photos with **different object shapes but similar surface color/texture** (e.g., tortoiseshell rectangular vs. tortoiseshell round eyeglasses) *above* photos with the **same object shape in a different color/material** (e.g., round tortoiseshell vs. round matte-black or silver-wire eyeglasses).

Empirical inspection of the shipped pipeline (`v1.41.1`) identified two separate layers of root cause:

1. **Representation bias in global MobileCLIP-S0 (`136x136` INT8 QDQ):**
   - Contrastive web-scale CLIP embeddings encode semantic category ("eyeglasses") and global color/texture statistics far more strongly than fine-grained 2D contour geometry.
   - On the reproducible held-out glasses benchmark (`scripts/benchmark-similarity.py`, corpus hash `664751c58f8091e1`), baseline `mobileclip-s0-136-v7` achieves only `0.5785` hard-pair ROC-AUC (`same_frame_diff_tex` vs. `diff_frame_same_tex`), a tiny `+0.0278` mean score margin (`0.7890` vs. `0.7612`), `0.3791` mAP, and only `28.1%` query-level hard-pair win rate (71.9% of queries rank at least one wrong-frame same-texture distractor above the best matching frame!).
2. **Pipeline & scoring defects in `v1.41.1`:**
   - **EXIF orientation & alpha transparency:** `OnnxEmbeddingEngine` decoded bitmaps without normalizing EXIF rotation tags, and `ImagePreprocessor` ignored the alpha channel on translucent PNG/WebP images, causing rotated or transparent assets to produce inconsistent embeddings.
   - **Non-square edge case in preprocessing:** When `BitmapFactory` returned an image smaller than target or extreme aspect ratios, crop bounds needed explicit square-clamping.
   - **Per-query heap churn & unbounded `ALL` sort:** `GalleryRepository.similarPhotos` and `semanticPhotoIds` decoded every row into two fresh `FloatArray(512)` allocations (~112 MB temporary garbage on a 28,000-photo library), fetched backup/video rows in Kotlin rather than SQL, and could throw on malformed/truncated float16 blobs.
   - **Stale cache & fingerprint gaps:** `PhotoEmbeddingEntity` did not track source file `dateModifiedMs` / `sizeBytes`, and `EmbeddingFingerprint` did not include actual vector `dim` or handle legacy rows when the stored fingerprint was missing.
   - **UI band contradiction:** `SimilarResultsScreen` displayed `roundToInt()` percentages while `SimilarityBands.bandStart` floored by 10%, allowing a `0.7999` match to display `80%` inside the `70–80%` section.

---

## 2. Constraints & Design Gates

Any accepted solution must satisfy all project constraints simultaneously:

- **100% offline, zero `INTERNET` permission** (no remote APIs, no dynamic downloads).
- **No speed regression** on indexing or 28k-photo query latency, and **no memory/APK bloat**.
- **Preserve text-to-image semantic search (`semanticPhotoIds`)** — the 512d MobileCLIP joint text-image space must remain intact and uncorrupted.
- **No regression on general photo categories** — near-duplicate bursts, landscapes/scenes, non-glasses objects, and screenshots must not degrade.
- **Clean Room migration & graceful backfill** — upgrading from DB v12 (`v1.41.1`) must never crash or block search while sidecar features backfill.
- **Strict train/validation vs. held-out test discipline** — hyperparameters and model choices are selected on the validation split only and verified on an unseen held-out test split (disjoint textures, disjoint backgrounds, and 4 unseen eyewear geometries).

---

## 3. Systematic Evaluation of Candidate Solution Classes

All four required solution classes were implemented and benchmarked against the real bundled `app/src/main/assets/models/vision_model.onnx` (`136x136` INT8 QDQ) via `scripts/benchmark-similarity.py`.

### Class 1 — Calibration & Ranking-Only Methods (No Re-Embedding Architecture Change)

| Candidate | Val glAUC | Test glAUC | Test glMgn | Test glMAP | Test Win% | Test ScAUC | Verdict |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| Baseline `mobileclip-s0-136-v7` | 0.5660 | 0.5785 | +0.0278 | 0.3791 | 28.1% | 0.9903 | Reference |
| Mean centering (val mean) | 0.6007 | 0.6019 | +0.0639 | 0.3782 | 28.1% | 0.9903 | **Rejected** — mAP & Win% unchanged; requires library-wide statistics that shift as photos are added |
| PCA / ZCA whitening (fit on val) | 0.5208 | 0.5675 | +0.0367 | 0.3808 | 34.4% | 0.9879 | **Rejected** — regresses test AUC; amplifies noise dimensions and drifts across user libraries |
| Alpha-QE (top-3 reciprocal expansion) | 0.7066 | 0.5188 | +0.0067 | 0.3160 | 25.0% | 0.8696 | **Rejected** — pulls query toward texture-matched distractors and hurts scene AUC (-0.1207) |

**Conclusion for Class 1:** Pure post-processing cannot recover geometric contour information that a single 136x136 global CLIP vector already discarded.

### Class 2 — Preprocessing & Input Representation Changes

| Candidate | Host ms/img | Val glAUC | Test glAUC | Test glMgn | Test glMAP | Test Win% | Test ScAUC | Verdict |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| Baseline center-crop (`136x136`) | 110.05 | 0.5660 | 0.5785 | +0.0278 | 0.3791 | 28.1% | 0.9903 | Reference |
| Aspect-preserving letterbox (`136x136`) | 109.37 | 0.6059 | 0.6008 | +0.0363 | 0.3780 | 28.1% | 0.9855 | **Rejected as sole fix** — marginal AUC gain, 0% Win% improvement |
| 5-crop CLIP averaging | 558.87 | 0.5399 | 0.5521 | +0.0222 | 0.3803 | 28.1% | 0.9952 | **Rejected** — **5.08× slower** indexing and worse test glAUC |
| Sobel edge-magnitude RGB → CLIP | 116.21 | 0.7465 | 0.6185 | +0.0521 | 0.3852 | 43.8% | 0.9807 | **Rejected** — breaks text-to-image CLIP alignment if replacing CLIP, or doubles ONNX inference cost (2× slower) if run as a second encoder |

**Conclusion for Class 2:** EXIF orientation normalization and alpha-over-white compositing are valuable correctness fixes (kept in `mobileclip-s0-136-v8`), but changing CLIP's input crop alone cannot solve shape-vs-texture confusion without either breaking text search or multiplying ONNX runtime.

### Class 3 — Lightweight Offline Shape Descriptors + Hybrid Reranking

| Candidate | Host ms/img | Bytes/photo | Val glAUC | Test glAUC | Test glMgn | Test glMAP | Test Win% | Test ScAUC | Verdict |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| CLIP + 64d RGB color histogram (ablation) | 111.14 | 1,152 | 0.6146 | 0.5394 | +0.0149 | 0.3433 | 28.1% | 0.9855 | **Rejected** — confirms color features worsen texture bias |
| 64-bit perceptual dHash only | 0.35 | 8 | 0.6094 | 0.4563 | -0.0861 | 0.1499 | 28.1% | 0.9626 | **Rejected** — sensitive to shift, rotation, and brightness |
| ORB keypoint matching (subset ablation) | 12.92 ms/pair | var | — | 0.5061 | — | — | — | — | **Rejected** — slow pairwise O(N) matching, poor on smooth thin eyewear rims, adds native OpenCV dep |
| CLIP + 128d Sobel edge-magnitude grid | 111.36 | 1,280 | 0.5712 | 0.5378 | +0.0182 | 0.3607 | 31.2% | 0.9807 | **Rejected** — lacks orientation invariance and ROI centering |
| CLIP + naive global 4x4x8 HOG (128d) | 124.69 | 1,280 | 0.6319 | 0.5125 | +0.0087 | 0.3290 | 31.2% | 1.0000 | **Rejected** — background stripes + per-cell unit norm amplify empty cells |
| CLIP + gradient-crop HOG (128d) | 125.88 | 1,280 | 0.5764 | 0.5534 | +0.0211 | 0.3510 | 28.1% | 0.9710 | **Rejected** — still uses per-cell unit norm and luminance-only gradients |
| CLIP + 160d pyramid HOG | 141.62 | 1,344 | 0.6372 | 0.5227 | +0.0119 | 0.3338 | 28.1% | 1.0000 | **Rejected** — larger vector, same background/norm flaws |
| Pure `canonical-hog-v1` (128d, no CLIP) | 12.71 (Py) / 0.28 (JVM) | 256 | 0.8993 | 0.7972 | +0.0962 | 0.6051 | 87.5% | 0.8478 | **Diagnostic** — strong shape geometry, but cannot replace semantic similarity on scenes/screenshots |
| CLIP + `canonical-hog-v1` (ungated ablation) | 122.76 | 1,280 | 0.8872 | 0.7346 | +0.0719 | 0.6028 | 71.9% | 0.8647 | **Rejected** — boosts glasses, but degrades scene/screenshot AUC by -0.1256 |
| **SELECTED: CLIP + `canonical-hog-v1` (fg-gated)** | **122.76 (Py) / +0.28 ms (JVM)** | **1,280 (+256 B)** | **0.9184** | **0.7081** | **+0.0643** | **0.5698** | **65.6%** | **0.9903** | **ACCEPTED** — best held-out shape lift with **0.0000** synthetic scene/burst regression & no added models or native libraries |

**Why `canonical-hog-v1` works where naive HOG fails:**
1. **Border-model foreground ROI extraction:** Computes perimeter color mean and MAD on a smoothed 80px-long-side buffer, estimates `borderCoherence = clamp(1 - (max(tbDrift, lrDrift)*1.8 + borderDev*2.0))`, localizes the foreground saliency bounding box, and resamples a centered, scale-normalized `64x64` square ROI (eliminating off-center shift and scale mismatch).
2. **Multi-channel max-across-RGB Sobel gradients:** Picks the strongest RGB channel gradient at each pixel so colored frames with similar luminance to their background still produce crisp contours.
3. **Unsigned `[0, pi)` orientation angles + adaptive noise floor + global L2 norm:** Ignores color polarity (dark-on-light vs. light-on-dark), discards low-magnitude background ripple, and globally L2-normalizes the 4×4×8 histogram so empty cells never get amplified.
4. **Foreground-confidence gating (`HybridSimilarityScorer`):** Only blends shape similarity when BOTH photos have a coherent localized foreground (`min(srcFg, candFg) > 0.50`, ramping cleanly over `[0.50, 0.75]`) AND CLIP places them in the same semantic neighborhood (`clipScore > 0.55`, ramping over `[0.55, 0.67]`, `maxShapeWeight = 0.65`). Full-bleed scenes (`mean fg = 0.103`) and UI screenshots (`mean fg = 0.000`) automatically skip shape reranking — achieving **bit-identical `0.9903` `scene_auc`** and skipping stage-2 SQLite lookups entirely when the query photo is a scene or screenshot.

### Class 4 — Alternative On-Device Models & Learned Metric Adapters

| Candidate | Model / Cost | Val glAUC | Test glAUC | Test glMgn | Test glMAP | Test Win% | Test ScAUC | Verdict |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| Val-trained 512→64 contrastive linear adapter | +128 B/photo, ~0.02 ms | 1.0000 | 0.5592 | +0.0426 | 0.3618 | 37.5% | 0.9831 | **Rejected** — severe overfitting (`1.0000` val → `0.5592` held-out test, worse than baseline!) |
| DINOv2-small INT8 sidecar (architectural analysis) | ~22 MB APK, +80–150 ms/img, Apache-2.0 | N/A | N/A | N/A | N/A | N/A | N/A | **Rejected** — violates no-speed-regression gate (2× indexing cost) and adds ~22 MB APK footprint |
| MobileCLIP-S2 / SigLIP replacement (architectural analysis) | ~35–90 MB APK, 2–3× slower inference | N/A | N/A | N/A | N/A | N/A | N/A | **Rejected** — violates speed & APK budgets and requires re-validating text-to-image CJK/EN prompts |

---

## 4. Final Architecture Summary (`v1.42.0` / `versionCode 220`)

1. **Single-decode dual extraction (`OnnxEmbeddingEngine.embedImageWithShape`):** Decodes each photo once (EXIF-upright, alpha-over-white), produces both the 512d MobileCLIP-S0 embedding (`mobileclip-s0-136-v8`) and the 128d `canonical-hog-v1` shape vector + `foregroundConfidence` (`~0.28 ms` JVM overhead on an 80px downsampled buffer).
2. **Separate Room v13 sidecar table (`photo_shape_features`, `MIGRATION_12_13`):** Stores `photoId` (CASCADE FK to `photos`), 256-byte float16 vector, `dim`, `featureVersion`, `foregroundConfidence`, and source file version (`sourceModifiedMs`, `sourceSizeBytes`). Unmodified `photo_embeddings` preserves `semanticPhotoIds()` 100%.
3. **Zero-allocation two-stage search (`GalleryRepository.similarPhotos` + `VectorMath`):**
   - Stage 1: SQL keyset-paginated scan (`pageActiveByModelAfter`) excluding backups/videos in SQL, using reusable `FloatArray` scratch buffers (`VectorMath.decodeNormalizedInto`, eliminating ~112 MB per-query allocation churn on 28k libraries) and bounded min-heap `TopKCollector(rerankPoolSize(limit))` (`64..2048` for finite limits; full streaming rerank for `ResultLimit.ALL`).
   - Stage 2: Fetches `photo_shape_features` **only** for the top-K stage-1 candidates (and skips the SQL query entirely if `sourceFg <= 0.50f`), reranks via `HybridSimilarityScorer`, and applies the existing `minScore` / `relativeMin` / `ResultLimit` rules.
4. **Thread safety & consistency:** `ClipTokenizer` cache switched to `ConcurrentHashMap`; `OnnxEmbeddingEngine` binds each run to its session immutable version and waits for `activeRuns == 0` before closing/swapping sessions; `EmbeddingIndexWorker.cancelAndAwait()` drains running workers before model swap/reset and `SettingsViewModel` closes the engine on `Dispatchers.IO`; `EmbeddingPipeline` guards writes against mid-run model swaps; `ClipModelStore` validates batch=1 and 77-token text input shape; `EmbeddingFingerprint` advances `RECIPE_VERSION = 2` and tracks actual `dim` + `shapeFeatureVersion` + legacy rows; `SimilarResultsScreen` uses `SimilarityBands.displayPercent` (floor) to eliminate `80%`-in-`70–80%` mismatches.
5. **Licensing & dependencies:** Zero new external libraries, zero new ONNX models, zero `INTERNET` permission. All new code is original pure Kotlin within `com.pocketgallery`.
