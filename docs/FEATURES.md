## F115 — Rotation-tolerant Find similar (1.53.0 / 236)

**Request.** A photo of the same object rotated in-plane (90° turns or an
arbitrary tilt) ranked far below the upright version: the canonical HOG
sidecar is tied to absolute image axes, so a 90° rotation collapsed its cosine
from `1.00` to `0.33` even though the bundled MobileCLIP-S0 global cosine
stayed at `0.81` (above the `0.78` similar floor).

**Change.**
- New pure-Kotlin `RotationTolerantMatcher` (`canonical-hog-v1` / `roi-color-hsv-v1`
  query-side sweep): rotates the query shape descriptor over 14 in-plane angles
  (`-90°..+90°` in 15° steps plus `180°`), with exact cell/bin permutations for
  quarter turns and bilinear splatting + fractional cyclic orientation-bin shift
  for intermediate angles. Texture uses the same spatial sweep at the
  shape-selected angle so both channels stay spatially aligned.
- `GalleryRepository.rankSimilar` takes the best shape/texture cosine over the
  sweep before the foreground/CLIP-gated hybrid blend. Because `0°` is always in
  the sweep, upright scores are never lower than before; the stage-1 CLIP pool,
  Room schema, stored sidecars, and index fingerprint are unchanged (no rebuild,
  no extra storage, no extra ONNX inference). ROI CLIP is blended only when the
  best alignment is upright, so a rotated match is not penalised by a
  misaligned upright crop embedding. Scene/screenshot/burst guards keep
  bit-identical CLIP-only scoring (`foregroundConfidence <= 0.50`).
- New `RotationTolerantMatcherTest` (exact quarter-turn permutations, unit norm
  across all angles, recovered cosine on 30°–270° rotated synthetic eyewear,
  different-shape negative margins, hybrid score clearing the 0.78 floor,
  degenerate inputs).

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL (6 new tests, `SimilarityBenchmarkRegressionTest` p50=118.54 ms /
p95=137.80 ms on the 28k-photo proxy).

**Commit.** `PENDING`

## F114 — Resizable comparison stack in overlay compare (1.52.0 / 233)

**Request.** The photos should be resizable during the overlay test — pinch
only enlarged the top photo while the original stayed fixed, so zooming into
details could not keep the overlay aligned.

**Change.**
- The whole comparison (original + keyed/translucent top layer) now lives in
  one stack container with its own transform: **two-finger pinch zooms both
  photos together** and **two-finger drag pans the stack**, so pixel
  alignment is preserved at every zoom level (1–6x). Zoom is anchored at the
  gesture centroid so the point under the fingers stays put; pointer deltas
  are compensated by the current zoom because they arrive in pre-scale local
  coordinates.
- Single-finger drag still aligns only the top layer (deltas scaled by the
  stack zoom so alignment follows the finger 1:1 at any zoom); two-finger
  gestures pass through the top layer unconsumed to the stack handler, and
  the stack ignores events the top layer already consumed.
- Double-tap resets both the stack view and the top-layer alignment.
- New pure `ViewerControls.overlayStackTransform` + unit tests (centroid
  anchoring, scaled pan, 1x single-finger pass-through, clamping).

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL.

**Commit.** `32255cf`

## F113 — Background cutout for the overlay compare (1.51.0 / 231)

**Request.** Even with a working alpha blend (B102), a busy photo background
still hides the original underneath; the user asked to "intelligently remove
all the white or black of a photo, leaving the objects or frame for overlay
checking".

**Change.**
- New pure `CompareCutout`: detects the photo's background color from the
  border pixels (works for white, black, or colored rims) and keys out every
  pixel within an RGB-distance tolerance of it, with a soft alpha ramp at the
  band edge; RGB channels are never touched. Covered by `CompareCutoutTest`
  (white/black/colored backgrounds, ramp math, tolerance widening, RGB
  preservation).
- The overlay compare gains a two-mode bottom card: **半透明 / Translucent**
  (the alpha slider) and **去除底色 / Remove background** — the top layer is
  decoded through Coil (hardware disabled, 1024 px cap, video frames
  supported), keyed on an IO thread, debounced 120 ms behind the slider, and
  rendered with `Image` while keying shows a small spinner. In cutout mode
  the slider widens/tightens the keyed band (0.02–0.40, default 0.12) with a
  localized "底色容差 / Background tolerance" label.
- New strings in all four locales.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL.

**Commit.** `432a1ca`

## F112 — Foreground ROI CLIP second pass (1.50.0 / 228)

**Request.** Same as F111: raise Find-similar precision on localized-object
photos. The HOG contour and HSV tone channels still leave CLIP's global view
(whole photo, background included) as the only semantic signal about the
object itself.

**Change.**
- `ShapeDescriptor` now emits the foreground box as normalized
  `roiBounds` whenever a localized object is found (same 1.15x padded
  square the canonical HOG samples, mapped onto the EXIF-upright image).
- `OnnxEmbeddingEngine.embedImageWithShape` runs a SECOND CLIP pass on the
  ROI crop (`roi-clip-v1`) when `foregroundConfidence >= FOREGROUND_FLOOR`
  — same model, same preprocessing, ~1 extra inference only for
  localized-object photos, no extra decode. ROI-embed rejection is
  non-fatal (logged, null).
- `photo_shape_features` gains `roiVector`/`roiDim` columns (Room v14 →
  v15); sidecar row version is now
  `canonical-hog-v1+roi-color-hsv-v1+roi-clip-v1`, so rows rebuild via the
  pending query + index fingerprint.
- `HybridSimilarityScorer` cascades the ROI score last:
  `MAX_ROI_WEIGHT = 0.60` of the mass remaining after shape + texture,
  same gates. Missing candidate ROI vectors fall back cleanly;
  ignore-color mode never touches it.
- Storage +~1,024 bytes/photo for foreground photos only (512 float16
  dims); scene/burst/screenshot photos have no ROI and are untouched.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL (scorer cascade/gate/NaN/bounded-anchor tests, roiBounds
emission test, MIGRATION_14_15 DDL test).

**Commit.** `e979e16`

## F111 — ROI color/texture similarity channel (1.49.0 / 227)

**Request.** Similarity precision still bottoms out on the eyewear hard
pairs: "same frame shape, different texture" vs "different frame shape,
same texture" (held-out ROC-AUC 0.7081 in
`docs/reference/SIMILARITY-ACCURACY-BENCHMARK.md`). The canonical shape
descriptor is color-blind by design and CLIP conflates shape with tone.

**Change.**
- New `TextureDescriptor` (`roi-color-hsv-v1`): 44-d L2-normalized HSV
  histogram over the SAME canonical foreground ROI the HOG uses — 2x2
  spatial cells x (8 hue bins weighted by saturation x value + 3
  achromatic dark/mid/light bins weighted by (1 - saturation) x value).
  Zero extra ONNX inference, +88 bytes/photo, rotation-invariant, Python
  parity spec documented in the KDoc for future recalibration.
- `photo_shape_features` gains `textureVector`/`textureDim` columns
  (Room v13 → v14 migration; row version is now
  `canonical-hog-v1+roi-color-hsv-v1`, so the sidecar rebuilds via the
  pending query + index fingerprint, no destructive clear).
- `HybridSimilarityScorer` cascades a gated texture step after the shape
  blend: `MAX_TEXTURE_WEIGHT = 0.45` of the remaining blend mass, scaled
  by the same CLIP-gate/foreground ramps. Pure-CLIP and shape-only paths
  are bit-identical to 1.48.0 when no texture score is passed.
- `GalleryRepository.rankSimilar` decodes candidate texture vectors from
  the shape sidecar chunks; ignore-color mode deliberately never passes a
  texture score (tone-agnostic contract preserved).

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL (TextureDescriptorTest unit/invariance tests, HybridSimilarityScorer
cascade + gate + NaN tests, MIGRATION_13_14 DDL test).

**Commit.** `1c523b5`

## F110 — Ignore-color (shape-first) similarity mode (1.48.0 / 226)

**Request.** Search results sometimes feel dominated by color; offer
"black & white" similarity that judges matches without tone.

**Change.**
- Design choice: true grayscale CLIP embeddings would require re-embedding
  every photo (full re-index, doubled vector storage). Instead this mode
  promotes the already-indexed canonical shape descriptors — grayscale
  gradient-orientation histograms that are inherently color-agnostic — to
  dominate the ranking, with no re-indexing needed.
- `HybridSimilarityScorer.scoreShapePriority`: 85% shape + 15% CLIP when a
  shape sidecar exists, clean CLIP fallback otherwise; unit tested.
- `GalleryRepository.rankSimilar` accepts `shapePriority` (bypasses the
  foreground gate and uses the shape-priority blend); `similarPhotos` /
  `similarPhotosForRegion` pass it through.
- Persisted setting `similarShapePriority` in `SettingsStore`;
  `DetailViewModel` reads it for every similar/region query and
  `updateShapePriority` re-queries the open result set (grid and pager) right
  away.
- The grouped results screen gains an "Ignore color" toggle card under the
  similarity slider; new strings in all four locales.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL. Physical-device check: pending manual QA after release install.

**Commit.** `e9060dc`

## F109 — Drag-to-overlay pixel comparison in Compare (1.47.0 / 225)

**Request.** In the similarity compare view, allow dragging one photo onto the
other so the top one is semi-transparent but pixel-by-pixel comparison is
possible.

**Change.**
- Long-press + drag on the result pane lifts a translucent ghost of the result
  photo; the original pane highlights (accent border) while the ghost hovers
  over it, and releasing inside it enters overlay mode (a hint chip explains
  the drop target while dragging).
