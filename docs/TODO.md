# TODO — fixes + features in flight

UX refactor plan (three core jobs: OCR search, compression, find similar):  
`docs/archive/UX-REFACTOR-PLAN.md` (shipped; archived). F45 (remove the Albums section) shipped in  
0.33.0; later phases wait for review.

Workflow (see AGENTS.md): one item per commit — implement → unit test where the  
logic is testable → `./gradlew testDebugUnitTest assembleDebug lintDebug` → release build

- install → user verifies → check the box.

**Status: 1.10.0 / versionCode 138 — bundled PaddleOCR default, engine chooser and custom models (F72).**

## Fixes

- [x] FV-1 Tapping a photo's preview opens *that* photo in the viewer, not  
  always the first one. (immutable `DetailSession.startIndex`; test added)
- [x] FV-2 "Cancel" on the OCR scan screen actually stops the running scan.  
  (`BatchLoop` + `isStopped`; scan loop no longer swallows cancellation)
- [x] FV-3 Release build no longer crashes on Rules / Gson (`TypeToken`);  
  persisted rule JSON keeps stable field and enum names.
- [x] FV-4 Compression correctness: original-first dimension ladder, fallback  
  writes the best encoded result, and in-place writes request MediaStore  
  consent (no `MANAGE_MEDIA` needed).

## Features (requested, docs/FEATURES.md)

- [x] FT-1 Global grid zoom: cycle **3 → 4 → 8 → 16** columns and back,  
  persisted between launches. (top-bar density button; gallery + album grids)
- [x] FT-2 Each year gets its own element/section in the gallery.  
  (standalone year header; `MonthSectionsTest` covers the boundary)
- [x] FT-3 Bottom bar hides while scrolling down, reappears when scrolling up.  
  (gallery + album grids; `ScrollDirectionTest`)
- [x] FT-4 Top bar "PocketGallery" removed / minimized.  
  (single compact row: filter chips + actions, no title)
- [x] FT-5 Rules move out of the bottom navigation into Settings.  
  (3 tabs; pushed Rules screen with back navigation)
- [x] FT-6 Multi-select OCR / compress / apply-rules from the gallery  
  (P1-1 in docs/PHASE4-REVIEW.md). (selection bar; rules keep the dry-run  
  preview; per-photo loops use the tested `BatchLoop`)

## Round 4 — search UX + gallery navigation (0.6.22 / 29)

- [x] FV-5 Search results survive opening a hit: back from the viewer restores  
  the query, results and scroll position; leaving search still clears it.  
  (`openingViewer` guard in `SearchScreen`)
- [x] FV-6 Search hits draw amber rectangles at the matched OCR lines without  
  opening the text tab (`LineOverlay(showAll = false)`; existing  
  `OcrHighlight` reverse lookup).
- [x] FV-7 Compact search bar (40 dp pill, `statusBarsPadding`, smaller icons).
- [x] FV-8 Tap on the photo dismisses the OCR text/info panels; taps inside the  
  panels are consumed.
- [x] FT-7 "Link" button in search viewers browses adjacent photos; back  
  returns to the search hit, then to the search results.
- [x] FT-8 Fast-scroll thumb (1.5 s linger, draggable; `FastScrollTest`).
- [x] FT-9 Double-tap the Gallery tab + pull-to-refresh both sync; explicit  
  sync reports "already up to date" (`PullToSync`, `sync_up_to_date`).
- [x] FT-10 Redundant current-year header removed — yearly gap is spacing only.

## Round 5 — viewer jump fix + month hint (0.7.0 / 30)

- [x] FV-9 Tapping a photo opens *that* photo again. The pager jump request was  
  a `Pair` destructured in the wrong order, so every open jumped to page 1;  
  it is now a named `PagerJump(seq, page)` (`DetailViewModel`/`DetailScreen`).
- [x] FT-11 Fast-scroll thumb shows the month under the thumb  
  (`MonthSections.sectionAtItem`, tested in `MonthSectionsTest`).
- [x] Version bump rule recorded in `AGENTS.md`: fix → patch, feature → minor,  
  `versionCode` always +1.

## Round 6 — compression UX + dense-grid scrolling (0.8.0 / 31)

- [x] FV-10 Compression no longer asks for the system write consent when  
  MANAGE_MEDIA is granted; the estimate dialog links to the grant page  
  otherwise (`GalleryViewModel.confirmCompressSelection`).
- [x] FV-11 Back in selection mode clears the selection instead of exiting the  
  app (`BackHandler` in `GalleryScreen`).
- [x] FT-12 Pull down from the photo in the viewer to return to the list  
  (`ViewerDismiss` + gesture, tested).
- [x] FT-13 Compression progress in the top bar (`done/total`), selection  
  released before the batch so the grid stays scrollable; photo taken date  
  preserved; compression date shown in the info panel.
- [x] FT-14 "Keep original backup" checkbox in the estimate dialog, off by  
  default (`Compressor(keepOriginal = ...)`).
- [x] FT-15 Dense-grid scrolling: thumbnails decode at cell width and reuse a  
  remembered request, with a placeholder tint (16 columns stays smooth).
- [x] FV-12 Sync result snackbar dismisses after ~1 s.

## Round 7 — reliable compression + batch share/export + swipe select (0.9.0 / 32)

