## B105 — "2026" year header reappeared in the gallery after the year rollover (1.52.2 / 235)

**Problem.** On 2027-01-01 the user saw the standalone "2026" year header at
the top of the gallery again — it had been explicitly removed before
(B38 / FT-10 / ROUND3-PLAN G1: no "2026" line above "2026 · March").

**Root cause.** `MonthSections.forGallery` suppressed the standalone year
header only for the **wall-clock current year** (`section.year ==
Year.now()`). The library's newest photos are from December 2026; while the
clock read 2026 the header was correctly hidden, but the moment the clock
rolled to 2027 the newest (actively browsed) year stopped matching and its
year header came back — a date-boundary regression baked into the original
rule.

**Fix.** Key the suppression on the **newest year in the library** (the
first section's year — the year the user actually browses) instead of the
wall clock. The header stays hidden for the year whose month labels already
carry the year, and reappears for that year only once genuinely newer photos
exist (it is then a meaningful history boundary). The rule is now fully
deterministic — `MonthSectionsTest` was rewritten with fixed years
(2026/2025/2027) so it cannot rot with the clock again; it covers the exact
rollover scenario and the "header returns once newer photos exist" boundary.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL.

**Commit.** `50e7bb0`

---

## B104 — Overlay resize must be per-photo, not applied to both (1.52.1 / 234)

**Problem.** F114 made the overlay pinch resize BOTH photos together; the
user corrected the interaction model: when the two photos were shot at
different distances/scales, resizing them together cannot match them — each
photo needs independent resizing.

**Fix.**
- Reverted the F114 shared stack transform: the original photo stays fixed as
  the reference frame and pinch resizes **only the result photo**.
- The top layer can now also **shrink below its fit size** (new
  `ViewerControls.overlayTransform` `minScale = 0.25`, max stays 6x), so a
  larger-framing photo can be scaled down onto a smaller-framing original —
  previously zoom was clamped at ≥1x, which made matching impossible in that
  direction.
- Pinch zoom is now anchored at the gesture centroid (the point under the
  fingers stays put) and pan follows the fingers 1:1 at any zoom (pointer
  deltas compensated by the current scale, since they arrive in pre-scale
  local coordinates). Single-finger drag keeps aligning the top layer;
  double-tap resets. F114's `overlayStackTransform` and its tests were
  removed; `overlayTransform` tests cover panning, centroid anchoring,
  shrinking, and clamping.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL.

**Commit.** `618ad63`

---

## B103 — Remove-background mode could make the top photo disappear (1.51.1 / 232)

**Problem.** In the overlay compare, enabling remove-background and then
moving the slider made the layered photo disappear.

**Root cause.** Two compounding issues: (1) the cutout mode silently
re-purposed the slider as a "background tolerance" knob (0.02–0.40) while the
user read it as the transparency control — dragging it up keyed out most of
the photo, and whole photos could key into invisibility; (2) during every
re-key the top layer rendered as an empty box (only a 22 dp spinner), and a
cancelled/failed decode (`runCatching` swallowed the `CancellationException`)
could leave that empty state in place.

**Fix.**
- The slider again always means the top layer's transparency in both modes
  (0.10–1.0); cutout tolerance is fixed at 0.12 and fully automatic — the
  border-color detection already adapts per photo, and the confusing knob is
  gone (unused `compare_overlay_cutout_slider` string removed from all four
  locales).
- The keyed layer never blanks: while (re)keying, the previous keyed bitmap
  stays on screen; with no bitmap yet (first key or failed decode) the
  unkeyed photo renders as fallback with a small top-center spinner.
- `decodeCutoutBitmap` rethrows `CancellationException` instead of swallowing
  it, so an abandoned decode can no longer silently null the layer.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL.

**Commit.** `aa5fd33`

---

## B102 — Overlay compare transparency never applied; top photo covered the original (1.50.2 / 230)

**Problem.** In the F109 overlay compare the result photo appeared to fully
cover the original photo even though the transparency slider sat at 55%.

**Root cause.** In `CompareOverlayPane` the transparency was a delegated
`var alpha by mutableFloatStateOf(...)` assigned inside
`graphicsLayer { alpha = alpha }`. Inside the `GraphicsLayerScope` lambda the
receiver's own `alpha` property shadows the delegated variable, so the right
side read back the scope's current value (1.0) instead of the state — the
layer always rendered fully opaque and the slider changed nothing.

**Fix.** Hold the transparency in an explicit `MutableFloatState`
(`alphaState`) and read it qualified (`alphaState.floatValue`) inside the
graphics layer; the slider writes the same state object. No behaviour or UI
change beyond the transparency now actually applying.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL.

**Commit.** `e46e8d0`

---

## B101 — Similarity result controls merged into one compact card (1.50.1 / 229)

**Problem.** After F110 the grouped similarity results screen stacked two
control cards ("Similarity" plus a full-width "Ignore color" toggle), which
the user reported as too crowded; both controls must stay reachable but take
minimal space.

**Fix.** Replaced the two stacked cards with one `SimilarityFilterCard`:
collapsed it is a single row — "Similarity" title, a small active "忽略颜色"
chip (only while ignore-color is on), the threshold percent and the expander;
expanded it reveals the threshold slider, its hint and the ignore-color row
(title + hint + switch) inside the same surface. The standalone
`ShapePriorityCard` is gone; no new behaviour, only density. New localized
chip label `similar_shape_priority_chip` in all four locales.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL.

**Commit.** `f05c335`

---

## B100 — Add Chinese translations for all English docs except the ledgers (no version bump)

**Problem.** The docs are English-only while the product targets Chinese
users; the reorganized `docs/` tree (B99) had no readable Chinese counterparts
except `BRANDING-ZH.md` and `docs/pgyer/*`.

**Fix.** Added a `*-zh.md` Chinese copy beside every English-only document
(17 files): `README.md`, `CONTEXT.md`, `IDEAS.md`, `TODO.md`,
`PHASE4-REVIEW.md`, `MULTI-OCR-PLAN.md`, all eight `docs/reference/` docs,
and all three `docs/archive/` docs. Each copy carries a header stating the
English original is authoritative and the translation date. The two
append-only ledgers (`FEATURES.md`, `FIXES.md`) intentionally have no copies
(faithful full translation of ~3,300 lines of historical rows would go stale
with every entry). Updated `docs/README.md` + `docs/README-zh.md` with the
convention and recorded the rule in `AGENTS.md`.

**Verified.** Link/path audit over the new `-zh.md` files (headers resolve,
relative links point at valid targets); docs-only change — no app version
bump, no code/APK build.

**Commit.** `01365ef`

---

## B99 — Reorganize docs: reference/archive split, merge review docs (no version bump)

**Problem.** `docs/` mixed active ledgers, shipped designs, completed plans and
pending proposals in one flat directory, so it was unclear what was implemented
and what was still open.

**Fix.** Moved implemented design/measurement docs to `docs/reference/`
(OFFLINE-IMAGE-SEARCH, OFFLINE_SIMILAR_PHOTO_IMPLEMENTATION_GUIDE,
OFFLINE_VISUAL_SEARCH_EXPANSION, SEMANTIC-SEARCH-CALIBRATION,
SIMILARITY-ACCURACY-STUDY, SIMILARITY-ACCURACY-BENCHMARK,
EMBEDDING-SPEEDUP-WIP, COMPRESSION-PERFORMANCE — the shipped image-search
family kept its relative cross-links by moving as one unit) and completed
plans to `docs/archive/` (ROUND2-PLAN, ROUND3-PLAN, UX-REFACTOR-PLAN).
Merged `ENGINEERING-REVIEW.md` into `docs/PHASE4-REVIEW.md` §9 (same-topic
review consolidation) and removed it. Added `docs/README.md` as the index
explaining each file's status (including which parts of
OFFLINE_VISUAL_SEARCH_EXPANSION and MULTI-OCR-PLAN remain unimplemented).
Updated navigational pointers in `TODO.md`, `FEATURES.md`, `FIXES.md`,
`archive/UX-REFACTOR-PLAN.md`, `reference/OFFLINE-IMAGE-SEARCH.md` and the
`HybridSimilarityScorer` KDoc; documented the layout rule in `AGENTS.md`.
Active ledgers (FEATURES/FIXES/TODO/PHASE4-REVIEW), living context
(CONTEXT/IDEAS), the maintained `ux-prototype.html`, and pending-decision docs
(BRANDING-ZH, MULTI-OCR-PLAN) stay at the top level. Docs/tooling-only change
— no app version bump; APK build run only to verify the touched KDoc compiles.

