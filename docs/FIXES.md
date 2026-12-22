# Fix log — reported bugs + phase 0–3 audit

Date: 2026-11-15
Device: rooted Android phone (Android 13 / China ROM), wireless ADB.
Base: `80de9df` (phase 4 review + release/install fixes).

This document is the cumulative record of fixes for the user-reported UI bugs
and the phase 0–3 audit. The phase 4 audit is **not** duplicated here: see
[docs/PHASE4-REVIEW.md](PHASE4-REVIEW.md) (its §7 covers the release manifest
and Wi-Fi install fixes already landed in `80de9df`).

---

## 1. User-reported bugs

### B0 — Release build crashed at launch / on Rules (`TypeToken`)

**Cause.** Phase-4 review P0-4 was still open: R8 renamed the Gson models and
stripped signatures, so `RuleEngine`'s `object : TypeToken<List<…>>` failed
with `ExceptionInInitializerError: TypeToken must be created with a type
argument`. Persisted rule JSON would also become undecodable across builds.

**Fix.** `proguard-rules.pro` now keeps `com.pocketgallery.data.rules.**`, the
model enums, enum members, `Signature`/annotations and `TypeToken` subclasses.
`RuleEngine` uses `TypeToken.getParameterized(...)` instead of anonymous
subclasses. Verified in `build/outputs/mapping/release/mapping.txt`: the rule
classes and enum constants are no longer renamed. `RuleEngineTest` pins the
stable JSON field/enum names.

### B1 — Top bar overlaps content

**Cause.** Two independent layers:

1. `Theme.PocketGallery` inherited a platform theme with an ActionBar, so the
   native `android:id/action_bar_container` duplicated "PocketGallery" and sat
   on top of the Compose content.
2. The Compose top bar's filter-chip row had no background, so scrolled grid
   items were visible through/around the chips.

**Fix.**
- `app/src/main/res/values/themes.xml`: `android:windowActionBar=false`,
  `android:windowNoTitle=true`.
- `GalleryScreen.kt`: removed the redundant `statusBarsPadding()` and wrapped
  the top bar (title + chips) in an opaque `Surface`.

### B2 — Tapping a photo opens a fixed October 12 photo

**Cause.** `GalleryRepository.photos(ids)` used Room's
`SELECT … WHERE id IN (:ids)`, which does not preserve argument order. The
detail pager and its `startIndex` therefore pointed at different rows than the
grid. Additionally `rememberPagerState` was created while `photos` was still
empty (async load), so its `initialPage` was always 0.

**Fix.**
- `GalleryRepository.photos(ids)`: chunk the query, `associateBy { it.id }`,
  then `ids.mapNotNull { byId[it] }` so caller order is preserved.
- `DetailScreen.kt`: start the pager at 0 and `scrollToPage(vm.initialIndex)`
  once the rows arrive; only navigate back on empty after content was shown.
- Follow-up (FV-1): `vm.initialIndex` was read from the *mutable* current
  index, and the pager's `snapshotFlow(currentPage)` emitted 0 before the
  initial jump, overwriting it — so the scroll always went to page 0.
  `DetailSession` now keeps an immutable `startIndex` separate from
  `currentIndex`; `DetailSessionTest` covers the regression.

### B2a — OCR scan could not be cancelled

**Cause.** `OcrPipeline.scanAll` wrapped each photo in `runCatching`, which also
swallowed `CancellationException`. WorkManager cancelled the worker, but the
loop kept iterating every pending photo (each call failing immediately), so the
foreground notification and progress kept running.

**Fix.** `BatchLoop.forEach` checks the worker's `isStopped` before every item
and lets `CancellationException` propagate; `scanAll` catches only non-
cancellation failures. `OcrScanWorker` cancels the notification and skips the
"done" notification when stopped. `BatchLoopTest` covers early stop and
cancellation propagation.

### B3 — Albums list not scrollable

**Cause.** `AlbumsScreen` rendered all system + custom albums in a plain
`Column`, which clipped everything below the viewport.

**Fix.** `AlbumsScreen.kt` now uses one `LazyColumn` with section headers and
`items(...)`; `column`/`verticalScroll` removed.

### B4 — "Add condition" / "Add action" crashes

**Cause (confirmed in `adb logcat -b crash`).**

```
java.lang.IllegalStateException: Vertically scrollable component was measured
with an infinity maximum height constraints …
```

`RuleEditDialogs.kt` nested `LazyColumn`s inside
`Column(Modifier.verticalScroll(...))`.

**Fix.** Each dialog is now a single `LazyColumn`: type rows are `items(...)`,
parameter fields are `item { ... }`, and the style/album pickers are additional
`items(...)`. No nested scrollable remains.

### B5 — Compression quality and write access

**Causes** (phase-4 P0-1, P0-2, P0-3 and one executor bug):

1. `CompressionMath.dimensionsFor` returned the ladder ascending, so the first
   encoding (384 px) usually hit the size target — every photo became tiny.
2. The no-target fallback re-encoded a fixed 384 px rung instead of writing the
   best result already found.
3. In-place `openOutputStream` on foreign media needs `MANAGE_MEDIA`, which the
   app never had, so compression failed.
4. `RuleRunner` skipped COMPRESS actions without an explicit target because it
   tested `compressKb != null` (null means "use the global default").

**Fix.** The ladder is original-first; `Compressor` remembers the best encoded
bytes and writes exactly those on fallback; `PhotoProjection.compress` records
the action independently of its optional target; and both the gallery selection
and rule runs request `MediaStore.createWriteRequest` consent before compressing
(`GalleryRepository.prepareWrite` + launcher in each screen).

### B6 — Delete failed with "All requested items must be media items"

**Cause.** `prepareTrash` built `MediaStore.Files` item URIs
(`content://media/external/file/<id>`) and passed them to
`MediaStore.createTrashRequest`. On Android 12+ the request validator only
accepts image/video/audio collection ids; a `files` id is allowed only for
subtitle files, so every photo delete threw `IllegalArgumentException` before
the system trash sheet appeared. `prepareWrite` used the same URI shape, so
compression consent was exposed to the same failure.

**Fix.** `MediaStoreRow.itemUri(isVideo, id)` now targets
`MediaStore.Images.Media` or `MediaStore.Video.Media` on the primary volume;
both `prepareTrash` and `prepareWrite` look up each row's media type and use
that URI. `Compressor` reads/writes the same collection URI so the granted
write access applies. `MediaStoreRowTest` pins the image/video mapping.

### B7 — Every delete still showed the system confirmation (MANAGE_MEDIA grant)

**Cause.** `MANAGE_MEDIA` was declared but never requested. Without the
special app access, `createTrashRequest` / `createWriteRequest` always show the
per-item confirmation dialog; the manifest comment pointed at Settings but the
app had no screen or intent that led there.

**Fix.** Settings now has a **Modify and delete media** row backed by
`MediaManageAccess` (`MediaStore.canManageMedia` + `ACTION_REQUEST_MANAGE_MEDIA`,
with an app-details fallback). Its status refreshes on resume because the
system page has no result callback. A manual delete (gallery selection or
viewer) first offers a shortcut to that page; choosing “Delete anyway” keeps
the old OS-confirm behaviour. Rules-driven deletes still use the OS dialog.
`ManageMediaPolicyTest` pins the prompt/summary policy.

With the grant in place, trash/write requests apply silently. Compression's
in-place overwrite uses the same grant and therefore no longer needs the
per-batch write consent dialog either.