- New `CompareOverlayPane`: the result is layered over the original, sized to
  the original's `ContentScale.Fit` rect (`ViewerControls.overlayFitRect`) so
  both photos map pixel onto pixel; default top-layer alpha 0.55 with a
  transparency slider (10–100%), single-finger drag aligns the top layer and
  pinch zooms it (`ViewerControls.overlayTransform`, 1–6x, always consumed),
  double-tap resets, an ✕ orb exits back to the side-by-side compare.
- Lift gesture aborts when the finger moves before the long-press fires or the
  pane is zoomed in, so pager swipes and pane pan/zoom keep working; ghost and
  drop hit-testing run in root coordinates.
- New strings in all four locales; `ViewerControlsTest` covers the fit rect
  math (letterbox/centering, degenerate inputs) and the overlay transform.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL. Physical-device check: pending manual QA after release install.

**Commit.** `14eca0b`

## F108 — Compare view similarity degree and calmer chrome (1.46.0 / 224)

**Request.** Show the similarity degree when comparing photos in the similar
search result viewer; the left/right chevrons should not always be visible
(they disturb visually); the "Original"/"Similar" text labels above the photos
should become a subtler hint.

**Change.**
- The result pane in inline Compare now carries a small similarity-degree pill
  (`SimilarityBands.displayPercent` of the score kept by
  `DetailViewModel.similarScores`, passed through `DetailScreen` into
  `SimilarCompareContent`); it doubles as the "this is the match" mark.
- The source pane's text label is replaced by a small pinned-source icon mark
  (pin in the viewer accent color); the result pane's text label is gone — the
  score pill replaces it. Accessibility descriptions keep the original/similar
  wording plus a new localized "Similarity N%" string.
- Pager chevrons are transient: they appear while the pager scrolls and fade
  out after `ViewerControls.COMPARE_ORBS_HIDE_DELAY_MS` (1.4 s) idle; swiping
  stays the primary navigation. `ViewerControls.compareOrbsVisible` documents
  the rule and is unit tested.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL. Physical-device check: pending manual QA after release install.

**Commit.** `50fe028`

## F107 — Adjustable rectangle in area similarity search (1.45.0 / 223)

**Request.** After drawing the rectangle, let the user adjust it: move it up/down
and left/right, drag outside the rectangle to draw a new one, and clear and
redraw.

**Change.**
- Extended pure `RegionCrop` geometry with `Handle` (`MOVE`, 4 corners, 4 edges,
  `NONE`), `handleAt` (22 dp grab band; small boxes stay movable so handles do
  not collide), `normalizedDelta`, and `adjust` (translation clamped to the
  image; edge/corner resizing with `MIN_EXTENT` enforcement and float tolerance).
- `RegionSelectContent` now hit-tests the pointer against the existing box on
  down: dragging inside moves the box, dragging a corner/edge handle resizes
  from the gesture-start snapshot, and dragging outside starts a fresh box
  (a tap outside clears it). Eight handle markers are painted on the selection
  while not busy; `latestRegion` keeps pointerInput stable across drag frames.
- Clarified the selection hint and the Clear & redraw button label in all four
  locales; `RegionCropTest` covers hit-testing, moving, clamping, resizing,
  small-box behavior, and letterbox delta math.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL. On-device gesture check: pending manual QA on the connected
emulator after install.

**Commit.** `cf90cb5`

## F106 — Rectangular area similarity search (1.44.0 / 222)

**Request.** Let the user draw a rectangle over part of a photo and search for
visually similar areas across the whole gallery, instead of matching only the
entire photo.

**Change.**
- Added pure `RegionCrop` geometry (`NormRect`, `fit`, `fromDrag`, `pixelBounds`,
  `coverRect`) in normalized EXIF-upright coordinates, shared by the viewer
  gesture layer, the crop embedder, and the results/compare outlines.
- Extended `EmbeddingEngine` / `OnnxEmbeddingEngine` with `embedImageRegion`:
  decodes the EXIF-upright image at 4× the CLIP short side so small selections
  retain detail, crops the exact rectangle, and runs the same MobileCLIP +
  canonical shape recipe as the indexed full-photo vectors. No new model,
  database schema, or crop index needed; `ImageIndexOutput` now reports upright
  dimensions for overlay mapping.
- Extracted the two-stage CLIP + gated shape ranker in `GalleryRepository` into
  `rankSimilar`, shared by `similarPhotos` and new `similarPhotosForRegion`.
- Viewer gains a "Search area" action: drag to frame a region, clear/redraw or
  confirm; the grouped results grid shows the highlighted selection on the
  source card, defaults band folding to 60% for area queries (slider still
  adjustable), and re-queries through the same ranking path when the threshold
  changes. Back-trail, exit chip, and inline Compare remain lossless.
- New strings in all four locales; `RegionCropTest` and `ViewerControlsTest`
  cover geometry, validation, and action visibility.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL. Physical-device visual/gesture check: pending manual QA on the
connected emulator after install.

**Commit.** `8c3948a`

## F105 — Screen orientation option in Settings (1.43.0 / 221)

**Request.** Add landscape/portrait mode options in Settings so the app can
lock its orientation instead of always following device rotation.

**Change.**
- Added `AppOrientation` (SYSTEM default / PORTRAIT / LANDSCAPE) with the
  `ActivityInfo` mapping (SYSTEM → UNSPECIFIED, PORTRAIT → PORTRAIT,
  LANDSCAPE → SENSOR_LANDSCAPE so both landscape directions still rotate) and
  unknown-key fallback.
- Added `OrientationStore`: synchronous SharedPreferences read (mirrors
  `LanguageStore`) so `MainActivity.onCreate` applies the lock before the
  first frame with no reorientation flash, plus a `StateFlow` mirror so the
  running activity applies changes immediately; shared via `Container`.
- Settings → Appearance gains a "Screen orientation" row (after Style) with a
  bottom sheet of the three choices; the selected value shows as the trailing
  label. "Restore defaults" in Advanced resets the lock to SYSTEM.
- New strings in all four locales (values, values-en, values-zh-rCN,
  values-zh-rTW); `AppOrientationTest` covers key round-trip, fallback, and
  the ActivityInfo mapping.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL in 58s; `AppOrientationTest` 4 tests, 0 failures, 0 errors.

**Commit.** `53076df`

## F104 — Fine-grained visual similarity accuracy with canonical shape sidecar (1.42.0 / 220)

**Request.** Visual similarity ("Find similar") ranked photos with different
object shapes but matching color/texture (e.g., tortoiseshell glasses in
different frame styles) above photos with the same frame shape in a different
color/material. Improve offline similarity accuracy with no speed regression,
preserving text-to-image semantic search.

**Root cause.** Single-crop `136x136` MobileCLIP-S0 embeddings emphasize global
color/texture statistics over fine-grained 2D contour geometry. In addition,
image preprocessing lacked EXIF orientation normalization and alpha-over-white
compositing, `GalleryRepository` allocated two `FloatArray(512)` buffers per
row across full-library scans, and `SimilarResultsScreen` rounded percentages
while `SimilarityBands` floored buckets.

**Change.**
- Added pure-Kotlin offline `ShapeDescriptor` (`canonical-hog-v1`): extracts a
  `128d` L2-normalized multi-channel gradient-orientation histogram (4×4×8
  unsigned angles) from a foreground-centered, scale-normalized `64×64` ROI
  plus a `foregroundConfidence` score (`~0.28 ms` JVM per photo, zero added ONNX models or native
  libraries).
- Added foreground-aware gated `HybridSimilarityScorer` (`maxShapeWeight=0.65`,
  `clipGate=0.55`, `clipRamp=0.12`, `foregroundFloor=0.50`,
  `foregroundRamp=0.25`): engages shape reranking only when both photos depict
  a localized foreground object inside the same CLIP semantic neighborhood,
  leaving synthetic landscapes, bursts, and screenshots untouched (`0.0000`
  synthetic scene/burst AUC regression; real-device general-photo validation
  pending).
- Bumped Room schema to v13 (`MIGRATION_12_13`) adding `photo_shape_features`
  (`+256 B/photo`, CASCADE FK) and file-version columns (`sourceModifiedMs`,
  `sourceSizeBytes`) + composite index on `photo_embeddings`. Unmodified
  512d CLIP vectors keep text-to-image `semanticPhotoIds()` intact.
- Upgraded `OnnxEmbeddingEngine` (`mobileclip-s0-136-v8`) with EXIF upright
  orientation, alpha-over-white compositing, single-decode dual CLIP+shape
  extraction, and in-flight `activeRuns` close guard (`SettingsViewModel`
  closes engine on `Dispatchers.IO`). Made `ClipTokenizer` cache thread-safe
  (`ConcurrentHashMap`), updated `EmbeddingFingerprint` (`RECIPE_VERSION=2`,
  actual `dim`, `shapeFeatureVersion`, legacy-row invalidation), and aligned
  `SimilarResultsScreen` badges with `SimilarityBands.displayPercent`.
- Replaced full-list per-row allocation scans in `GalleryRepository` with SQL
  keyset pagination (`pageActiveByModelAfter` excluding backups/videos),
  zero-allocation `VectorMath.decodeNormalizedInto`, bounded `TopKCollector`,
  and stage-2 shape fetches limited strictly to the top-K pool (JVM 28k query
  p50 `190.69 ms` → `175.08 ms`, -8.2%).
- Added reproducible `scripts/benchmark-similarity.py`, updated
  `scripts/calibrate-similar.py`, added `ShapeDescriptorTest`,
  `HybridSimilarityScorerTest`, `ShapeDescriptorParityTest`, and
  `SimilarityBenchmarkRegressionTest`, and documented the study and benchmark
  in `docs/reference/SIMILARITY-ACCURACY-STUDY.md`, `docs/reference/SIMILARITY-ACCURACY-BENCHMARK.md`,
  and `docs/reference/SEMANTIC-SEARCH-CALIBRATION.md`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL; held-out `glasses_hard_auc` `0.5785` → `0.7081`, hard margin