- [x] FV-13 Compression actually overwrites the latest camera photo again.  
  `MANAGE_MEDIA` reports granted on this ROM but MediaStore still denies  
  the write, so the batch now probes real write access (`canWrite`, an  
  `rw` open) and asks for system consent only when the probe fails. The  
  encoder starts at the estimated dimension instead of re-encoding the  
  full 4624 px original (~55 s/photo before), a failed write deletes its  
  backup, and the refreshed row stores the bytes/dimensions actually  
  written so the grid no longer shows the pre-compression size (and the  
  indexer keeps OCR state).
- [x] FV-14 Long-press swipe selection starts on the touched photo: grid item  
  offsets are relative to the padded content area, so the Scaffold top  
  padding is added back before hit-testing. Dragging over further cells  
  adds them; starting on a selected cell deselects as it paints.  
  (`SelectionSwipe` + `SelectionSwipeTest`.)
- [x] FT-16 Batch share from the selection bar (`ACTION_SEND_MULTIPLE`, MIME  
  chosen from the selection; offline, no `INTERNET`).
- [x] FT-17 Batch export to a folder picked with the SAF  
  `ACTION_OPEN_DOCUMENT_TREE` picker; duplicate names get ` (n)` suffixes  
  (`BatchExport`, verified on device: 2 photos copied byte-identically).

## Round 10 — OCR rules, selection UX, automation, floating dock (0.12.0 / 38)

- [x] FT-18 `OCR_TEXT` rule condition (minimum lines / characters, conjunctive)  
  with OCR stats from `ocr_lines`; editor hints that scenic photos are  
  skipped (`RuleModels`, `RuleEngine`, `OcrLineDao.statsForAll`, tested).
- [x] FT-19 Scheduled compression: WorkManager periodic job runs only COMPRESS  
  actions, requires charging/battery/storage and skips already-compressed  
  photos (`AutoCompressScheduler`, `AutoCompressWorker`); Settings offers  
  auto OCR, scheduled compression, interval and "run once now".
- [x] FT-20 Selection bar: deselect-all first, "show selected only", overflow  
  menu for share/export/album/archive/delete; dock hidden in selection.
- [x] FV-15 Swipe-to-select deselects photos that are already selected.
- [x] FT-21 Automatic OCR after indexing with a cancellable progress chip;  
  manual compression batch is cancellable too; top-right OCR button gone.
- [x] FT-22 Long-press hint Toast on every icon action (`HintIconButton`).
- [x] FT-23 OCR text tab: tap copies immediately, long-press uses the native  
  `SelectionContainer` handles across lines; hint text removed.
- [x] FT-24 Compress button in the detail viewer with inline progress.
- [x] FT-25 Floating translucent iOS 26-style dock, inset from the edges.
- [x] FT-26 Offline semantic-search research recorded in `docs/IDEAS.md`.

## Round 11 — long-press accuracy, one-time grant, gallery dates (0.13.0 / 47)

- [x] FV-16 Long press near a photo's bottom edge now selects that photo:  
  the initial hit test uses the recorded down position instead of the  
  drifted long-press position. (`SelectionSwipe.startCell`, tested)
- [x] FV-17 Pull-to-sync no longer reports a phantom "updated 1": no-op  
  re-queries of compressed boundary rows are dropped before counting.  
  (`mergeIndexedPhoto`/`normalizedFresh`, tested)
- [x] FT-27 Compression estimate offers the one-time "modify media" grant  
  whenever a real write probe fails, even when `canManageMedia` lies.  
  (`ManageMediaPolicy.shouldOfferOneTimeGrant`, tested)
- [x] FT-28 Compressed photos keep their original `DATE_TAKEN`/`DATE_ADDED`  
  in MediaStore, so they stay in their original place in the system gallery.  
  (`preservedDateTakenMs`, tested)
- [x] Version bumped to 0.13.0 / 47 (was manually edited to 0.12.8 / 46).

## Round 12 — silent write grant + visible toasts (0.13.1 / 48)

- [x] FV-18 Compression write grant works in one go: `ACCESS_MEDIA_LOCATION`  
  is requested with the media reads, the estimate's Grant button completes  
  the setup, and one batch `createWriteRequest()` covers the whole  
  selection. (`ManageMediaPolicyTest`)
- [x] FV-19 Gallery snackbars and long-press hint toasts are no longer covered  
  by the floating dock. (`HintToastPlacementTest`)
- [x] Version bumped to 0.13.1 / 48.

## Round 13 — bottom-edge long press regression (0.13.2 / 49)

- [x] FV-20 Long press near a photo's bottom edge stays on that photo: early  
  drag drift is absorbed by the platform touch slop, while a real drag still  
  paints the next row. (`SelectionSwipe.cellAfterDrift`, tested)
- [x] Version bumped to 0.13.2 / 49.

## Round 14 — delete removal + system archive album (0.14.1 / 51)

- [x] FV-21 Install the build and verify on-device: no delete action anywhere,  
  legacy rules with DELETE open safely, archiving creates/syncs the  
  `archived` (or `pg-archived`) system album and unarchive restores the  
  photo. Check this box after verification, then commit this round.
- [x] Version bumped to 0.14.1 / 51 (patch bump for the viewer crash-safety fix).

## Round 15 — parallel OCR workers (0.15.2 / 54)

- [ ] FV-22 Verify on-device that a 10k+ photo OCR scan is roughly 4x faster,  
  progress stays accurate, cancellation still stops promptly, and no crash  
  occurs. Check this box after verification, then commit this round.
