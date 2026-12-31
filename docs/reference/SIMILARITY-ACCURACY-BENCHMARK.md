# Visual Similarity Accuracy & Performance Benchmark (`F104`, `1.42.0`)

**Date:** 2026-12-30  
**Baseline:** `v1.41.1` (`versionCode 219`, commit `31594fa`, `mobileclip-s0-136-v7`)  
**Candidate / Shipped:** `v1.42.0` (`versionCode 220`, `mobileclip-s0-136-v8` + `canonical-hog-v1` fg-gated hybrid)  
**Benchmark Harness:** `scripts/benchmark-similarity.py` (`pg-sim-bench-v1`, corpus SHA-256 prefix `664751c58f8091e1`)

> **Hardware / Device Gate Status:** **`device speed gate not run`** — no physical reference ARM64 Android 13 device (or release signing keystore) was connected in this environment. Accuracy numbers below were measured against the real shipped `vision_model.onnx` on host ARM64 CPU; query/extraction timings were measured on host ARM64 JVM/Python proxies; Live Android Room v12→v13 upgrade verification: **PASSED on ARM64 emulator** (`v1.41.1 / vc 219` → `v1.42.0 / vc 220`, `PRAGMA user_version: 12 → 13`, zero logcat crashes, Room `TableInfo` validated, `PRAGMA table_info`/`index_list`/`foreign_key_list` + `ON DELETE CASCADE` verified on the migrated SQLite DB). All accuracy and latency metrics below are **synthetic host / JVM proxy benchmarks; physical ARM64 Android 13 device speed and real personal-library validation remain pending**. Real-device 28k index/query/memory validation is tracked in `docs/TODO.md` under `1.42.0 — F104`.

---

## 1. Benchmark Corpus & Leakage Prevention

The evaluation corpus is generated deterministically in code with **zero private user photos**:

- **Validation split (`val`, seed 101):** 45 images, 278 labelled pairs
  - 4 eyewear shapes (`round`, `rectangular`, `cat_eye`, `aviator`) × 4 styles (`matte_black`, `gold_metal`, `cobalt_blue`, `emerald_stripe`) on 3 backgrounds (`studio_white`, `warm_wood`, `linen_grid`) with random scale (`0.76–1.04`), off-center translation, rotation (`±9°`), shadows, lens tint, and JPEG compression (`q=78..94`).
  - 2 non-glasses object shapes (`mug`, `bottle`), 4 synthetic landscape scenes (2 framing/exposure variants each), **3 near-duplicate rapid camera burst groups (3 shots each with crop/exposure/JPEG jitter)**, and 2 UI app screenshot themes (3 distinct content screens each).
- **Held-out Test split (`test`, seed 202):** 77 images, 893 labelled pairs
  - **8 eyewear shapes** (4 seen + **4 completely unseen**: `hexagonal`, `browline`, `oval`, `oversized_square`) × **4 unseen textures/colors** (`tortoiseshell`, `silver_wire`, `crimson_acetate`, `amber_crystal`) × **4 unseen backgrounds** (`marble`, `dark_slate`, `fabric_stripes`, `warm_linen`).
  - 4 non-glasses objects (including 2 unseen: `watch`, `triangle_stand`), 6 unseen landscape scenes (2 variants each), **4 unseen near-duplicate rapid camera burst groups (3 shots each)**, and 3 UI screenshot themes (including unseen `feed_dark`).

All hyperparameters (`MAX_SHAPE_WEIGHT = 0.65`, `CLIP_GATE = 0.55`, `CLIP_RAMP = 0.12`, `FOREGROUND_FLOOR = 0.50`, `FOREGROUND_RAMP = 0.25`) were chosen on `val` and verified once on held-out `test`.

---

## 2. Reproduction Commands

```sh
# 1. Full candidate-class benchmark against bundled MobileCLIP-S0 ONNX
python3 scripts/benchmark-similarity.py \
    --model app/src/main/assets/models/vision_model.onnx \
    --json-out /tmp/pr1-benchmark.json

# 2. Cross-language Kotlin <-> Python numerical parity, Room v12->v13 DDL,
#    and 28,000-photo JVM query speed/memory regression suite
./gradlew testDebugUnitTest \
    --tests "com.pocketgallery.ShapeDescriptor*" \
    --tests "com.pocketgallery.HybridSimilarity*" \
    --tests "com.pocketgallery.SimilarityBenchmark*"

# 3. Full Android build, unit test, and lint gate
./gradlew testDebugUnitTest assembleDebug lintDebug

# 4. On-device real-library calibration & hybrid pair check (requires pulled DB)
./scripts/calibrate-similar.py /tmp/pocketgallery.db --model-version mobileclip-s0-136-v8
```

