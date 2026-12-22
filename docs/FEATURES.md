# Feature requests (implemented in 0.5.0)

Recorded 2026-11-15 from user feedback. All items below are implemented; see
`docs/TODO.md` for the per-item build/commit trail and `docs/FIXES.md` for the
bug-fix audit.

## F1 — Global grid zoom

Pinch/zoom out the gallery so a row can show more than 3 photos: cycle through
**3 → 4 → 8 → 16** columns, then back to 3 on the next zoom-out level.
Currently `GalleryScreen` hardcodes `GridCells.Fixed(3)`.

## F2 — Separate year element

Show the year as its own visual element in the gallery so years are clearly
separated. Today `MonthSections`/`MonthSection` renders a combined `MM/YYYY`
header.

## F3 — Auto-hide the bottom navigation while scrolling

When scrolling down through photos, hide the bottom bar to free space, and show
it again when scrolling up. Applies to the gallery grid (and arguably album
detail).

## F4 — Shrink or remove the "PocketGallery" top bar

The app title is not necessary; make the top bar as small as possible (or remove
the title) to avoid visual clutter. Keep the scan/sync actions reachable.

## F5 — Move Rules out of the bottom navigation

Rules should live in Settings (or another secondary entry), not occupy one of
the four bottom-nav columns.

## F6 — Batch OCR / compress / apply-rules from the gallery

Already identified as P1-1 in [docs/PHASE4-REVIEW.md](PHASE4-REVIEW.md); keep it
on the feature list until the multi-select bar exposes these actions.

---

# Feature requests — round 4 (2026-11-18)

Implemented in 0.6.22 / code 29; see `docs/FIXES.md` §8 and `docs/TODO.md`.

## F7 — Link from a search hit to adjacent photos

While viewing a search result, a link button swaps the pager to the full
gallery around that photo so related neighbours can be checked. Back (or the
same button) returns to the search hit, then the next back returns to the
preserved search results.

## F8 — Fast-scroll thumb on the gallery

A slim side thumb appears while the grid scrolls and lingers ~1.5 s after the
last scroll event so it can be grabbed. Dragging/tapping maps the lane position
proportionally through every photo (much faster than flinging to old years).

## F9 — Sync gestures for the gallery

- Double-tap the already-selected Gallery tab to run an incremental sync.
- Pull down at the top of the gallery (even when already up to date) to sync.
- Both report a result, including “已是最新 / Already up to date” when nothing
  changed.

## F10 — Month hint on the fast-scroll slider

While scrolling — and especially while dragging the side thumb — a small pill
next to the lane shows the month under the thumb, so the user can aim for a
date instead of guessing from photo thumbnails.

---

# Round 6 — requested features (2026-11-18)

Implemented in 0.8.0 / code 31; details in `docs/FIXES.md` §10.

## F11 — Pull down to leave the viewer
## F12 — Live compression progress and a non-blocking batch
## F13 — Keep-original backup option (default off)
## F14 — Smooth 16-column grid scrolling

See “Ideas from other phone galleries” in `docs/IDEAS.md` for the suggested
next features.

---

# Round 7 — requested features (2026-11-19)

Implemented in 0.9.0 / code 32; bug details in `docs/FIXES.md` §11.

## F15 — Batch share from the selection bar

A share icon sends every selected photo/video through `ACTION_SEND_MULTIPLE`
with the system chooser. The MIME type is `image/*`, `video/*` or `*/*` for a
mixed selection; target apps receive temporary read access to the MediaStore
URIs. Offline: no `INTERNET` permission is involved.

## F16 — Batch export to a folder

An export icon opens the SAF folder picker and copies the selection into the
chosen folder. Existing names are numbered (`name (1).jpg`), images and videos
keep their extensions, and the selection clears once the copy succeeds. A
snackbar reports the copied count (or the partial result).

## F17 — Swipe to select across the grid

A long press starts selection on the touched cell; dragging across further
photos selects every cell crossed without lifting the finger. Starting the
gesture on an already-selected photo deselects as it paints (symmetric
behaviour), and the release does not toggle the cell again.

---

# Round 8 — 0.10.0 / code 35 (label fix in 0.10.1 / 36)

## F18 — Simplified and Traditional Chinese, in-app language selection

The APK bundles four complete string sets: default/简体中文 (`values/`),
English (`values-en/`), Simplified Chinese (`values-zh-rCN/`) and Traditional
Chinese (`values-zh-rTW/`, converted from the base with Taiwan-friendly terms
such as 相簿 / 設定 / 資源回收筒). All four have the same 182 string names.

Settings → Language offers **System default / English / 简体中文 / 繁體中文**.
`LanguageStore` persists the choice in synchronous SharedPreferences so
`attachBaseContext()` can apply it before DI is ready; `LocaleManager` wraps
the Application and Activity contexts and the Activity is recreated so Compose
recomposes with the new strings. No runtime download — the app stays offline.

Language names are shown as **endonyms** in every locale — `English`,
`简体中文`, `繁體中文` — so a speaker who only reads one of those languages can
always recognise their own option regardless of the current UI language.
Only the "System default" hint and the dialog text are localised per UI locale.

---

# Round 9 — 0.11.0 / code 37

## F19 — Double-tap returns to the newest photos

Double-tapping the Gallery tab used to trigger a manual sync. It now returns
to the **latest photos** instead: the selection is cleared, the All-photos
filter is restored and the grid animates back to item 0, no matter which month
or scroll position was being browsed. Double-tapping the **All photos** chip in
the top bar does the same thing. Manual sync remains available through the
pull-to-sync gesture.

---

# Round 10 — 0.12.0 / code 38

## F20 — OCR-based compression rules + scheduled automation

`RuleCondition.Type.OCR_TEXT` matches on the stored OCR index: a photo can be
selected by a minimum number of kept lines, a minimum character count, or both
(the thresholds are conjunctive, and at least one is required). This keeps
scenery photos, which normally produce no OCR text, out of the compression
pass. `OcrLineDao.statsForAll()` supplies `COUNT(*)` / `SUM(LENGTH(text))` per
photo; `RuleEngine.evaluate` accepts the stats so the logic stays pure and
unit-tested.

Settings → Automation adds:

- **Automatic OCR** (default on): starts the OCR batch after indexing.
- **Scheduled compression** (default off): a WorkManager periodic job runs the
  enabled rules with **COMPRESS actions only**. Deletion, archiving and album
  moves remain manual (they need the dry-run preview). The job requires
  charging, a healthy battery and free storage, and skips photos already
  compressed so a daily run never re-encodes lossily.
- **Run once now** for an immediate pass.

## F21 — Selection bar cleanup

The gallery selection bar now starts with **Deselect all**, then count,
**Show selected only** (temporarily filters the grid to the selection),
compress, OCR, rules, and a `MoreVert` overflow for share / export / album /
archive. Every action is reachable without horizontal scrolling, and
the dock disappears entirely while selection mode is active.

## F22 — Swipe again to deselect