`+0.0278` → `+0.0643` (2.31×), `glasses_mAP` `0.3791` → `0.5698`, query hard
win rate `28.1%` → `65.6%`, `scene_auc` `0.9903` → `0.9903`. Physical ARM64
Android 13 device speed gate not run in this environment (tracked in
`docs/TODO.md`).

**Commit.** `f352e6c`

---

## F103 — Swipe to page similar results in Compare view (1.41.0 / 218)

**Request.** The new inline comparison view only changed the similar photo via
the left/right chevron arrows; support natural swipe to switch to the next
similar photo.

**Root cause of missing swipe.** Each pane attached `detectTransformGestures`
to support pinch zoom. That gesture detector consumes pointer position changes
once touch slop is crossed even for a single-finger horizontal drag at 1x zoom,
so the `HorizontalPager` wrapping the result pane never saw an unconsumed drag.

**Change.** Replaced `detectTransformGestures` in `SimilarCompareContent`'s
image pane with an explicit `awaitEachGesture` pointer loop driven by pure
`ViewerControls.paneTransform`:
- At 1x scale with a single finger, position changes are NOT consumed — the
  result `HorizontalPager` receives horizontal swipes normally and pages to
  previous/next similar results with the original pane pinned.
- Two-finger pinches (>= 2 pointers) always zoom/consume; once zoomed in above
  1x, single-finger drags pan the image and consume instead of changing pages.
- Zooming back to 1x (or double-tapping) resets scale and offset cleanly, and
  scale remains clamped to 1x–6x. The on-screen chevrons still work.
- Added `ViewerControlsTest` cases for 1x single-finger non-consumption,
  two-finger pinch consumption, zoomed pan and scale/offset clamping/reset.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL. Device swipe verification recorded below.

**Commit.** `4f1403b`

---

## F102 — Bottom Link for hyperlink-like search browsing (1.40.0 / 214)

**Request.** Keep the link-to-original capability in the search result viewer
for hyperlink-like searches (it was removed when the F98 shortcut chip was
dropped after F101 repurposed it for comparison). Compress is unnecessary on an
individual search result photo: replace bottom Compress with Link, available
only when comparison is not active. Also remove `Back to gallery` from the
original photo view reached from a similarity result.

**Change.**
- Bottom bar in a search result or similar result detail (and the linked
  neighbors/original view they jump to) now shows **Link** (`链接` / `連結`,
  `viewer_link_label`) in the slot where Compress/Restore used to be; plain
  gallery photo viewing keeps Compress/Restore. Link works for videos too.
- What Link does (`ViewerControls.linkAction`):
  - Opened similar result → **Link to original**: jumps to the source original
    photo (`DetailViewModel.openOriginal()`), pushing the current similar frame
    on the trail so Back returns to the exact similar photo and result list.
  - Text/OCR search hit → **Link neighbor photos** (`enterNeighbors()`): jumps
    from the search hit into full-library neighbors around it, pushing the
    search frame on the trail. From there Find similar (or Link on a similar
    photo) chains further searches like hyperlinks.
  - Linked neighbors/original view → Link is highlighted as active and tapping
    it returns to the previous result list (same as Back).
- Link is disabled while inline **Compare** is active
  (`ViewerControls.linkEnabled`), and the redundant top-bar Link orb is removed
  so each action has one clear home.
- On the original/neighbors photo view reached via Link, the top bar shows only
  Back, position counter, Neighbors chip and overflow — the one-tap
  `Back to gallery` / `Exit search` chip no longer appears there
  (`ViewerControls.showExitAll` is false in `neighborsMode`). It remains on the
  similar-results grid.
- `Route.Viewer` gains `fromSearch` so viewer chrome knows it came from the
  Search tab even when the text query is null; `ViewerControlsTest` covers the
  Link action, enablement and exit-chip rules. Updated `docs/ux-prototype.html`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL. Device install + smoke check recorded below.

**Commit.** `caa8f72`

---

## F101 — Compare original and similar photo together (1.39.0 / 210)

**Request.** In the similar-search result detail view, the original button
should not navigate away; it should show the original and the current result
at the same time, stacked in portrait and side by side in landscape.

**Change.**
- The similar-result detail top-bar chip is now "对比原图" / "Compare" and opens
  a dedicated comparison screen (`OriginalCompareScreen`) instead of jumping
  to the original photo.
- The comparison screen shows the source photo (accent label "原图") and the
  opened similar result ("相似图") with `ContentScale.Fit` panes; it lays them
  out in a `Row` when the available area is wider than tall (landscape) and a
  `Column` otherwise (portrait). System Back and the top-bar back orb return to
  the same similar-result photo; the layout follows the available window size
  (landscape → side by side).
- `ViewerControls.compareSideBySide` decides the orientation; unit test added in
  `ViewerControlsTest`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL.

**Commit.** `93db7bc`

---

## F100 — Better glasses search: plural folding, semantic expansion, eyewear lexicon (1.38.0 / 208)

**Request.** After adding 400+ glasses product photos, searching for glasses
should find and rank them well.

**Change.**
- **FTS plural folding (query side):** `SearchQuery.matchVariants` turns each
  English token into alternatives (`glasses → glasses OR glass`, `photos →
  photos OR photo`, `boxes → boxes OR box`, `stories → stories OR story`);
  `GalleryRepository.search` ORs alternatives inside one condition and still
  ANDs separate conditions. Searching `glasses` now matches the singular
  `glass_photos` album doc for every photo in that folder instead of only
  matching an exact `glasses` OCR line.
- **Semantic synonym expansion:** new `SemanticQueryExpansions` maps
  ambiguous/generic phrases to specific alternatives (`glasses → eyeglasses,
  spectacles`, plus watch/phone/bike/sofa/fridge/tv/laptop pairs);
  `SearchQuery.semanticGroups` keeps one group per condition and
  `VectorMath.topKGrouped` keeps each photo's best cosine within a group (OR),
  requires every group to clear `SEMANTIC_MIN_SCORE` (AND) and ranks by the
  mean of group bests. `GalleryRepository.semanticPhotoIds` embeds the group
  variants and uses `topKGrouped`.
- **Chinese eyewear lexicon:** added 眼镜框/镜框/眼镜架 → eyeglasses,
  太阳镜/太阳眼镜/墨镜 → sunglasses, 近视镜/老花镜/读书镜 → reading glasses,
  隐形眼镜 → contact lens, 护目镜/防风镜 → goggles (simplified + traditional).
- Tests: `SearchQueryTest` (plural variants, singular candidates, semantic
  groups), `ChineseVisualLexiconTest` (eyewear terms), `VectorMathTest`
  (`topKGrouped` best-in-group, AND across groups, empty inputs).

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL.

**Commit.** `8c6d9fd`

---

## F99 — Optional filename overlay in search results with size and color controls (1.37.0 / 206)

**Request.** Show the file name on top of search result photos and on the
individually opened search photo, behind an Advanced setting that defaults to
off with adjustable text size and color.

**Change.**
- New `SearchFileNameDisplay` policy (`enabled = false`, 8–24 sp, opaque ARGB
  with 8 preset swatches) persisted in `SettingsStore` (`search_filename_*`
  keys) and wired through `SettingsViewModel` (including reset-to-defaults).
- Settings → Advanced gains a **Show filenames in search results** switch;
  when on, it reveals a filename text-size slider (1 sp steps) and a color
  swatch row.
- `PhotoCell` takes optional `label`, `labelSizeSp`, `labelColor` and paints
  the filename with an ellipsized scrim pill at the top-left of the thumbnail;
  `SearchResultsGrid` passes the photo's `displayName` for all three result
  sections when enabled.
- The viewer shows the same styled filename badge below the top bar when the
  photo was opened from search results (`highlightQuery != null`) and the
  setting is on. `SearchFileNameDisplayTest` covers defaults, clamping and
  opaque colors; strings added in all four locales.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL.

**Commit.** `e65a51a`

---

## F98 — Similar photos keep the original on top and reachable from any result (1.36.0 / 205)

**Request.** When finding similar photos, show the original (source) photo on
top of the results, and while checking an individual similar photo offer a
quick shortcut to view the original as well.

**Change.**
- `DetailViewModel` now keeps the source `PhotoEntity` (`similarSource`) when
  `findSimilar()` runs, and adds `openOriginal()`: it pushes the current
  similar frame onto the viewer trail, switches the pager to the full gallery
  around the source photo (neighbors mode), or to a single-photo pager if the
  source is missing from the gallery list. Back returns to the exact similar
  grid / similar photo that was open.
- `SimilarResultsScreen` pins an "原图 / Original photo" card above the count
  and confidence bands; tapping it opens the original, and the similar-results
  top bar keeps its one-tap exit action.
- When viewing an individual similar photo, the viewer top bar shows an
  "原图 / Original" chip that jumps to the source photo.
- Pure visibility rule `ViewerControls.showOriginalShortcut` (covered by
  `ViewerControlsTest`); new strings in all four locales.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL.

**Commit.** `8098a40`

---

## F97 — Multi-condition AND search with refine action (1.35.0 / 199)

**Request.** Make multiple search conditions possible, like red, metallic
glasses — implement what's easy, with a separator or further search from
search results.

**Change.**
- Comma/semicolon-separated conditions (ASCII `,` `;` and fullwidth `，` `；`)
  are ANDed; spaces stay inside a condition. `SearchQuery.conditions`,
  `matches` and `semanticTexts` drive all search paths.