- [ ] FV-23 Verify archiving moves photos into the system `archived` (or  
  `pg-archived`) album and unarchive restores the original folder. Check  
  this box after verification.
- [x] Version bumped to 0.15.2 / 54 (patch bump for the second CursorWindow  
  path and the MediaStore item-URI archive fix).


## Round 16 — compression date restore (0.15.3 / 55)

- [x] FV-24 Verify on-device that compressing a photo from the batch selection  
  and from the single-photo viewer keeps its original `DATE_TAKEN` (and  
  `DATE_ADDED`) in the system gallery, including photos without EXIF.  
  Check this box after verification.
- [x] `Compressor` now restores `DATE_TAKEN`/`DATE_ADDED` independently,  
  verifies the row and falls back to the `IS_PENDING` handshake; the  
  single-photo path requests the same write consent as the batch path  
  (`mediaDatesRestored`, tested).
- [x] Version bumped to 0.15.3 / 55 (patch bump for the date-restore regression).

## Round 17 — compression date restore via media re-scan (0.15.5 / 57)

- [x] FV-25 Verify on-device that compressing a photo (batch selection and the  
  single-photo viewer) keeps its original `DATE_TAKEN` in the system gallery  
  for both camera photos with EXIF and screenshots without EXIF. Check this  
  box after verification.
- [x] `Compressor` now always rewrites the WebP's capture-date tags to the  
  preserved instant in **device-local time plus the matching offset**, then  
  triggers `MediaScannerConnection.scanFile(...)` so MediaProvider  
  re-derives `DATE_TAKEN`; the result is re-read and verified at second  
  precision (`mediaDatesRestored`, `exifDateLocal`, tested). Local time is  
  what makes this work on scanners that ignore `OffsetTimeOriginal`.
- [x] Removed the ineffective direct `DATE_TAKEN`/`DATE_ADDED` updates and the  
  `IS_PENDING` retry (logcat: `Ignoring mutation of datetaken/date_added`).
- [x] The media-scan wait is suspending and bounded (2 s), so cancelling a batch  
  is no longer stuck behind a latch.
- [x] Version bumped to 0.15.5 / 57 (patch bump for the scan-based date restore).

## Round 18 — zoomed search-hit highlight (0.15.6 / 58)

- [x] FV-26 Verify on-device that search-hit/OCR highlight rectangles stay on  
  the matched text while pinch-zooming, panning and pulling the viewer down.  
  Check this box after verification.
- [x] `LineOverlay` moved inside `ViewerPage` and shares the image's  
  `graphicsLayer` transform, so zoom/pan keeps the boxes aligned.
- [x] Version bumped to 0.15.6 / 58 (patch bump for the drifting overlay).

## Round 19 — gallery position survives back navigation (0.15.7 / 59)

- [x] FV-27 Verify on-device that back from a photo detail and back from search  
  return to the previous grid position, and that double-tapping the Gallery  
  tab still jumps to the newest photos. Check this box after verification.
- [x] The double-tap "jump to latest" counter is now consumed once  
  (`shouldJumpToLatest`, `rememberSaveable`); re-entering the gallery no  
  longer re-runs it and resets the scroll position.
- [x] Version bumped to 0.15.7 / 59 (patch bump for the navigation regression).

## Round 20 — quieter selection bar (0.16.0 / 60)

- [ ] FT-29 Verify on-device that the selection bar shows compress/OCR/overflow  
  only and that "apply rules" is inside the overflow menu. Check this box  
  after verification.
- [x] Apply-rules (`PlayArrow`) moved from the selection bar into the overflow  
  menu with share/export/album/archive.
- [x] Version bumped to 0.16.0 / 60 (feature → minor bump).

## Round 21 — selectable album chooser (0.17.0 / 61)

- [ ] FT-30 Verify on-device that tapping an album name toggles it, the list  
  scrolls, a typed existing name selects that album, and a typed new name  
  creates one. Check this box after verification.
- [x] Whole album rows are toggleable; typed names resolve to existing albums  
  case-insensitively (`matchingAlbumId`, `AlbumChooserTest`).
- [x] Version bumped to 0.17.0 / 61 (feature → minor bump).

## Round 22 — parallel + cancellable compression (0.18.0 / 62)

- [ ] FT-31 Verify on-device that a multi-photo compression batch is faster,  
  progress stays accurate, and Cancel stops within the current photo  
  (backup retained when the write already happened). Check this box after  
  verification.
- [x] Batch compression uses a small worker pool sized from cores/RAM  
  (`CompressionMath.parallelWorkers`, tested).
- [x] `Compressor` checks for cancellation between every heavy stage and the  
  media scan is suspending/bounded, so cancel is responsive.
- [x] Version bumped to 0.18.0 / 62 (feature → minor bump).

## Round 23 — automatic backup purge removed (0.18.1 / 63)

- [x] FV-28 Install the build and verify on-device that compression no longer  
  silently deletes kept originals after 30 days, and that the Settings  
  screen no longer offers a retention slider. Verified on 0.19.0; the fix  
  itself shipped in 0.18.1 / 63.
- [x] Removed `BackupPurge`, its rule/scheduled callers, the  
  `backupPurgeDays` setting and its four-locale strings. Kept originals now  
  stay until the user explicitly discards them (`docs/FIXES.md` B34).