**Verified.** Link/path audit over `*.md`, `*.html`, `*.kt`, `*.yml` after the
move: no remaining references to the old flat paths (historical ledger prose
intentionally untouched); relative links inside `docs/reference/` still
resolve; `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL (KDoc path fix touches a source file).

**Commit.** `92cfde9`

---

## B98 — Fix inline Compare stage height in UX prototype (no version bump)

**Problem.** In `docs/ux-prototype.html`, opening a Similar photos result and
tapping Compare set `compareActive`, but both comparison photos stayed
invisible. The compare container used `flex: 1` directly inside
`.v-stage-wrap`, which is a block container (`display: block`), so its height
collapsed to ~17 px and each `.cmp-pane` to ~1.6 px even though the labels and
controls rendered. The app's `SimilarCompareContent` fills the stage
(`Modifier.fillMaxSize()`).

**Fix.** Changed `similarCompareOuterHtml()` in `docs/ux-prototype.html` so the
compare container absolutely fills the relative `.v-stage-wrap`
(`position:absolute;inset:0;display:flex`), restoring the full-height stacked
(portrait) / side-by-side (landscape) layout. Docs/prototype-only change — no
app version bump, no code/APK build.

**Verified.** Headless Chrome click-through flow (gallery photo → viewer →
Find similar → open similar result → tap Compare): compare container 294×527 px
with panes 278×257 and 278×255 px, both labels and chevron visible; landscape
toggle gives 137×518 and 135×518 px panes; `PG.selfCheck().ok === true`.

**Commit.** `83d35db`

---

## B97 — Juejin article introducing PocketGallery (no version bump)

**Problem.** Needed a Juejin-ready Chinese article introducing PocketGallery
and its local-first OCR, semantic search and safe compression design.

**Fix.** Added `docs/pgyer/juejin-article-zh.md` with publishing metadata
(title options, summary, tags, cover suggestion) plus a ready-to-paste article
embedding the 8 synthetic Chinese screenshots. The article keeps engineering
details at the level of stable design decisions (offline permission model,
sync reconciliation, separated search paths) instead of model names, sizes,
benchmarks or bug counts that may change in future versions. Linked it from
`docs/pgyer/README.md`. No Juejin account credentials or browser session are
available to publish directly; material is ready for manual paste. Docs-only
change — no app version bump, no code/APK build.

**Verified.** Docs-only check: all relative Markdown links and 8 image
references resolve; article is ~4,300 characters.

**Commit.** `32d34ec` (revised in `4d8b7d7`)

---

## B96 — Recapture Pgyer screenshots at 4K 2160×4800 (no version bump)

**Problem.** After B95 the Pgyer demo screenshots were 1440×3200, still below
the desired high-resolution quality for store/promotion display.

**Fix.** Re-ran the emulator at 2160×4800 with 840 dpi (same logical layout)
and recaptured all 8 screenshots from the `1.41.1` debug build with `zh-CN`
locale, synthetic demo photos only and a clean demo status bar. Replaced the
PNGs under `docs/pgyer/screenshots/` and updated the resolution notes in
`docs/pgyer/README.md` and `docs/pgyer/screenshots/README.md`. Docs-only
change — no app version bump, no code/APK build.

**Verified.** Docs-only check: all 8 PNGs are 2160×4800, all relative Markdown
links resolve, no stale 1440×3200/1080×2400 references remain in `docs/pgyer/`.

**Commit.** `2a8a3a5`

---

## B95 — Recapture Pgyer screenshots at 1440×3200 (no version bump)

**Problem.** The Pgyer demo screenshots added in B94 were 1080×2400, which is
too low resolution for store/promotion display.

**Fix.** Re-ran the emulator at 1440×3200 with 560 dpi (same logical layout)
and recaptured all 8 screenshots from the `1.41.1` debug build with `zh-CN`
locale, synthetic demo photos only and a clean demo status bar. Replaced the
PNGs under `docs/pgyer/screenshots/` and updated the resolution notes in
`docs/pgyer/README.md` and `docs/pgyer/screenshots/README.md`. Docs-only
change — no app version bump, no code/APK build.

**Verified.** Docs-only check: all 8 PNGs are 1440×3200, all relative Markdown
links resolve, no stale 1080×2400 references remain in `docs/pgyer/`.

**Commit.** `1d0a39f`

---

## B94 — Pgyer promotion copy and Chinese demo screenshots (no version bump)

**Problem.** Publishing PocketGallery on Pgyer needs a Chinese app intro,
a user-facing Chinese update note for `1.41.1` (`219`), and Chinese UI
screenshots that contain no real user photos or personal information.

**Fix.** Added `docs/pgyer/` with:
- `app-intro-zh.md` — Pgyer-ready app name, one-line intro, short and full
  Chinese descriptions covering offline OCR search, semantic/similar search,
  inline comparison, Link navigation, safe compression and local-only privacy.
- `release-notes-1.41.1-zh.md` — concise paste-ready update note plus the full
  Chinese changelog rolled up from `.github/release-notes/v1.41.1.md` (all
  user-visible changes since `1.35.0`).
- `screenshots/` — 8 numbered 1080×2400 PNGs (gallery, semantic search,
  search-hit highlight, OCR text selection, similar-photo groups, compare view,
  compress hub, settings) and a manifest/README.
- `README.md` — Pgyer copy/screenshot index, version metadata, privacy and
  screenshot provenance notes.

Screenshots were captured from the `1.41.1` debug build on an Android 14
API 34 arm64 emulator with `zh-CN` locale, using 32 generated synthetic demo
images (illustrations plus fake receipts/documents/notes); no real photos,
faces or personal data were used. Docs-only change — no app version bump, no
code/APK build.

**Verified.** Docs-only check: all 8 PNGs are 1080×2400, all relative Markdown
links resolve, version references match `versionName = "1.41.1"` /
`versionCode = 219`; full release-note coverage matches `v1.41.1.md`.

**Commit.** `506525c`

---

## B91 — Filename overlay setting now also applies to similarity results (1.40.3 / 217)

**Problem.** User enabled "Show filenames in search results" (with custom size
and color) and reported it did not take effect.

**Root cause.** Verified on device (1.39.3 / 1.40.1) that the text-search path
already worked: `SearchResultsGrid` draws badges on grid cells and `DetailScreen`
draws a badge on opened text-search photos. The setting failed on the
**similarity-search results** the user was testing in:
- `SimilarResultsScreen` never passed `label` / size / color to `PhotoCell`, so
  similarity result thumbnails never showed filenames.
- The opened-photo badge in `DetailScreen` required
  `!highlightQuery.isNullOrBlank()`. Starting Find similar from a gallery photo
  leaves `highlightQuery == null`, so an opened similar result had no filename
  badge. Conversely after linking out to neighbors `highlightQuery` stayed
  non-null even though the user was browsing library neighbors.
- Also, tapping the filename switch row's text did nothing; only the small
  Switch thumb/checked control handled clicks.

**Fix.**
- Added `ViewerControls.showFileNameBadge` using explicit origin state
  (`fromSearch || similarMode || neighborsMode`) instead of `highlightQuery`;
  it still hides the badge when comparison is active and respects the master
  switch. `SimilarResultsScreen` receives `fileNameDisplay` and applies size,
  color and `displayName` labels to its result `PhotoCell`s, plus a filename
  line on the pinned original card.
- The filename settings row itself is now clickable (`Switch` with
  `onCheckedChange = null` so a single tap toggles once).
- Added `ViewerControlsTest` cases for the badge rule.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL.

**Commit.** `3faa9a5`

---

## B92 — Sync no longer rescans 9,896 case-alias files forever (1.40.2 / 216)

**Symptom.** The gallery status strip showed `Syncing` indefinitely even when
no OCR/embed/object items were left, and pull-to-sync or Sync now appeared to
never finish.

**Root cause.** Confirmed on device logs: every `MediaStoreReconciler` pass
reported `scanned=9896` (and earlier 10,378) on *every* sync. The 9,896 "new"
files were already in MediaStore: the phone's FUSE storage is casefolded
(`/sdcard/DCIM/Camera` and `/sdcard/DCIM/camera` share inode 814), while
MediaStore rows for that folder carry mixed `relativePath` casings
(`DCIM/Camera/` vs `DCIM/camera/`). `findMediaDrift` grouped MediaStore rows by
exact-case `relativePath` string, so each casing group only saw its own subset
of rows and treated the other group's ~9,891 files as missing from MediaStore.
Directory candidates were also deduplicated with a case-sensitive `Set`, so the
same inode was listed twice under two keys. Every sync then submitted 9,896
paths to `MediaScannerConnection` in 83 sequential batches (up to 30 s timeout
per chunk), keeping `repo._syncing` / `GalleryViewModel.syncing` true for many
minutes — and never converging, so the next sync repeated it.

**Fix.**
- `findMediaDrift` now groups both MediaStore rows and directory listings by
  case-insensitive `dirGroupKey` (merging listing keys that differ only in
  case) and matches filenames case-insensitively before checking `fileExists`
  for ghosts. Duplicate path keys in `unscanned` and duplicate ghost ids are
  removed.
- `MediaStoreReconciler` deduplicates candidate directories case-insensitively
  so the casefolded folder is listed once, not twice per pass.
- Added a per-process rescan cooldown (`selectPathsToScan`, 15 min, tracked in
  `MediaStoreIndexer.lastScanAttemptMs`): files that MediaScanner refuses to
  index (hidden ancestor, unsupported/corrupt format) are never re-submitted on
  every sync. Tightened chunk timeout to 12 s with a total 45 s scan time budget
  per sync pass so bulk imports cannot hold the syncing indicator forever;
  remaining paths resume on a later sync.
- Added regression tests in `MediaDriftTest` for mixed-case `relativePath`
  groups, case-alias duplicate listings, real ghost/new file separation, and
  scan cooldown pruning.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL. On-device sync check recorded after install.

**Commit.** `73b6959`

---

## B90 — Expanded Advanced settings visibly belong to the Advanced row (1.40.1 / 215)

**Problem.** After B89 grouped Advanced into four labelled cards, the collapsed
"Advanced" header stayed in its own standalone white `SettingsCard` and the
four expanded groups rendered below it as independent top-level sections with
the exact same grey uppercase `SectionLabel` style used by `Indexing`,
`Compression` and `Permissions` elsewhere on Settings. Once expanded, nothing
visually tied the four groups to the Advanced row above them.

**Fix.** The Advanced row and its expanded content now live in one shared
tinted container (`Surface` with `surfaceVariant` fill, 1 dp `outlineVariant`
border and 24 dp corners). The header row sits inside that container with a
subtitle summarizing its scope, a primary-tinted icon tile and chevron, and a
soft `primaryContainer` highlight + bottom divider while expanded. Inside the
well, each group heading uses a primary-color bold label (`AdvancedGroupLabel`)
instead of the top-level grey `SectionLabel`, and each group renders as an
opaque white `SettingsCard` nested inside the tinted well. Collapsing Advanced
leaves the same compact single-row card as before. Added
`settings_advanced_summary` in all four locales and updated
`docs/ux-prototype.html` to match.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL.

**Commit.** `5104bf1`

---

## B89 — Advanced settings grouped into cards; filename style panel (1.39.3 / 213)

**Problem.** Settings → Advanced put ~18 unrelated rows inside one single flat
card. The filename overlay (added in F99) was three loose flat rows — a
switch row followed by two iconless/indented rows repeating size and color
captions plus eight cramped rectangular swatches — so the section looked messy
and lacked context.

**Fix.**
- Expanded Advanced now renders four separate grouped cards under muted
  `SectionLabel` headers instead of one long flat list: **Search & results**
  (result limit + filename overlay), **Dock & gestures**, **Compression & OCR**
  and **Index & maintenance** (models, rebuild index, restore defaults). First
  rows in each card omit their top hairline via a `dividerAbove` flag on the
  custom rows and `ModelRows` model rows.
- The filename overlay controls moved out of `SettingsScreen` into
  `SearchFileNameSettings.kt` as one `SearchFileNameSettingsSection`: a clean
  switch row (with a shorter caption) and, when enabled, one inset rounded
  panel containing a live preview tile showing the exact badge at the chosen
  size/color, a compact size slider without redundant caption text, and a
  2×4 grid of 44 dp-target circular color swatches with a ring + contrast-aware
  checkmark on the selected color.
- Removed dead size/color caption strings and added group header + preview
  strings in all four locales; updated `docs/ux-prototype.html` Advanced
  section to match the grouped cards and interactive filename preview.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL (`LocaleParityTest` green).

**Commit.** `9bbba7e`

---

## B88 — inline similar comparison and clear exit labels (1.39.2 / 212)

**Symptom.** Follow-up to B86 and F101 (neither had reached the test phone,
which was still on 1.38.0 with the "Exit viewer" button and similarity score
chip). F101's comparison was a separate static screen: to compare the next
similar result you had to leave it, swipe to the next result and tap Compare
again. Its "Compare" chip duplicated actions in the top bar, and the exit-all
button's action did not match its label: "Exit search" merely popped the
viewer back to the still-active search results, and on the similar-results
grid the exit button disappeared when the trail depth reached 0.

**Fix.**
- Similar-photo detail top bar is now only Back, position counter and the OCR
  overflow menu: no exit chip, no similarity percentage chip, and no Link icon
  (`ViewerControls.showNeighborsLink` is false in `similarMode`).
- Bottom bar's first action on a similar photo is now **Compare** / **对比**
  (`viewer_compare_label`) instead of the active "Find similar" button that
  duplicated Back-to-grid. It toggles inline `SimilarCompareContent` in place
  (replacing the separate `OriginalCompareScreen`): the source photo stays
  pinned while the result pane uses the viewer's own `HorizontalPager`, so
  swiping, chevron buttons or keyboard/next controls flip through similar
  results side by side with the original. Layout is stacked in portrait and
  side by side in landscape (`compareSideBySide`); panes support pinch zoom
  and double-tap reset. Back or system Back exits comparison first, then
  returns to the similar grid on the next Back.
- All four locales drop the `viewer_exit_viewer` key in favor of
  `viewer_back_to_gallery` ("Back to gallery" / "返回相册" / "返回相簿") and
  remove the dead F101 strings; the label rule is `ViewerControls.exitAction`
  (`EXIT_SEARCH` or `BACK_TO_GALLERY`, never "Exit viewer").
- `SimilarResultsScreen` always shows its top-right exit button with that
  label. Its action now matches the label: `MainActivity.onExitToGallery`
  clears the back stack to the Photos root tab; for "Exit search" it also
  bumps `searchResetTick` so `SearchScreen` resets the retained query session
  on next visit.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL (`ViewerControlsTest`, `LocaleParityTest` updated/green). Device
manual gesture check pending.

**Commit.** `9a7ade9`

---

## B87 — sync repairs stale MediaStore rows and scans unscanned files (1.39.1 / 211)

**Symptom.** After a batch of glasses photos in a folder was replaced/renamed
outside MediaStore (file-manager or PC copy/move), Sync now still reported no
changes and the gallery showed the newest photo plus thumbnails from the
previous batch from position 2 onward that could not be opened in the viewer.

**Root cause.** MediaStore itself was stale: it kept hundreds of image rows
whose backing files no longer existed on disk (thumbnails still served from
MediaStore's thumbnail cache, so grid cells looked normal while full-size
decode failed), and the new files on disk had never been scanned into
MediaStore. Room matched MediaStore's stale rows exactly, so `planSync` saw
zero drift and reported "up to date" — B84 reconciled Room against MediaStore,
but nothing reconciled MediaStore against the filesystem.

**Fix.** Added `MediaStoreReconciler` and pure `findMediaDrift` (`MediaDrift.kt`).
Before diffing against Room, sync lists MediaStore image directories plus
immediate subfolders of `DCIM/` and `Pictures/` once (skipping hidden,
blocklisted and `.nomedia` folders; never walking all of shared storage), and
only for directories whose listing succeeded: files on disk missing from
MediaStore are handed to `MediaScannerConnection` (chunked, with a 30 s timeout
per chunk), and MediaStore rows whose file is confirmed absent on disk are
deleted from MediaStore via `contentResolver.delete` (and excluded from the
store snapshot even if a delete fails, so Room's ghost rows cascade-delete via
`planSync` too). Sync then re-queries MediaStore and runs the unchanged `planSync`
merge. Failed directory listings are omitted from the check and can never mark
healthy rows as ghosts. Added `MediaDriftTest` for ghost + replacement overlap,
partial replacement, stale-listing safety, case-only names, and image filtering.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL. Device verification of sync + opening photos pending below.

**Commit.** `38821b7`

---

## B86 — similar-result detail drops exit/similarity chrome; exit label renamed (1.38.1 / 209)

**Problem.** In the individual similar-photo viewer, the top bar showed the
exit-all chip ("Exit viewer" when opened from the gallery) and the similarity
percentage chip, cluttering the compact detail view. Elsewhere the exit-all
action still read "Exit viewer" instead of describing where it returns.

**Fix.** `ViewerControls.showExitAll` now hides the shortcut while a similar
photo detail is open (it stays on the similar-results grid, where its label is
"Exit search" for search-origin flows and the renamed "Back to gallery" for
gallery-origin flows). The similarity score chip was removed from the viewer
top bar. `viewer_exit_viewer` was renamed to "Back to gallery" ("返回相册" /
"返回相簿") in all four locales.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL.

**Commit.** `8cb3591`

---

## B85 — sync hint copy now describes full reconciliation (1.37.1 / 207)

**Problem.** After B84 replaced the checkpoint-based incremental scan, the
Settings → Sync now row still said "增量扫描：跳过已索引且未变化的照片"
("Incremental: skips indexed photos that have not changed"), which no longer
matched how sync works.

**Fix.** Updated `settings_sync_hint` in all four locales to state that sync
compares all photos and picks up new, renamed, moved and deleted ones.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL (`LocaleParityTest` green).

**Commit.** `0a2118c`

---

## B84 — full MediaStore reconciliation catches renames, moves and late inserts (1.35.5 / 204)

**Symptom.** After the phone's gallery renamed/moved a large batch of photos
(~483 glasses product shots in one folder), PocketGallery kept the old rows:
`Sync now` and pull-to-sync reported nothing, and the renamed photos could
not be found or browsed reliably. Photos inserted into MediaStore with a
`DATE_MODIFIED` older than the last sync were skipped as well.

**Root cause.** The incremental sync selected only rows with `_id > maxIdSeen
OR date_modified >= maxModifiedSec`. A gallery rename/move keeps the same
`_id` and file `DATE_MODIFIED`, and MediaStore can assign `_id`s below the
checkpoint to rows whose `DATE_MODIFIED` predates it — both are invisible to
that window, so neither renames/moves nor late inserts were ever re-read.

**Fix.** `MediaStoreIndexer.sync()` now reconciles every sync: a light scan of
all image rows (`_id`, `relative_path`, `_display_name`, `date_modified`,
`size`) is diffed against paged light `photos` rows by the new pure
`planSync`. New ids, path/name changes, size changes and real modified-date
changes are fetched as full rows and merged (renames/moves keep OCR state and
capture dates; only real content changes void them). Rows moved into a
blocklisted/`.nomedia` folder are removed; missing rows are removed only when
the store scan completed; videos keep being dropped. Checkpoint fields are
still persisted for compatibility but no longer gate the scan. Compressed
rows keep the 1 s date-skew tolerance. Added `SyncDiffTest` for renames,
moves, late inserts, deletions, hidden folders, failed scans and tolerance.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL.

**Commit.** `bfa88db`

---

## B83 — one-tap exit from deeply nested search / viewer roaming (1.35.4 / 203)

**Symptom.** Roaming from search results into adjacent photos, Find similar,
similar results and back into neighbors pushes one frame per hop onto
`ViewerTrail`. With deep nesting, Back only pops one level at a time, so
leaving the search required many presses.

**Fix.** `ViewerTrail.clear()` now reports whether any frames were present;
`DetailViewModel` exposes an observable `trailDepth` and `exitAll()` that
clears the whole trail. `ViewerControls.showExitAll(trailDepth)` gates a new
one-tap "退出搜索 / Exit search" (or "退出浏览 / Exit viewer" outside search)
chip in the viewer top bar and an action in the similar-results top bar. It
appears only while the trail is non-empty, clears every frame and pops the
viewer route in one tap; normal Back still pops a single level. Strings added
in all four locales; `ViewerControlsTest` and `ViewerTrailTest` cover the
shortcut visibility and clear semantics.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL (all unit tests, including `ViewerControlsTest` and
`ViewerTrailTest`, and `LocaleParityTest`).

**Commit.** `e21003d`

---

## B82 — task ETA rate window and refresh throttle stop rapid flicker (1.35.3 / 202)

**Symptom.** After the 10x semantic indexing speedup (~50 photos/s), the
background-task dialog's "estimated time left" jumped between minute values
within seconds, making it look unreliable.

**Root cause.** `TaskEta.kt` kept a rolling window of only 10 photo completions
(`RECENT_ETA_WINDOW = 10`). At 50 photos/s that was 0.2 s of samples, so
per-worker scheduling jitter and DB progress polling swung the instantaneous
rate widely on every recomposition; whole-minute rounding then flipped the
displayed ETA back and forth across minute boundaries.

**Fix.** `recordTaskEta` now keeps a rate baseline spanning at least 10
completions *and* 4 s of wall time (`ETA_WINDOW_MS`), and `estimateRemainingMs`
requires a 500 ms minimum span before showing an estimate. Added
`TaskEtaTracker` / `updateTaskEtaTracker` so `rememberTaskEtaMs` only lets the
formatted ETA text change once per 5 s (`ETA_REFRESH_MS`). Fast scans average
over ~200 photos instead of 10; a slow first photo still rolls out after 10
completions (B78). Added `TaskProgressTest` cases for fast-scan window span,
minimum span, and refresh throttling.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL (464 tests, 0 failures, incl. 3 new `TaskProgressTest` cases).

**Commit.** `b4c274e`

---

## B81 — single-fd, single-pass image decode crosses 10x semantic indexing speedup (1.35.2 / 201)

**Symptom.** B80's 136x136 INT8 vision model reached 46.4 photos/s (21.5 ms/photo),
just short of the 10x foreground target (50 photos/s / 20 ms/photo from the
5.0 photos/s baseline). Stage timing showed decode accounting for ~60% of
per-photo CPU work, with two MediaStore `openInputStream` calls and a full
aspect-ratio `Bitmap.createScaledBitmap` before the center crop.

**Fix.** `OnnxEmbeddingEngine.decodeAndPreprocess` now opens one seekable
`ParcelFileDescriptor` (`openFileDescriptor`), decodes JPEG bounds and the
subsampled bitmap from that single fd (with a `readBytes()` fallback for
stream-only URIs), then maps the center-crop rectangle into subsampled bitmap
coordinates and crop+scales straight to `inputSize x inputSize` in a single
Skia `Matrix` pass before `normalizeArgb`. No model or preprocessing-contract
change, so `MODEL_VERSION` stays `mobileclip-s0-136-v7`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug assembleProfiling`
— BUILD SUCCESSFUL. On-device 60 s foreground measurement: 3056 photos in
60 s = **50.9 photos/s (19.6 ms/photo), 10.2x the 5.0 photos/s baseline**,
thermal status 0, no decode/embedding failures. Threshold calibration on
11k v7 rows remains close to the v6 baseline (median top1 0.8215 vs 0.8327,
share >= 0.78: 63.7% vs 64.9%).