- Exact FTS search intersects per-condition photo id sets. Semantic search
  embeds each condition, requires every condition to clear
  `SEMANTIC_MIN_SCORE`, ranks by mean score (`VectorMath.topKAll`) and skips
  the semantic half if any condition cannot be translated/embedded. Object
  search requires every condition to name a detector label, intersects photos
  and averages confidences (`SearchSections.commonIds`, `combineConfidence`).
- Results header shows an **Add condition** button (appends `, ` and focuses
  the search field plus a condition summary line when more than one condition
  is active). Search hint copy updated in all four locales.
- Added/expanded tests in `SearchQueryTest`, `SearchSectionsTest` and
  `VectorMathTest`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL.

**Commit.** `15eae53`

---

## F96 — PaddleOCR is the default OCR engine again (1.34.0 / 198)

**Request.** Make PaddleOCR the default OCR engine.

**Change.**
- Added `OcrEngineChoice.DEFAULT = PADDLE` and `fromPreferences` so automatic
  scans, manual OCR, initial ViewModel states and Restore defaults all resolve
  to bundled PaddleOCR PP-OCRv6 tiny unless the user explicitly picked another
  engine. Existing explicit ML Kit/MIUI choices are preserved; legacy
  `use_system_ocr` still migrates to MIUI when available.
- `OcrEngines.available` lists PaddleOCR first; `resolve` falls back to
  PaddleOCR when no choice is supplied or MIUI is unavailable. Pure overloads
  cover resolution/availability without Android.
- Updated the high-volume automatic OCR reminder text in all four locales
  (PaddleOCR default/most accurate, ML Kit faster) and related comments.
- Added `OcrEngineDefaultsTest` for default resolution, explicit overrides,
  legacy MIUI migration/fallback and chooser ordering.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL (`OcrEngineDefaultsTest` + `LocaleParityTest` green).

**Commit.** `786788b`

---

## F95 — Year selection in month picker and count-sorted folder picker (1.33.0 / 186)

**Request.** In the Compress conditions pickers, add a button to select a whole
year of months and polish the month picker UI. For directories, polish the UI,
remove search, and offer sorting by photo count.

**Change.**
- Month picker: each year header shows the year’s photo count and a **Select
  all YYYY / Clear YYYY** button (`CompressPickerData.toggleYear` /
  `isYearSelected`); tiles and headers restyled, selected count shown in the
  sheet header and on the Done button.
- Folder picker: removed the search field; folders show name, path and a count
  pill with a leading folder tile and trailing selection indicator; added
  **Most photos** / **Name A–Z** sort chips backed by
  `CompressPickerData.sortFolders`.
