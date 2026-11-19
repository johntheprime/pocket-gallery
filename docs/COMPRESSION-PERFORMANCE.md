# Compression performance

Why the **compress** action is far slower than **OCR**, what is inherently
expensive, and what can be optimized.

Status: the encode/downscale ladder is **unchanged**. This change adds
per-phase timing instrumentation plus **lossless metadata handover** (see
below). Manual testing by the user after installing the instrumented build
reported the action as noticeably faster; per-phase logcat numbers were not
captured on the dev host, so the cause of that improvement is not yet
attributed.

## Metadata preservation

Compression must not cost the photo its metadata. `MetadataCopier` copies the
original JPEG's EXIF TIFF block, XMP and ICC profile **byte-for-byte** into the
WebP's `EXIF` / `XMP ` / `ICCP` chunks, so maker notes, lens/exposure data,
GPS altitude/time, subsecond and timezone-offset dates survive. Only the IFD0
orientation tag is patched to NORMAL because the rotation is already baked
into the pixels. Non-JPEG originals fall back to the old tag-by-tag
`ExifInterface` copy.

MediaProvider can still reset `DATE_TAKEN` to the write time on an in-place
overwrite, so `PhotoEntity.originalDateTakenMs` (schema v5) keeps the real
capture date; both `compressedEntity` and `MediaStoreIndexer` use it for
display/month grouping. Attached metadata makes files slightly larger than
the raw WebP target, which is the deliberate trade-off for keeping metadata.

See `docs/FIXES.md` §B18.

## Diagnosis

The two actions have fundamentally different workloads, so part of the gap is
inherent. OCR is read-only; compression is a full in-place file rewrite.

| Phase | OCR | Compress |
| --- | --- | --- |
| Source read | `InputImage.fromFilePath(uri)` — ML Kit streams from the URI | `readBytes(uri)` loads the **whole 10–20 MB original into RAM** (`Compressor.kt:78,359`) |
| Decode | once, inside ML Kit | once **per dimension rung**, from scratch (`Compressor.kt:130-134`) |
| Encode | none | **~5 lossy WebP encodes/photo**: 1 floor + ~4 binary-search (`Compressor.kt:143,146,233`) |
| Disk writes | only small Room text rows | backup write + temp write + full EXIF rewrite + MediaStore overwrite + DB re-query (`Compressor.kt:110-115,298-337`) |
| Inter-photo delay | 0 ms | **150 ms** (`GalleryViewModel.kt:380`) |
| Threading | sequential | sequential on `Dispatchers.Default` |

WebP lossy encoding is the dominant CPU cost and this code does it ~5× per
photo at ~2 MP. For a 100-photo batch the 150 ms pauses alone add ~15 s.

### Ranked bottlenecks

1. **Repeated full-resolution encodes** (`Compressor.kt:143`, `233-252`).
   The floor encode plus a ~4-step quality binary search means ~5 WebP
   encodes of the full bitmap. Encoding, not I/O, is the hot path.
2. **`readBytes` holds the entire original in memory** (`Compressor.kt:78,359-360`)
   for the whole operation, and `backup.writeBytes` writes it straight back
   out. ~10–20 MB allocation per photo plus GC churn.
3. **Re-decode per rung** (`Compressor.kt:130-134`). If `firstDimensionFor`'s
   `0.045 B/px` estimate (`CompressionMath.kt:35,53-61`) is optimistic, several
   rungs are tried, each doing a fresh `decodeByteArray` + floor encode. A
   miscalibrated estimate cascades into many encodes.
4. **Bytes written 3×** (`Compressor.kt:298-321`): temp file →
   `ExifInterface.saveAttributes()` rewrites the whole file → copy to
   MediaStore. `copyExif` also re-parses the original a second time
   (`323-330`).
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

## Instrumentation (implemented)

`data/compress/CompressionProfiler.kt` is wired into every phase of
`Compressor.compress()`: `read`, `bounds`, `exifRead`, `backup`, `decode`,
`scale`, `webpFloor`, `webpSearch`, `writeTemp`, `writeExif`,
`writeMediaStore`, `refresh`. It emits **one logcat line per photo** under the
`CompressPerf` tag:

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

### Build wiring

- `app/build.gradle.kts`: `buildConfigField("boolean",
  "ENABLE_COMPRESS_PROFILING", "false")` in `defaultConfig`.
- A **`profiling`** build type: release-signed (same key as the installed
  release), `isMinifyEnabled = false`, `isShrinkResources = false`, and the
  profiling flag set to `true`. This upgrades **in place** with `adb install
  -r`; installing the debug APK over a release build would need a signing-key
  clash resolved by uninstalling (which wipes the index/OCR/rules).
- Gating: `BuildConfig.DEBUG || BuildConfig.ENABLE_COMPRESS_PROFILING`. Release
  builds keep the flag false, so the inline timing helpers compile away to a
  plain call.
- Version bumped **0.9.0 / 32 → 0.9.1 / 33** to allow the in-place upgrade.

Collect timings on a device:

```sh
./gradlew assembleProfiling
adb install -r app/build/outputs/apk/profiling/app-profiling.apk
adb logcat -c
adb logcat -s 'CompressPerf:*'
# trigger a compress batch in the app
```

The debug build (`./scripts/adb-wireless.sh install-debug`) also logs via
`BuildConfig.DEBUG`; use the `profiling` variant when the installed app is a
release build.

**On-device caveat (MIUI):** for photos without write access the app probes the
descriptor, gets a `RecoverableSecurityException` and opens MediaStore's
write-consent activity. `Compressor.compress()` is not invoked until consent is
granted, so such an attempt produces no `CompressPerf` line.

## Candidate optimizations (not applied)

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
- Verified with `./gradlew testDebugUnitTest assembleDebug` and
  `./gradlew assembleProfiling`; both succeed.
- Only compression timing is instrumented; no OCR measurement was added.