Swipe-to-select is symmetric: starting the drag on a selected photo removes it,
and crossing already-selected cells while painting deselects them.

## F23 — Automatic, cancellable OCR and compression

The top-right OCR button is gone. Automatic OCR exposes a progress chip with a
cancel action; the manual compression batch exposes the same chip and cancels
its coroutine job. Selection-mode OCR still runs on demand.

## F24 — Long-press hints on every icon action

`HintIconButton` wraps icon actions with a long-press Toast explaining the
symbol. It is used across the selection bar, task chips, gallery top bar and
the detail viewer.

## F25 — Native OCR text selection, no popup

The text tab no longer shows the "tap a line to highlight" hint. Tapping a line
copies it immediately; long-pressing enters the platform `SelectionContainer`,
whose expandable handles sweep across lines. The old single-line word dialog
was removed.

## F26 — Compress from the detail viewer

The viewer's bottom bar has a compress action with an inline spinner, using the
global target and keeping a backup. It reuses the same `canWrite` probe and
system write-consent fallback as the batch action, then refreshes the row so
the info panel shows the new size.

## F27 — iOS 26-style floating dock

The bottom navigation is now a translucent, rounded, edge-inset floating dock
with a soft highlight behind the selected tab. It slides away while scrolling
and while selection mode is active.

---

# Round 11 — 0.13.0 / code 47

## F28 — One-time grant for modifying photos

The compression estimate dialog now offers the "Grant" shortcut whenever a
real `rw` probe fails, even if `MediaStore.canManageMedia()` claims the special
access is already granted (reported on MIUI). Granting "Modify and delete
media" once in system settings stops the per-photo "Allow PocketGallery to
modify this photo?" confirmation from appearing on every overwrite. The
decision is pure (`ManageMediaPolicy.shouldOfferOneTimeGrant`) and unit-tested.
Since round 14 the same grant also covers archive moves; delete is no longer a
feature.

## F29 — Compressed photos keep their place in the system gallery

After an in-place compression the EXIF date is carried into the WebP, but
MediaProvider indexes its own `DATE_TAKEN` column and treats app writes to it
as read-only (logcat: `Ignoring mutation of datetaken`), leaving the write time.
The system gallery therefore showed the compressed photo as a brand-new picture
at the top of the timeline. Since round 17 `Compressor` rewrites the file's EXIF
date tags to the preserved capture instant in **device-local time with the
matching offset** (so screenshots without EXIF and originals from another
timezone are covered, and scanners that ignore the offset still recover the same
instant) and then triggers a media re-scan — the only supported way to make the
provider re-derive `DATE_TAKEN` — and verifies the re-read value. `DATE_ADDED`
is immutable and an in-place overwrite never changes it, so it is left alone.
Best-effort: a ROM that refuses the scan does not fail the compression.

`preservedDateTakenMs(...)`, `mediaDatesRestored(...)` and `exifDateLocal(...)`
are framework-free and unit-tested (`PreservedDateTakenTest`). The single-photo
viewer requests the same write consent as the batch path. Both entry points share
`Compressor`, so the keep-or-discard choice applies to batch, rules/scheduled
compression and the detail viewer alike.

---

# Round 12 — 0.13.1 / code 48

## F30 — Complete one-time write-access setup

The compression estimate now checks all three signals Android needs for silent
in-place writes: `MANAGE_MEDIA`, `ACCESS_MEDIA_LOCATION`, and a real `rw` probe.
Its Grant button requests photo-location access first, then opens Media
management when needed. The resulting write permission is requested once for
the whole selection through `MediaStore.createWriteRequest()` rather than
being inferred from a probe that can succeed while `wt` still prompts.


# Round 14 — 0.14.0 / code 50

## B25 — Photo delete removed entirely

**Symptom / request.** Deleting a photo left it unrecoverable: it disappeared
from PocketGallery and was not visible in the phone Gallery's trash. To
guarantee the app can never cause permanent photo loss, the delete feature is
removed from the gallery selection bar, the detail viewer, and rules.

**Cause.** The app was correctly calling
`MediaStore.createTrashRequest(..., true)`. On the MIUI/HyperOS test device,
MediaProvider logged `Moving … to .trashed-…` and the row's `IS_TRASHED` became
`1`, but MIUI Gallery's own **Deleted items** page still said “No items here”.
PocketGallery's sync then dropped the row from its Room index because the normal
MediaStore projection excludes trashed items. There was no app-side
`File.delete()` or `createDeleteRequest()`; the photo was effectively lost
because Android's trash is invisible to the OEM gallery and the app had no
trash/restore UI of its own.

**Fix.**
- Removed the gallery selection-bar delete, the viewer delete button and the
  trash-confirm / manage-media-grant dialogs.
- Removed `GalleryRepository.prepareTrash()`, `TrashPolicy`, the `confirmTrash`
  setting and `ManageMediaPolicy.shouldPromptBeforeDelete()`.
- Rule actions no longer offer or execute DELETE. The enum constant is kept
  only so Gson can still read rules saved by older versions; it is filtered on
  decode, hidden from the picker, and ignored by the engine. Unknown/null
  action and condition values are also dropped instead of crashing the Rules
  screen. `PhotoDao.deleteByIds` is kept — it is only used by the indexer to
  drop rows whose files vanished externally.
- Removed the delete-related strings from all four locales and updated the
  remaining "modify media" strings so they no longer promise deletion.

## F31 — Archived photos are a real system gallery album

**Request.** When a photo is archived in PocketGallery it should also appear in
a system gallery album, named "archived" (or "pg-archived" if the system
already owns an "archived" album).

**Fix.**
- Archiving relocates the photo's MediaStore row into `DCIM/archived/`
  (or `DCIM/pg-archived/`). The `_ID` is preserved, so the Room `archived`
  flag stays valid; unarchive moves the photo back to its saved folder (or
  `Pictures/` / `Movies/` for legacy rows with no saved path).
- `ArchiveAlbum.resolveName()` checks MediaStore buckets and the local index
  case-insensitively, sanitises the persisted name, and falls back to
  `pg-archived` when an `archived` album already exists.
- The gallery and detail views request one MediaStore write consent for the
  whole archive batch. Rule ARCHIVE actions join the same consent scope.
- `PhotoEntity.originalRelativePath` (schema v6) records the pre-archive
  folder. Targeted Room updates replace the earlier full-row upserts, so
  concurrent OCR/compression state cannot be reverted; compression and sync
  preserve the saved path.
- `ArchiveAlbum.relocate()` is best-effort: failures are counted and reported,
  never thrown into the UI. Date fields are written back so a folder move is
  not mistaken for a file edit that would discard OCR text. Videos remain
  read-only (flag only, no MediaStore move).
- Robustness: every `IN (...)` query is chunked (900 ids); the deletion pass
  keeps blocklist/`.nomedia` filtering with a small id+path projection;
  cancellation is rethrown while ordinary failures are reported as results.

