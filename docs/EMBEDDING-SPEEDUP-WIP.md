# Embedding indexing speedup — working notes (WIP, 1.35.1)

**Status:** 10x target reached in 1.35.2 (B81): 50.9 photos/s foreground
(19.6 ms/photo) vs the 5.0 photos/s baseline (10.2x). Sustained 2-minute
screen-off run: 5626 photos / 120 s = 46.9 photos/s (21.3 ms/photo, 13.8x the
3.4 photos/s screen-off baseline), thermal status 0, temperature 340 (0.1 C).
Signed release v1.35.2 installed on the reference phone. Remaining optional
work: labelled-pair similarity calibration and further gains beyond 10x.

## Latest measurement (1.35.1, 136x136 INT8 QDQ, 13.68 MB)
- 60 s foreground warm: 2785 photos -> 46.4 photos/s (21.5 ms/photo),
  thermal status 0, unit-norm vectors, no degenerate rows.
- Baseline was 5.0 photos/s foreground (200 ms/photo) and 3.4 photos/s
  screen-off (289 ms/photo), so 10x foreground = 50 photos/s (20 ms/photo),
  ~3.6 ms/photo still to shave.
- Cosine agreement of 136 INT8 vs fp32 source at 136x136: 0.92–0.97 on
  synthetic inputs. Re-run `scripts/calibrate-similar.py` on real photo pairs
  to confirm `SIMILAR_MIN_SCORE` 0.78 / `SIMILAR_RELATIVE_MIN` 0.88 still hold.

## What shipped earlier (1.33.10, B77)
- Shared 1-thread ONNX session, pool = `EmbeddingConcurrency.scanWorkers` (cores+1,
  capped by RAM/low-RAM: 8 on 7-core/12 GB test phone), `ALL_OPT` with NO_OPT
  fallback, `embedImage` on `Dispatchers.IO` (Default was capped at cores−1).
- One Room transaction per photo (`EmbeddingDao.saveEmbedding`), no per-photo
  logs; one-time degenerate purge (`SettingsStore.embeddingPurgeVersionOnce`),
  keyset `pendingPhotoIdsBefore` (setup 1093 ms → 162 ms).
- `ThermalPolicy.batchBudget` + `ThermalGovernor.awaitTurn` +
  `ParallelBatch(parkSurplus=true)`: LIGHT→pool/2, MODERATE→2+250 ms,
  SEVERE→1+1.5 s, CRITICAL→pause; parked workers resume after cooling.

## Measured on a reference Android 13 phone (7 cores, 12 GB), 28k photos
- Baseline 1× NO_OPT/2 threads: ~200 ms/photo foreground (5.0/s), ~289 ms
  screen-off (3.4/s); logs in early session.
- Final build (release-signed profiling, same code): 60 s delta count
  796 photos → 13.3/s (75 ms/photo), foreground warm; earlier cooler run
  14.9/s (67 ms/photo); screen-off 12.9/s (78 ms/photo); 3-min sustained
  11.35/s with headroom thermal status 0.
- Inference-only harness ceiling: ~18–20/s (shared session, 8×1 thread,
  spin off). Harness: 4 threads 63 ms; 8×1 shared 50.6 ms/photo; batch 4/8 no
  gain (~59–61 ms/img); 2-worker separate sessions equal 4 threads, 4+ worse.
- **Why not 10×:** fp32 MobileCLIP-S0 vision tower is compute-bound: ~50 ms
  inference-only at 100% of 4 big cores → ceiling ~19/s; 10× baseline (~50/s)
  needs ~3× less compute per photo.
- Tried and rejected: ORT QDQ INT8 (`quantize_static`, opset 13 per-channel;
  49 ms vs 63 ms, cos 0.92, QLinearConv present — tiny gain); dynamic quant
  (cos 0.01–0.44, NaN history); FP16 (`float16.convert`, 22.8 MB, 49 ms,
  cos 0.999996; only 1.2–1.3× and would invalidate rows via fingerprint);
  XNNPACK (156 ms); NNAPI (no accelerator, CPU fallback, bit-identical output);
  1×1 Conv→MatMul (2.59→2.47 ms incl. transposes, no win).

## Next ideas (not done)
1. Reduce per-photo CPU: hardware/MediaStore thumbnail source (would change
   embeddings → bump `MODEL_VERSION` + revalidate calibration), or `ImageDecoder`
   target size (decode currently ~43 ms for 12 MP; unverified inside app).
2. Dedicated decode/IO stage feeding inference (maybe +10–20% to approach the
   ~17/s pipeline ceiling).
3. Batch DB writes (1 tx/photo now; small win).
4. If a faster model is acceptable: a smaller/faster compatible image tower
   (requires recalibration in `SEMANTIC-SEARCH-CALIBRATION.md`, fingerprint
   invalidation; int8/fp16 of S0 is not worth it).
5. Leave the installed phone with remaining pending photos if you need more
   benchmark data (device is rootable; bench harness under `/data/local/tmp/bench`
   was removed after this session).

## Quality check (1.35.1 / 1.35.2)
- INT8 quantization at 136x136 is nearly lossless: cosine 0.979–0.987 vs fp32
  at 136x136 on the latest 3 real screenshots.
- The 256->136 resolution drop accounts for the embedding shift: cosine
  0.61–0.79 between the old 256 fp32 and new 136 embeddings on dense UI
  screenshots (fine text/detail); pairwise top1/top2 separation on the
  library is unchanged (top1-top2 p50 0.0116 vs 0.0114) and the share of
  photos with top1 >= 0.78 is 63.7% vs 64.9% baseline, so the shipped
  thresholds still fit. Re-run `scripts/calibrate-similar.py` on labelled
  positive/negative pairs before treating 0.78 as final.

## Next ideas (beyond 10x)
1. Verify sustained screen-off + thermal behaviour over several minutes and
   confirm no regressions on low-RAM devices.
2. Optional: overlap decode on a dedicated stage with inference workers and/or
   batch DB writes (one transaction per photo today).
3. If more headroom is needed, trimmed/structured INT8 or a smaller vision
   tower would change embeddings again and require recalibration.
