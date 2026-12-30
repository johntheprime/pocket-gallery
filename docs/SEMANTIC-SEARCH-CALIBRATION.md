# Semantic search — calibration & evaluation

**Status:** living procedure. Shipped model is `mobileclip-s0-136-v8` paired with
`canonical-hog-v1` shape reranking (`F104`, `1.42.0`); historical 2,000-photo
device distribution below was measured 2026-12-11 on a reference Android 13
device with `mobileclip-s0-256-v6` (see also
[SIMILARITY-ACCURACY-STUDY.md](SIMILARITY-ACCURACY-STUDY.md) and
[SIMILARITY-ACCURACY-BENCHMARK.md](SIMILARITY-ACCURACY-BENCHMARK.md)).

This document is the companion to [OFFLINE-IMAGE-SEARCH.md](OFFLINE-IMAGE-SEARCH.md)
(the design of record). The other supplements are
[OFFLINE_SIMILAR_PHOTO_IMPLEMENTATION_GUIDE.md](OFFLINE_SIMILAR_PHOTO_IMPLEMENTATION_GUIDE.md)
(model/preprocessing gates) and
[OFFLINE_VISUAL_SEARCH_EXPANSION.md](OFFLINE_VISUAL_SEARCH_EXPANSION.md)
(forward roadmap).

The thresholds and weights in `GalleryRepository` are **data, not taste**: they
must be re-measured when the model, preprocessing, storage codec or the photo
library changes. This file records how to measure them and what the numbers
looked like last time.

---

## 1. What the scores mean

- Image and text vectors are L2-normalized before storage/search, so a score is
  a cosine in `[-1, 1]`; the app clamps nothing, but negative values are not
  useful matches.
- Vectors are stored as float16, so a stored pair can differ from the float32
  cosine by ~1e-3 — irrelevant at the displayed 1% precision.
- "Find similar" runs two stages: stage 1 keyset-streams active gallery
  MobileCLIP embeddings into a bounded heap (`VectorMath.TopKCollector` with
  zero-allocation `VectorMath.decodeNormalizedInto`), and stage 2 fetches the
  `128d` canonical shape sidecar (`photo_shape_features`, `canonical-hog-v1`)
  only for that top-K pool and applies foreground-gated hybrid reranking
  (`HybridSimilarityScorer`). Scenes, screenshots, and unbackfilled rows
  fall back cleanly to pure CLIP cosine.
- Text search returns two sections: photos whose OCR text / filename / album
  matched (FTS, ordered by date like the original search) and photos that only
  the semantic half ranked (ordered by raw text→image cosine). There is no
  blended score any more, so `SEMANTIC_MIN_SCORE` is a plain cosine floor and
  candidates are capped by the user's `resultLimit` setting (default 200).

Current constants (source of truth: `GalleryRepository.Companion`):

| Constant | Value | Meaning |
| --- | --- | --- |
| `SIMILAR_MIN_SCORE` | 0.78 | absolute cosine floor for a similar photo |
| `SIMILAR_RELATIVE_MIN` | 0.88 | keep results within 88% of the best score |
| `SIMILAR_EXPLORE_FLOOR` | 0.50 | lowest score the grouped similar grid collects |
| `SEMANTIC_MIN_SCORE` | 0.16 | text→image cosine floor before fusion |
| `ResultLimit.DEFAULT` | 200 | default cap for grouped similar results and each search section (Advanced: 200 / 500 / 1000 / All) |
| default similar threshold | 78% | `SettingsStore.similarMinScorePercent`, 50–99 |
| `HybridSimilarityScorer.MAX_SHAPE_WEIGHT` | 0.65 | maximum shape weight on localized foreground objects |
| `HybridSimilarityScorer.CLIP_GATE` / `CLIP_RAMP` | 0.55 / 0.12 | CLIP neighborhood gate before engaging shape reranking |
| `HybridSimilarityScorer.FOREGROUND_FLOOR` / `FOREGROUND_RAMP` | 0.50 / 0.25 | min pair foreground confidence ramp (skips scenes/screenshots) |
| `HybridSimilarityScorer.rerankPoolSize` | `clamp(4×limit, 64..2048)` | bounded stage-1 candidate pool for stage-2 shape reranking |