- [x] Version bumped to 0.18.1 / 63 (fix → patch bump).

## Round 24 — visible originals album + restore (0.19.0 / 64)

- [x] FV-29 Install the build and verify on-device that compression creates a  
  visible `PocketGallery Originals` system album by default, that the  
  opt-in "remove original directly" tick leaves no original copy, and that  
  Restore/Discard from the viewer work without touching other photos.  
  Album, opt-in removal, Restore and Discard were verified on 0.19.0; the  
  capture-date defect was verified fixed on 0.19.1 (FV-30).
- [x] Published pre-compression originals as indexed MediaStore images in a  
  dedicated system album, linked from the compressed rows (DB v7).
- [x] Changed the batch estimate to keep originals by default, with an explicit  
  "remove original directly" tick and immediate/post-discard saving figures.
- [x] Added confirmed restore/discard actions in the viewer; hid Compress for  
  original rows and made re-compression of a compressed photo a no-op.
- [x] Version bumped to 0.19.0 / 64 (feature → minor bump).

## Round 25 — original copy capture date (0.19.1 / 65)

- [x] FV-30 Install the build and verify on-device that an original published  
  into `PocketGallery Originals` shows the photo's capture date (not the  
  compression time), including a screenshot with no EXIF date. Verified on  
  `Screenshot_2026-11-30-11-03-24-243_com.eastmoney.android.berlin.jpg`:  
  MediaStore `datetaken`, Room `dateTakenMs` and the file's EXIF  
  `DateTimeOriginal` all read 11:03:24, while `date_added` remains the  
  12:05:27 compression time. Checks done, this round committed.
- [x] Stamped the capture date into the published original so MediaProvider  
  cannot replace it with the publish time when the pending row is shown.
- [x] Preserved that date in the indexer and repaired originals published by  
  0.19.0 from the linked compressed photo's baseline (`IndexedPhotoMergeTest`).
- [x] Version bumped to 0.19.1 / 65 (fix → patch bump).

## UX refactor — F45 remove the Albums section (0.33.0 / 108)

- [x] F45 Verify on-device that the bottom dock has only Gallery and Settings,  
  that the selection overflow has no "Add to album", and that search no  
  longer mentions albums. Check this box after verification.
- [x] Removed the Albums tab/screens/chooser, the add-to-album action and the  
  custom-album repository/UI code; kept bucket indexing and the tables for  
  F52; cleaned the orphaned album strings in all four locales  
  (`docs/FEATURES.md` F45).
- [x] Version bumped to 0.33.0 / 108 (feature removal → minor bump).

## UX refactor — F46 app frame, library chrome and Compress hub shell (0.34.0 / 110)

- [x] F46 Verify on-device: bottom bar has Photos / Compress / Search; gear  
  opens pushed Settings with back; Photos has Select + gear and one slim  
  status strip; selection shows contextual top bar and bottom Compress /  
  OCR / More; Compress hub runs an eligible batch, shows progress/cancel  
  and done state; no Archive or All/Archived chips remain. Check this box  
  after verification.
- [x] Replaced floating dock/pushed search with opaque three-item bottom nav,  
  pushed Settings, simplified Photos chrome and status strip; added  
  Compress hub shell + `CompressViewModel`; removed archive UI/actions and  
  old selection-only/rules-overflow controls; eligibility-based estimator  
  (`docs/FEATURES.md` F46).
- [x] Version bumped to 0.34.0 / 110 (feature → minor bump).

## UX refactor — F47 selection gesture reliability (0.35.0 / 111)

- [ ] F47 Verify on-device: pausing mid-scroll never selects; stationary  
  long-press selects the down cell and paints; re-tapping a selected  
  photo deselects instantly; release of a paint gesture never toggles;  
  tapping a photo right after painting opens it. Check this box after  
  verification.
- [x] Replaced competing gallery gesture detectors/swallow-timer with the  
  pure `SelectionGesture` state machine and single pointer layer;  
  added `SelectionGestureTest` (`docs/FEATURES.md` F47).
- [x] Version bumped to 0.35.0 / 111 (fix/refactor → minor because selection  
  enters with zero selected and chrome changes shipped together).

## UX refactor — F48 viewer backdrop, chrome and OCR sheet (0.36.0 / 112)

- [x] F48 Verify on-device: no black surround on normal photos; blurred  
  backdrop legible; bottom bar has three labeled actions; overflow shows  
  Details + adjacent; tapping photo/Back closes the sheet; OCR text  
  selects smoothly across lines, Copy all works, empty OCR recognizes  
  with a spinner, no confidence percentages; details sheet shows info;  
  restore prompt still works. Check this box after verification.
- [x] Replaced black viewer scaffold with blurred/neutral backdrop, fixed  
  labeled action bar, overflow menu, single shared sheet for Details and  
  OCR, single selectable OCR document; removed hint toasts/action-order UI  
  from viewer and fixed `ocrCurrent()` to run OCR instead of compression  
  (`docs/FEATURES.md` F48).
- [x] Version bumped to 0.36.0 / 112 (feature → minor bump).

## UX refactor — F49 Settings redesign, cron removal, Rules retirement (0.37.0 / 113)