The feature would normally ship as 0.14.0 / versionCode 50, but a follow-up
crash-safety fix in the detail viewer (see `docs/FIXES.md` B27) bumped it to
0.14.1 / versionCode 51. Round 14 is committed; on-device verification of the
archive album is still pending.


# Round 15 — 0.15.2 / code 54

## F32 — Parallel OCR workers for large scans

**Request.** With more than 10,000 photos, OCR is still slow. Each photo's
recognition is independent, so the scan should overlap work and be at least 4x
faster.

**Fix.**
- `ParallelBatch` runs a fixed pool of four workers on non-low-RAM devices
  (two on low-RAM devices), handing out items through an atomic cursor. Each
  item is processed exactly once; progress callbacks are serialised so they
  stay monotonic even when workers finish out of order.
- `OcrEngine.newSession()` / `close()` let ML Kit create one recognizer per
  worker instead of sharing a native session across concurrent calls. Sessions
  are released in `finally`, including on cancellation.
- `OcrPipeline.scanAll()` uses isolated sessions and atomic result counters.
  Cancellation is still checked before every item, so WorkManager stop requests
  end within one photo. `ParallelBatchTest` pins 4x overlap, progress order,
  clamping and cancellation.

The 10k-photo test also exposed CursorWindow overflows in the old unbounded
`SELECT *` scan and gallery queries (see `docs/FIXES.md` B28), so the shipped
version is 0.15.2 / versionCode 54 (patch bump, code +1).


# Round 20 — 0.16.0 / code 60

## F33 — Selection mode keeps the bar quiet

**Request.** When photos are selected, the "run" (apply rules) button is too
prominent; it should move into the "more" popup to reduce distraction.

**Change.** The selection bar now keeps only deselect, the count, show-selected-
only, compress, OCR and the overflow button. Apply rules moved into the overflow
menu, alongside share / export / add-to-album / archive.


## F34 — Add-to-album chooser is fully selectable

**Request.** In the add-to-album popup every available album name should be
selectable, and a new album should still be creatable from the same place.

**Change.** The chooser now makes the whole album row (checkbox *and* name)
toggleable, keeps a scrollable list of all custom albums, and explains the empty
state. Typing a name now resolves to an existing album case-insensitively
instead of silently doing nothing because `createCustomAlbum` rejected the
duplicate; a genuinely new name is created and selected in the same confirm.
`matchingAlbumId(...)` is unit-tested (`AlbumChooserTest`).


## F35 — Faster, actually cancellable batch compression

**Request.** Batch compression takes too long and could not be cancelled once
started. The photos are independent.

**Findings + change.**
- Compression is CPU-bound: decode → scale → WebP encode (plus file IO and a
  media scan). Overlapping more work than there are cores does not make a single
  photo faster.
- The batch now uses `ParallelBatch` with 1 worker on low-RAM devices, 2 on
  ≤4-core devices and 3 on larger ones (`CompressionMath.parallelWorkers`,
  tested). Workers pull from an atomic cursor, so no photo is processed twice,
  and progress stays monotonic.
- `Compressor.compress` checks the coroutine between every heavy stage (read,
  bounds, each rung, each quality search step, before the destructive write). A
  cancellation now stops within a photo instead of after the whole batch.
- The post-write media scan is suspending and bounded (2 s) instead of a
  blocking latch, so it no longer delays cancellation. Cancelling after the
  write keeps the backup (the original was already replaced).
- The top-bar progress chip's cancel button is unchanged, but it now takes
  effect promptly.



# Round 24 — 0.19.0 / code 64

## F36 — Visible originals album with restore

**Request.** Compression did not seem to free space, and the kept originals
were invisible in app-private storage. Originals should be kept by default in a
real system album, removable only by an explicit choice, and restorable.

**Change.**
- Before an in-place overwrite, `OriginalsRepository` publishes the
  pre-compression bytes as a new MediaStore image in `PocketGallery Originals`
  (falling back to `pg-originals` if that bucket name is taken). The compressed
  photo keeps its own `_ID`, folder, dates, OCR and albums; only a short-lived
  staging copy remains in `filesDir/originals`.
- The estimate checkbox is now **"remove the original copy directly"**, off by
  default. The estimate shows space saved immediately (zero while originals are
  kept) and space saved after those copies are discarded. Rules/scheduled
  compression keep originals by default.
- Both sides are linked in Room (schema v7). Original rows never appear in the
  main gallery, OCR queues or search results; they appear in the system album
  and can be opened in the viewer.
- The viewer hides Compress for original/compressed-with-original rows and
  offers confirmed **Restore original** and **Discard original copy** actions.
  Restore overwrites the compressed row in place, preserves its user/OCR state,
  clears the compression flags and removes the original copy; discard deletes
  only the app-created original, never the compressed photo.
- Re-compressing an already-compressed photo is a no-op, so the pristine original
  cannot be replaced by a second lossy encode.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` passes; on-device
check pending.

## F37 — Configurable viewer button order

The viewer's bottom bar is no longer hardcoded in source order. Settings →
**Viewer button order** lists the five slots (adjacent photos, text, compress /
original actions, archive, photo info) with up/down controls; the order is
persisted in DataStore and applies to every photo viewer. Unknown or duplicate
stored ids are ignored and missing actions are appended, so older preferences
stay valid. The default order puts **Photo info last** (adjacent → text →
compress → archive → info); buttons that do not apply to the current photo are
still skipped, so the visible sequence can be shorter.

## F38 — Grouped similar-photo results

**Request.** "Find similar" opened one photo and left the rest to swiping, with
no overview and no sense of how confident each match was. Results should look
like text search (a grid) and be organised by confidence, closest first, with
the low-confidence tail folded but available.

**Change.**
- `Find similar` now collects matches down to 50% cosine (`SIMILAR_EXPLORE_FLOOR`,
  capped at `SIMILAR_EXPLORE_LIMIT = 200`) instead of filtering at the default
  threshold, and opens a **grouped grid**: one grid, a section per 10% band
  (`SimilarityBands`), each header showing the band and its count.
- Bands entirely below the user's default threshold start **folded** (their
  header stays visible with a Show control); a band that straddles the
  threshold, e.g. 80–90% at an 83% default, stays open. Expanding or collapsing
  a band is a per-session override.
- Every cell carries its score (e.g. `91%`). Tapping a cell opens the existing
  pager at that photo, with the score label and threshold slider; **back** from
  the pager returns to the grid, back from the grid restores the photo the
  search started from.
- The grid keeps the system status bar and uses the configured grid density;
  the pager stays immersive.
- The pager's threshold slider now uses the same exploration window, so 50%
  really means 50% instead of being cut by the old relative-to-best filter.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` passes;
`SimilarityBandsTest` covers decile mapping (including 1.0), band ordering,
non-finite/zero scores, the fold rule and threshold clamping. On device
(0.26.0): a screenshot with no match above 83% now shows folded 70–80%,
60–70% and 50–60% bands; a near-duplicate cluster shows 90–100% open with 25
cells at 99%/93%/92%…, and tapping a cell opens 1/160 with
"Visual similarity: 74% (threshold 83%)".