**Commit.** `cf3764a`

---

## B80 — 136x136 static INT8 vision model cuts semantic indexing to ~22 ms/photo (1.35.1 / 200)

**Symptom.** B77's shared-session concurrent workers reached ~13 photos/s
(~75 ms/photo foreground) but the 10x speedup goal (50 photos/s) remained out
of reach: the bundled 45 MB fp32 MobileCLIP-S0 vision tower at 256x256 was
compute-bound at ~19 photos/s inference-only.

**Root cause.** At 256x256 the vision encoder spends ~63 ms/photo in fp32
inference alone; image resolution dominates Conv/MatMul FLOPs, and the fp32
weights saturate all four big CPU cores.

**Fix.**
- Replaced the bundled vision model with a 136x136 static INT8 (QDQ) MobileCLIP
  vision tower (13.68 MB vs 45.54 MB), keeping the 512-dim output and the same
  text tower/tokenizer. `ImagePreprocessor.INPUT_SIZE` and
  `EmbeddingFingerprint.INPUT_SIZE` are now 136; the fingerprint includes
  `inputSize` so previously imported custom bundles keep their recorded input
  size and are invalidated rather than run at the wrong resolution.
- `MODEL_VERSION` bumped to `mobileclip-s0-136-v7` so rows written by the fp32
  256 model are recomputed; `ClipModelStore` validates new imports against
  `BUNDLED_INPUT` and persists the input size per custom bundle.
- Updated custom-model hint strings in all four locales and
  `scripts/calibrate-similar.py` default model version.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL (incl. new fingerprint input-contract tests and updated
`ImagePreprocessorTest`). On-device 60 s foreground measurement: 2785 photos
embedded in 60 s = **46.4 photos/s (21.5 ms/photo)**, ~9.3x the B77 baseline
(5.0 photos/s), with thermal status 0 and healthy unit-norm vectors; no
degenerate-embedding errors. Cosine agreement of the INT8 136 model against the
fp32 source at 136x136 is 0.92–0.97 on synthetic inputs; similar-photo
threshold calibration should be re-run on real photo pairs.

**Commit.** `c371230`

---

## B79 — record private-info commit rule (no version bump)

**Problem.** The project had no standing rule against committing private
details, so device identifiers and local/private paths could slip into history
before publishing the repository.

**Fix.** Added the rule to `AGENTS.md` and `references/code-and-refactoring.md`
(playbook bumped to **0.7.1**): never commit private info unless clearly
requested; intentional public app identity such as the About author name and
project URL remains allowed. Durable docs-only change — no app version bump,
no APK build.

**Verified.** Docs/rule text updated consistently; no code change.

**Commit.** `bfbf72e`

---

## B78 — task ETA uses recent photos instead of the whole task (1.33.11 / 197)

**Symptom.** The background-task dialog's OCR, semantic-index and object
detection ETA stayed wildly overestimated for a long time when the first photo
of a task took unusually long, because the average included that outlier for
the rest of the run.

**Root cause.** `rememberTaskEtaMs` divided total elapsed time since the task
started by all completions since then (`estimateRemainingMs(elapsed / done)`),
so a single slow initial photo kept inflating per-photo time no matter how
fast later photos were.

**Fix.** Added `TaskEta.kt` with a rolling window of the last 10 photo
completions: each progress update records `(done, timestamp)` and trims older
samples beyond the window, so the ETA is based on the recent completion rate.
The old whole-run sample and its 5-second minimum were removed; an estimate
appears once two recent completions span a positive interval. Pure state
updates and estimation are unit-tested (`TaskProgressTest`).

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL (447 tests, incl. expanded `TaskProgressTest` cases for the
recent-photo window and ETA reset). Release installed on a reference Android 13 phone.

**Commit.** `d1504b5`

---

## B77 — semantic indexing speedup (1.33.10 / 196)

**Symptom.** Semantic (CLIP) indexing ran at ~5 photos/s with the app in the
foreground (~200 ms/photo: 40 ms decode + 160 ms inference) and ~3.4 photos/s
screen-off. A 10k-photo backlog took ~35–50 minutes and every scan paid ~1.1 s
of setup before the first embedding.

**Root cause.** One sequential worker (`workerCount() = 1`) ran a NO_OPT ONNX
session with 2 intra-op threads (inference harness: 106 ms/photo; ALL_OPT
4 threads: 63 ms/photo). Additional 45 MB sessions duplicated weights and
thrashed caches. Each scan also decoded/validated every stored embedding for
the legacy degenerate-row purge and re-queried pending ids with LIMIT/OFFSET
(9 pages over 28k photos = 721 ms).