- [x] F49 Verify on-device: Settings is a grouped scroll with Library /  
  Indexing / Compression / Appearance & language / Permissions / Advanced  
  / About; Ignored folders opens its own sub-screen; Rescan and Rebuild  
  confirm first and Rebuild shows progress; no Rules entry or Apply rules;  
  no auto-compress/scheduled controls; viewer order gone. Check this box  
  after verification.
- [x] Rebuilt Settings as grouped lazy sections with folders sub-screen;  
  deleted cron scheduler/worker/keys and legacy WorkManager work; retired  
  Rules UI/RuleRunner/WriteScope and removed retired strings in all four  
  locales (`docs/FEATURES.md` F49).
- [x] Version bumped to 0.37.0 / 113 (feature → minor bump).

## UX refactor — F50 Compress hub and Release originals (0.38.0 / 114)

- [x] F50 Verify on-device: hub shows eligible count, Now/After, target,  
  progress with cancel, done state and Originals card; compressing keeps  
  originals and frees no bytes; Originals count/bytes update; Release  
  originals asks one confirmation with count+bytes, deletes only backup  
  copies, frees the stated space, photos still open and Restore is gone;  
  Cancel leaves originals untouched; Settings shows the same card and  
  confirmation; no discard-original control remains. Check this box after  
  verification.
- [x] Completed hub summary/progress/done/Originals card; made original  
  retention unconditional; added in-app Release originals with one  
  confirmation in hub and Settings; updated estimate/copy/tests  
  (`docs/FEATURES.md` F50).
- [x] Version bumped to 0.38.0 / 114 (feature → minor bump).

## UX refactor — F51 Search destination polish (0.39.0 / 115)

- [x] F51 Verify on-device: Search tab opens with field at the bottom and no  
  keyboard; tapping field opens keyboard and field rises above it; clear  
  works; IME search records history; results show summary + 48dp tabs and  
  slim indexing strip and live updates; returning from viewer preserves  
  query; similar grid Sensitivity collapses/expands and updates folding;  
  viewer pager no longer has a slider. Check this box after verification.
- [x] Redesigned root Search screen with bottom anchored field + IME insets,  
  idle/history/results/empty states, summary and full-width tabs;  
  moved sensitivity control to similar results and removed viewer slider  
  (`docs/FEATURES.md` F51).
- [x] Version bumped to 0.39.0 / 115 (feature → minor bump).

## UX refactor — F52 data cleanup, migration and locale parity (0.39.1 / 116)

- [x] F52 Verify on-device: upgrading over 0.39.0 preserves photos, OCR,  
  embeddings and originals; no crash in Room migration; no archive or  
  rules paths; locale parity test green. Check this box after verification.
- [x] Room v10 migration drops albums/album_members/rules and recreates photos  
  without archived/originalRelativePath; deleted retired entities/DAOs/  
  engines/scan/HintIconButton/dock helpers and tests; bucket names now come  
  from photo rows; added four-locale parity test (`docs/FEATURES.md` F52).
- [x] Version bumped to 0.39.1 / 116 (cleanup refactor → patch bump).

## UX polish round — F53–F58 (0.42.3 / 122)

- [ ] F53 Verify on-device: Settings uses the prototype-style grouped cards
  and bottom sheets; dock is floating/translucent; Photos top bar has Select
  pill + Settings orb (no title); style presets (Meadow / Dynamic / Ocean /
  Sunset / Ink) apply instantly; month/year headers select whole groups in
  selection mode; bottom-edge tap opens the right photo.
- [ ] F54 Verify on-device: viewer opens immediately with count and photo;
  photo never overlaps top/bottom controls; first-run tips show once
  (pull down, OCR selection, zoom); Text mode on a photo highlights lines,
  long-press selects, drag extends, Copy selection/all and Done work.
- [ ] F55 Verify on-device: Compress hub defaults to text-heavy recommended
  photos with a Compress all option, grouped numbers, GB sizes; Originals
  screen opens from hub/Settings, groups by month/year/folder, group headers
  select all, Restore batch skips non-restorable originals, Delete confirms
  and frees only backup copies.
- [ ] F56–F58 Verify on-device: search field sits right above the IME;
  language switch works both ways instantly including sheets and dialogs;
  numbers show commas (21,210 / 27,660) and GB values like 52.4 GB.

## 1.0.0 — major UI/UX release

- [x] Bumped `versionName` 0.42.3 → **1.0.0** and `versionCode` 122 → **123**
  (major bump for the completed three-door UI/UX refactor F46–F58).
- [ ] F53–F58 on-device verification remains open (see the checklist above).

## 1.1.0–1.2.0 — F59–F60 (current round)

- [x] F59: compress cancellation + options (month, folder, min characters
  default 100); Settings accessible from all tabs with Appearance & language
  first and a Compression link that returns to Settings; Similarity naming;
  direct long-press OCR selection, photo info following the pager, and link
  neighbor photos with a roaming trail; selection-mode tap/drag paint and a
  compact macOS-style dock; README/prototype refresh and the `polish` playbook
  reference. Version 1.1.0 / 124.
- [x] F60: Compress page redesigned into Overview / Batch options / Storage &
  originals / Hand-pick in the shared card system; hand-pick moved to a
  deliberate bottom row; quiet done-state "Open Photos"; dock clearance fixed.
  Version 1.2.0 / 125.