- Strings updated in all four locales; `CompressPickerDataTest` covers year
  toggling, photo counts and both folder sort orders; prototype picker sheets
  updated; release notes `v1.33.0.md`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug --offline` — BUILD SUCCESSFUL.
(`CompressPickerDataTest` + `LocaleParityTest` green.)

**Commit.** `d6e06a1`

---

## F94 — Floating dock auto-hides on scroll (1.32.0 / 183)

**Request.** The dock should hide when scrolling up (swiping up to browse
further) and reappear when scrolling down (swiping back toward the top).

**Change.**
- Moved the existing pure `ScrollDirection` helper from `ui.gallery` to shared
  `ui/common/ScrollDirection.kt` and added `dockVisibleAfterScroll` plus
  `ReportScrollDirection` composables for `LazyListState` and `LazyGridState`.
- `MainActivity` owns `dockHiddenByScroll`: forward scroll hides the dock,
  backward scroll shows it, and switching tabs or entering a pushed screen
  restores it. Bottom clearance stays constant so scrolling never causes a
  layout jump.
- Wired scroll reporting into Photos, Compress, Search results and search
  history lists; `docs/ux-prototype.html` and release notes `v1.32.0.md`
  updated.

**Verified.** `./gradlew testDebugUnitTest assembleDebug --offline` — BUILD SUCCESSFUL.
(`ScrollDirectionTest` + `LocaleParityTest` green.)

**Commit.** `880f34b`

---

## F93 — Multi-select month and folder pickers in Match conditions (1.31.0 / 179)

**Request.** Choosing months or directories in the Compress page's matching
conditions was hard to operate: both were horizontal chip strips that had to be
scrolled one chip at a time, with no way to see or select many options at once.

**Change.**
- Month and Folder rows in `ConditionsCard` now open dedicated `ModalBottomSheet`
  pickers instead of chip strips:
  - **Month picker**: year-grouped 3-column month grid with per-month counts,
    multi-select checkboxes, **Any** / **Select all** shortcuts and **Done**.
  - **Folder picker**: searchable directory list (folder name or path,
    case-insensitive), multi-select checkboxes, **Any** / **Select all**
    (additive over the searched subset) and **Done**.
- Added `CompressPickerData` (`ui/compress/CompressPickerData.kt`) for pure
  year grouping, localized short month labels, folder search and additive
  select-all; `CompressPickerDataTest` covers ordering, locale labels and
  search/selection.
- Sheets follow in-process language changes via `LocaleManager`, matching the
  existing Settings sheets. ViewModel gained `setMonthFilter` / `setFolderFilter`
  for bulk selection.
- Strings added in all four locales (`values/`, `values-en/`,
  `values-zh-rCN/`, `values-zh-rTW/`); prototype picker sheets and release notes
  `v1.31.0.md` updated.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.
(`CompressPickerDataTest` + `LocaleParityTest` green.)

**Commit.** `8d55150`

---

## F92 — Compress hub static-first layout with in-place refreshing (1.30.0 / 177)

**Request.** The Compress page summary and match conditions load too slowly
because compressible photos are recalculated dynamically. Redesign the page so
static data appears first while dynamic data keeps stale values with a
refreshing sign in the lower half, with no blinking.

**Change.**
- Compress hub order is now static-first: Storage & originals → Hand-pick →
  Overview → Match conditions. Fast static cards render immediately; the
  dynamic candidate summary and conditions sit below them.
- Extracted pure `CompressHubCalc` and `compressPhase` (`CompressHubCalc.kt`):
  candidate/group/filter calculation runs off the main thread on
  `Dispatchers.Default`, while the ViewModel keeps the previous result visible
  with a `refreshing` flag via `transformLatest` + `runningFold`. Filter edits
  and static settings update the visible state immediately.
- Gallery photos start nullable until Room's first real emission, and the first
  dynamic result shows a stable “Calculating compressible photos…” card plus a
  “Calculating matches…” conditions footer instead of flashing “All done” or
  “No photos match”. Slow recomputes show a delayed “Refreshing…” pill next to
  the Overview and Match conditions section labels; the Originals card shows a
  neutral row until its first summary arrives.
- Strings added in all four locales (`values/`, `values-en/`,
  `values-zh-rCN/`, `values-zh-rTW/`); prototype order updated; release notes
  `v1.30.0.md`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.
(`CompressHubCalcTest` + `LocaleParityTest` green.)

**Commit.** `aa637de`

---

## F91 — Configurable similar/search result limit in Advanced settings (1.29.0 / 176)

**Request.** Add an Advanced setting for the similarity/search result limit
(default 200, with larger options or all results).

**Change.**
- Added pure policy `ResultLimit` (`data/settings/ResultLimit.kt`) with
  presets 200 / 500 / 1000 / All (`ALL = 0`), sanitizing unknown values back to
  200. `effective()` maps All to `Int.MAX_VALUE` for `VectorMath.topK` and SQL
  `LIMIT` (since `topK` treats non-positive k as empty); `apply()` caps already
  sorted result lists. `ResultLimitTest` covers presets, fallbacks, All and
  truncation.
- Persisted `result_limit` in `SettingsStore`; Settings → Advanced now has a
  **Similar / search result limit** segmented row (200 / 500 / 1000 / All) and
  “Restore defaults” resets it to 200.
- “Find similar” (initial grid and threshold re-query) uses the configured cap
  instead of fixed `SIMILAR_EXPLORE_LIMIT`. Search uses the same setting for
  each section: exact FTS hits are capped, and semantic/object candidate
  windows use the configured limit instead of fixed 60-item caps. Removed the
  obsolete fixed constants; calibration/design docs updated.
- Strings added in all four locales (`values/`, `values-en/`,
  `values-zh-rCN/`, `values-zh-rTW/`); release notes `v1.29.0.md`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `a220422`

---

## F90 — Selection drag-direction hint with Advanced toggle (1.28.0 / 175)

**Request.** While selecting photos, remind the user which drag direction
selects and which scrolls, with an Advanced setting to turn the hint off.

**Change.**
- When at least one photo is selected, the selection top bar now shows
  `selection_drag_hint` under the selected count: drag left/right to select,
  drag up/down to scroll. The empty-selection getting-started hint stays as
  before.
- Added `selection_drag_hint_enabled` to `SettingsStore` (default on) and a
  **Selection drag hints** switch in Settings → Advanced; “Restore defaults”
  resets it to on. `SelectionHint`/`selectionHint` centralizes the empty /
  drag-direction / hidden states, with `SelectionHintTest` covering all three.
- Strings added in all four locales (`values/`, `values-en/`,
  `values-zh-rCN/`, `values-zh-rTW/`); release notes `v1.28.0.md`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `1de02fc`

---

## F89 — OCR low-battery charge warning, automatic OCR stop at 25%, and Advanced battery gate switch (1.27.0 / 171)

**Request.** When phone battery is below 30% and OCR is in process, notify the
user to charge or else automatic OCR will stop at 25%; add an Advanced setting
for the phone battery gate.

**Change.**
- New pure policy `OcrBatteryGate` (`data/ocr/OcrBatteryGate.kt`): unplugged
  battery `< 30%` returns `WARN_CHARGE`, `<= 25%` returns `STOP_AUTO_OCR`, and
  `>= 30%` returns `NORMAL`. A connected charger (`EXTRA_PLUGGED` or charging/full
  status) or unknown level always returns `NORMAL` — plugging in already
  satisfies "charge". `readSnapshot` reads the sticky `ACTION_BATTERY_CHANGED`
  broadcast (no runtime permission, no `INTERNET`).
- `OcrScanWorker` runs a battery monitor coroutine (10s interval, live
  `ocrBatteryGateEnabled` from DataStore) alongside the stall watchdog:
  - Below 30% unplugged, posts/updates a charge-reminder notification on a
    dedicated `ocr-battery` channel (`IMPORTANCE_DEFAULT`, own notification IDs
    separate from the foreground progress notification so canceling progress
    never hides alerts). Re-alerts at most once per battery percentage level
    (`setOnlyAlertOnce` for updates) and auto-dismisses the warning when battery
    reaches 30% or charging starts.
  - At 25% or below unplugged, only automatic OCR (`TAG_AUTO` tag) is cancelled
    via `isCancelled`; manual OCR continues with charge warnings. On battery
    stop it runs `OcrRecovery.recoverStaleRows()`, zeroes
    `pendingOcrScanTotal`, cancels progress/warning notifications and posts a
    "plug in to resume" notification on its own ID.
  - Pre-start guard: an automatic OCR pass requested while already at/below 25%
    unplugged does not start work, clears scan total bookkeeping and posts the
    charge-to-resume notification immediately. Stale battery-stop notifications
    are cleared whenever a new OCR pass actually starts.
- `GalleryViewModel.maybeStartAutoOcr` also checks
  `OcrBatteryGate.blocksAutoStart` before auto-enqueueing, preventing automatic
  restart loops while battery remains at/below 25% unplugged. Once plugged in
  (or above 25%), normal auto-OCR triggers resume it.
- Advanced setting: `AutomationSettings.ocrBatteryGateEnabled` (DataStore
  `ocr_battery_gate_enabled`, default `true`), new Switch row in Settings →
  Advanced (above OCR engine) with localized 30%/25% summary;
  `restoreDefaults()` resets it to `true`.
- Added `OcrBatteryGateTest` (5 tests covering 30%/25% boundaries, charging,
  unknown level and gate-switch override). Strings in all four locales
  (`values/`, `values-en/`, `values-zh-rCN/`, `values-zh-rTW/`); release notes
  `v1.27.0.md`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `6b4ae36`

---

## F88 — Object detection benefits and collapsible technical details (1.26.0 / 165)

**Request.** Explain why object detection is useful and what benefits it gives
the user, keeping short benefit copy visible while hiding longer/technical
details behind a tap.

**Change.**
- The object model sheet now opens with a short always-visible benefit:
  search photos by objects inside them in English or Chinese even when there
  is no text, running offline on-device. The Settings row subtitle also
  mentions searching objects before a model is installed.
- Added an expandable “Tech details & more” / “Hide details” toggle to the
  shared `ModelImportSheet`. For the YOLO sheet it reveals the longer benefit
  explanation (OCR-aware indexing, separate object result group with
  confidence, threshold tuning and manual selection, 80 COCO aliases) together
  with the existing import/compatibility technical hint. The sheet content is
  scrollable so expanded details remain reachable on small screens.
- Updated strings in all four locales; release notes `v1.26.0.md`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `7ea7c95`

---

## F87 — Multilingual object search aliases (1.25.0 / 164)

**Request.** Let users search detected objects in languages other than English
(e.g. Chinese) instead of only typing exact English model labels. Since COCO
has a limited, fixed set of classes, a constant alias table is enough.

**Change.**
- Added `ObjectLabelAliases` with Simplified and Traditional Chinese
  translations plus common English synonyms for all 80 COCO classes. The table
  also does reverse lookup, so custom models whose `labels.txt` uses a
  localized label can still be matched by English or Chinese queries.
- Updated `ObjectQueryMatcher` to test each stored label, its canonical COCO
  name and its aliases longest-term-first with whole-Latin-word boundaries,
  while covering ranges so “热狗” matches only `hot dog` rather than `dog`.
  The matcher now returns the **original stored label** (preserving case and
  text) so the SQL `IN (:labels)` lookup stays exact; prior code lowercased
  labels and could miss mixed-case labels.
- Added unit tests for Simplified/Traditional Chinese, English synonyms,
  embedded Chinese aliases, mixed-case stored labels, localized stored labels
  and custom labels. Release notes `v1.25.0.md`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `5a2840a`

---

## F86 — Configurable heavy-text threshold for automatic object detection (1.24.0 / 163)

**Request.** Let the user define what counts as “heavy text” by OCR text
quantity instead of relying on a fixed classification, so automatic object
detection skips the right photos for their library.

**Change.**
- Added `ObjectHeavyText` as the framework-free policy: default threshold is
  3 kept OCR lines, configurable from 0 to 10, and 0 disables heavy-text
  skipping. A photo is heavy when its kept OCR line count is at or above the
  threshold.
- Persisted `objectHeavyTextLines` in `SettingsStore` (sanitized on read and
  write). Automatic `PhotoObjectDao` pending/eligible/heavy queries now count
  rows in `ocr_lines` with the threshold parameter instead of using the stale
  `styleTag`, so changing the slider reclassifies existing photos immediately
  and updates pending counts, eligibility and skipped-heavy counts live via
  `flatMapLatest`.
- The object model sheet in Settings shows a 0–10 slider with the current
  threshold text and an explanation; `ObjectDetectionPipeline` reads the
  active threshold for pending counts and automatic scans. Manual selection
  still bypasses the heavy-text rule once OCR is complete.
- Added `ObjectHeavyTextTest` and updated strings in all four locales; release
  notes `v1.24.0.md`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `7d4a670`

---

## F85 — Adaptive thermal throttling for long scans and batches (1.23.0 / 161)

**Request.** Keep the phone cooler during long OCR, semantic-index and object
detection runs without stopping useful work on cool devices. The initial draft
used a fixed 50 ms gap and hard-capped OCR at two workers regardless of actual
temperature.

**Change.**
- Added `ThermalPolicy`/`ThermalGovernor` (framework-free policy plus a
  `PowerManager.currentThermalStatus` device source). At `NONE` batches run at
  their full configured concurrency with no extra delay; `LIGHT` drops to one
  worker with a 100 ms gap; `MODERATE` uses 400 ms; `SEVERE` uses 1.5 s; at
  `CRITICAL` and above work pauses and polls until the device cools. Cooldowns
  are skipped before the first item and never added after the last, and all
  waits remain cancellation-aware.
- `ParallelBatch` now gates worker concurrency and cooldowns through the shared
  governor; surplus workers retire for the rest of a pass when the allowed
  concurrency drops. Applied to OCR background scans, MobileCLIP embedding,
  manual selection OCR (`BatchLoop`), both compression batches and object
  detection (automatic and manual). OCR keeps at most two model sessions (each
  already uses two intra-op threads) instead of up to four.
- OCR stall watchdogs receive cooling callbacks, so a long critical-heat pause
  is not misclassified as a hung scan. Added `ThermalGovernorTest` covering
  policy thresholds, worker retirement, pacing, critical pause/resume and
  cancellation; updated `BatchLoopTest`.
- Added release notes `v1.23.0.md`. Version bumped to 1.23.0 (161).

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.
On-device verification pending.

**Commit.** `b8ccdba`

---

## F84 — OCR-aware automatic object detection and manual selection scan (1.22.0 / 160)

**Request.** Object detection should run automatically only on photos with
little or no OCR text; heavy-text photos are usually not photos with objects.
When OCR has not run for photos, suggest/require OCR first, and let manual photo
selection run object detection regardless of OCR text.

**Change.**
- `PhotoObjectDao` automatic pending/eligibility queries now require OCR
  `DONE`/`WATERMARK_ONLY` and `styleTag != HEAVY_TEXT`, so automatic scans skip
  un-OCR'd and heavy-text photos. `ObjectEligibilitySummary` (with tested
  `canStartAutomatic`/`needsOcrFirst` rules) plus live Room queries drive the
  Settings object sheet: it explains the rule, shows how many photos still need
  OCR with a one-tap "Run OCR" action, and reports skipped heavy-text photos.
- Import/start messaging suggests OCR when no eligible photo is ready or some
  photos have not been OCR'd; `OcrScanWorker` chains automatic object detection
  after an OCR pass finishes, and `SettingsViewModel.runOcrForObjects` requeues
  failed/missing OCR then queues the scan. `PhotoObjectDao.observePendingCount`
  now tracks only eligible photos for progress/ETA.
- Manual selection bypass: `ObjectDetectionPipeline.scanSelected` re-scans every
  selected image regardless of OCR status/text density. Gallery's More menu
  gains **Detect objects** (`GalleryViewModel.detectObjectsSelection`) with
  combined task-strip progress/ETA, cancel, and completion/cancel snackbars;
  missing models direct the user to Settings.
- Added strings in all four locales, `ObjectEligibilityTest`, release notes
  `v1.22.0.md`. Version bumped to 1.22.0 (160).

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.
On-device verification pending.

**Commit.** `c4ecef3`

---

## F83 — Combined compression conditions and redesigned Compress hub (1.21.0 / 158)

**Request.** Compressing by text amount, month or folder only worked one
condition at a time; combine all three into flexible batches and extensively
polish the Compress UI/UX.

**Change.**
- Added `CompressFilter` / `CompressBatch` plus shared `CompressGroups`
  month/folder key helpers: text minimum, selected months and selected folders
  intersect (a photo must match every active condition), while multiple months
  or folders within one dimension are alternatives. `CompressFilterTest`
  covers empty filters, intersection, multi-select alternatives, thresholds
  and toggling.
- `CompressViewModel` now holds the combined filter (defaulting to the
  persisted text threshold), derives `matched` photos, prunes month/folder keys
  that disappear after a run so stale keys cannot pin an empty batch, and
  exposes `setCharsFilter`, `toggleMonthFilter`, `toggleFolderFilter`,
  `resetFilter` and `requestCompressMatched`.
- Rebuilt the Compress hub UI with a single combined-conditions card: text
  amount radio chips, multi-select month and folder chips with counts, active
  row summaries, a Reset action, a live match footer and a 44 dp animated
  selected/check state for every chip. The overview card now reflects the
  matched batch (title, condition summary or recommended note, Now → After
  estimate, primary compress action and optional "all eligible" fallback);
  empty matches explain how to recover. Split the former oversized screen into
  `CompressScreen.kt`, `CompressCards.kt`, `CompressConditions.kt` and
  `CompressOriginals.kt`, each under 500 lines.
- Added/updated strings in all four locales, updated both READMEs, added
  `.github/release-notes/v1.21.0.md`, and updated the interactive UX prototype
  to match the combined-filter screen. Version bumped to 1.21.0 (158).

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.
On-device verification pending.

**Commit.** `a27746d`

---

## F82 — Replaceable MobileCLIP / YOLO models and object-aware search (1.20.0 / 157)

**Request.** Follow the hybrid multi-signal architecture: keep MobileCLIP for
semantic search, add YOLO object detection as an optional separate signal, and
let both models be replaced from Advanced settings. No detector is bundled so
the APK does not grow unless the user imports one.

**Change.**
- **MobileCLIP is replaceable.** New `ClipModelStore` (mirrors
  `PaddleModelStore`'s staged/atomic import and validation) accepts a `.zip`
  with `image.onnx`, `text.onnx` and `tokenizer.json`; it validates the
  tokenizer, ONNX float32 `1x3x256x256` image input, int64 text input, matching
  static tower dimensions and embedding range before swapping. `OnnxEmbeddingEngine`
  loads the active bundle dynamically (sessions/tokenizer reload on version
  change); bundled MobileCLIP-S0 remains the default and its version/fingerprint
  are byte-identical to 1.19.3 so existing indexes stay valid. Custom models get
  a content-hash version + fingerprint variant, so switching models clears and
  rebuilds the semantic index automatically (`EmbeddingFingerprint.compute`
  gained an optional variant; `EmbeddingPipeline` resolves version/fingerprint
  per call).
- **YOLO is optional and replaceable.** New `YoloModelStore` imports a `.zip`
  with `yolo.onnx` (or `best.onnx`) + `labels.txt` (or `classes.txt`), validates
  float32 NCHW input and rank-3 output matching the label count, supports
  YOLOv8/YOLO11 and YOLOv5-style layouts, and resets cleanly. `YoloDetector`
  runs the active model with EXIF-aware letterbox preprocessing and NMS; pure
  `YoloPreprocess`/`YoloPostprocess` are unit-tested. No YOLO file ships in the
  APK; ONNX Runtime is already present.
- **Object index.** Room v12 adds `photo_objects` (label, confidence, normalized
  box, detector version) and `photo_object_scans` (per-photo status, retries
  parked after 3 attempts, invalidated by model version or file modification);
  `ObjectDetectionPipeline` + `ObjectIndexWorker` scan in the background and
  resume/cancel like embedding indexing. Model import/reset cancels old scans,
  clears stale index data and restarts the worker.
- **Object-aware search.** `ObjectQueryMatcher` matches whole-word/multi-word
  class labels in the query (including Han queries via `SearchQuery.semanticText`)
  and prefers longer phrases ("hot dog" does not also report "dog"). Search
  keeps three explicit sections — text matches, semantic-only matches, and
  object matches (sorted by detector confidence, never mixed into cosine) — with
  a third tab in `SearchResultSections` (extracted from `SearchScreen`). Object
  hits refresh live through the existing search index-change flow.
- **Settings → Advanced** gains "Semantic model (MobileCLIP)" and "Object model
  (YOLO)" rows with import/reset sheets, progress spinners, confirmation dialogs
  and summaries (label, dimension/class count, size). Strings added in all four
  locales; reset to defaults also restores bundled CLIP and removes YOLO data.
- Tests: `YoloPostprocessTest` (letterbox, YOLOv8/v5 decode, coordinate mapping,
  per-class NMS, shape mismatch), `ObjectQueryMatcherTest`, plus fingerprint
  variant coverage in `EmbeddingFingerprintTest`. Version bumped to 1.20.0 (157).

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.
On-device verification pending.

**Commit.** `1fa8acf`

---

## F81 — OCR engine attribution and non-destructive result comparison (1.19.0 / 153)

**Request.** Let the user know which OCR engine produced a photo's result, and
allow comparing OCR results between engines, with a polished UI/UX design.

**Change.**
- **Attribution in Photo info.** `OcrEngineAttributionParser`
  (`data/ocr/OcrEngineAttribution.kt`) parses existing
  `ocr_lines.engine_version` strings (no DB migration) into engine choice,
  model detail (bundled PP-OCRv5 mobile, custom Paddle model, ML Kit version,
  MIUI system OCR), and mixed-engine combinations across rows. The viewer's
  persistent Photo info panel shows an `OCR engine` row (`OcrInfoEngineRow`),
  or "No saved OCR text" when no lines are stored.
- **Compare OCR sheet.** New "Compare OCR engines" item in the viewer's
  top-right overflow menu (below Recognize text; one home for OCR actions,
  nothing duplicated in Photo info) opens `OcrCompareSheet`
  (`ui/detail/OcrCompareSheet.kt`, `ModalBottomSheet` with localized context):
  - Pills with ≥44 dp touch targets for **Saved** plus every engine available
    on the device (MIUI only on supported devices). Opening the sheet
    auto-runs the first engine other than the saved one.
  - Previews run non-destructively via `OcrPreviewRunner` + `OcrTimeout` and
    `WatermarkFilter` in memory — `ocr_lines`, status and search FTS are never
    touched while previewing. Results are cached per photo in
    `OcrCompareController` so switching between `Saved` and already-run
    engines is instant (check icon marks cached pills).
  - Running state shows progress + Cancel; timeout/failure offers localized
    Retry; no-text state explains itself and disables applying an empty
    result. Re-run button refreshes a cached engine on demand.
  - `OcrComparison` (pure) aligns lines by exact-line LCS with ordered gap
    pairing into `UNCHANGED` / `MODIFIED` / `ADDED`, reports saved-only
    lines, and computes character Dice similarity (0–100%). Summary card shows
    line/char counts (`Format.count`), run duration, average confidence when
    available, and a one-line diff summary; differing lines use a single
    `primaryContainer` highlight (toggleable via a 44 dp Switch row) and
    saved-only lines are listed below with strikethrough.
  - Bottom sticky bar (≥48 dp buttons) offers **Copy** (smart line-break join)
    and **Use this result**, which persists the already-computed preview via
    `OcrPipeline.persistResult` (shared `writeResult` path writes identical
    boxes, status, style tag and search FTS without re-running inference),
    closes the sheet and shows a confirmation snackbar.
- Strings added in all four locales; interactive prototype
  `docs/ux-prototype.html` updated (attribution row, Compare OCR sheet, and
  B41/B42 viewer menu/link parity).
- Tests: `OcrComparisonTest` (parser, mixed/single summary, line diff,
  missing lines, empty inputs, similarity bounds) and
  `OcrCompareControllerTest` (cached switching without re-run, cancel,
  apply-and-close, timeout/failure state). Version bumped to 1.19.0 (153).

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL
(`OcrComparisonTest`, `OcrCompareControllerTest`, `LocaleParityTest` green).
On-device comparison flow pending user verification.

**Commit.** `7023a16`

---

## F75 — Newest-first dynamic OCR queue (1.13.0 / 143)

**Request.** All OCR processes should start from the latest photo first, even
for resumed tasks, and prioritize newly synced photos.

**Change.**
- `PhotoDao.pendingOcrIds` orders by `dateModifiedMs DESC, dateTakenMs DESC, id DESC`.
- New pure `OcrQueue` refreshes pending ids from the database on a
  `syncGeneration` bump written by `GalleryRepository.trackSync`, so newly
  synced photos jump ahead of the older backlog mid-scan without cancelling the
  worker. `ParallelBatch.pull` lets workers pull dynamically from the queue.
- `OcrOrder` applies the same newest-first order to manual selection OCR.
- Resumed scans re-query pending ids, so they always start from the newest
  remaining photo. Added `OcrQueueTest`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `79261b7`

---

## F76 — Auto OCR off by default and high-volume engine/power advice (1.14.0 / 144)

**Request.** Default no automatic OCR in settings; when the photo count exceeds
5,000 and the user turns on automatic OCR, remind them to choose the right
engine (fast default vs. more accurate PaddleOCR), warn about power consumption
and suggest battery over 80%.

**Change.**
- `SettingsStore.AutomationSettings.autoOcr` and its persisted default are now
  `false`.
- New `OcrBatchAdvice` (threshold 5,000 photos, recommended battery ≥80%) and
  `AutoOcrBatchDialog` with engine rows, live battery/charging status, power
  warning and explicit confirmation before enabling auto OCR. Strings added in
  all four locales. Added `OcrBatchAdviceTest`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `0dd4ccb`

---

## F77 — Keep screen on during OCR, dim after 5 minutes (1.15.0 / 145)

**Request.** While OCR is running, keep the screen on and dim it after 5 minutes
to avoid display damage.

**Change.**
- New ref-counted `OcrScreenKeeper` holds a wake lock for the duration of any
  OCR job (batch worker, gallery selection, viewer recognition).
- `MainActivity` observes the active state, sets `FLAG_KEEP_SCREEN_ON`, dims the
  window to 12% brightness after 5 minutes, and restores the original
  brightness when OCR finishes.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `64cd6c2`

---

## F78 — Long-press selection opt-out with pause-aware scrolling (1.16.0 / 146)

**Request.** Make long-press to select an advanced setting so it can be turned
off; pausing while scrolling (or pressing to stop a fling) should not select.

**Change.**
- New Advanced switch `longPressSelect` (default on, restored by Restore
  defaults) in all four locales.
- `SelectionGesture` accepts `longPressEnabled` and `suppressLongPress` and
  exposes `canLongPress()`. `GalleryScreen` suppresses long-press selection for
  a brief cooldown after any scroll gesture, so a pause after scrolling never
  triggers selection while taps and scrolling keep working. Added
  `SelectionGestureTest` cases.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `5f318b7`

---

## F79 — Draggable positioners at both ends of OCR text selection (1.17.0 / 147)

**Request.** Add a positioner at both ends of OCR text selection so the user can
adjust the start or end of the selection.

**Change.**
- `OcrSelection` adds `OcrSelectionHandle`, `OcrHandlePositions`,
  `handlePositions`, `boundaryAt`, `withStart` and `withEnd`.
- `DetailScreen` draws bar-and-knob positioners at both ends of the selection
  with localized accessibility labels; dragging either handle adjusts the
  character-precise start/end without restarting the selection. Added
  `OcrSelectionTest` cases.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `746f13b`

---

## F80 — Smarter OCR copy line-break rules (1.18.0 / 148)

**Request.** When the former line is much shorter than the current line it
signals a break; when a later line has fewer words and ends with sentence
punctuation in the relevant language, remove the break from the current line.

**Change.**
- `OcrSmartJoin` adds `isMuchShorter` (keeps a break before a much longer line)
  and `isSentenceTail` (joins a shorter next line that ends with sentence
  punctuation), and expands `SENTENCE_ENDINGS` across CJK/Latin/Arabic/Myanmar
  with trailing quotes handled.
- Updated `OcrClipboardTest` and `OcrSelectionTest` coverage.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `bd4849f`

---

## F74 — Restore advanced settings to defaults (1.12.0 / 141)

**Request.** Add a "Restore defaults" action in Settings → Advanced that resets the OCR engine, compression target, dock transparency, and dock item style to factory defaults, with a confirmation dialog to prevent accidental loss.

**Change.**
- New `vm.restoreDefaults()` suspend function in `SettingsViewModel` that resets OCR engine to ML Kit, compression target to 100 KB, dock transparency to 50 %, and dock item style to icon-and-label; reverts any custom PaddleOCR model to the bundled set.
- Confirm dialog added in Settings → Advanced section with title and body strings in all four locales (`settings_restore_defaults_title`, `settings_restore_defaults_body`, `settings_restore_defaults_action`, `settings_restore_defaults_done`).
- New string resource `settings_restore_defaults_done` added in all four locales to surface a transient banner confirming the action completed.
- Strings and logic updated so the default OCR engine is ML Kit (previously configurable as part of earlier multi-engine changes).

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** (to be determined)

---

## F73 — Smart OCR line-break copy and auto-dismissing copy bar (1.11.0 / 139)

**Request.** Make copied OCR text need as little manual line-break cleanup as
possible, prefer a smart whole-text copy with minimal breaks, and dismiss the
copy UI after copying (toast only, no Done button).

**Change.**
- New pure `OcrSmartJoin` content rules layered over the box geometry in
  `OcrSelection`: lines shorter than 5 characters stay standalone; numbered
  and bulleted list starts force a break (numeric `1.`/`1)`/`1）`/`1、`/`1:`/
  `1 -`/`1 item`, CJK `一、`/`（一）`, circled numbers, bullets); sentence-ending
  punctuation (`。！？!?；;：:….` etc.) keeps a break; continuation endings
  (`,`/`，`/`、`/dash `/`/`/opening brackets) join; lines whose lengths differ
  by ≤3 characters join even across a geometric break. Side-by-side table
  cells still always break.