**Fix.**
- Shared-session concurrency: one scan engine (1 intra-op thread per call,
  `supportsConcurrentRuns = true`) feeds a pool sized from cores/RAM
  (`EmbeddingConcurrency.scanWorkers`; 8 workers on the 7-core test phone),
  instead of one 45 MB session per worker.
- ONNX Runtime `ALL_OPT` graph optimization with NO_OPT fallback for custom
  models; `embedImage` runs on `Dispatchers.IO` so `Dispatchers.Default`'s
  cores-1 cap no longer throttles the pool.
- Embedding runs before writing the row and clearing failures in one Room
  transaction (`saveEmbedding`); per-photo debug logging removed.
- One-time degenerate-row sweep (persisted `embedding_purge_version` setting);
  pending ids load with keyset pagination (`pendingPhotoIdsBefore`).
- Thermal policy for wide pools (`ThermalPolicy.batchBudget`, parked surplus
  workers via `ThermalGovernor.awaitTurn` / `ParallelBatch(parkSurplus=true)`):
  LIGHT halves the pool instead of collapsing to 1 worker, MODERATE keeps 2
  with a short cooldown, SEVERE/CRITICAL keep the old cooldown/pause. Output
  equivalence of ALL_OPT vs NO_OPT verified on device (`cos=0.9999999`,
  `maxdiff=0`), so the index fingerprint/model version is unchanged.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` —
BUILD SUCCESSFUL (446 tests, incl. new `EmbeddingConcurrencyTest` and
`ThermalGovernorTest` batch-policy/parking cases). Device (Xiaomi
the reference phone, 7 cores, 12 GB): setup 1093 ms → 162 ms; steady indexing
~10.7–14.9 photos/s foreground (67–93 ms/photo, 2.1–3.0× baseline) and
~12.9 photos/s screen-off (3.7× baseline); 3-minute sustained run 2040 photos
at 11.35 photos/s, thermal status 0. **Not 10×**: the fp32 MobileCLIP-S0
vision tower alone caps at ~16–20 photos/s inference-only on this CPU.
Quantization (ORT QDQ INT8: 49 ms vs 63 ms, cos 0.92), FP16 (49 ms, cos
0.999996), XNNPACK (156 ms) and NNAPI (No accelerator, CPU fallback) were
measured and rejected; details and next steps in
`docs/reference/EMBEDDING-SPEEDUP-WIP.md`.

**Commit.** `a827638`

---

## B76 — PaddleOCR still too slow; switch to PP-OCRv6 tiny with 32px compact-head inference (1.33.9 / 195)

**Symptom.** OCR of dense screenshots still took ~2–3 s on the test phone
(a reference Android 13 phone) even after B75, and ~5 s on the earlier baseline. Users
need at least a 10× speedup while staying on offline PaddleOCR.

**Root cause.** B75 batched crops and widened the session threads, but the
PP-OCRv5 mobile recognizer (4.1M parameters, 48-px input) still does ~4.4 GFLOP
per 4-crop batch and outputs a full `[batch, timesteps, 18385]` probability
tensor; copying and CTC-scanning that tensor in Kotlin added another
40–110 ms per dense screenshot. Profiling PP-OCRv6 tiny on the device showed
two more first-principles wins: ONNX Runtime 1.20 CPU/GELU kernels were slow,
and the exported graph fixed the recognition input at 48 px even though PP-OCRv6
was trained at multiple heights including 32 px.

**Fix.**
- Replaced bundled models with **PP-OCRv6 tiny** (`det.onnx` 1.8 MB,
  `rec.onnx` 4.2 MB, `dict.txt` 6904 chars): 1.5M total parameters, about 6 MB
  of assets instead of 21 MB. Detection thresholds follow the v6 config
  (`pixel 0.2`, `box 0.4`, `unclip 1.4`).
- Recognition runs at **32 px height** instead of 48 px (cleared stale
  intermediate `value_info` from the Paddle export so the height is dynamic in
  the graph; `PaddleOcrEngine` reads the fixed input height from each model, so
  imported legacy 48-px custom models still work). This cuts recognition input
  width and FLOPs by ~2.25× at unchanged training aspect ratio.
- Pre-fused the recognition graph: GELU `erf` subgraphs replaced with the fast
  QuickGELU approximation (`x·sigmoid(1.702x)`), and `ArgMax` + `ReduceMax`
  are exported per timestep (`ctc_probs`/`ctc_indices` `[batch, T]`) instead of
  returning the huge class-probability tensor; the engine decodes indices
  directly, cutting copy+CTC from 30–75 ms to under 2 ms. Standard 3-D CTC
  custom models remain supported.
- Upgraded ONNX Runtime from **1.20.0 to 1.32.0**, which cut CPU kernel time for
  the same tiny graph by ~15–25% on this phone. Preprocessing (`detTensor`,
  `recBatchTensor`) now precomputes x/y interpolation maps (~2× faster).
- Added a small process-wide session pool (max 2, version-keyed, invalidated on
  model import/reset, poisoned sessions discarded) so manual OCR and Compare
  OCR previews do not reload the ~6 MB models every time.
- Explored **XNNPACK**, NNAPI, QNN, INT8 QDQ/QOperator, FP16 and PP-OCRv6
  small. On this device XNNPACK was slower than ORT CPU (55 ms vs 48 ms for a
  4×949 tiny batch; static shapes and quantized QDQ also slower), NNAPI had no
  accelerator service, QNN required non-bundled proprietary HTP libs, INT8 had
  no meaningful CPU speedup, and small rec was ~3× slower than tiny. CPU
  4-thread EP is kept.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL. Unit tests cover 32-px preprocessing, batch padding equivalence,
ArgMax/CTC decoding and v6 attribution. On-device harness (same ORT 1.32 on
old/new models, 4 dense screenshots): old PP-OCRv5 pipeline 1.40–2.30 s vs new
PP-OCRv6 tiny pipeline 0.17–0.25 s; full engine calls including image decode
0.19–0.29 s warm vs ~2.0–3.3 s on the previous 1.33.8 build (~10×, range
~9–13× depending on screenshot density). XNNPACK/quantization measurements are
recorded in the session notes above.

**Commit.** `6c9c86a`

---

## B75 — PaddleOCR recognition was slow on dense screenshots (1.33.8 / 194)

**Symptom.** OCR of a dense 1080x2400 screenshot took about 5 seconds on the
test phone, and scanning many screenshot-heavy photos felt very slow.

**Root cause.** Device profiling showed recognition inference dominated the
photo pipeline (>85% of total time): the detector took ~350 ms, while 61
recognized text boxes (39 kept lines) took ~4.5 s. Each recognition crop ran
one at a time with only two ONNX Runtime intra-op threads, paid per-call
overhead, right-padded only to its own width, and decoded CTC output one
float at a time through a direct `FloatBuffer`.

**Fix.** One photo now collects candidate boxes, sorts them by recognition
width, and runs groups of up to 4 in a single zero-padded `[N,3,48,W]` model
call (falling back to single crops if a batch call fails), with batches
mapped back to the original box order. Recognized widths no longer include
extra right-padding, CTC output is bulk-copied into one reusable heap array
and decoded from arrays, and each ONNX session uses adaptive intra-op threads
(half the available cores, clamped to 2–4; the phone measured faster at 4
threads than 2 or 8). Batch tensor memory is capped and cancellation still
stops between batches.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL. Added tests for batch padding/single-crop equivalence and
offset-aware CTC array decoding in `PaddleOcrProcessingTest`. Device profiling
measured ~5.0 s baseline at 2 threads and ~2.54 s with the 4-thread session
before the final batch changes; the phone was offline for a final on-device
benchmark of batched recognition.

**Commit.** `b11c3d3`

---

## B74 — Viewer opening and "Link neighbor photos" lagged on large libraries (1.33.7 / 193)

**Symptom.** Opening a photo from search results or photo details felt slow, and
using the viewer's **Link neighbor photos** action stalled for seconds on
libraries with 20k+ photos.

**Root cause.** `DetailViewModel.enterNeighbors()` called
`Container.repository.observeGallery().first()`, which read and mapped every
gallery `PhotoEntity` full row only to locate the current photo's position.
Separately, `DetailViewModel` always re-queried every requested full photo row
from Room on open even when the caller (gallery/search) had already passed the
rows in `initialPhotos`, adding latency and state churn. `ViewerPage` also
rebuilt its `ImageRequest` on every recomposition.

**Fix.** Neighbor linking now loads only the ordered gallery ids
(`PhotoDao.galleryIds()` → `GalleryRepository.galleryIds()`) and fetches full
rows lazily for a ±2-page window around the current page as the pager moves
(`DetailPages` / `DetailPageMath`). Viewer trail snapshots store photo ids
instead of full photo lists, sharing the loaded-row cache across swaps. Opening
from a caller seed that already covers the requested ids skips the redundant
Room reload (`seedCoversRequest`). `ViewerPage` remembers its `ImageRequest`
keyed by photo id/size/video flag.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL. Unit tests added in `DetailPagesTest` and `DetailStartupTest`.

**Commit.** `80d0752`

---

## B73 — Release workflow failed on re-pushed tags whose releases already existed (no version bump)

**Symptom.** The Release workflow failed for `v1.29.0`, `v1.5.0` and `v1.4.1`
with `Release v1.29.0 already exists` (and equivalents) during `Publish GitHub
release` whenever those old tags were pushed again.

**Root cause.** After a history rewrite the existing release tags were
re-pushed, which retriggered the tag-driven Release workflow for versions whose
GitHub releases already existed. The workflow built and verified every APK and
then treated an existing release as a hard error (`gh release create` guard).

**Fix.** `.github/workflows/release.yml` now checks `gh release view "$TAG"`
right after resolving the tag and skips the version check, signing, build,
verification, asset and publish steps with success when the release already
exists; the publish step also treats a race-time existing release as a
successful no-op. Added the rule to never move/re-push existing release tags
and to keep release publishing idempotent in `AGENTS.md` and the playbook's
`testing-and-verification.md` (bumped playbook to **0.6.1**). CI/tooling-only
change — no app version bump.

**Verified.** `actionlint .github/workflows/release.yml` — no errors.

**Commit.** `fd55658`

---

## B72 — CI lint failed on RestrictedApi and string-format mismatch (no version bump)

**Symptom.** The CI `build` job failed at `:app:lintDebug` with two
`RestrictedApi` errors on `MainActivity.dispatchKeyEvent` and a
`StringFormatMatches` error for `selection_object_ocr_first` (`%1$d` in
`values-en` vs `%1$s` in the default locale).

**Root cause.** The local verification gate in `AGENTS.md` ran
`testDebugUnitTest assembleDebug` but CI also runs `lintDebug`, so lint errors
in app code and locale format strings accumulated without blocking local
commits and only surfaced in GitHub Actions.

**Fix.** Marked the intentional `ComponentActivity.dispatchKeyEvent` override
`@SuppressLint("RestrictedApi")` with a comment, aligned
`selection_object_ocr_first` to `%1$d` in all four locale files (matching the
`Int` argument), added `lintDebug` to the `AGENTS.md` and `docs/TODO.md`
verification command, and added the **CI parity** rule to the playbook's
`testing-and-verification.md` (bumped playbook to **0.6.0**). CI/tooling-format
fix — no app version bump.

**Verified.** `./gradlew testDebugUnitTest assembleDebug lintDebug` — BUILD
SUCCESSFUL.

**Commit.** `de47d10`

---

## B71 — Small OCR selections were discarded right after selecting (1.33.6 / 192)

**Symptom.** After long-pressing to select a small OCR text portion (often a
single word with little or no dragging), lifting the finger could immediately
clear the selection before the user chose Copy or adjusted the handles.

**Root cause.** `ViewerPage` layers `detectTapGestures` (with only `onTap` /
`onDoubleTap`) beside the OCR selection pointer handler. Without an
`onLongPress` callback, Compose's tap detector has no long-press phase and
treats the release as a tap whenever no consumed drag move arrives; the
selection handler only consumed moves while dragging, so a stationary hold
(common for small selections) released as an unconsumed up and fired `onTap`,
which called `clearOcrSelection()`.

**Fix.** Pass a no-op `onLongPress` to `detectTapGestures` in `ViewerPage` so
long-press gestures consume their own release instead of producing a tap; the
existing OCR selection pointer handler continues to own word picking and drag
extension. Selections now remain until Copy, a later tap/Back, or another
gesture clears them.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.
Gesture behavior requires on-device confirmation after release install.

**Commit.** `5c3d422`

---

## B70 — Large compress batches chained system consent windows into an endless loop (1.33.5 / 191)

**Symptom.** After B69 (chunked `createWriteRequest`), confirming a compress
request for 10,000+ photos launched one `PermissionActivity` per 1,000-URI chunk
back-to-back — causing endless window flicker/activity churn and MIUI background
launch notifications. Trying to "fix" it by sending users to the MANAGE_MEDIA
settings page and then writing directly also failed: even with `MANAGE_MEDIA`
uid+package appops `allow` and `ACCESS_MEDIA_LOCATION` granted, direct overwrites
of non-owned photos still threw `RecoverableSecurityException`.

**Root cause (verified against AOSP `MediaProvider` `MIUI 14` and on
device).** On Android 13 `MANAGE_MEDIA` is only checked by `PermissionActivity`
to skip the consent dialog (`shouldShowActionDialog` also needs
`ACCESS_MEDIA_LOCATION`) and then call `grantUriPermission` per URI. Direct
`openFileDescriptor` / `openOutputStream` on a non-owned row does **not** check
`MANAGE_MEDIA` — it only succeeds for the owner package, holders of
`MANAGE_EXTERNAL_STORAGE` (`isCallingPackageManager`), `WRITE_MEDIA_IMAGES`
app-op holders (not user-toggleable in settings), or URIs with an active grant.
Therefore:
- Chunked `createWriteRequest` necessarily needs `ceil(N / chunk)` separate
  `PermissionActivity` launches and URI grants expire on reboot — wrong model
  for 10k–27k photo batches.
- Sending users to `ACTION_REQUEST_MANAGE_MEDIA` cannot make direct writes work.

**Fix.**
- Added `MANAGE_EXTERNAL_STORAGE` to `AndroidManifest.xml` and `AllFilesAccess`
  (`data/media/AllFilesAccess.kt`): `isGranted` (`Environment.isExternalStorageManager()`)
  and `openSettings` (`ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION` with
  package URI, fallback global list / app details).
- `ManageMediaPolicy.planWriteAccess(sampleWritable, allFilesPrompted)` (pure,
  unit-tested in `ManageMediaPolicyTest`) maps to:
  - `DIRECT` → probe passes: compress immediately with **zero** system UI;
  - `GRANT_ALL_FILES` → first failure: one dialog offering to open All-files-access
    settings (`去开启`) or cancel (`取消`, aborts cleanly);
  - `OFFER_CHUNKED_CONSENT` → returned from settings and still not writable: dialog
    shows exact batch count (`%1$d` batches of ≤1,000 URIs) with **three explicit
    choices**: `逐批确认` (`onAllFilesUseChunks` — only path that starts chunks),
    `去开启` (retry settings), `取消` (abort). Never auto-chains chunks.
- Compress tab, Photos selection compress, and Originals restore probe up to
  `WriteRequests.WRITE_PROBE_SAMPLE` (50) non-video photos with a real `rw` open
  (`Compressor.canWrite`); `ON_RESUME` while `awaitingAllFilesReturn` re-runs the
  router automatically.
- Detail compress/restore also probes `canWrite` first and writes directly when
  possible (skipping `createWriteRequest` for owned / writable items).
- `GalleryViewModel.updateWriteGrantState` probes the 50-item sample instead of
  every selected image so the estimate dialog doesn't stall on huge selections.
- Strings synced in all four locales; version bumped to `1.33.5` (`versionCode` 191).
- Device verification (Xiaomi MIUI Android 13): with `MANAGE_MEDIA` allowed but
  `MANAGE_EXTERNAL_STORAGE` default, the dialog offered All-files settings; after
  one UI toggle there and Back, all 6 test non-owned photos compressed directly
  (~97–102 KB each, 0 `PermissionActivity` launches). A 20,024-photo hub batch
  then went straight to `正在压缩 N / 20,024` in `MainActivity` with 0 system
  activity launches and was cancelled cleanly with 0 leftover notifications.

---

## B69 — Batch compress failed with "edit permission not granted" despite settings / single photo working (1.33.4 / 190)

**Symptom.** Compressing from Compress (or a large gallery selection / batch
restore) failed immediately with `selection_write_denied` ("edit permission is
not granted"), while Settings showed Manage media granted and compressing a
single photo in the viewer worked.

**Root cause.** Two compounding problems in the `createWriteRequest` batch flow:
1. **Binder / ClipData overflow.** Without the silent path, batch confirm packed
   every candidate URI into one `MediaStore.createWriteRequest` `PendingIntent`.
   MediaProvider embeds all URIs in a single `ClipData` on the consent intent;
   launching a PendingIntent for thousands of items exceeds the ~1 MB Binder
   transaction budget, so `IntentSender.send` throws `SendIntentException` and
   AndroidX `ActivityResultRegistry` surfaces `RESULT_CANCELED` — which the UI
   mapped to "edit permission not granted" in milliseconds without any dialog.
   Single-photo (`1` URI) and Settings never hit this size cliff.
2. **Self-cancelling chunk PendingIntents.** Chunking and pre-creating all
   `PendingIntent`s up front made every multi-chunk batch fail deterministically:
   MediaProvider creates every write request with fixed `requestCode = 42`, the
   same target component/action (`com.android.providers.media.module/
   .PermissionActivity`), and `FLAG_CANCEL_CURRENT | FLAG_IMMUTABLE` (confirmed
   via `dumpsys activity intents`). Each later `createWriteRequest` cancelled
   the earlier chunks' unsent PendingIntents; launching chunk 1 then threw
   `SendIntentException` (`IntentSender is dead`) within ~4 ms → `RESULT_CANCELED`.

**Important on-device finding (MIUI Android 13).** An early revision tried
skipping `createWriteRequest` when `MediaStore.canManageMedia` and
`ACCESS_MEDIA_LOCATION` were both granted. On-device verification proved this
**breaks non-owned photos**: `canManageMedia()` returned `true` and no
`PermissionActivity` started, yet `openOutputStream(uri, "wt")` threw
`RecoverableSecurityException` for non-owned screenshots (`0 成功 · 2 失败`).
On this ROM, write access to non-owned items is granted through the
`createWriteRequest` consent (`PermissionActivity`), which resolves silently /
instantly when `MANAGE_MEDIA` is granted. Therefore the consent request itself
is kept; it is only chunked and sequenced properly.

**Fix.**
- `WriteRequests` (`data/media/WriteRequests.kt`) caps each consent chunk at
  `MAX_URIS_PER_REQUEST = 1000` URIs (keeps `ClipData` well below the ~1 MB
  Binder budget and under Android 16's 2000-URI cap), unit-tested in
  `WriteRequestsTest` (boundaries, empty input, 27k-URI batches).
- Compress (`confirmCompress`), Gallery selection (`confirmCompressSelection`),
  and Originals restore (`requestRestore`) now track remaining chunk **IDs**
  (`ArrayDeque<List<Long>>`) and call `repo.prepareWrite(nextChunk)`
  **lazily, only after the previous chunk's dialog returns `RESULT_OK`** —
  never pre-building sibling `PendingIntent`s. A shared
  `repo.prepareWrite(ids: List<Long>)` (plus `prepareWrite(id: Long)` overload
  for single-item calls) builds `MediaStore.createWriteRequest` for one chunk.
- Preparation or chunk-launch failures surface `selection_write_failed` with
  the underlying exception message instead of being conflated with user denial
  (`selection_write_denied`). Removed temporary diagnostic `Log` calls.
- Version bumped to `1.33.4` (`versionCode` 190).

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.
On-device (`<phone-ip>:5555`, MIUI Android 13, signed release `1.33.4`):
two non-owned WeChat screenshots selected in Photos → Compress failed before
the final fix (`RecoverableSecurityException` when bypassing consent) and with
this build completed with **压缩完成：2 成功 · 0 失败**; logcat shows
`PermissionActivity` (`create_write_request`) auto-granting and closing in
~190 ms without user interaction. Multi-chunk PendingIntent cancellation is
avoided structurally by lazy per-chunk creation and covered by
`WriteRequestsTest`.

**Commit.** `6febbb1`

---

## B68 — Hand-pick cancel still landed on Photos instead of Compress (1.33.3 / 189)

**Symptom.** Following up on B61 (`96d1f1f`) and B64 (`2b7fe03`): after tapping
**Hand-pick photos** on the Compress page, cancelling selection with X or system
Back still returned to the gallery (Photos tab) instead of Compress.

**Root cause.** `selectionFromCompress` was set to `true` before switching
`tab` to `Tab.Photos`, but `onSelectionModeChanged(false)` in `MainActivity`
cleared it. `GalleryScreen` composes on the Photos tab while `GalleryViewModel`
still reports `selectMode = false` and its `LaunchedEffect(state.selectMode)`
immediately calls `onSelectionModeChanged(false)` — before the separate
`LaunchedEffect(enterSelectionTick)` enters selection mode. That initial false
report wiped `selectionFromCompress`, so the later cancel callback saw `false`
and stayed on Photos. (Disabling the route `BackHandler` in B64 never addressed
this flag wipe.) The prototype also left `selectFromCompress` set when
navigating via `gotoRoot` and popped pushed screens before handling selection on
Escape.

**Fix.** Replaced the ad-hoc boolean with a pure, unit-tested
`HandPickReturnTracker` (`ui/gallery/HandPickReturnTracker.kt`): only the end of
an already-active selection session (`selectionActive && !active`) clears the
flag on non-cancel exits, while `onCancelled()` consumes the flag and returns
`true` to switch `tab` to `Tab.Compress` (and `false` to stay for ordinary
selections). Dock tab switches reset it. Prototype `gotoRoot` now resets
`selectFromCompress` (with `choosePhotos` setting it after `gotoRoot`), and
Escape handles active selection before popping routes. Added
`HandPickReturnTrackerTest` regression tests.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL (5/5 new tests pass).

**Commit.** `7d2303d`

---

## B67 — Playbook lacked a rule for pending vs. empty UI and programmatic fills (no version bump)

**Problem.** The playbook's UI/UX reference had no durable principle stopping
agents from rendering settled empty/"not found" states while async or debounced
work for the current input was still pending (leading to empty-template-then-
results flicker), nor for caret placement after programmatic field fills.

**Fix.** Updated `.agents/skills/app-dev-playbook/references/ui-ux.md` with the
**pending is not empty** rule (decoding table row, heuristic 12, anti-patterns)
and heuristic 13 for programmatic input fills; bumped the playbook to **0.5.0**
and recorded it in its `CHANGELOG.md`. Tooling/docs-only change — no app
version bump, build, or device install required.

**Verified.** Playbook files reviewed; `version` frontmatter and changelog
entry match (0.5.0).

**Commit.** `8dbc9a3`

---

## B66 — Search flashed "No photos match" before results arrived (1.33.2 / 188)

**Symptom.** Typing a query (or picking a recent search) briefly showed the
settled empty state "No photos match …" and then popped in results, which felt
broken and made the search look like it had failed first.

**Root cause.** The search screen rendered whichever `FusedSearchResults` was
currently emitted. The results flow only emitted after the debounce and the
database query finished, while its initial value was an empty result set, and
the UI had no notion of "pending" versus "settled empty". Any input during the
debounce/query window was therefore indistinguishable from a finished empty
search.

**Fix.** Replaced the results-only flow with
`SearchResults.snapshots` (`SearchSnapshot(query, results, loading)`): a
non-blank query emits a loading snapshot immediately before the debounce, a
blank query settles to idle without hitting the index, and background index
refreshes update results in place without a loading flip. Added pure
`searchPhase(query, snapshot)` so the screen reaches `Empty` only when the
settled snapshot belongs to the exact current query; stale/loading snapshots
map to `Loading`. `SearchScreen` now renders an animated skeleton + spinner
`SearchLoading` placeholder during `Loading` (never the empty state first),
and the prototype simulates the same pending delay. Added `search_searching`
in all four locales, rewrote `SearchResultsTest` and added `SearchPhaseTest`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug --offline` — BUILD SUCCESSFUL
(419 tests; `SearchResultsTest`, `SearchPhaseTest`, `LocaleParityTest` green).