- [ ] F59–F60 Verify on-device: Settings opens from Photos, Compress and
  Search; Compress shows the four sections with the recommended batch, text
  threshold chips, expandable month/folder rows, kept-originals row and the
  separate Hand-pick row; threshold changes update the recommended count;
  compression progress can be cancelled; pushed Compress from Settings returns
  to Settings; README links open the prototype; `polish` loads the UI/UX
  playbook reference.

## 1.2.1–1.4.1 — F61–F66 (current round)

- [x] F61: compression target slider under Settings → Advanced (40–500 KB,
  10 KB steps, snapped and persisted); Compress reflects it live.
- [x] F62: dock overlays content with no opaque bottom layer; translucent
  capsule; Gallery / Compress / Search reserve dock clearance.
- [x] F63: Compress batch options unified into one card with a
  Text · Month · Folder segmented switch; compact threshold chips;
  month/folder rows inside the card.
- [x] F64: Settings orb removed from Compress and Search; Search's empty top
  row reclaimed.
- [x] F65: OCR copy (selection + all) joins soft-wrapped lines (space for
  Latin, none for CJK) and keeps real line breaks via line-box geometry.
- [x] F66: selection mode tap picks, horizontal drag paints, vertical drag
  scrolls (works after selecting photos).
- [ ] F61–F66 Verify on-device: Advanced slider changes the target and the
  Compress numbers; dock shows no opaque band and photos scroll behind it;
  Compress options switch cleanly between Text / Month / Folder; no gear on
  Compress or Search; copied OCR text has no fake line breaks; selection mode
  scrolls vertically after picking photos.

## 1.5.0 — F67

- [x] F67: Settings → Advanced dock transparency slider (0–100%, 5% steps,
  50% default) and dock item selector (symbol + text / symbol only / text
  only); dock glass tint follows the active theme.
- [ ] F67 Verify on-device: slider changes dock translucency immediately after
  returning; each item mode lays out cleanly; dock color matches each theme
  preset and dynamic color.

## 1.6.0 — F68 / B35

- [x] F68: MediaStore sync indexes images only; legacy video rows removed by
  Room migration 10 → 11 and the deletion pass; `READ_MEDIA_VIDEO` removed;
  permission strings updated across all locales.
- [x] B35: empty-gallery hint now points at double-tapping the Photos tab or
  Settings → Sync now in all four locales.
- [ ] F68 Verify on-device: existing video rows disappear after upgrade;
  syncing never adds videos; no video permission is requested; empty-gallery
  hint shows the new sync paths.

## 1.7.0 — F69

- [x] F69: gallery grid density ladder capped at 3 / 4 / 8 columns; legacy
  16-column preference clamps to 8 so rows show at most 8 photos.
- [ ] F69 Verify on-device: pinch out to the densest grid stops at 8 photos
  per row and scrolling is smooth.

## 1.8.0 — F70

- [x] F70: tappable status strip lists all active tasks; "Background tasks"
  dialog shows per-task progress, done/total, ETA and cancel for OCR, semantic
  indexing and compression; semantic indexing now reports total progress and
  OCR shares the same ETA treatment.
- [x] F70 Verify-on-device: after sync both OCR and semantic indexing appear in
  the strip and dialog with counts, progress bars and ETAs; cancelling either
  task removes its row and stops it; tapping the strip is consistent. Verified
  on 1.35.3 / 202: strip showed `OCR 8/27,669 · 语义索引 428/26,059`; dialog
  showed both rows with progress bars, counts and throttled ETAs; cancelling
  OCR then semantic indexing removed each row and reached "后台任务已全部完成";
  the strip disappeared again when idle.

## 1.9.0 — F71

- [x] F71: Settings → Advanced "Rooted system OCR" switch runs MIUI
  ContentExtension Paddle OCR via a root `app_process` helper (default stays
  bundled ML Kit); fragments are grouped into lines; "Re-run OCR for all photos"
  resets all gallery photos and queues a fresh scan with the selected engine.
- [ ] F71 Verify-on-device: enable Rooted system OCR, grant `su` to the app,
  run "Re-run OCR for all photos" (or OCR a screenshot from the viewer) and
  confirm OCR text/boxes in the viewer and search results reflect the MIUI
  engine (for example `engineVersion` `miui-paddle-1/filter-1`); check helper
  memory during a 4-worker scan; verify default ML Kit still works with the
  toggle off and no root prompt appears.

## 1.10.0 — F72

- [x] F72: bundle PP-OCRv5 mobile PaddleOCR on ONNX Runtime as the universal
  offline default (root not required); ML Kit stays selectable; rooted MIUI
  system OCR appears only on MIUI devices; Advanced lets users choose the
  default engine, import/reset custom PaddleOCR model zips, and re-run all OCR
  with a chosen engine; viewer and gallery selection manual OCR ask for an
  engine and replace existing text; broader multi-engine impacts drafted in
  `docs/MULTI-OCR-PLAN.md`.