## F39 — Separate exact text matches from semantic-only search results

**Request.** One search box mixes two very different signals: photos whose OCR
text / filename / album actually contains the query, and photos the CLIP
semantic half merely ranks as related. Blended into one list, the user cannot
tell which is which, and the semantic tail can bury the exact hits.

**Change.**
- `GalleryRepository.searchFused` now returns `FusedSearchResults(exact,
  related)` instead of one blended list. `exact` is the existing FTS result
  (OCR text, filename, album name); `related` is the semantic top-K minus
  anything already matched lexically (`SearchSections.relatedIds`, score order
  preserved, no duplicates).
- The search grid renders two sections in one scrolling grid: **Text matches
  (N)** first, then **Related by meaning (N)** with the hint "No text match —
  ranked by semantic similarity". A section with no hits is omitted, so a
  lexical-only or semantic-only query still reads as one clean list.
- The viewer still receives one list (`exact + related`) so swiping between
  results keeps working; tapping a related cell opens its absolute position
  (e.g. 13/72 with 12 exact matches).
- The blended `SEMANTIC_WEIGHT`/`FTS_WEIGHT` score is gone: exact hits keep
  their FTS (date) order, and the related section is ordered by raw cosine.
  CJK queries and a missing embedding engine still degrade to FTS only.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` passes;
`SearchSectionsTest` covers order preservation, exact-match exclusion, duplicate
removal and empty inputs; `SearchResultsTest` covers the blank-query reset with
the new generic result type. On device (0.27.0): `bankabc` shows
"72 results · Text matches (12) · … Related by meaning (60)" and a related cell
opens 13/72; `bankbankabc` (no text hit) shows only the related section.

## F40 — Recent search history

**Request.** Repeating a query meant retyping it; the search screen forgot
everything on exit, including when a search was abandoned after one look.

**Change.**
- The last five queries the user actually ran are persisted in DataStore
  (`SearchHistory`, newest first, case-insensitive duplicates collapsed,
  re-running an old query moves it back to the top). A query is recorded on
  IME **Search** and when a result is opened.
- While the field is empty the search screen lists the recent queries: tapping
  one runs it again, the per-row **×** forgets just that entry, and **Clear
  all** empties the list. With no history the old hint is shown.
- The history stays local to the device and is never sent anywhere.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` passes;
`SearchHistoryTest` covers newest-first order, dedupe (case/space), the
five-entry cap, blank input, per-entry removal and encode/decode round-trip. On
device (0.30.0): after running `猫`, the empty field lists it under "Recent
searches" with a per-row ×; tapping × removes just that row and restores the
hint.

## F41 — One-tap switch between text and semantic results

**Request.** Text matches and semantic results were stacked in one grid, so a
large "Related by meaning" tail pushed the exact hits out of view and vice
versa. The two groups should be reachable left/right, or fold into one view
that switches with a single tap.

**Change.**
- When both groups have hits, the grid starts with two tabs in one row —
  **Text matches (N)** on the left and **Related by meaning (N)** on the right.
  Tapping a tab folds the other group away and shows the chosen one.
- The default is the text group (it is the stronger signal); a semantic-only
  query opens directly on the related group with no empty tab.
- The score-ordered related list, its hint, the sectional headers and the
  absolute viewer position (offset by the exact count) are unchanged. The
  viewer still receives `exact + related`, so swiping across the boundary works.
- The selected tab resets to the default for each new query.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` passes. On-device
check: a query with both groups shows the two tabs, switching left/right
changes the visible section in one tap, and opening a related cell still lands
on its absolute page (e.g. 13/72); a text-only or semantic-only query shows one
section without tabs.

## F42 — Chinese semantic search (Simplified and Traditional)

**Request.** Semantic search only understood English. Chinese queries degraded
to OCR/filename matching because the bundled MobileCLIP text tokenizer has no
CJK vocabulary — unrelated Chinese queries measured cosine 0.90–0.92, i.e.
noise. Simplified and Traditional Chinese should both work.

**Change.**
- `SearchQuery.semanticText` now bridges Han queries through the offline
  `ChineseVisualLexicon` before calling the CLIP text encoder. The table maps
  common photo concepts to short English prompts: people/activities, animals,
  food, scenery, objects, screenshots/documents/UI, and colours, with
  Simplified and Traditional aliases on the same entry.
- Matching is greedy longest-first (`圆框眼镜` → `round glasses`, not glasses),
  several concepts combine into one prompt (`蓝色花纹布料` →
  `blue pattern fabric`), and Latin words/digits in a mixed query are kept.
- The lexical half still searches the original Chinese text, so OCR/filename
  matches are unchanged. A query with no recognised concept (or kana/Hangul)
  returns no prompt and stays FTS-only, as before.
- No new model or asset is bundled, no re-index is needed, and nothing leaves
  the device.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` passes;
`ChineseVisualLexiconTest` covers Simplified/Traditional aliases, longest-match
precedence, multi-concept phrases, mixed Latin/CJK input and unknown input;
`SearchQueryTest` covers the translation gate. On device (0.30.0): `猫` returns
62 results — 2 text matches plus 60 related-by-meaning hits — where it was
lexical-only before, and the two-tab switcher shows both counts. Traditional
aliases (`貓`, `圓框眼鏡`, `建築`) are covered by the unit tests; an unknown word
such as `龙` remains text-only.

## F43 — Similarity score on each semantic search hit

**Request.** The similar-photo grid shows how confident each match is, but
semantic search results did not — every related photo looked equally likely.

**Change.**
- `FusedSearchResults.related` now carries `SimilarPhoto(photo, score)` instead
  of bare photos, so the cosine survives from `searchFused` to the grid. The
  score map is rebuilt in semantic order after the Room `IN` query (which does
  not preserve argument order), and `all` still exposes the photos in viewer
  order.
- Related cells show the same bottom-right percentage pill as "Find similar"
  (e.g. `83%`). The pill moved into the shared `PhotoCell` (`scorePercent`), so
  both screens render it identically; a compressed-photo badge moves to the
  top-right when a score is present.