**Commit.** `27e4c2a`

---

## B65 — Tapping a recent search put the caret at the start of the field (1.33.1 / 187)

**Symptom.** Tapping an entry in Recent searches filled the keywords into the
search field but left the text cursor at the first character, so editing the
query started from the wrong end.

**Root cause.** `SearchField` bound a plain `String` to `BasicTextField` and
history taps only replaced the ViewModel query text; the field state had no
explicit caret position, so the programmatic fill reset the selection to 0.

**Fix.** The field now owns a `TextFieldValue` with an explicit selection.
History picks build a value whose selection is `TextRange(entry.length)` (end
of the keywords), while user edits and external syncs preserve their own
selection; external query changes (reset) also land at the end. Prototype
`setQuery` focuses the input and sets the caret to the end after a history
fill.

**Verified.** `./gradlew testDebugUnitTest assembleDebug --offline` — BUILD SUCCESSFUL.

**Commit.** `0f48142`

---

## B64 — Back during hand-pick stayed on Photos instead of cancelling to Compress (1.32.2 / 185)

**Symptom.** After **Hand-pick photos** from the Compress page, pressing the
system Back gesture did not cancel selection/return to Compress (only the X
button did); the prototype also left the user on Photos when cancelling.

**Root cause.** Two gaps: (1) the interactive prototype's
`exitSelection()` only cleared the selection and stayed on Photos — the
prototype never tracked that hand-pick had started from Compress; (2) the
route-level `BackHandler` in `MainActivity` was not explicitly disabled while
selection mode owned Back, so in pushed/non-Photos states it could outrank the
selection handler instead of cancelling selection and returning to Compress.