- Whole-text copy (`Smart copy all` / 智能复制全文) uses the smart joiner with
  geometry (`OcrSelection.allText`) and a geometry-free fallback
  (`OcrClipboard.allLines` → `OcrSmartJoin.joinLines`). Character selection
  copy uses the same rules.
- Copying either the selection or the whole text clears the selection, so the
  copy bar disappears and only the “Copied” toast remains; the Done button and
  its `viewer_done` strings were removed in all four locales.
- Tests: `OcrClipboardTest` covers short lines, list markers (including
  full-width delimiters/CJK numbers), ±3 length joins, side-by-side columns,
  sentence/continuation punctuation and whole-text fallback; `OcrSelectionTest`
  covers smart overrides across boxes. `LocaleParityTest` green.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `33cadf2`

---

## F72 — Bundled PaddleOCR universal default, engine chooser and custom models (1.10.0 / 138)

**Request.** Make offline PaddleOCR the universal OCR engine instead of
requiring root for good mixed Chinese/English results. Keep rooted MIUI system
OCR as an MIUI-only advanced option, let users pick an engine for manual OCR
(with manual results replacing existing automatic text), hide the MIUI option
on non-MIUI phones, and allow importing custom PaddleOCR models in Advanced
settings. Draft a separate plan for the wider multi-engine impacts.