---

## 3. Accuracy Results (Before vs. After)

### 3.1 Summary Metrics — Validation & Held-Out Test

| Metric | Split | Baseline (`v1.41.1`) | Shipped (`v1.42.0`) | Delta |
| --- | --- | ---: | ---: | ---: |
| **Glasses hard-pair ROC-AUC** (`same_frame_diff_tex` vs `diff_frame_same_tex`) | Val | 0.5660 | **0.9184** | **+0.3524** |
| **Glasses hard-pair ROC-AUC** | **Test** | 0.5785 | **0.7081** | **+0.1296** |
| **Glasses hard-pair score margin** (`pos_mean − hard_neg_mean`) | Val | +0.0244 | **+0.1107** | **4.54×** |
| **Glasses hard-pair score margin** | **Test** | +0.0278 | **+0.0643** | **2.31×** |
| **Glasses same-frame diff-texture mean** (`>= 0.78` target) | **Test** | 0.7890 | **0.8110** | **+0.0220** |
| **Glasses diff-frame same-texture mean** (`< 0.78` target) | **Test** | 0.7612 | **0.7466** | **-0.0146** |
| **Glasses Precision@3 / Recall@3** | **Test** | 0.2292 | **0.4479** | **+95.4% rel** |
| **Glasses retrieval mAP** | Val | 0.6133 | **0.9487** | **+0.3354** |
| **Glasses retrieval mAP** | **Test** | 0.3791 | **0.5698** | **+50.3% rel** |
| **Glasses query hard-pair win rate** (best same-frame > best same-tex distractor) | Val | 68.8% | **100.0%** | **+31.2 pp** |
| **Glasses query hard-pair win rate** | **Test** | 28.1% | **65.6%** | **2.33× (+37.5 pp)** |
| **Non-glasses object hard-pair ROC-AUC** | **Test** | 0.9398 | **0.9815** | **+0.0417** |
| **Non-glasses object hard-pair margin** | **Test** | +0.1838 | **+0.2220** | **+0.0382** |
| **Scene / burst vs. screenshot ROC-AUC** (regression guard) | Val | 0.9833 | **0.9833** | **0.0000** |
| **Scene / burst vs. screenshot ROC-AUC** (regression guard) | **Test** | 0.9903 | **0.9903** | **0.0000** |
| **Near-duplicate burst ROC-AUC** (regression guard) | Val | 0.9057 | **0.9158** | **+0.0101** |
| **Near-duplicate burst ROC-AUC** (regression guard) | **Test** | 0.9709 | **0.9709** | **0.0000** |
| **Overall retrieval mAP** (all queries) | **Test** | 0.6792 | **0.7816** | **+0.1024 (+15.1% rel)** |
| **Overall pairwise ROC-AUC** | **Test** | 0.7182 | **0.7633** | **+0.0451** |

### 3.2 Held-Out Test Per-Group Mean Similarity Breakdown

| Pair Group | Baseline (`v1.41.1`) | Shipped (`v1.42.0`) | Effect |
| --- | ---: | ---: | --- |
| `glasses_same_frame_diff_tex` (positive) | 0.7890 | **0.8110** | Moves cleanly above 78% default floor |
| `glasses_diff_frame_same_tex` (hard negative) | 0.7612 | **0.7466** | Pushed further below 78% default floor |
| `glasses_diff_frame_diff_tex` (easy negative) | 0.7013 | 0.7029 | Stable |
| `object_same_shape_diff_tex` (positive) | 0.7092 | **0.7361** | Improved |
| `object_diff_shape_same_tex` (hard negative) | 0.5253 | **0.5142** | Lowered |
| `burst_near_duplicate` (positive) | 0.9799 | **0.9799** | Bit-identical (zero regression on synthetic bursts) |
| `burst_unrelated` (negative) | 0.8886 | **0.8886** | Bit-identical |
| `scene_same_or_burst` (positive) | 0.9876 | **0.9876** | Bit-identical (zero regression on synthetic scenes) |
| `scene_unrelated` (negative) | 0.9036 | **0.9036** | Bit-identical (zero regression) |
| `screenshot_same_app_diff_content` (negative) | 0.9682 | **0.9682** | Bit-identical (zero regression) |
| `screenshot_diff_app` (negative) | 0.8607 | **0.8607** | Bit-identical (zero regression) |
| `cross_category_unrelated` (negative) | 0.3902 | 0.3892 | Stable |

### 3.3 Foreground-Confidence Gate Diagnostics (`canonical-hog-v1`)