**Fix.** Disabled the route `BackHandler` while `selectionMode` is true so the
selection handler always owns Back: it calls `cancelSelection()`, which notifies
`onSelectionCancelled()` (returning to `Tab.Compress` for hand-pick) before
clearing selection. Prototype `choosePhotos`/`exitSelection` now track
`selectFromCompress` and return to the Compress screen on cancel.

**Verified.** `./gradlew testDebugUnitTest assembleDebug --offline` — BUILD SUCCESSFUL.

**Commit.** `2b7fe03`

---

## B63 — Compress ways were still one selector and "Compress all" survived conditions (1.32.1 / 184)

**Symptom.** B60 still presented Manual, All and By conditions as one card of
radio options, and once a condition was selected the "Compress all eligible"
option could still be reached (the primary button became "Compress all" when
that way was active). The all-photos shortcut remained visible next to a
narrowed batch and was easy to mis-tap.

**Root cause.** `CompressWaysCard` kept a single `CompressWay` radio state that
conflated "manual" (a navigation action), "all" (an unfiltered batch) and
"conditions" (a configured batch); the All way row was always rendered and the
action card derived its primary button from the selected way.

**Fix.** Removed the `CompressWay` state entirely. The ways card now renders
three independent rows: **Manual pick** (navigation), **Compress all eligible**
(direct action with count + Compress pill, shown only via
`showCompressAllWay(conditionsActive, candidateCount)`), and **By conditions**
(expandable row with short condition summary). `CompressActionCard` has a
single primary button for the current conditions batch and never renders a
"Compress all" alternative. Conditions moved from a separate card into an
inline `ConditionsPanel` under the third row. Prototype and all four locales
updated; tests cover `showCompressAllWay`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug --offline` — BUILD SUCCESSFUL.

**Commit.** `ac6f872`

---

## B62 — Compress estimation could feel frozen before the popup (1.31.3 / 182)

**Symptom.** Tapping the Compress action could briefly freeze the UI before the
estimate dialog appeared on large batches.

**Root cause.** `CompressViewModel.requestCompressIds` filtered candidates with
`it.id in ids` (a linear scan per id) and ran `CompressEstimator.of` on the
main thread before setting `confirmState`, delaying the next frame.

**Fix.** Extracted pure `CompressHubCalc.estimateBatch` (set-based lookup,
linear in candidates) and moved it to `Dispatchers.Default`. The ViewModel now
exposes `estimateLoading` and can cancel an in-flight estimate;
`CompressScreen` shows a delayed, cancellable **Calculating compression
estimate…** progress dialog (`rememberDelayedFlag` avoids flashing on fast
computations) before the estimate popup. Added `compress_estimate_calculating`
in all four locales, `estimateBatch` tests, and prototype parity.

**Verified.** `./gradlew testDebugUnitTest assembleDebug --offline` — BUILD SUCCESSFUL.

**Commit.** `b7f3b2b`

---

## B61 — Cancelling Compress hand-pick left the user on Photos (1.31.2 / 181)

**Symptom.** Tapping **Hand-pick photos** on the Compress page and then
cancelling selection (X or Back) stranded the user on the Photos tab instead of
returning to Compress.

**Root cause.** `MainActivity` only switched `tab` to Photos with
`enterSelectionTick`; `GalleryScreen` cleared selection silently without
telling the host where selection had been entered from.

**Fix.** Added `selectionFromCompress` in `MainActivity` and an
`onSelectionCancelled` callback to `GalleryScreen`, invoked before
`clearSelection()` from both the X button and the selection BackHandler. When
the selection came from either Compress entry point, cancelling switches back
to `Tab.Compress`; other selection uses keep their existing behaviour.

**Verified.** `./gradlew testDebugUnitTest assembleDebug --offline` — BUILD SUCCESSFUL.

**Commit.** `96d1f1f`

---

## B60 — Compress ways mixed method with conditions and offered a mis-tappable "Compress all" (1.31.1 / 180)

**Symptom.** The first method choice put "By conditions" together with "All"
and "Manual" as one radio group, with the condition controls always unfolded;
once a user had selected conditions the final action still showed a nearby
**Compress all** button that was easy to mis-tap.

**Root cause.** `CompressWaysCard` grouped all three ways as radios and always
rendered the separate `ConditionsCard` section; `CompressActionData.alternativeCount`
offered the all-eligible batch regardless of active conditions.

**Fix.** Reordered the ways to **Manual → All → By conditions**. Manual is a
navigation row; All and By conditions are the two batch methods. Condition
configuration now lives folded inside the third way with a short description
(`conditionSummary`) and expands on tap. Added `CompressFilter.isCustom` and
suppressed `alternativeCount` whenever the filter differs from the recommended
default, so no "Compress all" alternative appears once any condition is
selected. Updated `docs/ux-prototype.html`, added way/condition policy tests in
`CompressHubCalcTest`, and removed the unused `compress_section_conditions`
string in all four locales.

**Verified.** `./gradlew testDebugUnitTest assembleDebug --offline` — BUILD SUCCESSFUL.

**Commit.** `e78cf83`

---

## B59 — Compress page led with storage cleanup and recalculated on every open (1.30.1 / 178)

**Symptom.** On the Compress page the user saw "Storage & originals" and
"Hand-pick" before anything about compressing, the summary showed a blank
"Calculating…" card on every open while candidates were scanned, and the
backup-deletion action was called "Release originals", which hides the fact
that it permanently deletes the backup copies.

**Root cause.** F92 (commit `aa637de`) ordered cards static-first to avoid
blinking, but put the static storage/hand-pick cards at the top and never
persisted the last calculated figures, so every page open waited for a full
dynamic calculation before showing a meaningful summary.

**Fix.** Reordered the hub by the user's task: **How to compress** (by
conditions / all eligible / hand-pick) → **Match conditions** → **Compress**
action → **Originals** (separate, muted section shown only when backups exist,
right after a finished batch so the user can remove originals there). Added
`CompressHubSummary` (`data/compress/CompressHubSummary.kt`) persisted in
`SettingsStore`; the action card renders the last calculated default-batch
figures on the first frame with a "Last calculated figures · updating" hint
and a **Refresh** button (guarded by `matchesConfig`), then updates the live
counts/sizes/conditions in place without a layout or state flash. Renamed
"Release originals" to **Remove originals** in all four locales and clarified
that it deletes the backup copies in PocketGallery Originals to reclaim space.
Extracted `CompressWaysCard` and unified live/cached figures in
`CompressActionData`; added `CompressHubSummaryTest` and way-selection tests.
Updated `docs/ux-prototype.html` and release notes `v1.30.1.md`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug --offline` — BUILD SUCCESSFUL.

**Commit.** `e794692`

---

## B58 — Release APK bundled all four ABIs (no version bump)

**Symptom.** The signed release APK was a 204 MB universal package containing
ONNX Runtime and bundled ML Kit native libraries for `arm64-v8a`,
`armeabi-v7a`, `x86` and `x86_64`, so every phone downloaded ~80 MB of unused
native code.

**Fix.** Enabled Android ABI splits in `app/build.gradle.kts` for all four
supported ABIs with `isUniversalApk = false`. The GitHub Actions release
workflow now verifies and publishes one signed asset per ABI
(`pocket-gallery-<version>-<abi>.apk`). `scripts/build-release.sh` verifies and
copies every per-ABI APK (or installs the device-matched one with `--adb`);
`scripts/adb-wireless.sh install-debug|install-release` detects the connected
device's `ro.product.cpu.abi` and installs the matching split APK. Release
notes explain which asset to pick. Build/CI tooling only — no app version bump.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL;
`./scripts/build-release.sh --no-copy` — signed release APKs (arm64-v8a 123 MB,
was 204 MB universal; armeabi-v7a 114 MB; x86/x86_64 126 MB);
`ADB_SERIAL=<phone-ip>:5555 ./scripts/adb-wireless.sh install-release` —
built and installed the arm64-v8a split on the phone.

**Commit.** `a225284`

---

## B57 — Opening a photo flashed “Couldn't load this photo” (1.27.3 / 174)

**Symptom.** When a photo was opened from the gallery or search results, the
viewer briefly showed the “Couldn't load this photo” error state before the
photo appeared.

**Root cause.** `DetailViewModel.stateFlow` used `UiState()` as its
`stateIn` initial value (`loading = false`, `photos = emptyList()`), even
though the seeded photos were written into the inner `MutableStateFlow`s.
Compose therefore saw an empty, non-loading state on its first frame and
rendered the failure message until the `WhileSubscribed` combine emitted.

**Fix.** Seeded photos and the clamped start index are now initialized directly
in `DetailViewModel` before the state flow is created, the initial `UiState`
carries those seeded photos, and an unseeded open starts with `loading = true`
so only the loading indicator can appear before data arrives. Extracted
`seedDetailPhotos` and added `DetailStartupTest`; release notes `v1.27.3.md`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `76bfa6c`

---

## B56 — App-open lag and empty-gallery hint flash (1.27.2 / 173)

**Symptom.** Opening the app briefly flashed the “No photos yet” gallery hint
before the existing photo grid appeared, and startup felt slow before the grid
could paint.