**Change.**
- Bundled **PP-OCRv5 mobile** PaddleOCR models (`assets/paddleocr/det.onnx`,
  `rec.onnx`, 18,383-entry `dict.txt`) run through the existing ONNX Runtime
  dependency. New `PaddleOcrEngine` decodes upright images via `ImageDecoder`
  (capped at 2400 px), runs detection + recognition per crop on isolated
  per-worker sessions and groups fragments with the tested `MiuiLineBuilder`.
- Pure Kotlin `PaddleOcrProcessing.kt` implements detection resizing/normalization
  (max side 960 aligned to 32, ImageNet mean/std), recognition crops (height 48,
  [-1,1] RGB), DB detection post-processing (threshold 0.3, box score 0.6,
  8-connected components, unclip ratio 1.5) and CTC decoding (blank 0,
  dictionary 1..N, space N+1, averaged emitted confidence).
- `PaddleModelStore` exposes active bundled/custom model info, validates SAF
  `.zip` imports (`det.onnx`, `rec.onnx`, `dict.txt`) with dictionary checks and
  ONNX Runtime session/shape checks (recognition height 48, output classes =
  dictionary + 2), enforces size caps, atomically swaps validated models and
  supports reset-to-bundled; failed imports leave the active model untouched.
- New `OcrEngineChoice` (`PADDLE`, `MLKIT`, `MIUI`) and `OcrEngines`
  availability/resolution/factory. **PaddleOCR is the default** for automatic
  scans and bulk re-runs; legacy `use_system_ocr=true` migrates to MIUI only on
  devices where `MiuiSystemOcrEngine.isAvailable()` (arm64 + MIUI
  ContentExtension APK) is true, otherwise to PaddleOCR. Unsupported MIUI
  requests resolve to PaddleOCR.
- Settings → Advanced replaces the rooted OCR switch with an **OCR engine**
  sheet (PaddleOCR default, ML Kit, MIUI only on MIUI devices) plus a
  **PaddleOCR model** sheet with `.zip` import, custom/bundled status and
  reset confirmation. Strings added in all four locales.
- Manual OCR now offers the available engines via a shared
  `OcrEngineChooserDialog` with the persisted default engine preselected: the
  viewer always allows recognizing/re-recognizing a non-video photo (replacing
  existing lines only after new results succeed), and the gallery selection
  bar asks for an engine before OCR. "Re-run OCR for all photos" asks for an
  engine, confirms with its name and passes it to `OcrScanWorker` via
  `KEY_ENGINE`. Cancelling a scan returns in-flight photos to `NOT_RUN`
  (B37) instead of leaving them stuck as `RUNNING`.
- Tests: `PaddleOcrProcessingTest` covers detection sizing/tensor math, DB box
  unclip/connectivity/filtering, CTC collapse/blank/space/confidence, and
  dictionary parsing; `LocaleParityTest` covers the new strings. Added
  `docs/MULTI-OCR-PLAN.md` for broader multi-engine implications.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL
(`PaddleOcrProcessingTest`, `LocaleParityTest` green); `./scripts/build-release.sh
--no-copy` — signed release v1.10.0 / code 138 (~204 MB) with bundled PP-OCRv5
assets, R8-kept ONNX/Paddle classes and no `INTERNET` or
`ACCESS_NETWORK_STATE`. On-device checks on the MIUI 14 phone: default
PaddleOCR scan wrote `paddleocr-v5-mobile/filter-1` lines; viewer re-OCR
replaced an ML Kit screenshot's lines with 16 accurate C++ lines and normalized
boxes; gallery selection ML Kit OCR replaced the target photo's lines with
`mlkit-zh-16.0.1/filter-1`; the viewer, gallery selection and Settings re-run
choosers all preselected the persisted PaddleOCR default, and the re-run confirm
named the chosen engine; importing a valid model zip installed custom files and
label, an invalid zip left the active custom model untouched, and reset removed
custom files and returned to bundled; legacy `use_system_ocr` migrated to MIUI
on this MIUI device; cancelling a scan left zero `RUNNING` photos (B37). MIUI
runtime execution could not be re-verified because root was revoked for the app
(picking MIUI shows the expected root-helper error and marks the photo
`FAILED`); MIUI option visibility is covered by `MiuiSystemOcrEngine.isAvailable`.
Final `adb logcat` check showed no app crash or ANR.

**Commit.** `cf25b5b`

---