- [ ] F72 Verify-on-device: check fresh/default engine is PaddleOCR and produces
  accurate LinkedIn/JD/Termux text and boxes; switch to ML Kit and for re-run
  all, confirm engine versions in `ocr_lines`; confirm MIUI appears only when
  ContentExtension is present and fallback works if unavailable; manual re-OCR
  from viewer and multi-select overrides old text; import a valid custom model
  zip (and a bad zip leaves the previous model intact), then reset to bundled;
  verify no `INTERNET` permission and no crash/memory pressure during a scan.
  **Done on device:** default PaddleOCR scan and viewer re-OCR (`paddleocr-v5-mobile/filter-1`)
  with accurate text/boxes, gallery-selection ML Kit OCR (`mlkit-zh-16.0.1/filter-1`),
  chooser preselection for viewer/selection/re-run-all, valid/invalid custom
  model zip and reset, legacy MIUI migration, cancelled-scan `RUNNING` cleanup,
  release permissions and logcat. **Blocked:** MIUI runtime execution and
  re-run-all execution (root revoked for the app; re-run-all resets all photo
  statuses), and non-MIUI device visibility check.

## 1.39.1 — B87

- [ ] B87 Verify on-device: run Sync now after photos in a folder were replaced
  outside MediaStore; the stale thumbnails disappear, the actual files on disk
  are indexed and appear, and opening the 2nd through newest glasses photos
  shows full-size images instead of failing to load.

## 1.53.0 — F115

- [ ] F115 Verify on-device: Find similar on a product/object photo whose copy
  is rotated 90° or tilted ~30°–45° now ranks the rotated copy above
  different-shape photos with similar tone, and the percentage clears the
  similar band; upright matches, "Ignore color" mode, and scene/screenshot
  results are unchanged; query latency stays in budget.

## 1.50.0 — F112

- [ ] F112 Verify on-device: after upgrade the sidecar rebuilds again
  (featureVersion now `canonical-hog-v1+roi-color-hsv-v1+roi-clip-v1`) —
  confirm indexing throughput is acceptable (foreground photos now cost ~2
  CLIP passes), Find-similar on product/object photos ranks same-object
  shots above same-background-different-object ones, scene/screenshot
  results are unchanged, and Room v13 → v15 migration runs clean in one
  upgrade.

## 1.49.0 — F111

- [ ] F111 Verify on-device: after upgrade the embedding index rebuilds
  (fingerprint bump, `photo_shape_features.featureVersion` now
  `canonical-hog-v1+roi-color-hsv-v1`) — check indexing completes over the
  full library without thermal kill; Find similar on the eyewear pair set
  should group same-frame-different-color photos above
  different-frame-same-color ones more consistently than 1.48.0; "Ignore
  color" mode is unchanged (tone-agnostic); no migration crash on Room
  v13 → v14.

## 1.43.0 — F105

- [x] F105: Settings → Appearance "Screen orientation" row with a bottom
  sheet (Follow system / Portrait / Landscape); the lock applies before the
  first frame at launch and immediately on change; Restore defaults resets it.
- [ ] F105 Verify on-device: switch to Portrait — the app locks to portrait
  everywhere including the viewer; switch to Landscape — locks to landscape
  and both landscape directions rotate; switch back to Follow system —
  rotation works again; the choice survives an app restart; Restore defaults
  returns it to Follow system.

## 1.42.0 — F104

- [ ] F104 Verify on-device: upgrade directly from `1.41.1` (Room v12 → v13)
  without crash; confirm `EmbeddingFingerprint` triggers automatic clean
  rebuild to `mobileclip-s0-136-v8` + `canonical-hog-v1`; test Find similar on
  real glasses photos (same frame shape + different texture/color ranks above
  different frame shape + same texture/color); confirm landscapes, bursts,
  screenshots, and text-to-image semantic search (`glasses` / `眼镜`) show no
  regression; measure real ARM64 Android 13 28k-photo index throughput, query
  latency, and peak RAM (`device speed gate not run` during CI build).

## 1.41.0 — F103

- [ ] F103 Verify on-device: in Compare mode on a similar result, swiping left
  or right directly on the Similar photo pane changes to the next/previous
  similar result while Original stays pinned and the counter updates; chevron
  arrows still work, and pinch zoom / double-tap reset do not break swiping
  once zoom is back at 1x.

## 1.40.3 — B91

- [ ] B91 Verify on-device: with Advanced → "Show filenames in search results"
  ON, the Similar photos grid shows filename badges at the chosen size/color on
  result cells (and the source filename on the original card), and opening a
  similar result from gallery Find similar shows the filename badge above the
  photo; turning the switch off (by tapping anywhere on its row) removes them.

## 1.40.2 — B92

- [ ] B92 Verify on-device: pull-to-sync or Sync now finishes within seconds
  (not minutes), the gallery status strip stops showing "Syncing" once sync
  completes while OCR/embed jobs continue with their own counters, and a second
  immediate sync logs `unscanned=0` (or only genuinely new files) in
  `MediaStoreReconciler` instead of re-scanning ~9,896 files.

## 1.40.1 — B90

- [ ] B90 Verify on-device: expanding Settings → Advanced shows the Advanced
  header highlighted inside one bordered tinted container that wraps all four
  groups (white nested cards with primary-colored group headings), and
  collapsing it returns to the single compact Advanced row.

## 1.40.0 — F102

- [ ] F102 Verify on-device: in a text-search result photo detail the bottom bar
  shows Find similar / Link / Photo info (no Compress); tapping Link opens
  neighboring library photos and Link or Back returns to the same search hit.
  In a similar result photo detail the middle button is Link (disabled while
  Compare is active); tapping it opens the original photo with NO "Back to
  gallery" chip in the top bar, and Back (or Link) returns to that exact similar
  result.

## 1.39.3 — B89