**Root cause.** `GalleryViewModel.photos` started with `emptyList()`, which is
indistinguishable from a genuinely empty library before Room's first emission,
so `GalleryScreen` rendered `grid_empty` during loading. Startup also ran
object-model file checks synchronously on the main thread (`objectModelVersion`
initialization and the gallery's `refreshObjectModel` effect), read the
embedding model version synchronously for the pending-count flow, eagerly
initialized ONNX Runtime's native environment, and started automatic OCR /
embedding / object checks before the gallery query finished.

**Fix.** `GalleryViewModel.photos` now starts as nullable `null` and only shows
`grid_empty` after a real empty emission (`showGalleryEmptyHint`); background
auto-index checks wait for the first non-null gallery snapshot, and model/file
checks run on `Dispatchers.IO`. Removed the initial gallery `LaunchedEffect`
object refresh (kept on resume with deferred IO refresh), made
`observePendingEmbeddingCount` resolve the active model off the main thread, and
lazily initialize `OnnxEmbeddingEngine`'s ONNX environment. Added
`GalleryStartupTest`; release notes `v1.27.2.md`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `045f0eb`

---

## B55 — OCR dropped content lines that contained clock times (1.27.1 / 172)

**Symptom.** In an OCR result, content lines following "交易时段为北京…" (the
trading-session time lines) were missing from the saved OCR text, leaving a
visible jump in the extracted lines while the rest of the photo was recognized.

**Root cause.** `WatermarkFilter.isDateTimeLine` treated any line containing a
`\d{1,2}:\d{2}` substring (or date pattern) as a watermark, so a line with
meaningful text or time ranges such as `9:30-11:30` / `13:00-15:00` was
discarded wholesale. The intended watermark formats are standalone timestamps
only.

**Fix.** `isDateTimeLine` now filters only when the line is essentially a
single date/time group (at most one date and one time) and the remaining text
is only whitespace, punctuation, or a small watermark label (`拍摄于`,
weekdays). Content lines with other text or multiple time groups are kept.
Bumped `WatermarkFilter.FILTER_VERSION` to 3; added regression tests in
`WatermarkFilterTest`. Release notes `v1.27.1.md`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `ddf6440`

---

## B54 — OCR dimmed screen stayed at 1% brightness even when touched (1.26.5 / 170)

**Symptom.** After B53 dimmed the foreground OCR screen to 1% at the five-minute
mark, touching or scrolling the screen never restored brightness, making the
app unusable until OCR finished or the Activity was recreated.

**Root cause.** Dimming used a one-way OCR-streak deadline (`startedAtMs`) with
no input tracking: once `dimmed` was set, neither touch events nor timer logic
cleared it until OCR ended. The timer also measured from OCR start rather than
user inactivity, so an actively used phone could dim while the user was reading.

**Fix.** Replaced the one-shot streak deadline with an explicit
`OcrScreenDimController` state machine in `MainActivity`:
- `FLAG_KEEP_SCREEN_ON` stays set for the entire OCR pass, including the dimmed
  phase (the display never sleeps while OCR runs in the foreground).
- Dimming now triggers only after five minutes of **user inactivity**.
- `MainActivity.dispatchTouchEvent` and `dispatchKeyEvent` call into the
  controller: any touch or key immediately restores saved window brightness
  (cancelling `DIM_BRIGHTNESS`) and restarts a fresh five-minute countdown
  (throttled to 500 ms while already bright so scrolling does not spam Handler
  callbacks; always immediate when dimmed).
- Stale dim timers re-check remaining inactivity time before dimming.
- `onPause`, OCR completion, and `onDestroy` cancel callbacks, restore
  brightness, and clear `FLAG_KEEP_SCREEN_ON`; returning to RESUMED with active
  OCR re-arms a fresh bright five-minute window.
- `OcrScreenKeeper` is simplified back to ref-counted active tracking with no
  display wake lock and no `startedAtMs` deadline. Added
  `OcrScreenDimControllerTest` (7 tests). Release notes `v1.26.5.md`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `b7ae6c9`

---

## B53 — Dimmed OCR screen was allowed to sleep instead of staying foregrounded (1.26.4 / 169)

**Symptom.** After B52 dimmed the OCR screen to 1%, it also released
`FLAG_KEEP_SCREEN_ON`, so the display turned off and the app left the
foreground before OCR finished. The requirement is to dim the display, not let
it close/sleep.

**Root cause.** `MainActivity.applyOcrDim` and the already-dimmed resume path
cleared `FLAG_KEEP_SCREEN_ON` to let the system screen timeout run.

**Fix.** Reverted only the keep-awake release from B52 (`a733b5c`):
`applyOcrScreenState` and `applyOcrDim` now always set
`FLAG_KEEP_SCREEN_ON` while OCR is active, including the dimmed phase after
five minutes, so the display stays on at `0.01` brightness and the Activity
remains foregrounded until OCR ends. `OcrScreenKeeper` still holds no display
wake lock, `ocrDimRemainingMs` still enforces the five-minute deadline across
Activity recreation, and brightness is restored when OCR stops. Release notes
`v1.26.4.md`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `682e7d0`

---

## B52 — OCR kept the display awake and bright past 5 minutes (1.26.3 / 168)

**Symptom.** During a long OCR run the screen stayed awake indefinitely, and
after the intended five-minute mark the window/system brightness did not drop
enough to protect the display.

**Root cause.** `OcrScreenKeeper.acquire` held a `SCREEN_DIM_WAKE_LOCK` for the
whole OCR pass, which kept the display on even in the background and away from
the Activity's window dimming. In `MainActivity`, the five-minute dim only set
`screenBrightness = 0.12` while leaving `FLAG_KEEP_SCREEN_ON` set forever, and
each Activity recreation restarted the five-minute timer. `0.12` also mapped to
only a modest backlight drop on the device, and the screen never timed out.

**Fix.** Removed the display wake lock from `OcrScreenKeeper` (WorkManager's CPU
wake lock keeps OCR running with the screen off); it now only tracks active OCR
and the elapsed streak deadline. `MainActivity` keeps `FLAG_KEEP_SCREEN_ON` for
at most five minutes from the OCR streak start (`ocrDimRemainingMs`, so
Activity recreation cannot reset it), then dims the window to `0.01` and clears
`FLAG_KEEP_SCREEN_ON` so the system can turn the display off. Original window
brightness is restored when OCR ends. Added `OcrScreenKeeperTest`; release notes
`v1.26.3.md`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `a733b5c`

---

## B51 — Semantic indexing stalled while OCR ran or after app restarts (1.26.2 / 167)

**Symptom.** Automatic semantic indexing appeared to stop whenever OCR was
running, and its progress strip could freeze or disappear while photos still
lacked embeddings.

**Root cause.** Every time the app process was killed, swiped away, auto-power
killed, or replaced by an update mid-pass, WorkManager rescheduled the
interrupted `EmbeddingIndexWorker` as `ENQUEUED` with an incremented
`runAttemptCount` and exponential retry backoff (30s doubling to hours, capped
at five hours). `EmbeddingIndexWorker.enqueue` used `ExistingWorkPolicy.KEEP`,
so the auto-start path kept that delayed request instead of restarting it, and
the UI counted any `ENQUEUED` work with a leftover `pending_embed_scan_total`
(from a killed process whose `finally` never ran) as active progress. OCR was
unrelated to the delay; it simply kept running while the embedding request sat
in backoff. “Rebuild semantic index” also used `KEEP`, so manual recovery could
not clear it.

**Fix.** `EmbeddingIndexWorker.enqueue` now checks existing work: a `RUNNING`
pass is left alone, while any other state is replaced with a fresh immediate
request (`ExistingWorkPolicy.REPLACE`), clearing WorkManager's accumulated
backoff. Semantic-index progress (`GalleryViewModel.embedProgress`) is shown
only while the worker is `RUNNING`, so queued/backed-off work cannot display a
stale frozen strip. “Rebuild semantic index” uses `enqueueReplace` so it stops
an old pass and starts the rebuild immediately. Added
`EmbeddingWorkStateTest`; release notes `v1.26.2.md`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `908f0ba`

---

## B50 — Automatic OCR switch did not start immediately or stop running auto OCR (1.26.1 / 166)

**Symptom.** Turning on Automatic OCR in Settings only saved the preference; no
scan began until a later Gallery start or sync. Turning the switch off while an
automatic OCR pass was running left the worker scanning.

**Root cause.** `SettingsViewModel.setAutoOcr` only persisted the flag, while
`GalleryViewModel` started OCR on init/sync without tagging or observing the
setting. The OCR work request had no distinction between automatically started
and manual runs, so the switch had no way to stop only an automatic pass.

**Fix.** Automatic OCR requests now carry an `auto-ocr` tag via
`OcrScanWorker.enqueue(..., auto = true)`; `cancelAutomaticIfActive` cancels the
unique OCR work only when the active pass has that tag, leaving manual
`Re-run OCR` and YOLO `Run OCR` passes untouched. Turning the switch on
persists the chosen engine (including the >5,000-photo reminder choice) and
immediately enqueues pending OCR; turning it off cancels an active automatic
pass and clears pending-scan bookkeeping. Gallery re-enabling clears its
status-strip cancellation flag for the session. Updated the Automatic OCR
summary in all four locales, added `AutoOcrWorkStateTest`, release notes
`v1.26.1.md`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `ed64576`

---

## B49 — Object detection could run without OCR; manual selection ignored OCR status (1.23.1 / 162)

**Symptom.** Manual selection “Detect objects” processed photos that had never
been OCR'd, and importing a YOLO model could start automatic detection while
other photos still needed OCR without telling the user to run OCR first.

**Root cause.** `ObjectDetectionPipeline.scanSelected` only filtered videos and
backups, deliberately bypassing OCR status; `GalleryViewModel` started manual
selection scans without checking `ocrStatus`, the Gallery auto-start and YOLO
import paths enqueued the object worker whenever any eligible photo existed and
did not surface the OCR-first requirement, and `startObjectIndexing` could start
without explaining skipped un-OCR'd photos.

**Fix.** Added `OcrStatus.isComplete` (`DONE`/`WATERMARK_ONLY`) as the single
completion rule, matching the shared `OcrPipeline.writeResult` path where every
engine — ML Kit, PaddleOCR and MIUI — persists no-text results as terminal
`WATERMARK_ONLY`. `scanSelected` and `scanPhoto` skip non-complete OCR rows;
Gallery manual selection filters ready photos, keeps the selection and tells
the user to run OCR when none are ready, and reports skipped photos otherwise.
Automatic background detection waits until `needsOcr == 0`; YOLO import cancels
the worker and directs the user to OCR first when photos need it; settings
starts warn how many un-OCR'd photos are skipped. Auto hint and messages updated
in all four locales; added `OcrStatusCompletionTest` and release notes
`v1.23.1.md`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `0d615f3`

---

## B48 — Object-detection notifications missing; scan had no progress/control (1.21.1 / 159)

**Symptom.** The user never saw the “Detecting objects in photos…”
notification or a completion notice. Object detection ran in the background
without any visible progress, ETA or cancel control.

**Root cause.** `POST_NOTIFICATIONS` was declared in the manifest but never
requested at runtime, so on Android 13+ the permission stayed denied and every
`ObjectIndexWorker` notification was silently dropped. The worker also did not
persist its total/observed pending count, and the Gallery task strip/dialog had
no object-detection row.

**Fix.** Added `AppNotifications` plus a once-only `POST_NOTIFICATIONS` runtime
request in `PermissionGate` after media access is granted, with a warning and
“Turn on notifications” system-settings action in the Background tasks dialog
while indexing runs. Persisted `pendingObjectScanTotal`, added
`PhotoObjectDao.observePendingCount`, and wired `GalleryViewModel.objectProgress`
into the existing task strip/dialog with percentage, ETA and cancel. The object
worker now sets/clears the total, posts progress/completion notifications with a
tap-to-open intent and Stop action, and cleans up the notification on
cancellation (`ObjectIndexCancelReceiver`). Settings’ YOLO sheet gained
Start/Stop detection controls, and all new strings ship in the four locales.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `dc84f38`

---

## B47 — READMEs lack architecture and licence attribution (no version bump)

**Symptom.** The READMEs described features but not the architecture or
third-party licences; the repo had no `LICENSE` file and declared no licence,
even though it bundles PaddleOCR PP-OCRv5 (Apache-2.0), MobileCLIP-S0 (Apple
ML Research Model License) and ONNX Runtime (MIT). The release status line
also still read `1.6.0` though `v1.20.0` shipped.

**Root cause.** The READMEs were written before F72 (bundled PaddleOCR) and
F82 (MobileCLIP) landed and were never refreshed; licence declarations were
simply never added.

**Fix.** Docs-only change. Added an Architecture section to `README.md` and
`README-zh.md` (default PaddleOCR PP-OCRv5 mobile on ONNX Runtime, ML Kit and
MIUI alternatives, MobileCLIP-S0 embeddings, WebP compression with originals,
Room + FTS5 bigram search index, WorkManager batches), corrected licence facts
(ONNX Runtime is MIT, ML Kit is under Google's ML Kit terms, PaddleOCR is
Apache-2.0), added a `LICENSE` (MIT for the project plus third-party notices
honouring Apache-2.0 attribution), and refreshed the release status to `1.20.0`
in both locales. **No version bump.**

**Verified.** Docs-only change: checked bundled asset paths
(`assets/paddleocr/det.onnx`, `rec.onnx`, `dict.txt`), licence URLs, heading
and list formatting; no version bump, no APK build.

**Commit.** `af4e97c`

---

## B46 — Short genuine OCR lines dropped after a wrapped sentence (1.19.3 / 156)

**Symptom.** For a photo whose sentence wraps onto a short final line, OCR
ended before that line: the line was missing from every engine result (ML Kit,
PaddleOCR and MIUI), even though the system gallery engine reads it. Saved
`lineIndex` values skipped the dropped row.

**Root cause.** The engines did recognize it; `WatermarkFilter` rule 3 dropped
every line under 4 "visible characters" (CJK counted double). A short Chinese
sentence tail scores under 4 and was filtered out for all engines because every
engine and preview runs through the same filter. The filter version tag stayed
`filter-1`.

**Fix.** Replaced the short-line drop with a contentless-fragment check: only
punctuation/symbol-only lines with no letter, digit or CJK character are
dropped, so short genuine text (short words, digits, CJK sentence tails)
survives while date/time, low-confidence and corner-band rules remain. Bumped
`WatermarkFilter.FILTER_VERSION` to 2 (new rows tagged `filter-2`). Updated
`WatermarkFilterTest` with short-line and wrapped-sentence regression tests and
refreshed `docs/CONTEXT.md`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `c927d18`

---

## B45 — MIUI OCR failure lacks root troubleshooting hint (1.19.2 / 155)

**Symptom.** When the MIUI system OCR engine failed or timed out in the compare
sheet, the error only offered Retry with no hint that MIUI OCR needs root.

**Fix.** Added `ocr_compare_miui_root_hint` in every locale and a centred hint
line in `FailedBox`; MIUI failures/timeouts now ask the user to confirm the
phone is rooted and that root access is enabled for this app.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `64a97d7`

---

## B44 — "Use this result" enabled when a compare preview matches saved OCR (1.19.1 / 154)

**Symptom.** In the OCR result comparison sheet, selecting an engine whose
preview was identical to the saved text still offered an active "Use this
result" button even though the summary said it matched saved text.

**Fix.** Hoisted the selected candidate diff in `OcrCompareSheet` and gated the
apply button on `selectedDiff.hasDifferences`, so a preview with nothing to
replace leaves "Use this result" disabled.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `add273c`

---

## B43 — Sync result snackbar overlapped by the floating dock (1.18.4 / 152)

**Symptom.** After a sync from the Photos tab, the result snackbar appeared at
the bottom of the grid underneath the floating tab dock, so the capsule covered
the message text.

**Fix.** Added `DockMetrics.snackbarLift(dockVisible)` (zero when the dock is
hidden) and applied it to the root-tab snackbar hosts in `GalleryScreen` (lifted
unless selection mode hides the dock) and `CompressScreen` (lifted only as a
root tab; pushed from Settings keeps the default position). Added
`DockMetricsTest`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `cdaaff7`

---

## B42 — Redundant Link button in viewer opened directly from gallery (1.18.3 / 151)

**Symptom.** Viewing a photo opened straight from the gallery showed the top-right
Link button ("view adjacent"), even though the pager already contains the
adjacent gallery photos.

**Fix.** Added pure `ViewerControls.showNeighborsLink`: the Link button is hidden
when opened directly from the gallery (no highlight query, not in neighbors or
similar mode) and kept for search results, similar results, and neighbors mode
(where it returns to the prior result list). Added `ViewerControlsTest`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `034b82c`

---

## B41 — Duplicate Photo info entry in viewer overflow menu (1.18.2 / 150)

**Symptom.** The photo detail top-right three-dot dropdown menu repeated "Photo
info" even though the bottom action bar already has the Photo info button.

**Fix.** Removed the `detail_info` `DropdownMenuItem` from `ViewerTopBar` (and
its unused `onDetails` callback); the bottom action bar button remains the
single entry point for photo info. OCR recognition stays in the dropdown.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `372dfa9`

---

## B40 — PaddleOCR narrow-crop crash and FAILED retry loop kept progress stuck at 3–4 of 242 (1.18.1 / 149)

**Symptom.** OCR batch sat at "识别中" showing 3 or 4 of 242 indefinitely; progress
never advanced past 3–4 and a finished pass kept restarting.

**Root cause (verified on device).**
- Logcat showed continuous ONNX Runtime errors `Conv.33 Status Message: Invalid
  input shape: {1,0}` inside `rec.onnx`. Narrow detection boxes produce a tiny
  `recInputWidth` (1–4); after backbone downsampling the internal 1D
  `AveragePool(kernel=2, stride=2)` collapses to width 0 and `Conv.33` throws.
  `PaddleOcrEngine.recognizePixels` let that one box's exception abort the whole
  photo, so 238 large `MVIMG` / screenshot rows stayed permanently `FAILED`.
- `PhotoDao.pendingOcrIds` / `pendingOcrCount` / `observePendingOcrCount` included
  `'FAILED'`. Retrying those rows left them `FAILED`, so UI progress
  `total - pending` (`242 - 238`) never moved past 3–4, and auto-OCR kept finding
  `pendingOcrCount() > 0`.
- `OcrTimeout.run` used plain `withTimeout` around a blocking `withContext`
  loop: timeout could not return until every detection box finished, and
  `recognizePixels` had no cancellation checks inside its box loop.
- `retireSession` created replacement sessions without a timeout and fell back
  to sharing the primary engine (`engine`).

**Fix.**
- `PaddlePreprocessor.recInputWidth` enforces `MIN_REC_WIDTH = 32`.
- `PaddleOcrEngine.recognizePixels` runs `ensureActive()` between boxes and skips
  a failing box in isolation (`CancellationException` still propagated) instead
  of discarding the photo.
- `OcrTimeout.run` bridges work via a deferred `Result` on its own supervisor
  job so timeout returns immediately even for non-cooperative native blocking,
  cancelling the work job and running `onTimeout` in `NonCancellable` (and never
  treats a legitimate nullable result as a timeout). `OcrPipeline` checks
  `ensureActive()` after `session.recognize` before writing DB results.
- Pending OCR queries now select `NOT_RUN` only; `OcrRecovery.recoverIfIdle`
  requeues legacy `FAILED` rows once per cold start when idle so historical
  failures get one clean retry without per-pass loops.
- `retireSession` is synchronized, bounded by `sessionTimeoutMs` and never
  falls back to the shared primary session. Failures/timeouts are logged to
  tag `PocketGalleryOCR`.

**Tests.** `PaddleOcrProcessingTest` narrow-crop cases; `OcrTimeoutTest`
non-cooperative hang and nullable-result cases.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `7f84edf`

---

## B39 — OCR scan could hang forever on a single photo (1.12.1 / 142)

**Symptom.** An OCR batch could stay stuck mid-scan on the phone indefinitely,
with the foreground notification and progress strip never finishing; a killed
process could also leave rows as `RUNNING` and a stale scan total.

**Root cause.** `OcrPipeline.scanAll` / `ParallelBatch.forEach` had no timeout
around a photo: a hung native model call (ML Kit `Task.await()`, ONNX Runtime
`OrtSession.run`, MIUI helper blocking `BufferedReader.readLine()`, or
`ContentResolver.openInputStream`) blocked its worker forever, so
`jobs.awaitAll()` never returned. `MiuiSystemOcrEngine` had a startup timeout
only, not for its per-image protocol reads. Session creation had no timeout and
its fallback could share one native recognizer across workers. Stale `RUNNING`
rows and `pendingOcrScanTotal` were only reset at the start of a *new* scan,
with no startup recovery.

**Fix.** Bounded every photo with `OcrTimeout.run` (60 s) in
`OcrPipeline.recognizePhotoOutcome`, marking a timed-out photo `FAILED` in a
`NonCancellable` context so manual one-off OCR and batch scans can never wait
forever. `scanAll` bounds session creation (30 s), retires and replaces a
worker's session after a timeout (closing the old one on a daemon thread with a
bounded wait), and runs a 3-minute inactivity watchdog. `OcrScanWorker` adds a
matching watchdog, shows a distinct "OCR paused" notification on stall, and
calls `OcrRecovery.recoverStaleRows()` on cancellation/stall. `OcrRecovery`
(`PocketGalleryApp.onCreate`) clears stale `RUNNING` rows and scan totals when
no OCR work is active. `MiuiSystemOcrEngine` bounds every protocol line read
(45 s) and kills the helper process on timeout. Added `OcrTimeoutTest` covering
bounded hung operations.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `dbb5638`