## F71 — Opt-in rooted MIUI system OCR and re-run-all OCR (1.9.0 / 137)

**Request.** OCR results for mixed Chinese/English screenshots were
unsatisfactory with the bundled ML Kit Chinese model (broken Latin words, wrong
Chinese UI labels, unreadable terminal columns). Add a much better offline OCR
option, allowing the rooted phone's system OCR as an advanced feature, and make
it possible to replace existing OCR results.

**Change.**
- New opt-in **Rooted system OCR** setting under Settings → Advanced
  (`use_system_ocr`, default off). When enabled, `Container.createOcrPipeline()`
  selects `MiuiSystemOcrEngine`; otherwise the bundled `MlKitOcrEngine` stays the
  default. The engine is chosen per scan/recognition so toggling applies
  immediately.
- `MiuiSystemOcrEngine`: stands up a root `app_process` helper
  (`MiuiOcrHelper`, run from the installed APK's own classes via `CLASSPATH`)
  that loads MIUI ContentExtension's system Paddle OCR (`TextRecognition` /
  `TextRecognizer`) using a fake `Context` whose `AssetManager.addAssetPath()`
  points at the system APK; extracts `libc++_shared.so`,
  `libpaddle_light_api_shared.so` and `libNative.so` into
  `/data/local/tmp/pocketgallery_miui_ocr/lib`, copies model assets into its
  cache dir and keeps one persistent helper per batch worker. Helper startup is
  serialized so parallel workers never race model extraction; sessions are
  closed at scan end and one-off recognitions close their pipeline.
- The helper decodes images upright via EXIF (capped at 4096 px), emits
  Base64-encoded UTF-8 labels with confidence and normalized boxes over a
  line-based stdin/stdout protocol, and logs Paddle chatter to stderr.
- `MiuiLineBuilder` groups raw fragments into visual rows and lines: same-band
  row clustering, left-to-right merging across gaps up to 2.6× the row height,
  tight CJK joining with spaces between Latin fragments, averaged confidence
  and top-to-bottom reading order. Boxes are expressed in displayed dimensions
  and normalized by the existing pipeline.
- Added **Re-run OCR for all photos** under Settings → Advanced with a
  confirmation dialog and live running/disabled state from `OcrScanWorker`.
  `PhotoDao.resetOcrStatusForAll()` marks every non-video, non-backup photo
  `NOT_RUN`, then enqueues the OCR worker; existing OCR text stays searchable
  until each photo is reprocessed.
- R8 keep rules preserve `MiuiOcrHelper` and `MiuiOcrHelper$*` for the release
  APK; all new settings strings added in all four locales.
- Tests: `MiuiLineBuilderTest` covers Termux column merging, CJK/Latin spacing,
  far-block splitting and ordering/filtering; `LocaleParityTest` covers the new
  strings. Version bumped to 1.9.0 (137) with release notes in
  `.github/release-notes/v1.9.0.md`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL
(`MiuiLineBuilderTest`, `LocaleParityTest` green); `./scripts/build-release.sh
--no-copy` — signed release v1.9.0 / code 137 built; `dexdump` confirms
`MiuiOcrHelper` and `MiuiOcrHelper$HostContext` survive R8 in the release dex;
`aapt2 dump permissions` lists no `INTERNET` or `ACCESS_NETWORK_STATE`.
Standalone root helper probe on the connected MIUI 14 device produced clean
LinkedIn, JD and Termux lines. On-device app installation/UI verification was
pending because the phone went offline before the release install completed.

**Commit.** `ccdbb60`

---



## F70 — Unified background-task status strip and details dialog (1.8.0 / 135)

**Request.** After syncing, tapping the top status strip only opened the
semantic-indexing dialog with its ETA while OCR ran as an inline `done/total`
count; make the background-task UX consistent and polished.

**Change.**
- The gallery status strip now summarizes every active task at once (sync,
  OCR, semantic index, compression) with grouped counts and a chevron, and is
  always tappable; inline cancel was removed in favour of one clear surface.
- New "Background tasks" dialog lists every running job with a progress bar,
  done/total photos, ETA (where known) and a per-task Cancel button; it shows a
  finished message when no tasks remain.
- Semantic indexing now persists its scan total (`pending_embed_scan_total`),
  exposes done/total like OCR and clears the total on finish/cancel in
  `EmbeddingIndexWorker`; `GalleryViewModel` exposes one shared `TaskProgress`.
- OCR and semantic indexing share the same ETA estimator (`estimateRemainingMs`,
  shown after 2 photos and 5 seconds) and `formatEta`; the OCR ETA now appears
  in the dialog too.
- Removed the unused legacy `TaskChip`; new task/progress strings added in all
  four locales and Settings summaries now point at the status strip.
- Updated the interactive prototype with the tappable strip and task dialog
  (Settings → Sync now starts a demo); added `TaskProgressTest` ETA cases.
- Version bumped to 1.8.0 (135).

**Verified.** `./gradlew testDebugUnitTest assembleDebug` and
`./gradlew lintDebug` — BUILD SUCCESSFUL (`TaskProgressTest`,
`LocaleParityTest` green). On-device verification pending.

**Commit.** `33087a5`

---

## F69 — Cap gallery rows at 8 photos for smoother scrolling (1.7.0 / 134)

**Request.** A row could show up to 16 photos, which lagged while scrolling;
limit the grid to at most 8 photos per row.

**Change.**
- `GridDensity.LEVELS` is now `3, 4, 8`; `next()` clamps at 8 and `previous()`
  clamps at 3, so pinch zoom and grid stepping never select 16 columns.
- `GridDensity.sanitize()` maps legacy/higher stored values (for example a
  persisted 16-column preference) to the 8-column maximum while unknown values
  still default to 3.
- Updated grid/density comments and `GridDensityTest` for the 8-column ceiling.
- Version bumped to 1.7.0 (134).

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL
(`GridDensityTest` green). On-device verification pending.

**Commit.** `bf0e6d1`

---

## F68 — Skip videos during sync and fix the empty-gallery hint (1.6.0 / 133)

**Request.** Stop syncing videos into the app because nothing uses them, and
fix the empty-gallery sync hint, which still pointed at a removed top-right
Sync button.

**Change.**
- `MediaStoreRow.mediaSelection()` and the incremental query in
  `MediaStoreIndexer` now select images only (`media_type=?`, `"1"`); the
  deletion pass always drops legacy video rows even if the image projection is
  empty or failed.
- Room migration 10 → 11 deletes existing `photos` rows with `isVideo = 1`;
  `PhotoDao.observeGalleryIds()` also excludes videos as defense in depth.
- Removed `READ_MEDIA_VIDEO` from the manifest and permission request;
  permission strings in all four locales now say photos only.
- `grid_empty` in all four locales now tells the user to double-tap the Photos
  tab or use Settings → Sync now.
- Added `MediaStoreRowTest.mediaSelectionOnlyQueriesImages`; version bumped to
  1.6.0 (133).

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL (`MediaStoreRowTest`, `LocaleParityTest` green). On-device
verification pending.

**Commit.** `2377e9c`

---

## F67 — Dock transparency and item display settings (1.5.0 / 132)

**Request.** Add an Advanced setting for the floating dock's semitransparent
degree (50% default) and let the dock show symbol + text, symbol only, or text
only; match the dock color to the active theme.

**Change.**
- Added `DockSettings` / `DockItemStyle` in `data/settings/DockSettings.kt`,
  persisted in `SettingsStore` (`dock_transparency_percent`,
  `dock_item_style`) with sanitization and an `ICON_AND_LABEL` default.
- Transparency is 0–100% in 5% steps, default 50%; the vertical glass gradient
  maps it to 0.62 → 0.48 alpha at the default (slightly more solid than a raw
  half blend for label readability) and fades to clear at 100%.
- `LiquidDock` now tints its glass from the active `MaterialTheme.colorScheme`
  (`surfaceVariant`/`primary`) and border (`outlineVariant`), and renders the
  three item styles with matching widths and selected pills.
- Settings → Advanced gains a dock transparency slider and a three-way dock
  item selector; strings added in all four locales.
- Version bumped to 1.5.0 (132) with first-release notes in
  `.github/release-notes/v1.5.0.md`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL
(`DockSettingsTest`, `LocaleParityTest` green). On-device verification pending.

**Commit.** `c8b5cba`

---

## F66 — Selection mode: horizontal drag selects, vertical drag scrolls (1.4.1 / 131)

**Request.** After selecting some photos the grid could not be scrolled;
left/right gestures should select and up/down gestures should scroll.

**Change.**
- `SelectionGesture` no longer paints on touch-down. In selection mode:
  touch-down only arms the gesture; a tap (release within slop) picks or
  toggles that photo; a horizontal-dominant drag past touch slop starts
  painting from the touched cell (`MoveResult.StartPaint` carries the span
  from the down cell to the touched cell) and keeps painting while dragged; a
  vertical-dominant drag becomes `MoveResult.Scroll`, handed to the grid
  without consuming any pointer change so scrolling works from any photo cell;
  a long press in selection mode never starts a paint and never blocks a
  later scroll.
- `GalleryScreen` handles the new `onMove(...)` result: `StartPaint` consumes
  and paints, `Scroll` breaks so `LazyVerticalGrid` scrolls, `None` keeps
  waiting. Outside selection mode behaviour is unchanged (tap opens, long
  press starts selection, any drag scrolls).
- Tests rewritten for the contract: tap picks, horizontal drag paints (and
  deselects when starting on a selected cell), vertical drag scrolls, diagonal
  follows the dominant axis, header taps still work.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL
(`SelectionGestureTest` green). On-device: with photos selected, vertical drag
scrolls the grid, horizontal drag paints, tap picks.

**Commit.** `014ff59`
