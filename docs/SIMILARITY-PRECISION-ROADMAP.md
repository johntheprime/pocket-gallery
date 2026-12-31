# Similarity precision roadmap — next level (`R-1`…`R-3`)

**Status:** plan, not yet implemented (2026-12-31).
**Shipped foundation:** `canonical-hog-v1` shape reranking (F104, 1.42.0),
ROI color/texture sidecar (`roi-color-hsv-v1`, F111, 1.49.0), foreground ROI
CLIP second pass (`roi-clip-v1`, F112, 1.50.0).

This doc owns the remaining quality track after F111/F112. The benchmark
record of record stays `docs/reference/SIMILARITY-ACCURACY-BENCHMARK.md`;
its held-out numbers describe the **1.42.0 two-channel pipeline**, not the
1.50.0 four-channel one. Everything below therefore starts from a shared
prerequisite.

---

## R-0 (prerequisite) — Recalibrate the new channels on the benchmark harness

The cascade constants introduced by F111/F112 (`MAX_TEXTURE_WEIGHT = 0.45`,
`MAX_ROI_WEIGHT = 0.60`, cascade order) are heuristic — chosen by reasoning
about the failure mode, **not** fitted on the calibration corpus. They are
deliberately conservative and gated, so regression risk is bounded, but the
next session should convert them into measured numbers before tuning
anything else.

Implementation guide:

1. **Extend the Python harness** (`scripts/benchmark-similarity.py`) with the
   two new channels. Both KDoc specs are written to be portable:
   - Texture (`TextureDescriptor.extractFromRoi`): the KDoc documents the
     exact HSV binning formula (2x2 cells, 8 hue bins weighted `s*v`,
     3 achromatic bins weighted `(1-s)*v`, L2 normalize) over the same
     canonical ROI the Python HOG already samples.
   - ROI CLIP: run the bundled `vision_model.onnx` on the foreground square
     crop (the Python HOG already computes the equivalent box; expose the
     padded square as a normalized rect). Mirror the Kotlin gate
     `foregroundConfidence >= 0.50`.
2. **Blend parity:** port the cascade from `HybridSimilarityScorer.scoreWithBreakdown`
   (shape → texture → ROI, each gated by `rampClip * rampFg`) and extend
   `ShapeDescriptorParityTest` / exported fixtures with texture vectors so
   Kotlin ↔ Python stay numerically locked.
3. **Re-run val/test** and record a new held-out table in
   `docs/reference/` (new doc or a new section in the benchmark record; do
   not rewrite the 1.42.0 table).
4. **Fit the constants** on `val` only (grid search over
   `MAX_SHAPE_WEIGHT ∈ [0.45..0.65]`, `MAX_TEXTURE_WEIGHT ∈ [0.25..0.60]`,
   `MAX_ROI_WEIGHT ∈ [0.35..0.80]`, plus cascade order), verify once on
   `test`, ship as a fix-level change with the regression numbers in
   `docs/FIXES.md`.
5. **Device calibration:** pull a real library DB and run
   `scripts/calibrate-similar.py` to sanity-check the 78% default floor and
   band semantics against the new score distribution (procedures in
   `docs/reference/SEMANTIC-SEARCH-CALIBRATION.md`).

Success criterion: glasses hard-pair test ROC-AUC above the 0.7081 record
with zero regression on scene/burst/screenshot guards; every constant traceable
to a measured sweep.

---

## R-1 (track 3) — Expand and de-synthesize the evaluation corpus

The 1.42.0 val→test gap (0.92 → 0.71 ROC-AUC on glasses hard pairs) says the
synthetic corpus under-covers real-world variation: poses, lighting, motion
blur, real camera sensors, cluttered backgrounds. Any constant fitted on it
risks the same overfit.

Implementation guide:

1. Keep the **zero-private-data rule** (`CONTEXT.md`): no user photos in the
   corpus. Instead of hand-drawn geometry, generate from **public-domain
   datasets** checked into the repo as small derived assets only:
   - Object category: render public 3D models (CC0, e.g. from Poly Haven or
     a curated CC0 set) at multiple yaw/pitch angles — this also fills the
     documented 3D-rotation gap (`canonical-hog-v1` limitation #3).
   - Backgrounds: CC0 photography crops as compositing plates (busy street,
     shelf, fabric, marble) — fills limitation #2 (cluttered backgrounds
     currently fall back to pure CLIP).
   - Keep the existing burst/screenshot/scene generators unchanged (they are
     the zero-regression guards).
2. Ship the corpus generator bump with a new corpus SHA-256 prefix (same
   pattern as `pg-sim-bench-v1`) so benchmark runs are reproducible and
   leakage-visible.
3. Re-run R-0's calibration on the enlarged corpus; report per-category
   deltas. Decide threshold changes only on the held-out split.
4. Add a **real-library proxy metric**: with a pulled device DB,
   `calibrate-similar.py --pairs` on a small hand-labeled set the maintainer
   verifies manually; record counts in the calibration doc (no photos, only
   photo IDs + labels, private info excluded).

Success criterion: val/test gap for glasses hard pairs under ~0.10 before
the next constant fit.

---

## R-2 (track 4) — Learned lightweight reranker