---

## 2. Why an absolute floor of 0.78 is not universal

MobileCLIP-S0 is a small model. On this library the nearest neighbour of a
random photo sits around 0.83, and near-duplicate screenshots reach 0.99, but
roughly a third of photos have no neighbour above 0.78 at all. Photo libraries
differ; treat the numbers below as a baseline, not as truth.

Measured with `scripts/calibrate-similar.py` (2,000 random photos, seed 0):

| Percentile | top-1 cosine | top-2 cosine | top-1 − top-2 |
| --- | --- | --- | --- |
| p1 | 0.4642 | 0.4425 | 0.0002 |
| p5 | 0.5761 | 0.5443 | 0.0007 |
| p25 | 0.7386 | 0.7143 | 0.0041 |
| p50 | 0.8327 | 0.8079 | 0.0114 |
| p75 | 0.9172 | 0.8984 | 0.0281 |
| p95 | 0.9778 | 0.9695 | 0.0787 |
| p99 | 0.9901 | 0.9865 | 0.1712 |

Threshold sweep on the same sample (`--min-score`):

| Absolute floor | photos whose best match clears it | photos that show no result |
| --- | --- | --- |
| 0.75 | 72.5% | 27.6% |
| **0.78 (shipped)** | **64.9%** | **35.1%** |
| 0.80 | 59.6% | 40.4% |
| 0.82 | 53.8% | 46.2% |
| 0.85 | 45.1% | 54.9% |

Interpretation:

- 0.78 is a deliberate precision-first default: a third of photos legitimately
  have nothing similar in the library, and an empty result is better than five
  unrelated photos. The viewer's in-result slider and the Settings default let
  the user go lower (down to 50%) when they want recall.
- The relative cut (`0.88`) matters for near-duplicate clusters: without it a
  burst of 50 near-identical screenshots floods the result list. The grouped
  grid deliberately investigates a further tail (down to 0.50, 200 results by
  default) and folds the bands below the user's threshold instead of hiding
  them, so the user can inspect the tail without changing settings; Advanced
  settings can raise the cap or choose All.

Sanity examples (`--pairs`), all from the 2026-12 library:

| Pair | Cosine | Comment |
| --- | --- | --- |
| two blank bank-app screenshots (2024 vs 2026) | 1.0000 | center crop is pure white for both — identical model input |
| the above vs a Taobao permission page | 0.9988 | also background-dominated |
| two V2EX screenshots, different posts | 0.7139 | same app, different content → below the floor |
| two Twitter screenshots, different posts | 0.1334 | same app, very different content |

The screenshot examples explain two library-specific effects:

- Rows in the index can be **byte-identical** (225 rows form duplicate-vector
  groups on this device). That is not a storage bug: the 256×256 center crop of
  a mostly-white screenshot can contain only background, and the model maps
  identical inputs to identical outputs.
- Centers of text-heavy screenshots carry little of the visible content; this is
  inherent to CLIP center-cropping and is why OCR/FTS stays dominant for
  screenshots (see the expansion doc §3.3 for the region-aware roadmap).

---

## 3. How to re-measure

### 3.1 Pull the database

```sh
adb shell 'su -c "cp /data/data/com.pocketgallery/databases/pocketgallery.db* /data/local/tmp/"'
adb pull /data/local/tmp/pocketgallery.db /tmp/pocketgallery.db
adb pull /data/local/tmp/pocketgallery.db-wal /tmp/pocketgallery.db-wal
```

The `-wal` file matters: recent embeddings may only exist there. Opening the
copy read-only lets SQLite replay it.

### 3.2 Run the script

```sh
# Distribution of nearest-neighbour scores (2,000-photo sample).
./scripts/calibrate-similar.py /tmp/pocketgallery.db

# Different floor, larger sample, reproducible seed.
./scripts/calibrate-similar.py /tmp/pocketgallery.db --sample 4000 --seed 7 --min-score 0.80

# Score labelled pairs directly (no sampling involved).
./scripts/calibrate-similar.py /tmp/pocketgallery.db --pairs 1001474603:1000502908,1001682683:1001682682

# Machine-readable for a diff between builds.
./scripts/calibrate-similar.py /tmp/pocketgallery.db --json > /tmp/calibration.json
```