### B8 — Returning from the viewer jumped back to the newest photos

**Cause.** The manual nav stack renders the viewer by returning early from
`MainTabs`, so the gallery/album/search screen leaves composition. Its
`rememberLazyGridState()` (and the grid's saveable state) was discarded; on
back, the grid was recreated at index 0 — the newest photos.

**Fix.** `MainTabs` now wraps every route in a
`rememberSaveableStateHolder().SaveableStateProvider`, keyed by the root tab,
album id, or pushed route. The scroll position is retained while the viewer is
open and restored when it closes, for the gallery, album detail and search
results alike. Switching bottom tabs keeps each tab's position too.

---

## 2. Phase 0 — foundation

| Finding | Fix |
| --- | --- |
| Native ActionBar duplicated the Compose top bar | Removed via `themes.xml` (see B1) |
| `scripts/build-release.sh` hardcoded the macOS `apksigner` path | Resolve `ANDROID_HOME` / `ANDROID_SDK_ROOT`, then standard SDK locations, then `apksigner` on `PATH` |

## 3. Phase 1 — MediaStore → Room indexer

All in `MediaStoreIndexer.kt` unless noted.

| Finding | Fix |
| --- | --- |
| `photos(ids)` did not preserve order | Reorder by input id list (`GalleryRepository.kt`) |
| Changed files left old `ocr_lines` in the DB | `ocrLineDao.deleteByPhotos(staleIds)` alongside the existing FTS drop |
| `archived` was reset when a file's content changed | Preserve `old.archived` on the `fileChanged` path |
| Newly blocklisted / `.nomedia` rows stayed in the DB | Deletion pass also removes indexed rows that now match the blocklist |
| A failed/empty MediaStore projection could delete the whole index | Only run the deletion pass when the projection succeeded and was non-empty |
| Blocked rows did not advance the `_ID`/`DATE_MODIFIED` checkpoint | Checkpoint advances before the blocklist skip |

## 4. Phase 2 — gallery, albums, viewer

| Finding | Fix |
| --- | --- |
| Albums list not scrollable | `LazyColumn` (see B3) |
| Viewer initial page was wrong / lost | Explicit `scrollToPage` after load (see B2) |
| Permission gate accepted a video-only grant | Require `READ_MEDIA_IMAGES` (13+) or `READ_EXTERNAL_STORAGE` (12) |
| Double status-bar padding in the gallery | Removed `statusBarsPadding()`; rely on the Scaffold top bar |

## 5. Phase 3 — OCR + overlay

| Finding | Fix |
| --- | --- |
| OCR normalized boxes against raw `WIDTH`/`HEIGHT` even for EXIF 90°/270° | New `BoxNormalizer.displayedSize()` swaps axes; pipeline and overlay both use it |
| Text overlay used raw dimensions for its `ContentScale.Fit` math | Uses displayed dimensions derived from the stored EXIF rotation |
| `POST_NOTIFICATIONS` was declared but never requested | `ScanScreen` asks on scan start (13+); the scan still runs if declined |
| No tests for orientation-aware dimensions | `BoxNormalizerTest` covers quarter-turns and unchanged orientations |

---

## 6. Verification

```bash
./gradlew testDebugUnitTest assembleDebug   # green
./scripts/build-release.sh --no-copy        # signed release, apksigner resolved
./scripts/adb-wireless.sh install-release   # installed + launched
```

On device:
- No `android:id/action_bar_container` in the uiautomator dump; the Compose
  top bar is the only title.
- Opening the first grid cell lands on viewer page `1 / N` showing that cell's
  photo.
- The OCR scan notification permission dialog appears on scan start; the
  foreground "Recognizing photos…" notification shows after granting.

Manual tap-through of the album list and both rule dialogs was not completed
during this pass because the phone was in active use (focus switched between
apps mid-test). Those fixes are compile- and test-verified and are listed here
for re-checking.

---

## 7. Round 3

### B6 — batch compression froze the app (OS kill prompt) — 0.6.16 (23)

**Symptom.** Compressing a selection spiked memory/CPU; every UI interaction
during the batch triggered the "app isn't responding / close app" dialog.

**Cause.** Two compounding issues:
1. `GalleryViewModel`'s compress batch ran on the main dispatcher
   (`viewModelScope.launch` default), so `BitmapFactory.decodeByteArray` and
   `Bitmap.compress` executed on the UI thread.
2. The decode ladder started at the *original* resolution: a 50 MP photo was
   decoded into a full ~190 MB ARGB bitmap per rung.

**Fix.**
- The compress batch now runs inside `withContext(Dispatchers.Default)`.
- `CompressionMath.decodeCap` caps the longest decoded side at 4096 px
  (`MAX_DECODE_DIM`); `inSampleSize` handles the rest, so huge originals never
  materialise as full-size bitmaps. Visible quality is unaffected at the
  ≤-few-hundred-KB compression targets.
- `BatchLoop.forEach` gained `pauseBetweenMs`; the compress loop pauses 150 ms
  between photos so the device stays responsive in long batches.
- Tests: `CompressionMathTest` (decode cap + ladder bound),
  `BatchLoopTest` (virtual-time pacing).


---

## 8. Round 4

Requested 2026-11-18 (base 0.6.21 / code 28). Implemented in 0.6.22 / code 29.

### B8 — Search results vanished after viewing one

**Symptom.** Opening a search hit and pressing back returned to an empty search
screen, so the user had to retype the query for every photo.

**Cause.** `SearchScreen`'s `DisposableEffect` called `vm.reset()` for *every*
disposal — including the temporary disposal caused by pushing the viewer.

**Fix.** The screen now tracks that it is opening the viewer (`openingViewer`)
and only resets the session on any other departure (back / tab switch). Coming
back from the viewer restores the same query, results and grid scroll position;
the keyboard no longer pops up over the restored results.

### B9 — Search hits had no rectangle on the photo

**Symptom.** Opening a result showed no indication *where* the matched text was
on the photo until the OCR text tab was opened manually.

**Cause.** `LineOverlay` was only composed while `showTextTab` was true.

**Fix.** When the viewer was opened from search, matched OCR lines are always
drawn as amber rectangles (`LineOverlay(showAll = false)`); opening the text
tab still adds the faint boxes for every line. The lookup itself remains the
`OcrHighlight` reverse lookup over the stored OCR lines.

### B10 — Search bar too large / wrong position

**Fix.** The bar now uses `statusBarsPadding()` (it was tucked under the
status bar/cutout), a 40 dp pill instead of 44 dp, and tighter icon/padding
sizes.

### B11 — Profile panels did not dismiss on tap

**Fix.** A plain tap on the photo hides the OCR text and info panels. Taps
inside those panels are consumed, so reading/copying text or checking metadata
does not dismiss them.

### F7 — Browse adjacent photos from a search hit

A link button (only in viewers opened from search) swaps the pager to the full
gallery around the current hit. Back / the same button returns to the search
hit; the next back returns to the preserved search results. The list swap uses
the same one-shot pager-jump request as the initial open (`DetailViewModel`).

### F8 — Fast-scroll thumb

A slim thumb appears while the grid scrolls, lingers for 1.5 s after the last
scroll event (longer while dragging), and maps lane position to item index.
`FastScrollTest` pins the clamping and first/last-item math.

### F9 — Sync gestures

- Double-tapping the already-selected Gallery tab starts an incremental sync
  (`syncRequest` flag consumed by `GalleryScreen`).
- Pulling down at the top of the gallery starts a sync when released.
- An explicit sync always reports back, including “已是最新 / Already up to
  date” when nothing changed.

---

## 9. Round 5

Requested 2026-11-18 (base 0.6.22 / code 29). Implemented in 0.7.0 / code 30.

### B12 — Tapping any photo opened the same fixed page

**Symptom.** In both the gallery and the search results, every tap landed on
the same viewer page instead of the tapped photo.

**Cause.** `DetailViewModel` stores its one-shot pager jump as a plain
`Pair<Int, Int>` `(sequence, target page)`, but `DetailScreen` destructured it
as `(target, requestId)` — the arguments were swapped. The pager was therefore
told to scroll to the *sequence number* (1, 2, 3, …), which is always 1 for a
freshly opened viewer, so every photo opened page 1.

**Fix.** The jump is now a named `PagerJump(seq, page)` data class; the viewer
uses `jump.page` and `jump.seq` explicitly, so the fields cannot be mixed up
again. Search-hit viewing and the neighbour list swap use the same request and
are fixed by the same change.

### F10 — Month hint while fast scrolling

The fast-scroll thumb now shows the month it is pointing at (same
`month_pattern` as the grid headers) in a small pill beside the lane. While
dragging, the pill follows the thumb's exact target item; during normal
scrolling it follows the first visible item. `MonthSections.sectionAtItem`
maps a grid item index to its month section (year gap + header + photos per
section) and is unit-tested in `MonthSectionsTest`.

---

## 10. Round 6

Requested 2026-11-18 (base 0.7.0 / code 30). Implemented in 0.8.0 / code 31.

### B13 — System write consent after confirming compression

**Symptom.** Confirming the compression estimate still triggered the system
"Allow PocketGallery to modify this photo?" dialog — a second confirmation for
a batch the user had just approved.

**Fix.** When "Modify and delete media" (MANAGE_MEDIA) is granted, the batch
starts immediately (`confirmCompressSelection` → `onWriteRequestResult(true)`).
Without the special access Android requires the system dialog, so the estimate
dialog now explains that and links to the grant page.

### B14 — Back exited the app while photos were selected

**Fix.** `GalleryScreen` owns a `BackHandler` while the selection is non-empty:
back clears the selection and stays in the gallery.

### B15 — Sync result snackbar lingered for seconds

**Fix.** Sync results (`sync_done` / `sync_up_to_date`) are wrapped in a 1 s
timeout in both the gallery and Settings, so the snackbar dismisses quickly.

### F11 — Pull down in the viewer to go back

At 1× a downward drag translates the photo slightly and fades it; releasing
past `ViewerDismiss.THRESHOLD_DP` (88 dp) closes the viewer (or leaves
neighbour browsing first). While zoomed, the drag still pans. The threshold
math is unit-tested in `ViewerDismissTest`.

### F12 — Live compression progress + non-blocking batch

- The top-bar compress button becomes a determinate spinner with `done/total`
  while the batch runs.
- The selection is released before compression starts, so the grid stays
  scrollable and other photos can be opened while the batch continues.
- Compression no longer rewrites the photo's taken date: `refreshRow` keeps
  the DB `dateTakenMs` instead of adopting whatever MediaStore reports after
  the overwrite.
- The info panel shows the compression date (`detail_compressed_at`).

### F13 — Keep-original option

The estimate dialog has a "keep a backup of the originals" checkbox, off by
default. Unchecked batches delete the pre-compression backup after a
successful write; checked batches keep it until the user explicitly discards
it. **Superseded by F36** (round 24): originals are now kept by default in a
visible system album, and the opt-in checkbox removes the original copy
directly.

### F14 — Dense-grid scrolling

Thumbnails now request a decode size equal to the cell width (remembered per
photo/size), and each cell paints a placeholder tint immediately. At 16
columns the decoder no longer processes full-size images, so scrolling stays
responsive and cells fill in top-down.

---

## 11. Round 7

Reported 2026-11-19 (base 0.8.0 / code 31). Implemented in 0.9.0 / code 32.

### B16 — Compression stopped working on the latest camera photo

**Symptom.** Selecting the newest 11.6 MB photo, confirming the estimate and
accepting the system dialog left the file untouched; the estimate kept
showing ~11.1 MB. `appops get com.pocketgallery MANAGE_MEDIA` reported
`allow`, yet the write failed with `RecoverableSecurityException: …
content://media/external_primary/images/media/1001681833`.

**Cause.** The fast path trusted `MediaManageAccess.isGranted()`; this OEM
reports the special access as granted while MediaProvider still rejects
in-place writes. The failure also happened after the backup file was created
but before any bytes were written, leaving ~11 MB orphan files in
`files/originals`.

**Fix.**
- `Compressor.canWrite()` probes the item with an `rw` open (no truncation);
  `confirmCompressSelection` requests `MediaStore.createWriteRequest` consent
  for the whole selection when any probe fails.
- The dimension ladder starts at `CompressionMath.firstDimensionFor(...)`
  (estimated from the 100 KB target) instead of encoding the 4096 px cap
  first: a batch no longer spends ~55 s per photo before reaching a rung that
  can actually fit.
- A failure before the write deletes the just-created backup
  (`wrote` flag); with "keep original" off, a successful write deletes it too.
- `refreshRow` now stores the file length (after EXIF is merged) and the
  encoded dimensions. Querying MediaStore immediately after the overwrite
  returns the *previous* size on this ROM, which made the grid show the old
  size and made the next sync treat the row as a foreign change.
- `DATE_MODIFIED` is truncated to whole seconds to match MediaStore.

**Verified.** 11.6 MB → 89,776 bytes (1739×1306), `compressedAtMs` set, no new
backup left behind, DB row matches MediaStore exactly after a second
compression (101,978 bytes).

### B17 — Swipe selection started on the wrong photo

**Cause.** `LazyGridItemInfo.offset` is relative to the padded content area,
while the long-press pointer position is relative to the whole grid node; the
Scaffold top padding was missing from the hit test, so a press on the photo in
row 3 selected row 5.

**Fix.** `photoCellsNow(topPad, startPad)` adds the Scaffold content padding
back before hit-testing (`GalleryScreen`).

### B18 — Compression discarded EXIF metadata and changed the capture date

**Symptom.** After compressing, camera photos lost lens/exposure/GPS details
and appeared under a different (insertion) date in the grid.

**Cause.** `copyExif` whitelisted nine tags through `ExifInterface`, dropping
everything else (maker notes, subsecond/timezone dates, XMP, ICC). Worse,
`MediaStoreIndexer.metadataChanged()` compared `dateTakenMs`: MediaProvider
resets `DATE_TAKEN` on an in-place overwrite, so the next sync overwrote the
date that `compressedEntity` had carefully preserved.

**Fix.**
- `MetadataCopier` transfers the original JPEG's EXIF TIFF block, XMP and ICC
  profile byte-for-byte into WebP `EXIF`/`XMP `/`ICCP` chunks (orientation
  patched to NORMAL since rotation is baked into the pixels). Non-JPEG sources
  fall back to the old tag-by-tag copy.
- `PhotoEntity.originalDateTakenMs` (schema v5) stores the pre-compression
  capture date; `compressedEntity` and `preserveCompressionMetadata` (indexer)
  keep using it even when MediaStore reports the write time.
- Unit tests: `MetadataCopierTest`, `CompressedEntityTest`,
  `PreserveCompressionMetadataTest`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` passes; on-device
verification pending.

### B19 — The selection bar hid actions and put "deselect" last

**Symptom.** The multi-select bar had more icon actions than fit on a phone
screen, so share/export/album/archive/delete and even "deselect all" required
a horizontal scroll or were effectively invisible. Selection also left the
floating tab dock on screen, competing with the action bar.

**Fix.**
- Reordered the bar: **deselect all** first, count, **show selected only**,
  compress, OCR, rules, then a `MoreVert` overflow for the destructive and
  less frequent actions.
- Added a temporary "show selected only" grid filter.
- The floating tab dock is hidden while selection mode is active.
- Every icon action explains itself on long-press (`HintIconButton`).

**Verified.** `./gradlew testDebugUnitTest assembleDebug` passes; release
0.12.0 installed and the selection bar fits on the device.

---

# Round 11 — 0.13.0 / code 47

## B20 — Long press near a photo's bottom edge selected the photo below

**Symptom.** Long-pressing a photo close to its lower edge selected the next
row's photo even though the touch was accurate.

**Cause.** `detectDragGesturesAfterLongPress` calls `onDragStart` with the
pointer position at the moment the long-press timer fires, not the original
down position (confirmed in the framework bytecode: the change returned by
`awaitLongPressOrCancellation` is used). A finger settles a few pixels during
those ~500 ms; near a cell's bottom edge that drift crosses into the cell
below, so the wrong photo was painted.

**Fix.** `GalleryScreen` records the real down position in a separate
`pointerInput`/`awaitEachGesture` and `SelectionSwipe.startCell(...)` prefers it
for the initial hit, falling back to the reported drag position only when the
down was over a header/gap. `SelectionSwipeTest` covers the drift case.

## B21 — Pull-to-sync always reported "updated 1"

**Symptom.** Pulling to refresh reported one updated photo even when nothing
was added, changed or deleted.

**Cause.** The incremental query deliberately uses `date_modified >=
checkpoint` so same-second edits are not missed, which re-queries the boundary
row every time. For a compressed photo that row always looked changed:
MediaProvider rewrites `DATE_TAKEN` on the in-place overwrite, and Room keeps
the original value, so `metadataChanged()` was true forever. A one-second
`DATE_MODIFIED` skew between MediaProvider and the wall-clock stamp stored by
`compressedEntity` had the same effect and also discarded OCR state.

**Fix.** `MediaStoreIndexer.mergeIndexedPhoto(...)` merges first and drops rows
whose merged value is identical to the indexed one, so no-op re-queries are
neither persisted nor counted. `normalizedFresh(...)` absorbs the ±1 s
`DATE_MODIFIED` skew for compressed photos and is shared with the
OCR-invalidation decision. `IndexedPhotoMergeTest` covers both cases and real
metadata/file changes.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` passes; on-device
verification pending.

---

# Round 12 — 0.13.1 / code 48

## B22 — Compression still showed per-photo write confirmations

**Symptom.** Even with "Modify and delete media" granted and the new grant hint,
compression still asked "Allow PocketGallery to modify this photo?" repeatedly.

**Cause.** Android requires `ACCESS_MEDIA_LOCATION` alongside `MANAGE_MEDIA`
before `MediaStore.createWriteRequest()` can skip the confirmation dialog. The
manifest never declared it. A successful `rw` descriptor probe also made the
app skip the batch write request entirely, so each `wt` overwrite fell back to
the system's per-item prompt.

**Fix.**
- Declare and request `ACCESS_MEDIA_LOCATION` with the media reads.
- `ManageMediaPolicy.shouldOfferOneTimeGrant` now includes the location grant,
  and the compression dialog can request it before opening Media management.
- `confirmCompressSelection()` always builds one `createWriteRequest()` for the
  whole selection. With both grants present it is silent; otherwise it is one
  dialog instead of one per photo.
- The gallery re-probes the grant state after returning from settings.
  `ManageMediaPolicyTest` covers all grant combinations.

## B23 — Gallery toasts/snackbars were hidden by the floating dock

**Symptom.** Short messages in the photo list and long-press icon hints were
drawn at the bottom of the screen, behind the translucent navigation dock.

**Fix.** The gallery's `SnackbarHost` is lifted by `DockBottomClearance`, and
`HintIconButton` text toasts use top-centre gravity with a density-scaled
offset. `HintToastPlacementTest` covers the offset calculation.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` passes; signed release
0.13.1 / code 48 installed and both behaviors confirmed on-device.

---

# Round 13 — 0.13.2 / code 49

## B24 — Bottom-edge long press still painted the photo below

**Symptom.** A long press near a photo's lower edge could still end up selecting
the next row's photo, even though the long-press start used the recorded down
position.

**Cause.** The fix only covered `onDragStart`. The first `onDrag` events still
hit-tested the pointer position reported after the ~500 ms long-press timer, so
the same settling drift immediately extended the selection into the row below.

**Fix.** `GalleryScreen` stores the start cell and its down position, and
`SelectionSwipe.cellAfterDrift(...)` keeps that cell until the pointer moves
more than the platform touch slop. Once the finger really drags, normal
hit-testing resumes. `SelectionSwipeTest` covers both the drift and a real
downward drag.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` passes; signed release
0.13.2 / code 49 installed and the bottom-edge long press confirmed on-device.

---

# Round 14 — 0.14.0 / code 50

## B25 — "Move to trash" was effectively permanent loss on MIUI

**Cause.** `MediaStore.createTrashRequest(..., true)` worked at the
MediaProvider level (the file was renamed to `.trashed-…` and `IS_TRASHED=1`),
but MIUI Gallery's **Deleted items** showed no items, and PocketGallery's sync
removed the row from its own index because normal MediaStore queries exclude
trashed rows. The photo was therefore invisible in both places, even though the
app never called `File.delete()` or `createDeleteRequest()`.

**Fix.** Removed every photo-delete entry point (selection bar, detail viewer,
rules) so the app cannot cause irreversible loss. The full change is recorded
in `docs/FEATURES.md` B25; archive is the recoverable replacement.

## B26 — Unfinished round-14 work could crash and silently fail

**Symptom.** The in-progress delete removal and archive-album change removed
`RuleAction.Type.DELETE` outright, used unbounded `IN (...)` queries, dropped
blocklist filtering from the sync deletion pass, and moved archived files with
no write consent.

**Cause.** Gson maps an unknown enum name to `null` without throwing, so a
saved DELETE action decoded to a `RuleAction` with a null type and crashed the
Rules list's exhaustive `when`. The archive implementation also wrote full
`PhotoEntity` rows (reverting concurrent OCR/compression state), overwrote the
saved pre-archive folder on repeated archive, and fell back to the archive
directory when unarchiving a legacy row.

**Fix.**
- Keep DELETE as a deprecated, non-selectable enum value; drop unknown/null
  actions and conditions during decode and add defensive `else` branches.
- Request one MediaStore write consent for archive batches; route rule
  ARCHIVE actions through the repository's targeted update; chunk every `IN`
  query at 900 and rethrow cancellation instead of swallowing it.
- Preserve `originalRelativePath` through compression and re-sync; skip file
  moves for legacy rows; restore blocklist/`.nomedia` deletion filtering with
  an id+path projection; normalise DATE_MODIFIED after an archive move so OCR
  text is not discarded.
- Report MediaStore sync failures in the UI instead of claiming unconditional
  success. `RuleEngineTest`, `ArchiveAlbumTest`, `WriteScopeTest`,
  `CompressedEntityTest` and `IndexedPhotoMergeTest` cover the regressions.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` passes; on-device
verification of the archive album is still pending.

## B27 — Archived-filter viewer could crash when toggling archive

**Symptom.** Opening a photo from the "archived" filter and using the detail
viewer's archive/unarchive button could leave the pager pointing past the end of
its photo list, or hide a photo the viewer was still displaying.

**Cause.** The viewer was opened with a fixed id list but no knowledge of the
filter it came from. `DetailViewModel.applyArchived()` removed the photo from
that list on every successful flag change, even when the viewer was opened from
"all photos" or from search/album screens where the photo must remain visible.

**Fix.**
- Pass `filterArchived` and `archiveToggleDisabled` through `Route.Viewer` and
  `DetailScreen`; hide the toggle entirely on album/search viewers.
- Only remove a photo from the local viewer list when its new flag actually
  matches the filter the viewer was opened under.
- Include both flags in the ViewModel key so the same id list cannot reuse a
  stale viewer state after switching filters.

Bumped to 0.14.1 / code 51 (patch) for this crash-safety fix. The signed release
was installed on the device; on-device verification of the full round is still
pending.

## B28 — 10k-photo OCR scan crashed with CursorWindow overflow

**Symptom.** On a 10k+ library the OCR scan crashed with
`IllegalStateException: Couldn't read row 1641, col 0 from CursorWindow`, both
on 0.14.1 and on the first parallel-OCR build 0.15.0. The same crash also
affected any other code path that did `SELECT *` over the whole `photos` table
(rules dry-run, bucket albums, album membership).

**Cause.** Android's CursorWindow holds about 1.6 MB per cursor. A full
`PhotoEntity` row has enough columns that ~1,600 rows exhaust it; `pendingOcr()`
and `allImages()` returned every row in one cursor.

**Fix.**
- Added `PagedIds.load()` and `LIMIT/OFFSET` id-only DAO queries for the OCR
  queue, all images and per-bucket photos. Ids are snapshotted before OCR marks
  anything RUNNING, so OFFSET does not skip rows.
- Full rows are reloaded with the existing 900-id `IN (...)` chunks.
- `pendingCount()` now uses `COUNT(*)` instead of loading the queue.
- Album membership uses a lightweight `id, bucketId` projection.
- The first 0.15.1 build still crashed: `observeGallery()` / `observeArchived()`
  were themselves unbounded `SELECT *` flows, so every OCR status write
  invalidated them and re-ran the 10k-row cursor. They now observe id-only
  flows and reload rows in 900-row chunks in `GalleryRepository`.
- The deletion pass's `id, relativePath` projection is also paged, and the
  unused unbounded `PhotoDao.all()` was removed.
- `PagedIdsTest` pins page boundaries and early stop; `ParallelBatchTest` still
  pins the 4x overlap, progress order, clamping and cancellation.

Bumped to 0.15.2 / code 54 after the second overflow path was found.

## B29 — Archive marked Room rows but never moved photos to the system album

**Symptom.** Archiving showed the photo as archived in PocketGallery, but the
file stayed in `DCIM/Camera/` and no `archived` / `pg-archived` album appeared
in the system gallery.

**Cause.** `ArchiveAlbum.relocate()` called
`resolver.update(collection, values, "_ID = ?", ...)`. MediaProvider rejects a
collection-wide `RELATIVE_PATH` change when the app does not own every row
(`Movement ... which isn't part of well-defined collection not allowed`), so
the update failed and was swallowed as `failed++`. The Room flag had already
been flipped, leaving the app and MediaStore out of sync.

**Fix.** Move the specific item URI instead:
`ContentUris.withAppendedId(collection, photo.id)` with a null selection. With
`MANAGE_MEDIA` or the per-batch write consent this is the supported way to
relocate one media row. Failures are now logged with the photo id and target
folder, and the existing partial-result message still reports them.

---

# Round 16 — 0.15.3 / code 55

## B30 — Compressed photos could lose their original DATE_TAKEN again

**Symptom.** After an in-place compression the photo could reappear at the top
of the system gallery (and sometimes under the compression day in PocketGallery)
even though the original capture date had been preserved before.

**Cause.** The restore after the overwrite wrote `DATE_TAKEN` and `DATE_ADDED`
in one `ContentValues` update and ignored the result. MediaProvider treats those
indexed columns as non-mutable on some versions: it accepts the call but keeps
the write time, or rejects the whole update because of `DATE_ADDED`, so the
carefully preserved `DATE_TAKEN` never landed. The single-photo viewer also
skipped the write-consent request whenever the `rw` probe succeeded, unlike the
batch path, so the follow-up row update could be denied.

**Fix.**
- `Compressor.restoreMediaDates` updates `DATE_TAKEN` and `DATE_ADDED`
  separately, logs failures, re-reads the row, and retries through the
  `IS_PENDING` handshake only when the values did not stick. The pending flag is
  always cleared in `finally`.
- `DetailViewModel.compressCurrent` always requests the batch write consent
  first, matching the gallery selection path; the direct `canWrite` path is now
  only a fallback when the request itself fails.
- `mediaDatesRestored(...)` is framework-free and unit-tested
  (`PreservedDateTakenTest`).

Both compression entry points (batch selection, rules/scheduled work, and the
single-photo viewer) go through the same `Compressor`, so the restore applies
to all of them.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` passes; on-device
verification of the system-gallery date is pending.

---

# Round 17 — 0.15.5 / code 57

## B31 — DATE_TAKEN restore must go through a media re-scan

**Symptom.** Round 16 (0.15.3) still left compressed photos at the top of the
system gallery. The row's `DATE_TAKEN` was the compression time while
`DATE_ADDED` still held the original day — clearest on screenshots, which have
no EXIF to fall back on.

**Cause.** `DATE_TAKEN` and `DATE_ADDED` are indexed, read-only columns for
apps. The device log is explicit:

```
W MediaProvider: Ignoring mutation of datetaken from com.pocketgallery
W MediaProvider: Ignoring mutation of date_added from com.pocketgallery
```

So neither the plain `ContentValues` update nor the `IS_PENDING` retry in
0.15.3 could ever change the value; both were silent no-ops. The provider only
refreshes `DATE_TAKEN` when it re-scans the file, deriving the date from EXIF
`DateTimeOriginal` (or `DATE_MODIFIED` when the file has no EXIF).

**Fix.**
- Before the MediaStore write, `Compressor.stampDateTakenExif` rewrites the
  WebP's `DateTimeOriginal`/`DateTime` to the preserved instant **in device-local
  time with the matching UTC offset**. The metadata copier keeps the original
  EXIF byte-for-byte, but that date may be in another timezone or carry no
  offset; a scanner that ignores `OffsetTimeOriginal` parses the raw string as
  local and would shift the photo. Local time round-trips correctly either way,
  and the same call creates the tags for screenshots with no EXIF at all.
- After the write, `Compressor.restoreDateTaken` calls
  `MediaScannerConnection.scanFile(...)` and waits (bounded, suspending) for the
  callback, then re-reads the row and verifies it with `mediaDatesRestored(...)`
  at second precision (EXIF has no sub-second part).
- `DATE_ADDED` is no longer touched: it is immutable and an in-place overwrite
  never changes it.
- The 0.15.3 detail-viewer write-consent change is kept: the single-photo path
  now requests the same batch write consent as the gallery selection path.
- `exifDateLocal(...)` is framework-free and unit-tested
  (`PreservedDateTakenTest`); the scan itself is best-effort and only logs if a
  ROM refuses it. The scan no longer blocks a cancellation behind a 5 s latch.

Both compression entry points (batch selection, rules/scheduled work and the
detail viewer) share `Compressor`, so the re-scan applies to all of them.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` passes; on-device
verification of the system-gallery date is pending.

---

# Round 18 — 0.15.6 / code 58

## B32 — Search/OCR highlight rectangles drifted away from the photo when zoomed

**Symptom.** Opening a search hit drew the amber rectangles correctly at 1×,
but pinch-zooming or panning the photo left the rectangles at their old
screen position, over the wrong part of the image.

**Cause.** `LineOverlay` was drawn by `DetailScreen` as a sibling of the pager,
with its own untransformed `FillMaxSize` canvas. `ViewerPage` applied
`graphicsLayer { scaleX, translationX, … }` only to the `AsyncImage`, so the
overlay never followed the image.

**Fix.** The overlay now lives inside `ViewerPage`, directly above the image,
and both use the same `graphicsLayer` block (scale, pan, pull offset and alpha).
The overlay only renders for the current page, so adjacent pager pages cannot
show another photo's OCR boxes.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` passes; on-device
zoom check pending.

---

# Round 19 — 0.15.7 / code 59

## B33 — Back from a photo or search jumped the gallery to the newest photos

**Symptom.** Opening a photo from the middle of the grid and pressing back (or
coming back from search results) landed on the latest photos instead of the
position the user left. It only happened after the Gallery tab had been
double-tapped once in the session.

**Cause.** `MainTabs` keeps the double-tap counter `jumpToLatestTick` for the
whole activity lifetime. `GalleryScreen` ran `LaunchedEffect(jumpToLatestTick)`
on every (re-)entry and scrolled to item 0 whenever the tick was greater than
zero. Leaving the gallery for the viewer or search disposes the screen, so the
effect started again on return with the old tick and jumped to the newest photo.

**Fix.** The handled tick is now remembered (`rememberSaveable`, so it also
survives route disposal) and the pure gate
`shouldJumpToLatest(tick, handledTick)` only fires for a tick that was not
handled yet. `JumpToLatestTest` covers the initial tick, a fresh double tap and
the two re-entry cases. The grid's own saved scroll position is restored
unchanged.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` passes; on-device
navigation check pending.

---

# Round 23 — 0.18.1 / code 63

## B34 — Removed the 30-day automatic original-backup purge

**Symptom.** Kept originals disappeared from `filesDir/originals/` without ever
appearing in the phone's trash, so a user who had ticked "keep original" could
not recover them, and the free-space gain was invisible in Android's storage
breakdown.

**Cause.** `BackupPurge.purge()` deleted backup files silently once their
mtime crossed a 30-day threshold. It ran only after a manual rule run or the
scheduled compression worker (`RulesViewModel`, `AutoCompressScheduler`), so
the deletion was both surprising and inconsistent: a batch or viewer
compression never purged at all, while a later rule run deleted old backups
without any UI or confirmation. The file was removed directly with
`File.delete()`, so the OS trash never saw it.

**Fix.** Deleted `BackupPurge` and every caller; removed `backupPurgeDays` from
`CompressionSettings`, `SettingsStore` and the Settings screen, and dropped the
now-unused `SettingsStore` dependency from `RuleRunner`. Kept originals are no
longer deleted automatically — they stay until the user explicitly discards
them. This is a stopgap: the originals still live in app-private storage, so
they remain invisible to the user until the planned originals album/restore
work lands.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` passes; on-device
check pending.

---

# Round 25 — 0.19.1 / code 65

## B35 — Original copies showed the compression time as their photo date

**Symptom.** After compression, the copy in `PocketGallery Originals` showed
the time of the compression instead of the time the photo was taken. This made
the new album look as if it contained newly created photos rather than the
pre-compression originals.

**Cause.** Two independent date paths drifted:
1. `OriginalsAlbum.insert()` supplies `DATE_TAKEN` when the pending row is
   created, but MediaProvider re-derives it when `IS_PENDING` is cleared. Camera
   JPEGs have EXIF `DateTimeOriginal` and recover the right date; screenshots
   and downloads without EXIF fall back to the publish time.
2. On the next sync, `mergeIndexedPhoto()` treated the drifted MediaStore date
   as a metadata change. Backup rows have no `compressedAtMs`, so
   `preserveCompressionMetadata()` passed the fresh (wrong) date through into
   Room, which is what the viewer's info panel displays.

**Fix.** The published copy now carries normalised EXIF date tags (local
wall-clock time plus offset, as already used for compressed photos) before it
is inserted, so both the system gallery and the app recover the capture date.
`preserveCompressionMetadata()` also covers original rows: their published
date is kept across index passes without inventing compression metadata.
`OriginalsRepository.repairDates()` runs once at startup and restores the
capture date of originals published by 0.19.0 from the linked compressed
photo's `originalDateTakenMs`. `IndexedPhotoMergeTest` pins the no-drift and
real-change cases.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` and
`./scripts/build-release.sh --no-copy` pass, and 0.19.1 / 65 was installed.
Compressing today's screenshot
`Screenshot_2026-11-30-11-03-24-243_com.eastmoney.android.berlin.jpg` produced
original `pg-original-1001682268-1796011527049.jpg` with MediaStore
`datetaken=1796007804000`, Room `dateTakenMs=1796007804000` and EXIF
`DateTimeOriginal=2026:11:30 11:03:24` (+08:00) — the screenshot's capture
time, not the 12:05:27 compression time recorded in `date_added`. Restore and
Discard remained unaffected. Older 0.19.0 originals have their Room date
repaired at startup; their existing MediaStore row keeps the old date until it
is recreated (or the system gallery re-scans it).

---

## 2026-12-22 — Added GitHub Actions release workflow and 1.0.0 What's New

**Change (CI/docs only, no version bump).** Added
`.github/workflows/release.yml`: tag pushes (`v<versionName>`) and manual
dispatch verify the tag against `app/build.gradle.kts`, restore the signing
keystore/properties from repository secrets, run unit tests, build and verify
the signed release APK, and publish it as a GitHub release. The release body
is read from `.github/release-notes/v<versionName>.md`; the first release notes
cover the 1.0.0 feature set. Refreshed the README project description in
English and Chinese and documented the signing secrets in `secrets/README.md`.

**Verified.** `actionlint .github/workflows/release.yml` exits 0 and
`./gradlew testDebugUnitTest assembleDebug lintDebug` passes (BUILD
SUCCESSFUL). Live release run awaits `KEYSTORE_BASE64` and
`KEYSTORE_PROPERTIES` repository secrets and the `v1.0.0` tag. Commit
`7b90bcb`.

---

## 2026-12-22 — setup-android still failed after switching to newline packages

**Symptom.** CI still failed in "Setup Android SDK": sdkmanager looked for one
package named `platform-tools\nplatforms;android-34\nbuild-tools;34.0.0`.

**Cause.** `android-actions/setup-android@v4` splits the `packages` input on
spaces (`input.split(' ')`), not commas or newlines, and passes each resulting
token to `sdkmanager` separately.

**Fix (CI-only, no version bump).** Pass the three packages as a single
space-separated line: `platform-tools platforms;android-34 build-tools;34.0.0`.

**Verified.** `actionlint .github/workflows/ci.yml` exits 0 and
`./gradlew testDebugUnitTest assembleDebug lintDebug` passes (BUILD
SUCCESSFUL). Release build not rerun for this CI-only change. Commit
`18b3b27`.

---

## 2026-12-22 — GitHub Actions failed on every push

**Symptom.** Every CI run failed in the "Setup Android SDK" step before Gradle
ran; after fixing that step, `lintDebug` failed with 13
`MissingTranslation` errors.

**Cause.** (1) `android-actions/setup-android@v4` takes newline-separated
`packages`, but the workflow passed `platform-tools,build-tools;34.0.0` as a
single comma-separated argument (plus an unsupported `api-level` input), so
`sdkmanager` could not find the package and exited 1. (2) `values-zh-rCN` and
`values-zh-rTW` were missing 13 search-history, search-section and
similar-results strings that had only been added to `values/` and
`values-en/`.

**Fix.** The workflow now installs `platform-tools`, `platforms;android-34`
and `build-tools;34.0.0` as separate lines and drops `api-level`. Added the
missing simplified and traditional Chinese translations. Version
**0.33.1 (109)**.

**Verified.** `actionlint .github/workflows/ci.yml` and
`./scripts/build-release.sh --no-copy` pass; `./gradlew testDebugUnitTest
assembleDebug lintDebug` passes (BUILD SUCCESSFUL). Commit `a645c93`.

---

## 2026-12-20 — Adopted the versioned App Development Playbook skill

**Change (no app version bump).** Added the project-agnostic playbook at
`.agents/skills/app-dev-playbook/` with semantic versioning starting at
`0.1.0` (`SKILL.md` frontmatter `version` + `CHANGELOG.md`), and wired it from
`AGENTS.md` with this repo's ledger/filename mapping. Removed inherited
project-specific examples from the skill references so the playbook points to
`AGENTS.md` for exact files and commands. Also recorded the standing dev flow:
when the phone is available, install the signed release after each app
fix/feature commit for user testing. App version remains `0.31.1` / `106`.

**Verified.** Docs/link check only (no app code change); `0.31.1` / `106`
release already built and installed on the phone.

---

## 2026-12-20 — Top-bar progress chips made the gallery jump while OCR/indexing ran

**Symptom.** Entering the app with many photos to OCR and index made the
right side of the top bar jump up and down constantly. With both automatic
tasks active, the OCR chip and the wider semantic-index chip could not fit
beside the filter chips and Search; the weighted spacer collapsed, the last
chip was squeezed to a narrow column, and its label wrapped onto 2–3 lines.
Every OCR count update changed the chip widths, so the wrapped line count (and
therefore the top-bar height and the whole grid below it) bounced.

**Fix.** The gallery top bar is now a fixed 48 dp row. Task chips live in a
weighted right-aligned area that leaves Search anchored and never wraps their
labels (`maxLines = 1`, `softWrap = false`). OCR/compression chips show a
compact percentage with tabular digits in a fixed-width slot (full `done/total`
remains in the content description), and the semantic-index chip uses the
short "Index" label while tapping it still opens the detail/ETA dialog. The
filter labels use the smaller label style so both chips and the progress area
fit on narrow screens. `TaskProgressTest` pins the percentage calculation.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` passes. Version
`0.31.1` / `106`.

---

## 2026-12-11 — A single unreadable photo restarted the semantic index forever

**Problem.** The pending query was "photo has no embedding row", so any photo
the pipeline could not embed (corrupt JPEG, unsupported codec, decode failure)
stayed pending for good. `pendingCount() > 0` then re-enqueued a scan on every
launch, re-ran the purge pass and retried the same file newest-first — the same
symptom as the raw-norm guard bug, with a different trigger.

**Fix.** New `embedding_failures` table (Room v9, `MIGRATION_8_9`, FK cascade
on `photos`). A failed attempt is recorded with its message, consecutive attempt
count and timestamp. The pending queries skip a photo once
`EmbeddingRetry.MAX_ATTEMPTS` (3) attempts failed, unless the photo was modified
after the last attempt (edited/re-compressed files get another chance). A
successful embed deletes the row, and a recipe change or the manual rebuild
clears them all. The scan log reports `parked embedding failures=N`.
Version `0.25.15` / `98`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` passes;
`EmbeddingRetryTest` pins retry-before-cap, parking at the cap, retry after an
edit, and re-parking.

---

## 2026-12-11 — Embedding index now invalidates itself when the recipe changes

**Problem.** The semantic index was keyed only by the hand-written
`MODEL_VERSION` string. Both recent defects (double-normalized input, broken
float16 codec) were fixed in code while the label stayed unchanged until someone
noticed, so rows written by the buggy pipeline still looked valid and poisoned
ranking. Relying on a string literal is exactly the failure mode that let those
bugs survive.

**Fix.** `EmbeddingFingerprint` derives a 16-hex-char identity from the bundled
model asset sizes (read from the APK zip directory, no 45 MB hashing on start),
the input size, the dimension, and explicit `RECIPE_VERSION`/`CODEC_VERSION`
constants. The pipeline persists `modelVersion+fingerprint` in Settings; on
mismatch it clears `photo_embeddings` and rebuilds, while a missing label (first
start after this build) adopts the current index without re-indexing 27k photos.
The check runs in `scanAll`, in `EmbeddingIndexWorker` before counting pending
rows, and in the launch-time auto-index trigger. Version `0.25.14` / `97`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` passes;
`EmbeddingFingerprintTest` pins determinism, sensitivity to each asset,
adoption-when-missing, invalidation on change, and the guard that a blank
fingerprint never wipes the index.

---

## 2026-12-11 — Chinese/Japanese/Korean text queries returned unrelated photos

**Symptom.** Typing a Chinese description in search produced a list dominated by
arbitrary photos, with the actually relevant ones buried or missing; the same
query's English translation behaved sensibly.

**Cause.** The bundled MobileCLIP text tokenizer is English-centric and
byte-level: Chinese text splits into rare byte fragments (`è ĵ Ŀ …`), so every
CJK query lands in nearly the same region of the embedding space. Measured on
device: "蓝色花纹布料" vs "股票行情截图" cosine **0.916**, vs "一只狗" **0.898**,
while the English equivalents scored 0.549/0.582. The semantic half therefore
added a near-constant score to a large block of photos and overrode the FTS
ranking.

**Fix.** `SearchQuery.hasUnsupportedSemanticScript` detects Han (including
supplementary planes), Hiragana, Katakana and Hangul; `searchFused` keeps those
queries lexical (FTS-only) instead of fusing a meaningless vector. Mixed queries
with any CJK also stay lexical. Added `SearchQueryTest` cases for the supported
and unsupported ranges (Latin, accented text and emoji keep the semantic half).
Version `0.25.13` / `96`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` passes.

---

## 2026-12-11 — Semantic index restarted on every launch (raw-norm guard too tight)

**Symptom.** Every time the app opened, the index chip came back and
"Find similar" re-indexing ran again — always over the most recently added
photos, even though those photos had been indexed hours earlier.

**Cause.** `VectorMath.isUsableImageEmbedding` bounded the *raw* vision output
norm to `0.5–2.0`, assuming photos stay near 1.0. The bundled graph ends in a
plain projection with no output normalization, so the raw norm depends on the
scene: measured 0.66–1.15 for ordinary photos, **2.5035 for an all-white
256×256 input** and 3.0124 for all black. Sixteen white-background screenshots
(1080×2400) therefore produced legitimate embeddings of norm 2.34–2.50 that the
guard rejected (`Invalid image embedding (norm=2.5034904 max=1.0280352)`). They
never received a row, so `pendingCount()` could never reach 0 and
`maybeStartAutoEmbedIndex` re-enqueued the scan on every launch, newest photos
first, re-running the full purge pass each time. The guard — not the model — was
wrong: a Python oracle replaying the app's exact plan/sample/crop math produced
the same 2.5035 with healthy dominance (0.411) and spread (~379 of 512).

**Fix.** Widen the window to `0.1–10` in `VectorMath`, which still rejects
storage/preprocessing artifacts (double-normalized vectors land at ~1e6) while
accepting bright and dark scenes. `VectorMathTest` pins 0.66, 1.15, 2.5035 and
3.0124 as accepted and keeps the ×1e6 rejection. Version `0.25.12` / `95`.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` passes; after
installing `0.25.12`, the 16 screenshots got rows (27,852 v6 rows, pending 0),
the index chip disappeared, and a force-stop + relaunch produced zero new,
rewritten or deleted embedding rows.

---

## 2026-12-10 — Similar-photo results collapsed to unrelated photos (float16 encoder bug)

**Symptom.** "Find similar" often matched unrelated photos at cosine ≈ 1.0 while
the genuinely similar photos were missing (or only appeared after lowering the
threshold). Text search results were similarly dominated by one or two random
photos.

**Cause.** `VectorMath.floatToFloat16Bits` (the compact on-disk storage codec)
used the wrong shift constant (`113` instead of `126`) in the subnormal branch.
Any component with magnitude below 2^-14 (≈6.1e-5) — a normal occurrence in a
CLIP embedding, where many components are close to zero — was encoded about
2^13 times too large, spilling the significant bits into the exponent field:
`1.0e-5 → 48128`, `-1.04e-5 → -26.9`, and in extreme cases `inf`/`NaN`.
Because the vector was normalized *before* encoding, the stored row looked like
a healthy embedding with one absurd component; reading it back and normalizing
produced a near one-hot vector that matched only other broken rows at ≈1.0.
The ONNX vision model itself was always correct — only the storage round-trip
was broken, which is why the same photo embedded fresh in the viewer looked
fine while its stored row was poisoned.

**Fix.** Use `126 - exp` when producing a subnormal half, which is the correct
scaling (`h = significand >> (126 - exp)`), and mask the result to the 10-bit
mantissa field. Added `Float16CodecTest` (reference bit patterns for subnormal
values, tiny-value round-trip, random CLIP-like vector round-trip, unit norm
after storage) so the encoder cannot regress silently.

Rows written by the broken encoder cannot be repaired in place, so
`MODEL_VERSION` is bumped to `mobileclip-s0-256-v6`, which makes the existing
pending-row query recompute every embedding. As a second line of defence the
indexer also drops stored vectors that fail `VectorMath.isUsableImageEmbedding`
(finite, no dominant component, inside the raw-norm window) at scan start and refuses to
write invalid vectors, and the search path ignores unclean rows and recomputes
the source photo instead of trusting a degenerate cached row.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` passes; after
re-indexing, stored rows have norm ≈1.0, and the five newest photos
(221253/221255/221256/221258/221419) match each other above the default
threshold.

---

## 2026-12-07 — 0.21.2 release crash on launch (ONNX Runtime R8)

**Symptom.** 0.21.1 (release) crashed on app open.

**Cause.** `OnnxEmbeddingEngine` uses ONNX Runtime, which calls back into Java
classes via JNI by name (e.g. `ai.onnxruntime.TensorInfo`). R8 stripped those
classes from the release build, causing `ClassNotFoundException:
ai.onnxruntime.TensorInfo` during embedding/session init.

**Fix.** `proguard-rules.pro` keeps `ai.onnxruntime.**`. The auto
embedding-index trigger is also wrapped in `runCatching` so an embedding/index
failure cannot crash startup.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` passes; release
`0.21.2` / `69` built and installed.


---

# Round — UX polish (0.40.0 / 117)

## B27 — Bottom-edge tap opened the photo below

**Symptom.** Tapping near the bottom of a photo could open the next row's
photo (and long-press hit-testing could drift with it).

**Cause.** The grid's `pointerInput(Unit)` coroutine captured the Scaffold
content padding from the first composition. When the top chrome changed
height (syncing/OCR status strip appearing), the hit-test cells were shifted
up relative to the visual grid; taps near the bottom mapped to the row below.

**Fix.** Read the current top/start padding through `rememberUpdatedState`
inside the pointer loop (`GalleryScreen`).


## B28 — Black viewer with only back/more, and photo under the controls

**Cause.** `DetailViewModel` started with an empty photo list and loaded every
requested row asynchronously; a slow/failed load left an empty state with no
counter and no bottom bar. ViewModels keyed by list hash/start survived in the
Activity store, so reopening the same target could reuse an empty VM. The
viewer Scaffold also painted the photo edge-to-edge under the top/bottom bars.

**Fix.** Seed the viewer with the caller's in-memory photos, give each open a
fresh ViewModelStore, refresh from Room defensively with loading/error states,
and inset the pager between the chrome bars with a full-screen blurred
backdrop behind (`DetailScreen`, `MainActivity`, `DetailViewModel`).

## B29 — Instant language crash and search bar gap

**Symptom.** Switching language in-app crashed with
`No ActivityResultRegistryOwner was provided`; with the keyboard up the
search field floated far above the IME.

**Cause.** The localized `createConfigurationContext` overrode `LocalContext`
with a context whose owner chain no longer reached the Activity. Separately,
the window still resized for the IME while `imePadding()` added the IME inset
again.

**Fix.** Wrap the localized context around the Activity-backed context
(`LocaleManager.LocalizedContext`), read runtime messages via
`resources.getString`, and set `windowSoftInputMode="adjustNothing"` so
`imePadding()` owns the IME inset exactly once.

## B30 — Compress page overloaded and one stray tap away from the gallery (1.2.0 / 125)

**Symptom.** The Compress page felt like a pile of controls bolted onto the
original hub, and it was easy to end up in the Photos gallery by mistake.

**Cause.** Later features were appended as separate flat Material cards,
mixing `TextButton` / `OutlinedButton` / flat `Card` styles that did not match
the Settings/Originals card system. Two navigation traps compounded it: the
full-width "Choose photos" text button sat directly under the primary Compress
button; the finished state put a filled "Open Photos" button in the primary
button slot, so a lingering tap after confirming compression landed straight
in the gallery; and the list's 24dp bottom padding let the floating dock cover
the bottom cards, so taps meant for them hit the dock's Photos tab.

**Fix.** Rebuilt `CompressScreen` as a sectioned page in the shared design
language (Overview / Batch options / Storage & originals / Hand-pick), moved
hand-picking to its own clearly labelled bottom row whose subtitle states it
opens Photos in selection mode, replaced the done-state primary CTA with a
tonal "View originals" plus a quiet text "Open Photos", and gave tab content
116dp bottom clearance (32dp when pushed from Settings) so nothing sits under
the dock. Verified on device in English and Simplified Chinese; the prototype
mirrors the same layout and was checked in headless Chrome.