- Exact text matches do not show a semantic score (they matched lexically);
  the pill appears only in the "Related by meaning" list.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` passes; the shared
`PhotoCell` change keeps the existing similar-grid badge rendering, and search
results now bind each related row to its own score. On device (0.31.0): `猫`
shows percentage pills on the related cells, matching the similar-photo grid.

## F44 — Search stays usable while indexing is ongoing

**Request.** Search should be allowed even while indexing is ongoing, instead
of feeling blocked or showing stale results until sync, OCR and embedding
indexing finish.

**Change.**
- Search results stay reactive to the index: Room invalidation flows on
  `photos`, `search_doc` and `photo_embeddings` feed a coalesced refresh
  (one per second) into the active query, so hits appear and grow live as
  indexing writes. A refresh never cancels an in-flight search, and transient
  database errors keep the previous results instead of ending the stream.
- Blank queries still ignore index changes and clear results immediately.
- While sync, OCR or embedding indexing is active, the search screen shows a
  compact notice (above history, on the empty state, and atop results), and an
  empty result area explains that matching photos will appear automatically.
- `GalleryRepository` exposes a shared `syncing` flow so sync started from
  either the gallery or Settings is reflected in the search notice.
- Added strings for all four locales (`search_indexing_banner`,
  `search_indexing_hint`).

**Verified.** `./gradlew testDebugUnitTest assembleDebug` passes;
`SearchResultsTest` covers refresh on index change, burst coalescing, blank
queries ignoring changes, and recovery after a transient search failure.
On-device verification skipped — no device connected (`adb-wireless.sh status`
offline); install release when a phone is available.

## F45 — Remove the Albums section

**Request.** Remove the albums section from the app: the app has three core
jobs (OCR search, compression, find similar) and custom albums duplicated what
the system gallery already does.

**Change.**
- Deleted the Albums destinations and UI: `AlbumsScreen`,
  `AlbumDetailScreen`, `AlbumsViewModel`, `AlbumSections`, the album chooser
  dialog, and the injected `AlbumDetail` route. The bottom dock now has
  Gallery and Settings.
- Removed "Add to album" from the selection overflow and the selection state
  (`customAlbums`, `addSelectionToAlbums`) from `GalleryViewModel`.
- Removed the custom-album repository methods (`album`, `albumPhotos`,
  `createCustomAlbum`, `deleteCustomAlbum`, `setAlbumArchived`,
  `removeFromAlbum`). The `albums` / `album_members` tables and the legacy
  `addToAlbum` path stay until F52 so stored rules and the schema migration
  are handled deliberately; system buckets keep being indexed for search docs
  and rules.
- `SearchDocWriter` now writes album docs from system bucket names only.
- Removed the orphaned album UI strings in all four locales and updated the
  search hint and read-only video copy that still mentioned albums.
- Deleted `AlbumChooserTest` and `AlbumSectionsTest` with the code they
  covered.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL;
all remaining unit tests pass, no `ui.albums` references remain in code, and
the four locale files have identical key sets (modulo the pre-existing
zh-rCN/zh-rTW omissions). On-device verification pending.

**Commit.** `a14292c`


## F46 — App frame, library chrome and Compress hub shell

**Request.** UX refactor phase 2: replace the floating dock and pushed search
with three job-first destinations, simplify the library chrome, and start the
Compress hub.

**Change.**
- `MainActivity` now uses an opaque Material 3 bottom `NavigationBar` with
  **Photos · Compress · Search**; Settings is a pushed screen from the Photos
  gear and all pushed screens keep the in-memory back stack. The floating
  dock, hide-on-scroll callbacks and double-tap-on-Gallery plumbing are gone
  (double-tapping Photos still syncs and jumps to newest).
- New `ui/compress/CompressScreen` + `CompressViewModel` hub shell: eligible
  candidate summary (uncompressed images above target), Now/After sizes,
  primary batch action with estimate dialog and system write consent,
  cancelable progress, done card and `Choose photos` jump into gallery
  selection mode.
- Photos top bar is title + `Select` + gear; a single slim opaque status strip
  under it shows syncing/OCR/semantic index/compression progress with cancel.
  Top-bar filter chips, task chips and the search icon are removed.
- Selection mode now starts with zero selected (`selectMode` state): contextual
  top bar (close, `N selected` / `Select photos`, `Select all`) and one bottom
  bar with labeled Compress, OCR and More (Share, Export). "Show selected
  only", `Apply rules`, archive/unarchive and the estimate's selection-only
  rules dialog are removed from the library.
- Archive is gone from the UI and library query: `observeGalleryIds` no
  longer filters `archived`, `DetailScreen` has no archive toggle, and legacy
  rule `ARCHIVE` actions are ignored at execution. Search became a root
  destination (optional back arrow, no auto-keyboard).
- `CompressEstimator` now counts only uncompressed images above the target and
  excludes already-compressed or under-target photos; unit test added.
- New strings in all four locales.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.
On-device verification pending.

**Commit.** `7f0eda9`


## F47 — Selection gesture reliability

**Request.** Scrolling with a pause was taken as selection, and re-tapping a
selected photo was swallowed by a timer; replace the competing gesture owners
with one state machine.

**Change.**
- Added pure `SelectionGesture` state machine (`IDLE → PRESSED → SCROLLING |
  PAINTING | Tap`): movement past touch slop before the long-press timeout is
  permanently a scroll and can never arm selection; a stationary long press
  selects the down cell and paints spans; a paint release can never be
  dispatched as a tap; a new tap works immediately with no delay.
- Gallery grid now uses one `pointerInput` layer feeding `SelectionGesture`;
  removed `detectDragGesturesAfterLongPress`, the second press-tracking
  pointer input, `swallowTap`, the global 250 ms timer, `pressDown`,
  `swipeAnchor` and the cell-level clickable (PhotoCell became
  non-clickable in the grid only; search/similar still use clickable cells).
- Taps, long-press selection, span painting, headers/no-cell presses and
  cancel paths are all handled by the same machine; selection state and
  viewer opening are dispatched from it.
- Added `SelectionGestureTest` covering scroll-then-pause, stationary long
  press, deselection paint, span drag, paint-release-never-taps, immediate
  next tap, header press and cancel.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.
On-device gesture feel verification pending.

**Commit.** `cd09dea`


## F48 — Viewer backdrop, chrome and OCR sheet

**Request.** Viewer always showed a black frame around photos, with icon-only
controls, configurable button order, hint toasts and a buggy tap-copy OCR
sheet. Replace the viewer shell and text sheet.

**Change.**
- Removed the `Color.Black` scaffold/bars: the viewer now uses a neutral dark
  backdrop with a small downscaled blurred copy of the current photo
  (`Modifier.blur`, API 31+) and opaque neutral fallback for older APIs,
  videos and loading. Chrome uses a translucent neutral dark surface, not
  black.
- Top bar: back, `N / M` counter (plus `% similar` chip in Find similar), and
  an overflow menu with `Photo info` and `Browse adjacent` / `Back to search
  photo` (search viewers only). `HintIconButton`, configurable
  `ViewerAction` order and the archive action are gone from the viewer.
- Bottom bar: three labeled actions — `Find similar`, `Text`, and
  `Compress` / `Restore original` (spinner while compressing; `Compressed`
  when no original is kept; videos get `Find similar` + `Details`).
  `Discard original` is removed from the viewer.
- Details and Text share one bottom sheet (`ViewerBottomSheet`): drag handle,
  rounded top, max 70% height, own scroll, dismissed by tapping the photo /
  scrim or Back. OCR is a single `SelectionContainer` document with
  `Copy all`, native text selection, no per-line click handlers and no
  confidence percentages; empty OCR shows a `Recognize this photo` action
  that actually runs OCR (previously the handler mistakenly ran the
  compression path) with a running state.
- Removed per-line selected state and `ViewerActionOrderTest`; added
  `ocrRunning` state and fixed `DetailViewModel.ocrCurrent()` to call
  `OcrPipeline.recognizePhoto` (no write consent needed).
- New strings in all four locales for the text sheet and similar chip.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.
On-device verification pending.

**Commit.** `29ae2c3`


## F49 — Settings redesign, cron removal, Rules retirement

**Request.** Settings was one flat scroll mixing everyday and power controls;
scheduled compression and Rules were retired by the finalized UX decisions.

**Change.**
- Rebuilt `SettingsScreen` as one grouped `LazyColumn` with section headers,
  card groups and consistent `ListItem` rows: Library (Sync now, Rescan media
  with confirmation, Ignored folders sub-screen), Indexing (Auto OCR, Auto
  semantic index), Compression (live target slider + safety card), Appearance
  & language, Permissions, Advanced (collapsed; `Rebuild semantic index` with
  confirmation and running indicator), About (compact version/build/author/
  link). Settings stays a pushed screen with a back arrow.
- Extracted the blocklist into a dedicated `Ignored folders` sub-screen with
  inline duplicate error and add/remove list.
- Deleted the cron stack entirely: removed `AutoCompressScheduler`/
  `AutoCompressWorker`, the app-start registration, `autoCompress` /
  `autoCompressIntervalDays` settings keys and UI; added a one-time legacy
  WorkManager cancellation so upgrades stop any old periodic job.
- Retired Rules: deleted `ui/rules/*`, `RuleRunner`, `WriteScope`,
  `ArchiveFeedback`, `ViewerAction` and their tests/wiring; removed the Rules
  route from `MainActivity`, all Rules/cron/viewer-order settings keys and
  strings in all four locales. Legacy rule rows stay inert until F52 removes
  the engine/table; `RuleEngine`/`RuleModels` remain only for their unit tests
  and F52 cleanup.
- Removed viewer button order and similarity threshold controls from
  Settings; updated manage-media and auto-OCR copy to drop archive/old chrome
  references; compact About text.
- New strings in all four locales.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL
(RuleEngine / Privacy / etc. remaining tests pass). On-device verification
pending.

**Commit.** `b7481d9`


## F50 — Compress hub and Release originals

**Request.** Finish the Compress hub with honest space math and implement the
chosen Space B: `Release originals` inside the app with one confirmation.

**Change.**
- Compression now always keeps originals: removed `retainOriginal` from
  `Compressor.compress` and all discard paths (`discardOriginal` state and
  checkbox in the gallery estimate, "remove original directly" copy,
  `immediateSavingBytes` in `CompressEstimate`, viewer discard action and
  `DetailViewModel.discardOriginal`). Failed-encode rollback still discards
  only the copy it just created.
- Completed the Compress hub (`CompressScreen`/`CompressViewModel`): eligibility
  summary with Now/After sizes and target, primary batch action + estimate
  dialog with explicit "compressing alone frees 0 bytes" safety copy, write
  consent, cancelable progress, done card and `Choose photos`.
- Added the **Originals card** in the Compress hub and the Settings safety
  card, fed by `GalleryRepository.observeOriginalsSummary()` (count + bytes).
  When originals exist they show `Release originals · frees X`; one
  confirmation dialog states the exact count/bytes, that only backup copies
  are deleted, compressed photos stay, and Restore becomes unavailable.
  Nothing releases automatically or as part of compression. `discardAll()`
  is restricted to backup rows via `releaseableBackupIds`.
- Updated safety copy in all four locales (hub, Settings, release dialog,
  done state); removed retired discard-original/selection-saving strings.
- Added `OriginalsReleaseTest` (only backup originals selected; empty release
  is a no-op summary zero).

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.
On-device verification pending.

**Commit.** `72987c7`


## F51 — Search destination polish

**Request.** Search was a pushed screen with a top-pinned field; make it a
calm root destination with a thumb-first field, clearer results and one
similarity control.

**Change.**
- Search is a root tab whose field is anchored at the bottom, above the
  navigation bar (`Scaffold(bottomBar = SearchField)` inside the tab content)
  and rises with the keyboard via `imePadding()`. Tab entry does not pop the
  keyboard; tapping the field focuses it. Clear button and IME Search action
  (records history) remain.
- Idle state: centered search hint with icon, optional slim indexing strip;
  recent searches list unchanged (tap to run, remove one, Clear all).
- Results: summary count row, full-width two-tab switch (48 dp tall) when both
  exact and related groups exist, slim shared indexing strip while indexing,
  existing score pills and live updates; empty/loading/no-result states split
  clearly. Viewer handoff and query preservation unchanged.
- Moved similarity sensitivity to one place: `SimilarResultsScreen` now has a
  collapsible `Sensitivity` control (50–99%) above the confidence bands that
  updates the threshold and re-folds bands; removed the slider from the
  viewer pager bottom bar (score chip stays). `SimilarResultsScreen` takes
  `onThresholdChange` and DetailScreen forwards it to the ViewModel.
- New strings in all four locales for idle title and sensitivity control.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.
On-device IME/inset verification pending.

**Commit.** `0f01bf2`


## F52 — Data cleanup, migration and locale parity

**Request.** Finish the UX refactor by removing the retired data model and
dead code, migrating existing installs safely, and locking locale parity.

**Change.**
- Room schema v10 with registered `MIGRATION_9_10`: drops
  `album_members`, `albums` and `rules`, recreates `photos` without the
  archive-only columns (`archived`, `originalRelativePath`), copies every
  photo row (including backup links / compressed baselines), rebuilds the
  photo indices and preserves child FKs via `PRAGMA defer_foreign_keys`.
- Removed retired entities/DAOs/engines/helpers: `AlbumEntities`, `AlbumDao`,
  `RuleEntity`, `RuleDao`, `RuleEngine`, `RuleModels`, `AlbumNames`,
  `ArchiveAlbum`, `ui/scan/*`, `HintIconButton`, `HintToastPlacement`,
  `Dimens` dock clearance and their tests. `SearchDocWriter` now derives
  bucket album names straight from photo rows (`PhotoDao.distinctBuckets`)
  instead of the dropped `albums` table.
- `OriginalsRepository` no longer writes album rows or depends on AlbumDao;
  it resolves the originals album name from MediaStore buckets itself.
- Removed every remaining archive path: `PhotoDao` archived queries,
  `GalleryRepository.observeArchived`/`setArchived`/`ArchiveResult`/archive
  album helpers, the `archived`/`originalRelativePath` field handling in
  `Compressor`, `OriginalsRepository`, `MediaStoreIndexer`,
  `normalizedArchiveMove`, and the archive-specific unit tests. Cleaned
  `SettingsStore` archive keys, removed orphan strings in all four locales and
  deleted the retired Rules/album/archive unit tests.
- Added `LocaleParityTest` (four locale files share identical key sets, no
  duplicate keys) and kept `OriginalsReleaseTest`, `SelectionGestureTest`.
- Updated `docs` ledgers.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.
On-device migration/upgrade check pending.

**Commit.** `00051be`


## F53 — UI polish: liquid dock, settings restyle, instant language, theme presets

**Request.** Align Settings with the prototype's visual language, replace the
opaque tab bar with a translucent liquid-style dock, remove the redundant
"Photos" title, fix the search field jumping too far above the keyboard,
make byte figures friendly, let the scrollbar vanish immediately with the
date pill at the top, and speed up language switching with a better picker.

**Change.**
- Added shared `Format.bytes` / `Format.kb` (thousands separators, KB → MB →
  GB rollover) and used it in Compress, Gallery, Settings and detail info.
- New theme presets in `ThemeStyle` (Meadow default matching the prototype,
  Dynamic Material You, Ocean, Sunset, Ink) persisted through SettingsStore;
  Appearance & language offers a style sheet with recommended and "More
  styles" presets.
- `LocaleManager` now exposes Compose state + in-process localized context
  (`LocalContext` / `LocalConfiguration` override in MainActivity). Language
  switches instantly without recreating the Activity; Settings opens a
  rounded bottom sheet with check-circle options and helper copy.
- Settings rebuilt with shared `SectionLabel` / `SettingsCard` /
  `SettingsRow` components: muted section labels, white rounded cards with
  subtle shadow, icon tiles, inset dividers, tiny switches, slider card,
  tinted safety card, advanced collapse, about rows; folders sub-screen
  restyled with IME padding.
- MainActivity renders a floating liquid-glass `LiquidDock` (translucent
  gradient pill, highlight rim, shadow, animated active pill); hidden while
  selecting, while the keyboard is visible (so search now sits directly
  above the IME instead of double-padded over the dock), and on pushed
  screens. Photos top bar replaced title with a Select pill + Settings orb.
- Fast-scroll thumb no longer lingers (`isScrollInProgress || dragging`),
  and the month indicator moved to a floating top-center pill. Month and
  year headers are labelled and tappable in selection mode to select/deselect
  whole groups (`SelectionSwipe.toggledGroup`, `GalleryViewModel.toggleGroupSelection`).
- Fixed the gallery tap hit-test regression: `pointerInput` captured the
  first composition's top/start padding; it now reads `rememberUpdatedState`
  so a status strip changing chrome height no longer shifts hit-testing up.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL
(`FormatTest`, `SelectionGestureTest` group toggle added).

**Commit.** `cc9ad9c`


## F54 — Viewer layout, instant open, direct OCR selection and first-run guide

**Request.** Fix the occasional black viewer (only back/more, no photo or
count), keep the photo clear of top/bottom controls, select OCR text directly
by long-press + drag on the photo, and show a first-run guide (especially for
pull-to-close).

**Change.**
- Viewer opens with the photos already on screen: `onOpenViewer` now passes
  `List<PhotoEntity>` from Gallery/Search, `Route.Viewer` carries
  `initialPhotos` and a unique `sessionId`, and MainActivity wraps the viewer
  in its own `ViewModelStore` (cleared on close). No stale empty ViewModel can
  be reused; the seeded list paints immediately while a chunked DB refresh
  updates in the background with failure handling (`DetailViewModel`).
  Empty/loading states show a spinner or clear error instead of a black page.
- Viewer scaffold rebuilt: blurred backdrop stays full-screen, while the photo
  pager is padded between the translucent gradient top bar and the bottom
  action bar — no more overlap with controls. Details lives in a bottom sheet;
  the Text action is now a dedicated photo-text selection mode.
- OCR text selection on the photo (`OcrSelection` + `OcrTextBox` tests):
  Text mode drops zoom/pan/pull/pager swipe and attaches a long-press drag
  layer over ContentScale.Fit geometry; long-press starts on a line, dragging
  extends the contiguous reading-order range, boxes highlight in accent, and
  the bottom bar offers Copy selection (n) / Copy all / Done. Empty OCR offers
  Recognize; Text auto-starts OCR only when the photo was never recognized.
- First-run viewer tips (stored in SettingsStore `viewer_guide_seen`):
  pull-down to close, long-press OCR selection, zoom/pan; dismissed by the
  Got it button, the scrim, or Back.
- Info sheet uses `Format.bytes`; viewer restore/compress flows unchanged.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL
(`OcrSelectionTest`). On-device check pending.

**Commit.** `7839277`


## F55 — Text-heavy default compression and originals manager

**Request.** Default compression picks photos with substantial OCR text unless
the user asks for all; let selection pick whole months/years; let users view
kept originals, select/delete them by month, year, app/folder or place, and
restore in batch (no-op for originals that cannot be restored or are not
compressed).

**Change.**
- `CompressCandidates` (with `CompressCandidatesTest`) filters eligible images
  and marks text-heavy photos (`>= 2` OCR lines and `>= 16` characters) as the
  default batch; `OcrLineDao.observeStats()` feeds live stats into
  `CompressViewModel`. The hub shows the recommended count / Now / After and
  offers `Compress recommended` as primary plus `Compress all` for every
  eligible photo and `Choose photos`; the estimate dialog now remembers the
  chosen batch ids.
- New Originals manager (`ui/originals`, pushed from the Compress hub card and
  Settings safety card): pairs backup copies with their compressed targets via
  `OriginalEntry`/`OriginalGroups`, groups by month / year / folder (app or
  folder path shown) with tappable group headers, Select all / Clear, 3-column
  thumbnail grid, and a bottom bar with Restore (n) / Delete (n).
  `OriginalsViewModel` plans restores (`restorable` = linked + target still
  compressed), asks for one MediaStore write consent for the restoreable
  target ids, restores sequentially with progress, skips non-compressed or
  unlinked originals without error, and reports restored/skipped/failed.
  Delete asks one explicit confirmation and removes only selected backup
  copies (compressed photos stay), reporting freed bytes. `OriginalEntriesTest`
  covers restorability and all three groupings.
- Compress hub Originals card and Settings safety card now open the Originals
  screen; new strings in all four locales for recommended compression and the
  originals manager.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL
(`CompressCandidatesTest`, `OriginalEntriesTest`, `LocaleParityTest`).

**Commit.** `73436c9`


## F56 — Follow-up polish fixes (0.42.1 / 120)

- Search IME: Activity declares `windowSoftInputMode="adjustNothing"` for
  edge-to-edge control; `imePadding()` now places the field directly above
  the keyboard instead of double-padding over the hidden dock. Verified on
  device (field bottom 22 px above the IME top).
- Instant language switching: the localized context is a `ContextWrapper`
  around the Activity-backed context so Activity owners (ActivityResultRegistry,
  back dispatcher) remain discoverable; runtime messages use localized
  `resources`; switching no longer crashes and applies without restart.
- Compress and originals counts use grouped digits (`Format.count`, e.g.
  21,210 / 27,660) and GB values use `,` grouping with 1 decimal at >=10 GB
  (52.4 GB). Advanced settings also exposes a shortcut to the extra styles.

**Commit.** `081aff1`

## F57 — Localized sheets/dialogs after in-app switch (0.42.2 / 121)

- Modal bottom sheets and dialog windows use their own window context, which
  did not inherit the CompositionLocal localized context after switching
  language in-session (style sheet still showed the old language). Both
  Settings sheets now wrap their content in the localized context/config, and
  MainActivity syncs the Activity resources configuration on language change
  so system dialogs follow immediately.
- Added grouped counts / GB formatting follow-ups (Format.count) and verified
  device: search field sits 22 px above the IME, compress hub shows 21,210 /
  27,660 and 52.4 GB, language switch applies instantly, Originals screen lists
  backups grouped by month with Restore/Delete actions.

**Commit.** `68b514f`

## F58 — Dialog localization without mutating Activity resources (0.42.3 / 122)

- Added `AppAlertDialog` (Design.kt) wrapping dialog title/text/action content in
  a localized context derived from `LocaleManager.language`; replaced
  AlertDialog usages across Gallery, Compress, Settings, Detail and Originals.
- Removed the Activity `updateConfiguration` mutation that prevented the
  Compose root from re-providing the localized context on the second toggle;
  language switching now works instantly in both directions while sheets and
  dialogs stay in the selected language.

**Commit.** `90a6d32`

## F59 — Compress options & cancellation, settings access, direct OCR, neighbor trail, selection and dock (1.1.0 / 124)

**Request.** Make a running compression cancellable; add compression options
by month, by folder and by minimum text amount; make Settings reachable from
every tab; rename "sensitivity" to similarity; remove duplicated appearance
and compression controls from Settings, put appearance & language first and
link the Compress page from Settings (Back returns to Settings); drop the Text
mode button in favour of directly selecting OCR text from the photo at the
touched position while keeping photo info available as the photo swipes;
restore link-neighbor-photos roaming; make the Select entry neutral and make
tap/drag selection immediate without easy scroll mistakes; rebuild the dock as
a compact macOS-like capsule; refresh README and the interactive prototype;
add a reusable UI/UX playbook reference triggered by `polish`.

**Change.**
- Compression: cancelable batch — Cancel marks `cancelling`, workers stop at
  compressor cancellation checks, partial results are reported honestly, and a
  new batch cannot start until the previous workers have unwound. New slices:
  minimum recognized characters (default 100, persisted as `compress_min_chars`)
  with threshold chips, and grouping by month / folder (`CompressGroups` +
  test) with per-group counts and before/after sizes. `CompressCandidates` now
  keys on character count; `OcrLineDao.observeStats()` feeds live stats.
- Settings: Appearance & language moved to the top; the Compression section is
  one “Compression & originals” row that pushes `Route.Compress` and returns
  to Settings on Back; duplicated style row and inline compression controls /
  safety card removed. Compress and Search tabs gained a Settings orb.
  Similar-results wording changed from Sensitivity to Similarity in all
  locales.
- Viewer: removed the Text mode button; long-press on the photo selects from
  the exact touched character (`OcrSelection` word-aware char model + rewritten
  tests), dragging extends the span, and the bottom bar offers Copy selection
  (n) / Copy all / Done. Photo info is the last bottom action and appears as a
  bottom panel that follows the pager. Link neighbor photos swaps the pager to
  the full library around the current photo and pushes a frame on `ViewerTrail`
  (+ test) so Back returns to the previous list — repeatable across similar
  results, neighbors and search for unlimited roaming.
- Photos & dock: Select pill has no check icon and shows a one-line hint;
  selection mode stays active when the last photo is deselected; in selection
  mode a touch paints immediately and dragging paints across cells
  (`SelectionGesture.onDown(paintImmediately)` + tests), while headers and gaps
  still scroll and a header tap toggles its group. `LiquidDock` rebuilt as a
  compact centered glass capsule with closer 72dp tabs and minimal bottom gap;
  content clears the dock.
- Playbook: added `references/ui-ux.md` (one-word trigger `polish`), bumped
  playbook to 0.3.0, referenced from `SKILL.md` and `AGENTS.md`.
- Docs: rebuilt `docs/ux-prototype.html` to mirror the current app (three tabs,
  dock, selection, compress hub, search, viewer OCR/info/link, similar results,
  settings); refreshed README.md / README-zh.md with the implemented feature
  set, prototype link and removed the root PLAN.md description.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL
(`CompressCandidatesTest`, `CompressGroupsTest`, `OcrSelectionTest`,
`SelectionGestureTest`, `ViewerTrailTest`, `LocaleParityTest`).

**Commit.** `8b08916`

## F60 — Professional Compress page and slip-free navigation (1.2.0 / 125)

**Request.** Redesign the Compress page, which had become a pile of controls
added over time on top of the original hub, make it professional, and stop it
from slipping easily into the Photos gallery.

**Change.**
- `CompressScreen` rewritten around four sections using the shared Settings
  design language (`SectionLabel`, `SettingsCard`, `SettingsRow`, icon tiles,
  inset dividers):
  - **Overview**: summary card with icon tile, title, note, a Now / After
    stats block with target and expected *Saves*, the primary *Compress
    recommended* action and a secondary *Compress all* only when it differs.
  - **Batch options**: text-amount card (value, note, threshold chips,
    resulting recommended count) plus collapsible By month and By folder cards
    whose rows show title/path, counts and before → after sizes with a compact
    tonal Compress pill.
  - **Storage & originals**: one row into the originals manager; when
    originals exist the explanation and a quiet outlined Release action sit
    inside the card.
  - **Hand-pick**: a deliberate, separately labelled row at the bottom whose
    subtitle states it opens Photos in selection mode.
- Slip protection: removed the full-width "Choose photos" text button that sat
  directly under the primary Compress button; the finished state now offers a
  tonal *View originals* and a quiet text *Open Photos* instead of a filled
  primary button in the old Compress slot; tab content clears the floating
  dock by 116dp (32dp when pushed from Settings) so bottom cards and the
  dock's Photos tab no longer overlap.
- Running state: a single progress card with percent, progress bar, Cancel
  and a note that other tabs can be used while it runs; compact done and
  all-caught-up cards.
- Strings in all four locales for the new sections/savings/progress note and
  hand-pick copy; removed unused `compress_choose_photos`; updated the
  recommended-batch note and prototype parity (new Compress layout, states and
  1.2.0 label); README release references updated; added v1.2.0 release notes.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL
(54 test classes including `LocaleParityTest`). Signed release 1.2.0 / 125
installed on <phone-ip>:5555: verified tab and pushed variants, section
layout and dock clearance, threshold change (18,570 → 15,700 at 200+), month
expansion and group rows, estimate dialog, hand-pick opens Photos in
selection mode, Back from pushed Compress returns to Settings, English and
Simplified Chinese layouts. Prototype exercised in headless Chrome with no JS
errors; screenshots of top, options, bottom, and running states reviewed.

**Commit.** `90c9a64`
