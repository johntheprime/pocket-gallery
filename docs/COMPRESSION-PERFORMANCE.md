# Compression performance investigation

Why the **compress** action is far slower than **OCR**, what is inherently
expensive, and what can be optimized. Status: investigation + instrumentation
only — no behaviour changes shipped yet.

## Diagnosis

The two actions have fundamentally different workloads, so part of the gap is
inherent. OCR is read-only; compression is a full in-place file rewrite.

| Phase | OCR | Compress |
| --- | --- | --- |
| Source read | `InputImage.fromFilePath(uri)` — ML Kit streams from the URI | `readBytes(uri)` loads the **whole 10–20 MB original into RAM** (`Compressor.kt:77,339`) |
| Decode | once, inside ML Kit | once **per dimension rung**, from scratch (`Compressor.kt:127-131`) |
| Encode | none | **~5 lossy WebP encodes/photo**: 1 floor + ~4 binary-search (`Compressor.kt:138-140,220-241`) |
| Disk writes | only small Room text rows | backup write + temp write + full EXIF rewrite + MediaStore overwrite + DB re-query (`Compressor.kt:101-105,284-337`) |
| Inter-photo delay | 0 ms | **150 ms** (`GalleryViewModel.kt:380`) |
| Threading | sequential | sequential on `Dispatchers.Default` |

WebP lossy encoding is the dominant CPU cost and this code does it ~5× per
photo at ~2 MP. For a 100-photo batch the 150 ms pauses alone add ~15 s.

### Ranked bottlenecks

1. **Repeated full-resolution encodes** (`Compressor.kt:138-140`, `220-241`).
   The floor encode plus a ~4-step quality binary search means ~5 WebP
   encodes of the full bitmap. Encoding, not I/O, is the hot path.
2. **`readBytes` holds the entire original in memory** (`Compressor.kt:77,339-341`)
   for the whole operation, and `backup.writeBytes` writes it straight back
   out. ~10–20 MB allocation per photo plus GC churn.
3. **Re-decode per rung** (`Compressor.kt:127-131`). If `firstDimensionFor`'s
   `0.045 B/px` estimate (`CompressionMath.kt:35,53-61`) is optimistic, several
   rungs are tried, each doing a fresh `decodeByteArray` + floor encode. A
   miscalibrated estimate cascades into many encodes.
4. **Bytes written 3×** (`Compressor.kt:284-300`): temp file →
   `ExifInterface.saveAttributes()` rewrites the whole file → copy to
   MediaStore. `copyExif` also re-parses the original a second time
   (`315-320`).
5. **150 ms pause per photo** (`GalleryViewModel.kt:380`), absent in OCR. Added
   as a UI-responsiveness band-aid alongside the sequential design.
6. **No parallelism.** Both paths are sequential; compression's per-item cost
   is simply far higher. Limited-concurrency parallel compression could ~2×
   throughput but conflicts with the memory-safety reasons the sequential +
   decode-cap + pause design was introduced for (`docs/FIXES.md` §B6).

Historical context: device measurements recorded `~55 s/photo` when encoding
started at the full 4624 px original (`CompressionMath.kt:49-52`,
`docs/TODO.md:91`). `firstDimensionFor`, the 4096 px decode cap and the binary
search were earlier attempts to bound this cost.

## Instrumentation

`CompressionProfiler` (`data/compress/CompressionProfiler.kt`) records
per-phase timings. It is **debug-build only** (`BuildConfig.DEBUG`); release
builds compile the timing away. One logcat line is emitted per photo under the
`CompressPerf` tag:

```sh
./scripts/adb-wireless.sh install-debug
adb logcat -s CompressPerf
# then trigger a compress batch in the app
```

Example line:

```
D/CompressPerf: IMG_1234.jpg total=1187ms | read=210ms | bounds=12ms | exifRead=8ms | backup=95ms | decode=180msx2 | scale=40msx2 | webpFloor=310msx2 | webpSearch=250msx4 | writeTemp=3ms | writeExif=22ms | writeMediaStore=41ms | refresh=30ms
```

`xN` is the number of times that phase ran within one photo (e.g. `decode=…x2`
means two dimension rungs were tried; `webpSearch=…x4` means four quality
encodes). This distinguishes the competing hypotheses directly:

- high `webpSearch` → the quality binary search dominates → coarsen the grid.
- high `decode` **and** `webpFloor` count > 1 → rung miscalibration →
  recalibrate `firstDimensionFor` / reuse one decoded bitmap across rungs.
- high `read` / `backup` → stream from the URI instead of `readBytes`.
- high `writeExif` → gate the EXIF full-file rewrite on tags actually present.

## Candidate optimizations (not yet applied)

**Low risk**

- Reduce or remove the 150 ms pause.
- Stream original URI → backup file instead of `readBytes` + `writeBytes`.
- Reuse one decoded bitmap across rungs instead of re-decoding from bytes.
- Skip `ExifInterface.saveAttributes()` when no preserved tags exist.
- Coarsen the quality grid (fewer binary-search encodes).

**Higher risk / larger payoff**

- Parallelize across photos with a small concurrency cap (e.g. 2) on
  `Dispatchers.Default`, accepting added OOM and MediaStore-contention risk.
- Use `ImageDecoder` / sampled decode from a descriptor to avoid decoding
  between 4096 and 8192 px at full resolution.

## Notes

- No benchmark harness or elapsed-time instrumentation existed before this;
  all prior performance data was inline comments with device measurements.
- Version bump is intentionally deferred: this change is debug-only
  instrumentation and nothing user-facing has shipped. The eventual fix will
  bump `versionName`/`versionCode` per `AGENTS.md`.
- Verify with `./gradlew testDebugUnitTest assembleDebug` after wiring the
  profiler, then install a debug build and collect `CompressPerf` lines.