Today's cascade is a hand-written sequence of gated linear blends. A tiny
learned model over the same features can adapt weights per score regime
(low-CLIP candidates need different weighting than near-threshold ones).

Implementation guide:

1. **Feature vector per candidate pair** (all already computed at query
   time): `[clipScore, shapeScore, textureScore, roiClipScore, sourceFg,
   candidateFg, rampClip]` → 7 inputs.
2. **Training data:** the expanded corpus from R-1 (labelled same-object /
   hard-negative pairs). Train offline in Python:
   - Model: logistic regression first (7 weights + bias — trivially
     portable), MLP (7→8→1, tanh) only if LR leaves accuracy on the table.
   - Constraint: monotonicity sanity checks — the learned score must not
     invert the zero-regression guards (burst/screenshot); add these as a
     verification test, not a training loss.
3. **Port the weights** into a pure-Kotlin object (e.g.
   `LearnedSimilarityReranker.kt`): `FloatArray` constants + one dot product;
   no runtime deps, framework-free like the rest of the package. Document
   the training script hash + corpus SHA in the KDoc.
4. **Fingerprint:** bump `TextureDescriptor.INDEX_VERSION`-adjacent scoring
   version only if the *stored* sidecars change (they do not — this is
   query-time only); instead record the reranker version in the embedding
   fingerprint so a weight change rebuilds nothing but is still logged.
5. **Tests:** `LearnedSimilarityRerankerTest` asserts (a) exact parity with a
   fixture of Python-computed scores, (b) the guard invariants from step 2,
   (c) fall-back to the cascade when the reranker is disabled
   (`SettingsStore` toggle, default ON after A/B verification).
6. **Rollout:** ship behind a Settings "High-accuracy matching" toggle
   (default off for one release), collect nothing (offline app), let the
   maintainer A/B manually, then flip the default.

Success criterion: ≥ +0.05 glasses hard-pair ROC-AUC over the recalibrated
cascade on held-out test, zero guard regressions.

---

## R-3 (track 5) — Bigger/better encoder behind a user setting

MobileCLIP-S0 at 136px input is the ceiling for both the global and the ROI
channel. A stronger encoder lifts everything downstream — at real cost.

Costs to respect (all hard constraints from `AGENTS.md`/`CONTEXT.md`):

| Cost | S0 (current) | S1/S2 estimate | SigLIP2-B estimate |
| --- | --- | --- | --- |
| Per-photo inference | ~94 ms host ARM64 | ~2–3× | ~3–5× |
| Vision ONNX asset | ~40 MB | ~60–80 MB | ~90–110 MB |
| RAM per session | low | ~1.5× | ~2× |

Implementation guide:

1. **Model acquisition (offline):** export candidate models to ONNX with
   baked-in preprocessing normalization exactly like the current S0 graph
   (the app must not double-normalize — see `ImagePreprocessor` doc). Verify
   on host with `scripts/benchmark-similarity.py --model ...` before any
   app change.
2. **Bundling policy:** do NOT add the big model to the default APK. Two
   options, in order of preference:
   - Ship as a downloadable-free **"High accuracy" asset pack** via the
     existing `ClipModelStore` custom-bundle import path (Settings →
     Advanced already accepts image.onnx/text.onnx/tokenizer.json zips) —
     zero code change for the import itself.
   - Or split APK variant (`products`/flavor) if store distribution makes
     the import UX too rough.
3. **Per-model recipe isolation:** embeddings must be tagged with the model
   version (already true: `photo_embeddings.modelVersion` + fingerprint).
   Switching models invalidates and rebuilds via `ensureIndexFingerprint` —
   verify the rebuild UX is acceptable at 28k photos before shipping (this
   is the same gate as the pending F104 device checklist).
4. **Thermal/battery gate:** run the 28k backfill on the physical reference
   device with the thermal governor logs; a model that trips sustained
   throttling at 1 worker is disqualified regardless of accuracy.
5. **UI:** Settings → Search gets a "Matching engine" row (Fast / High
   accuracy) with an honest size + rebuild-time warning; strings in all four
   locales; `SettingsScreen`/`ModelRows` pattern already exists for OCR
   engines — mirror it.
6. **Only after R-0/R-1:** recalibrate thresholds for the new encoder; the
   78% floor and band semantics are encoder-specific numbers.

Success criterion: S1-class encoder shows ≥ +0.10 overall mAP over S0 on the
expanded corpus before it earns the toggle.

---

## Order and dependencies

```
R-0 recalibration  →  R-1 corpus  →  R-2 reranker  →  R-3 encoder
        \______________________________________________|
                (R-3 also needs R-1's corpus for its gate)
```

R-0 is small and should be the next similarity session. R-1 unblocks the
rest. R-2 and R-3 are independent of each other but both consume R-1.

## Open items this plan depends on

- Physical-device gates for F104/F111/F112 (`docs/TODO.md`) — accuracy work
  should not start before the on-device rebuild/thermal picture is real.
- `docs/reference/OFFLINE_VISUAL_SEARCH_EXPANSION.md` §6–§8 remains the
  broader visual-search forward roadmap (extended index, region-aware
  scoring); this doc narrows it to precision only.