---

## B38 — Standalone "2026" year header shown for the current year (1.11.1 / 140)

**Symptom.** The gallery rendered a standalone year header ("2026") above the
current year's months, duplicating the year that every month label below it
already shows (e.g. "2026年12月" / "12/2026").

**Fix.** Added `MonthSections.forGallery()`: same month grouping as `group()`,
but the current year's first section is marked `firstOfYear = false`, so the
big year divider only appears for past years ("history"); the current year's
months are headed by their month labels alone. `group()` itself is unchanged
(other callers keep the old semantics) and `sectionAtItem` stays consistent
with the grid because it consumes the same flags. Unit tests added for
current-year-only, mixed-year and single-month-year cases.

---

## B37 — Cancelling OCR left the last photos stuck as RUNNING (1.10.0 / 138)

**Symptom.** Cancelling an OCR scan from the background-task dialog could
leave the two to four photos that were being processed marked `RUNNING`
indefinitely; reopening one showed it as recognizing with no scan running.

**Cause.** `OcrPipeline.recognizePhoto` updated the failed status from a
cancelled coroutine, so the suspend DAO write immediately threw
`CancellationException` again and never reached the database.

**Fix.** Handle `CancellationException` explicitly and write the status inside
`withContext(NonCancellable)`: cancelled in-flight photos return to
`NOT_RUN` so the next scan picks them up again; ordinary failures still become
`FAILED`. Verified on device by cancelling a PaddleOCR run and confirming zero
`RUNNING` rows in `photos`.

---

## B36 — Transitive libraries declared INTERNET and ACCESS_NETWORK_STATE (1.8.1 / 136)

**Symptom.** Although the app is designed to be fully offline and
`app/src/main/AndroidManifest.xml` declared no network permission, the merged
manifest and installed APK requested `android.permission.INTERNET` and
`android.permission.ACCESS_NETWORK_STATE`.

**Cause.** Manifest merging pulled `INTERNET` from
`com.google.android.datatransport:transport-backend-cct:2.3.3` (transitive via
the bundled ML Kit OCR dependency) and `ACCESS_NETWORK_STATE` from
`androidx.work:work-runtime:2.9.0`.

**Fix.** Added explicit `tools:node="remove"` entries for both permissions in
the main manifest so manifest merging strips them from every variant. The app
requests no network permissions at all; WorkManager jobs use no network
constraints.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.
`./scripts/build-release.sh --no-copy` — signed release v1.8.1 / code 136;
`aapt2 dump permissions` and the merged debug/release manifests list no
`INTERNET` or `ACCESS_NETWORK_STATE`. Installed release on the phone (version
1.8.1 / 136) and confirmed `dumpsys package com.pocketgallery` requests neither
permission and the app launches normally.

---

## B35 — Empty-gallery hint referenced the removed top-right Sync button (1.6.0 / 133)

**Symptom.** With no photos indexed, the gallery hint said to tap “Sync” in
the top right, but that button was removed in the floating-dock redesign.

**Fix.** Updated `grid_empty` in all four locales to point at double-tapping
the Photos tab or using Settings → Sync now.

---

## B34 — Grid cannot scroll after selecting photos (1.4.1 / 131)

**Symptom.** In selection mode, touching any photo painted immediately, so an
up/down drag selected a column instead of scrolling; only headers/gaps could
drag to scroll.

**Cause.** `SelectionGesture.onDown(paintImmediately = true)` switched to
PAINTING on pointer-down in selection mode, and PAINTING consumed every move
event, leaving `LazyVerticalGrid` no drag to scroll.

**Fix.** Defer the decision to the first movement past slop: in selection mode
left/right-dominant drags start painting (`MoveResult.StartPaint`), while
up/down-dominant drags become `MoveResult.Scroll` and are never consumed so
the grid scrolls. Taps still pick; long presses never block scrolling.
Verified by unit tests and on device.