- [ ] B89 Verify on-device: Settings → Advanced expands into four labelled
  cards (Search & results, Dock & gestures, Compression & OCR, Index &
  maintenance) instead of one flat list; the Search card groups result limit
  and the filename switch, and turning the switch on reveals one inset panel
  with a live preview, size slider and 2×4 circular color swatches that update
  both search thumbnails and opened search photos.

## 1.39.2 — B88 (supersedes B86 / F101 checks)

- [ ] B88 Verify on-device: opening an individual similar photo shows only
  Back, position and overflow in the top bar (no Exit viewer/search chip, no
  similarity % chip, no Link icon); bottom Compare toggles comparison in
  place (stacked in portrait, side by side in landscape) and swiping or the
  chevrons steps through results with the original pinned; Back exits
  comparison first. On the similar-results grid the top-right button reads
  "Exit search" from a search (and exits to the gallery with the search
  cleared) or "Back to gallery" from the gallery.

## 1.39.0 — F101

- [ ] F101 Verify on-device: opening an individual similar photo shows the
  "对比原图" / "Compare" chip; tapping it opens a comparison screen with the
  original and the result shown together, stacked in portrait and side by side
  in landscape; Back returns to the same similar result.

## 1.38.1 — B86

- [ ] B86 Verify on-device: opening an individual similar photo shows no
  exit-all chip and no similarity percentage chip in the top bar; the
  similar-results grid top-right button reads "Exit search" when opened from
  search and "Back to gallery" when opened from the gallery; normal Back and
  exit behavior are unchanged.

## 1.38.0 — F100

- [x] F100 Verify on-device: searching `glasses` / `glass` / `眼镜` lists the
  glasses folder photos in the text-match group (plural folding) and the
  semantic group ranks glasses photos first with the expanded prompts; other
  searches (multi-condition, Chinese, filename) are unchanged. Verified on
  1.38.0 / 208: `glasses` now shows `Text matches (200)` beginning with
  `0481.jpg`, `0480.jpg`, `0482.jpg` (was 1 text match before) plus
  `Related by meaning (114)`; `glass` gives 314 results unchanged.

## 1.37.0 — F99

- [x] F99 Verify on-device: Settings → Advanced shows "Show filenames in
  search results" off by default; enabling it reveals size slider (8–24 sp)
  and color swatches; search result thumbnails show the filename at the top
  with the chosen size/color; opening a search result shows the same badge on
  the photo; changing size/color updates both places; turning it off hides
  them everywhere. Verified on 1.38.0 / 208: toggle revealed "Filename text
  size" (changed 12 sp → 19 sp) and "Filename color"; search thumbnails showed
  `0481.jpg`, `0480.jpg`, … and the opened search result showed the filename
  badge on the photo.

## 1.36.0 — F98

- [x] F98 Verify on-device: from a photo open Find similar → the original card
  sits at the top of the similar grid; tapping it opens the source photo and
  Back returns to the similar grid; opening an individual similar photo shows
  the "原图" chip in the top bar and one tap jumps to the source photo, with
  Back returning to the similar photo. Verified on 1.38.0 / 208: the
  "Original photo / Tap to view the original" card appeared above the bands
  for 0481.jpg, tapping opened it (2 / 28555, Neighbors), Back restored the
  grid; a similar photo (0468.jpg, 93%) showed the "Original" chip, which
  jumped to 0481.jpg and Back returned to 0468.jpg; "Exit search" returned
  directly to the 314 search results.

## 1.35.5 — B84

- [x] B84 Verify on-device: rename/move an indexed photo in the phone gallery
  (keeping the file's modified time), run Sync now, and confirm the app picks
  up the new name/path without losing OCR; a batch of photos added with an
  older modified time must appear after sync. Verified on 1.35.5 / 204 with a
  synthetic PNG: Sync now indexed the insert (`alpha_before.png`), renaming the
  MediaStore row in place (same `_id`, same `date_modified`) updated the row
  and FILENAME FTS doc to `beta_renamed.png` on the next sync, and removing it
  deleted the row after sync.

## 1.35.4 — B83

- [x] B83 Verify on-device: open a search result, Link into adjacent photos,
  run Find similar, open a similar result and Link again; the "退出搜索" chip
  appears in the viewer top bar and the similar-results top bar whenever the
  trail is nested, and one tap returns straight to the root screen. Normal
  Back still steps back one level, and no chip appears on a direct gallery
  open or the first search photo. Verified on 1.35.4 / 203: no chip on the
  first search photo, "退出搜索" appeared after Link and in the similar grid,
  and one tap from a multi-hop trail returned directly to search results.

## 1.19.0 — F81

- [x] F81: Photo info shows which OCR engine/model produced saved text
  (`engine_version` parsed via `OcrEngineAttributionParser`); viewer overflow
  menu adds "Compare OCR engines" opening a non-destructive comparison sheet
  (Saved + available engines, cached previews, diff highlight + match %, Copy,
  Use this result).
- [ ] F81 Verify-on-device: open a photo with OCR text → Photo info shows the
  right engine (e.g. PaddleOCR · PP-OCRv5 mobile); overflow → Compare OCR
  engines auto-runs another engine with progress and working Cancel; switch
  between Saved / ML Kit / PaddleOCR pills instantly (cached ✓); diff
  highlight toggle, saved-only strikethrough lines, Copy and "Use this result"
  (replaces text + updates Photo info engine + search finds new text).
