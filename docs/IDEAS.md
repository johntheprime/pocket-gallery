# Ideas from other mobile phones' galleries

Reviewed 2026-11-18 against the system galleries on other mobile phones.
PocketGallery is fully offline (no INTERNET), so cloud-only features are
listed as “not applicable” unless an offline variant exists.

## What other galleries do well

| Area | Other system galleries | PocketGallery today |
| --- | --- | --- |
| Grid scrubbing | Year/month scrubber with a date bubble | Fast-scroll thumb with month hint |
| Viewer gestures | Swipe down to close, pinch/double-tap zoom | Pull-down close (new), pinch/double-tap |
| Organising | Favourites, hidden album, trash | Custom albums + archive synced to a system album (no delete) |
| Search | OCR/text, objects, places, people | OCR text, filenames, album names |
| Cleanup | “Free up space”, duplicates, blurry shots | Batch compress (size target) |
| Editing | Crop/rotate/filter, collage | None |
| Playback | Video player with gestures, live photos | Video thumbnails, system playback |
| Sharing | Batch share + optional cloud links | Batch share + SAF export (offline) |
| Transitions | Zoom-from-thumb | Instant page |

## Recommended next steps (offline, high value first)

1. **Favourites + hidden album** — a DB flag like `archived` already proves the
   pattern; add a heart toggle and a "Hidden" filter. Zero storage cost.
2. **Recently deleted with restore** — delete was deliberately removed (it
   risked permanent loss). If reintroduced, it must use OS trash with a restore
   path and explicit confirmation.
3. **Auto albums** — Screenshots, Camera, Downloads, “Large photos”,
   “Not backed up”. The style heuristic (`SCREENSHOTISH`) is already there.
4. **Duplicate / near-duplicate finder** — hash (size + dimensions + optional
   perceptual hash) offline; group by capture time and resolution. Pairs well
   with the compress feature.
5. **Blur / low-quality suggestions** — variance-of-Laplacian on a small
   decode; flags blurry shots for deletion review.
6. **Search by date and album filter chips** — FTS already indexes text;
   add `before:/after:` parsing and per-album filtering.
7. **Viewer transitions** — shared-element zoom from grid cell to viewer
   (Compose `SharedTransitionLayout`), matching the system-gallery feel.
8. **Batch share / export** — implemented in 0.9.0: `ACTION_SEND_MULTIPLE`
   from the selection bar plus a SAF export folder; no network permission
   needed.
9. **Slideshow** — full-screen timed paging with a keep-screen-on flag.
10. **Rotate / crop (non-destructive copy)** — write a new MediaStore item and
    keep the original row untouched; reuse the compression backup pipeline.
11. **Video playback controls** — in-app player with play/pause/seek and
    mute; today videos open the system player.
12. **Storage dashboard** — total indexed size, compressed savings, backup
    folder size, explicit discard action (the data already exists).
13. **Per-photo tags/notes** — free-form text searchable through the same FTS
    index; useful for receipts/documents.
14. **Gesture polish** — pager overscroll bounce at the first/last photo,
    double-tap to fill/fit, and a “back to top” affordance.

## Deliberately skipped

- Cloud sync, shared albums, “Memories” video generation, people/places
  recognition that needs models or network: out of scope while the app is
  offline-only and bundled.

---

# Offline semantic photo search — research (2026-11-20)

Goal: natural-language search ("dog on a beach", "receipt from IKEA") over the
local library with **no INTERNET permission** and no cloud calls. The model and
index must be bundled or generated on-device.

## What the referenced projects actually are

| Project | Stack | Reusable on Android? |
| --- | --- | --- |
| `fguzman82/CLIP-Finder2` (clip-finder2) | iOS / Swift + Core ML | No; useful as a UX reference only |
| `tpqwz/Semantix` | Rust + egui desktop | Model/pipeline ideas only |
| `Evystigo/offline-gallery` | Python desktop | No; algorithmic reference only |

None of the three is an Android app, so none can be dropped in directly.

## Android-capable open-source references

- `shubham0204/CLIP-Android` — CLIP image/text encoders with ONNX Runtime and a
  bundled tokenizer; the closest runnable Android baseline.
- `slavabarkov/tidy` — on-device semantic photo search + tagging using
  MobileCLIP and ONNX; good example of indexing and query UI.
- `greyovo/PicQuery` — local semantic + OCR search, Rust core with an Android
  path; relevant for hybrid text/vision search.
- `KrunalWankhade9021/ImageSense`, `kishanrajeev/eyenode`,
  `raslenabb12/Memoria`, `Toby7-7/local-photo-search`,
  `Chandan-CV/sims` — smaller Android/Compose or TFLite experiments covering
  embedding storage, cosine ranking and UI patterns.

## Recommended architecture (Android, offline)

1. **Model**: MobileCLIP2-S0 (or CLIP ViT-B/32 if size is acceptable), exported
   to ONNX/TFLite with an INT8 image encoder. Bundle it in `assets/` (no
   download, satisfies the no-INTERNET rule) and keep the text encoder too.
   A text-only query encoder is small compared with the image tower.
2. **Runtime**: ONNX Runtime Android (or TFLite GPU delegate) with NNAPI/GPU
   fallback. Run image encoding in a WorkManager job constrained to charging,
   like the existing `AutoCompressWorker`.
3. **Storage**: one normalized embedding per photo (512 floats ≈ 2 KB fp32,
   ≈ 512 B fp16) in a new Room table or a binary blob. Brute-force cosine
   similarity over a few thousand photos is a few milliseconds; add an IVF/PQ
   index only if the library grows past ~50k.
4. **Hybrid ranking**: combine semantic similarity with the existing OCR FTS
   score, so text-heavy screenshots still match exact words. Query the top-N
   semantic candidates and union them with FTS hits.
5. **UX**: a "Search by meaning" toggle in the current Search screen; results
   reuse the existing grid/detail/search-hit highlighting. Show indexing
   progress and make it cancellable, mirroring the OCR chip.
6. **Privacy**: everything stays in the app sandbox; no network permission, no
   telemetry.

## Size / performance expectations

- MobileCLIP2-S0 INT8: roughly 50–70 MB; image encode ~15–40 ms per photo on a
  mid-range phone with NNAPI/GPU, much slower on CPU-only.
- Incremental indexing is essential: only encode new `photoId`s, like the
  existing OCR queue.
- Keep the text encoder loaded for interactive queries; encode the image tower
  in a worker.

## Suggested next step

Prototype MobileCLIP2-S0 + ONNX Runtime behind the existing Search screen, with
a feature flag. Measure APK growth and indexing time on the target device
before committing to shipping the model.