Options: `--model-version` (default `mobileclip-s0-136-v8`) must match the rows
being scored; `--sample 0` compares the whole library (O(n²), only for small
libraries); `--min-score` / `--relative-min` shift the sweep.

The script decodes float16 little-endian vectors, drops rows with a
non-finite/zero norm, excludes videos and originals backups, and automatically
applies `HybridSimilarityScorer` when `photo_shape_features` (`canonical-hog-v1`)
is present (pass `--clip-only` to compare pure CLIP). For offline model and
reranker evaluation without a device DB, run `scripts/benchmark-similarity.py`.

### 3.3 Choose thresholds

1. Pick ~20–50 labelled positive pairs (bursts, edited versions, same subject)
   and ~20 negative pairs (different subjects, different apps).
2. Run `--pairs`, record the positive/negative cosine distributions.
3. Choose `SIMILAR_MIN_SCORE` where the negative distribution stays below the
   floor (precision first); use the nearest-neighbour percentiles to see how
   many photos that leaves without results.
4. Choose `SIMILAR_RELATIVE_MIN` so a tight cluster shows the cluster, not its
   first 20 members: results within 88–92% of the best score behave similarly on
   this library.
5. Update the table in §1, this document's baseline, and `docs/FIXES.md` (or the
   release notes) with the date, model version and fingerprint.

---

## 4. Text-query evaluation

There is no automatic metric for the ranking (it depends on the user's OCR
coverage and intent), so evaluate by hand with a small fixed query set. Record
which section each hit lands in: an exact hit must never be pushed into the
semantic-only section, and a semantic-only hit should keep its cosine order:

| Query | What must appear | Notes |
| --- | --- | --- |
| `purple patterned fabric` | the fabric photos, ideally top 5 | measured 2026-12-10: all 5 in the top 9 |
| `receipt` | screenshots/OCR hits first | FTS-dominated |
| `dog` | dog photos | semantic-only, no OCR |
| `股票行情截图` | stock screenshots first | translated to `stock market screenshot`; FTS still runs on the original |
| a Chinese concept outside the lexicon, e.g. `龙` | FTS only | no translation → semantic half skipped |
| a filename fragment | the photo | FTS exactness must survive fusion |

For each query record: rank of the first relevant photo, how many of the first
10 are relevant, whether OCR highlights still appear, and the total result
count. Compare across builds; a regression in one row is a concrete bug report.

Diagnostics already in the code:

- `SimilarSearch` — `source`, `cached`, `candidates`, `top=[id to score]`,
  `kept`, `minScore` for every similar-photo search.
- `EmbeddingPipeline` — per-photo failures, purge count, parked-failure count,
  scan summary.
- Settings → "Rebuild semantic index" drops rows and parked failures.

---

## 5. Known limits (do not calibrate around them)

- **CJK text queries go through the visual lexicon.** The bundled tokenizer has
  no CJK vocabulary; unrelated Chinese queries measured cosine 0.90–0.92.
  `SearchQuery.semanticText` now maps Han queries through
  `ChineseVisualLexicon` (Simplified and Traditional aliases, longest match
  first) and embeds the English concepts. Unrecognised Han words and kana/Hangul
  remain FTS-only. This bridges common concepts without re-indexing, but it is
  not a general translator: grow the table when a real query is missing, or
  move to a multilingual image-text encoder (expansion doc §4.2).
- **Screenshots are OCR-first.** Center crops miss most of the UI; keep FTS
  weight meaningful for text-bearing photos.
- **White-background screenshots legitimately score ~0.999 with each other.**
  Do not "fix" that with a guard; the inputs really are near-identical after
  preprocessing.
- **Model changes invalidate the index.** `EmbeddingFingerprint` clears rows
  when asset sizes or recipe/codec versions change, so calibration must be
  redone after such a change.
- **Direction is asymmetric.** Text→image and image→image use different
  encoders; a low image→image score does not imply the photo cannot be found by
  a description, and vice versa.