| Category | Samples | Min | Mean | Max | Gate Behavior (`floor=0.50`, `ramp=0.25`) |
| --- | ---: | ---: | ---: | ---: | --- |
| `glasses` | 48 | 0.5884 | 0.8287 | 0.9740 | Active on 100% of samples |
| `object` | 18 | 0.5566 | 0.7717 | 0.9333 | Active on 100% of samples |
| `burst` | 21 | 0.0000 | 0.1320 | 0.7396 | Mostly inactive; zero held-out burst regression (`0.9709`) |
| `scene` | 20 | 0.0000 | 0.1027 | 0.5093 | Inactive (~0 weight); zero synthetic scene regression |
| `screenshot` | 15 | 0.0000 | 0.0000 | 0.0000 | Inactive (0.0000); skips stage-2 SQL fetch |

### 3.4 Cross-Language Kotlin ↔ Python Parity

`ShapeDescriptorParityTest` runs Kotlin `ShapeDescriptor.extractFromArgb` and `HybridSimilarityScorer.score` against 6 exported corpus samples (`app/src/test/resources/shape_parity_fixture.json.gz`, covering round/rectangular glasses, mug, scene, and screenshot):
- `foregroundConfidence` matches Python within `<= 2e-3` on all 6 samples.
- Float16-roundtripped 128d shape vector cosine similarity between Kotlin and Python is `>= 0.999` on all 6 samples.

---

## 4. Speed, Memory, Storage & APK Footprint

Environment for host proxy runs: `Darwin arm64`, OpenJDK 21.0.8 (JVM tests), Python 3.12.13 + ONNX Runtime 1.32.0 (Python benchmark).

| Measurement | Baseline (`v1.41.1`) | Shipped (`v1.42.0`) | Delta |
| --- | ---: | ---: | --- |
| **Per-photo CLIP inference** (host ARM64 Python ORT 1-thread) | 94.35 ms | 94.35 ms | 0.00 ms (same ONNX model) |
| **Per-photo `ShapeDescriptor` extraction** (Kotlin JVM, 80×60 work buffer, 100-run avg) | N/A | **0.282 ms** | **+0.282 ms (~0.26% of CLIP)** |
| **28,000-photo query latency — JVM benchmark** (`SimilarityBenchmarkRegressionTest`, `k=200`, `pool=800`) | p50 **190.69 ms** / p95 **205.40 ms** | p50 **175.08 ms** / p95 **209.26 ms** | **-8.2% faster p50** (zero-alloc decode offsets stage-2 rerank) |
| **28,000-photo query per-row heap churn** | ~112 MB (`2 × FloatArray(512)`/row) | **0 B/row** (reusable scratch buffer) | **-112 MB GC churn/query** |
| **28,000-photo query proxy — Python NumPy** (`clip` vs `clip + top-256 shape`) | p50 5.897 ms / p95 13.019 ms | p50 6.235 ms / p95 11.751 ms | +0.338 ms p50 |
| **Database storage per photo** | 1,024 B (`photo_embeddings`) | 1,280 B (`+256 B` in `photo_shape_features`) | +256 B/photo (~7.2 MB at 28k photos) |
| **Debug APK size** (`app-arm64-v8a-debug.apk`) | 158,490,406 bytes | 159,957,910 bytes | debug dex delta only; zero added models or native libs (zero extra models/libs) |
| **Text-to-image semantic search (`semanticPhotoIds`)** | 512d MobileCLIP | 512d MobileCLIP (unchanged vector space + zero-alloc scan) | Preserved; lower query GC |

---

## 5. Limitations & Honest Caveats

1. **Physical device gate pending (`device speed gate not run`):** Real ARM64 Android 13 thermal throttling, flash I/O for SQLite `photo_shape_features` reads, and full-library backfill duration (~28k photos) must still be verified on-device (checklist added to `docs/TODO.md`).
2. **Cluttered backgrounds:** When an object sits against a highly non-uniform background (e.g., busy street or multi-object shelf where perimeter edges vary widely), `borderCoherence` drops below `0.50` and `HybridSimilarityScorer` intentionally falls back to pure MobileCLIP-S0 rather than risking false contour matches.
3. **Large out-of-plane 3D rotation:** `canonical-hog-v1` is resilient to scale, translation, and color/texture changes; in-plane rotation up to ±90° is now handled at query time by `RotationTolerantMatcher` (F115, `1.53.0`), which sweeps rotated query descriptors over the stored sidecars without an index rebuild. Strong 3D perspective shifts (e.g., front-on vs. 60° side profile of the same eyewear) are still not geometric rotations and rely primarily on CLIP's semantic similarity.
4. **Synthetic benchmark scope:** `pg-sim-bench-v1` provides a deterministic, privacy-free regression harness across 122 images and 1,171 pairs; threshold tuning on real personal photo libraries should additionally run `scripts/calibrate-similar.py --pairs ...` against a pulled device database.
