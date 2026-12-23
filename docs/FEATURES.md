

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
