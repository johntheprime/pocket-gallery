# UX refactor plan — three jobs, one calm surface

Status: **proposed, revision 2** (2026-12-22). Supersedes the first draft
committed in `d9066ff`. This is the plan of record for the UI/UX refactor and
for the cleanup it exposes. It is implemented as one request per phase
(`F45`–`F52`), each with its own verification, version bump, ledger row and
commit. F45 is already shipped; later phases start only after review.

## 0. Why this revision (what changed from the first draft)

The first draft captured the symptoms correctly but left the hard product
choices open and missed several whole-app problems. This revision:

1. **Decides the product up front** instead of deferring five open questions:
   three job-first destinations — **Photos · Compress · Search** — with
   Settings demoted to a pushed screen; Compress gets a real hub; Archive is
   only the **PocketGallery Originals** system album; scheduled compression
   (cron) is removed; Rules stays as a small, trimmed, manual tool under
   **Settings → Advanced**.
2. **Faces the space-accounting truth.** Keeping the original means no bytes
   are freed until the original copies are removed. The draft promised "safe
   by default" and "saves space" at once without explaining that. This plan
   makes the promise literal: *PocketGallery itself never deletes a photo*;
   the hub shows the real numbers and sends space reclamation to the system
   Gallery app (see §2 and §6).
3. **Names root causes in the code**, not just symptoms: the gesture timer and
   event arbitration, `SelectionContainer` mixed with per-line clickables, the
   `Color.Black` viewer scaffold, top-anchored pushed search, the flat Settings
   scroll, etc. (see §1).
4. **Covers the whole app**, adding issues the request did not mention:
   archive removal from UI *and* data, the viewer-action-order setting, the
   per-icon long-press hint Toasts, the auto-hiding nav bar, legacy rule
   actions that would still archive/move, the dead `ui/scan` screens, missing
   Traditional-Chinese strings, IME/inset handling, safe Room migration, and
   regression guards for the features that must survive.
5. **Splits the phases so each one is shippable**: archive removal moves into
   the chrome phase, compression semantics get their own phase, and cleanup
   is a dedicated last phase with a registered migration.

## 1. Current-state audit (evidence)

| Problem | Where it lives now | Root cause / note |
|---|---|---|
| Top and bottom bars both carry operations | `GalleryScreen`: top bar has All/Archived filter chips, 3 task chips (OCR / embed / compress), search icon; bottom has selection bar with 6–7 controls; `MainActivity` overlays a translucent floating dock on top of all roots; Viewer has its own 6-slot strip plus text panel plus info panel | Controls were appended where the last feature landed. There is no single owner of "where do actions live". |
| Too much chrome / visual noise | Floating translucent dock hides while scrolling (`onBottomBarVisible`), `HintIconButton` shows a Toast on long-press for every icon, task chips resize and crowd the top bar, viewer buttons are unlabeled icons | Decorative/defensive UI added to compensate for unclear hierarchy. |
| Viewer always shows black around the photo | `DetailScreen`: `Scaffold(containerColor = Color.Black)`, white icons, `Color.Black.copy(alpha = …)` bars, black top bar | Hard-coded black theme instead of a photo-aware backdrop. |
| Scrolling/pausing becomes selection | `GalleryScreen`: parent `pointerInput` uses `detectDragGesturesAfterLongPress` while each cell is separately `clickable`; `SelectionSwipe.startCell` / `cellAfterDrift` / `pressDown` / `swipeAnchor` exist to patch hit-testing drift | Two competing gesture owners; a stationary pointer during a slow scroll can satisfy the long-press timer. |
| Re-tapping a selected photo does nothing | `swallowTap` flag set on long-press and cleared by a **global 250 ms timer**; cell clicks are ignored while it is true | Temporal hack instead of gesture identity. Any tap in that window is swallowed, not just the release of the long-press gesture. |
| OCR text selection is buggy and crowded | `DetailScreen.TextTab`: fixed 260 dp sheet; `SelectionContainer` wrapping per-line `Text`s, each `combinedClickable(onClick = { toggle + copy })`; confidence % appended to text; long-press starts native selection | Tap-to-copy, tap-to-highlight and native selection fight for the same line; two different scroll/selection owners; confidence noise. |
| Search bar sits too high | `MainActivity` pushes `Route.Search`; `SearchScreen` pins a compact bar under the status bar and also shows a back chevron | Search is a modal overlay of the gallery instead of its own destination. |
| Settings is a messy scroll | `SettingsScreen`: one `verticalScroll` mixing language, sync, rescan, rules, media access, folder blocklist (inline text field + list), target slider, automation block (auto OCR, auto embed, rebuild index, similarity threshold, auto-compress + interval + run-now), viewer button order, and a six-line About footer; inconsistent headers/dividers/buttons | No grouping or progressive disclosure; power controls are mixed with everyday ones. |
| Archive is a second library | `archived` flag in `photos`, All/Archived chips, archive/unarchive actions in selection bar, viewer and rule actions, `ArchiveAlbum` physical moves, `archived` filter in `observeGalleryIds` | Duplicates the system gallery and contradicts "no second library". |
| Cron compression is invisible and unsafe to reason about | `AutoCompressScheduler` registers a periodic WorkManager job at app start (`PocketGalleryApp`), Settings has auto-compress, interval and "run once"; worker reports no progress | Background compression is not one of the jobs, has no user story, and its "run once" duplicates manual compression. |
| Albums section removed (done) | `ui/albums/*`, album chooser, `AlbumDetail` route, custom-album repo methods, album-UI strings | Shipped as F45 (`0.33.0`). Tables remain for F52. |
| Broken/duplicate copy and dead code | `ui/scan/ScanScreen.kt` + `ScanViewModel.kt` are unreachable; `ViewerActionOrderTest` exists only for a setting that should not exist; zh-rTW is missing 13 search/similarity keys added in F40–F43 (falls back to Simplified) | Cleanup was deferred feature by feature; F52 fixes it with the schema cleanup. |

## 2. Product model

**One sentence:** *find photos by the text inside them or by what they look
like, make them smaller without losing anything, browse them calmly.*

### 2.1 Three jobs, three doors

| Job | Entry | What the user sees |
|---|---|---|
| **Browse** (the library) | `Photos` tab | Month-grouped grid, fast scroll, selection |
| **Compress** (free space) | `Compress` tab | One honest summary, one primary action, Originals status |
| **Find** | `Search` tab, plus `Find similar` in the viewer | Text/semantic search; similar-photo grid |

Everything else is supporting detail: **Settings** is a pushed screen opened
from a gear on Photos; **Rules** is a manual, trimmed tool inside Settings →
Advanced; **Albums** no longer exists as an app concept.

### 2.2 The safety promise, stated honestly

> **PocketGallery never deletes your photos.** Compression replaces a photo
> with a smaller copy and keeps the full-quality original in the
> `PocketGallery Originals` album in your phone's Gallery app. Restore it any
> time from the photo's details.

Consequences that the UI must not hide:

- **Space math.** A compressed photo + its kept original use slightly *more*
  space than the photo alone. Compressing frees **0 bytes** until original
  copies are removed. The Compress hub therefore shows: current size of the
  photos, the compressed ceiling, the size of the kept Originals, and the
  instruction that removing the `PocketGallery Originals` album in the system
  Gallery app reclaims that space. The app itself never removes them.
- **Remove the destructive shortcuts.** Delete the estimate's "remove original
  directly" checkbox, the viewer's "discard original" action, and any batch
  discard UI. `Restore original` stays (it replaces the compressed copy with
  the original and cleans up the duplicate the app created). Internal rollback
  of a half-written copy the app just made is not a user action and stays.
- **No archive state.** A compressed photo stays in its folder; the original
  lives in the Originals system album. There is no app-level archived flag,
  filter, or unarchive action. Archiving photos by hand is removed too: the
  Originals album *is* the only archive.

### 2.3 Design rules (used as acceptance criteria)

1. **Top bar = place + mode; bottom = actions on what is on screen.** A
   screen never offers the same action in both bars.
2. **Static chrome.** The bottom navigation is opaque, standard Material 3,
   and does not hide or float over content. Pushed screens and the viewer hide
   it. Selection mode replaces it with the selection action bar.
3. **Few, labeled actions.** At most three primary actions per context and
   they carry text labels (viewer bar, selection bar, empty states). Overflow
   holds rare or advanced things. No long-press-toast hints.
4. **Thumb-first.** Search field, primary compression button, and selection
   actions sit in the lower half of the screen.
5. **One scroll owner, one gesture owner.** No lazy list inside
   `verticalScroll`; selection gestures come from one state machine (below).
6. **Progressive disclosure.** Everyday settings are visible; rebuilding
   indexes, rules, and rescanning live under Advanced.
7. **One background surface.** Automatic work (sync, OCR, embeddings) is one
   slim status strip; user-started work (compression) shows a cancelable
   progress card where it was started. No rows of task chips.
8. **Calm, consistent visuals.** One spacing/typography system, no translucent
   floating pill dock, no black viewer frame, no toast hints, no confidence
   percentages in OCR text.

## 3. Target navigation and chrome

```
Bottom navigation (roots only, opaque):
  Photos ─────────── Compress ─────────── Search
     │                  │                   │
     ├─ gear → Settings (pushed, back arrow)
     │            └─ Advanced → Rules → Rule editor
     ├─ long-press / Select → selection mode (nav replaced by action bar)
     └─ tap photo → Viewer (immersive, pushed)
                     ├─ Find similar → Similar results (pushed)
                     ├─ Text sheet / Details sheet
                     └─ (from Search) Browse adjacent toggle in overflow
```

- `MainActivity` keeps the simple in-memory back stack; tabs are roots, other
  screens push. Back from a pushed screen returns to its tab; back on a root
  tab returns to Photos, then exits.
- **Settings** is no longer a destination: it is pushed from the Photos gear
  icon and keeps a top app bar with a back arrow.
- **Search** is a root destination with no back chevron; its field is anchored
  at the bottom, above the navigation bar and rising with the keyboard.
- **Selection mode** swaps both bars: contextual top bar (close, "N selected",
  Select all) and contextual bottom action bar (Compress as the labeled primary
  action, OCR, More). The navigation bar is not shown while selecting.
- **Viewer** hides the navigation bar and uses its own top/bottom chrome.

## 4. Screen specifications

### 4.1 Photos (library)

- **Top bar:** title `Photos`; trailing `Select` (toggles selection-exit mode
  / enters selection) and gear (Settings). No filter chips, no task chips, no
  search icon. Pull-to-sync at the top and double-tapping the Photos tab still
  sync and jump to newest (existing F9 behavior).
- **Status strip:** directly under the top bar, present only while sync, OCR
  or embedding indexing is active: one line (`Indexing · OCR 320/1200 · 27%`),
  tappable to open a small sheet with details and Cancel. Fixed height while
  visible so the grid never jumps. Nothing when idle.
- **Grid:** unchanged core — month headers, pinch 3/4/8/16, fast-scroll thumb
  with month bubble, placeholder tint, video/compressed badges. **All library
  photos** are shown; the archived filter and archived rows concept are gone
  (query drops the `archived = 0` predicate; backup rows in Originals remain
  excluded from the main grid as before).
- **Empty state:** explains why it is empty and offers the next action
  (`Sync now`).
- **Selection mode:**
  - Entered by long-press on a photo (haptic) or `Select`.
  - Contextual top bar: close (clears selection), `N selected`, `Select all`.
  - Contextual bottom bar: `Compress` (tonal primary, labeled), `OCR`
    (labeled), overflow `More` (`Share`, `Export`, `Apply rules`).
  - Removed from the bar: `Show selected only` filter toggle, `Add to album`,
    `Archive/Unarchive`. (Filter is gone because it reflows the grid under
    the finger and was a mistap source.)
  - Tap toggles a cell immediately (selected → unselected, unselected →
    selected). There is no timer-based tap swallowing. Back clears selection;
    when the last photo is deselected the screen returns to the normal bars.
- **Gesture contract:**
  - *Not selecting:* a press that moves beyond touch slop scrolls and can
    never become a selection, even if the finger pauses. A stationary press
    that reaches the long-press timeout selects its original down cell and
    paints on drag; releasing that gesture does not fire a cell tap. Short
    taps open the viewer.
  - *Selecting:* short taps toggle cells; long-press starts a paint gesture
    that adds (if it started on an unselected cell) or removes (if it started
    on a selected cell) across the dragged span; normal scrolling still works
    when movement begins before the long-press timeout.
- Targets ≥ 48 dp; hit testing uses the recorded down position, not the
  position at timeout.

### 4.2 Compress (free space hub) — new root

- **Top bar:** title `Compress` (locale: 压缩 / 壓縮). No back arrow.
- **Body** (single `LazyColumn`, no nested scroll):
  1. **Summary card** — candidate count and sizes from the existing estimator
     (`CompressEstimator`, with eligibility = uncompressed images above the
     current target): `"412 photos can be compressed"`, `"Now 3.1 GB · after
     compression ≤ 42 MB"` (visible photos; originals excluded), limit
     caption, and target size link (`Target 100 KB ›`).
  2. **Primary button** `Compress 412 photos` (labeled, full-width, bottom of
     the first screen if space allows). A secondary text button `Choose photos`
     jumps to Photos in selection mode (reusing the keyboard-free selection
     flow). Both open a confirmation sheet with the exact estimate, the
     safety sentence, and `Start`.
  3. **Originals card** — read-only truth about kept originals: count, total
     size, album name `PocketGallery Originals`, and the explanation that these
     replace nothing and only removing that album in the system Gallery app
     reclaims the space. No discard button in this app.
  4. **Progress** (while running): a cancelable progress card (done / total,
     current file, percent) and a compact strip on Photos if the user switches
     tabs. No top-bar job chips. Missing write access is handled inline here
     with one explicit `Grant access` action instead of a dialog blocking the
     estimate.
  5. **Done state:** `Compressed 128 photos · originals kept in PocketGallery
     Originals (38 MB)`, with `Open Photos`. Idempotent: already-compressed or
     already-within-target photos are skipped as today.
- **Estimate dialog:** current size, ceiling, target, write-access status, the
  safety statement, `Start` / `Cancel`. No "remove original" checkbox.
- **Compression semantics:** `Compressor.compress` always retains the original
  (drop the `retainOriginal` switch and `discardOriginal` state); QA stays at
  the existing date-restore/quality-floor behavior.

### 4.3 Search

- Root destination. No top app bar title needed; content begins under a short
  status area.
- **Field at the bottom**, floating above the navigation bar (rounded tonal
  surface, search icon, clear `×`, IME action Search). It rises above the
  keyboard via ime insets; the result grid resizes above it. Opening the tab
  does **not** auto-pop the keyboard: the user sees recent searches and any
  indexing status first; tapping the field focuses it.
- **Idle state:** recent queries list (existing `SearchHistory`: tap to run,
  `×` to forget, Clear all) with a short hint of what can be searched
  (recognized text and filenames); indexing notice if active.
- **Results:**
  - Top summary row: result count, plus the existing two-tab switch
    (`Text matches (N)` / `Related by meaning (N)`) when both groups exist;
    full-width, ≥ 48 dp tall, selected tab clearly filled, result semantics
    ("no text match — ranked by similarity" hint).
  - Grid of `PhotoCell` results; related results keep the score pill; search
    hits open the viewer with OCR boxes highlighted (existing behavior).
  - Live updates while indexing (F44) stay; the status line is the same slim
    component as Photos.
  - Empty/loading/failed states: one line explaining what will appear.
- `Find similar` is reachable from any result in one tap once the viewer is
  open (primary action there), and from any library photo's viewer.

### 4.4 Viewer and OCR text

- **Backdrop:** replace the black scaffold with a blurred, dimmed copy of the
  current photo filling the window (small downscaled bitmap + platform
  `RenderEffect` blur, API 31+, cached per page), with a neutral theme
  `surface` fallback while loading / for videos / on failure. The fitted photo
  sits on top; no hard black frame around normal photos. Status/navigation
  bar icons follow the backdrop luminance; bars sit on a subtle surface
  gradient scrim, not `Color.Black`.
- **Top bar:** back, `N / M` counter, overflow with `Details` and (when the
  current photo has a kept original or comes from Search) `Restore original`
  and `Browse adjacent`. No archive action.
- **Bottom action bar:** three labeled actions — `Find similar`, `Text`,
  `Compress` (becomes `Restore original` when a kept original exists; shows a
  spinner while compressing). Videos get `Find similar` + `Details` only.
  No configurable order, no per-button long-press Toast hint.
- **Tap on the photo** dismisses an open sheet; otherwise the chrome stays
  visible (no hidden-chrome mode in this refactor). Pull-down still returns to
  the grid (existing F12). Pinch-zoom and box overlays stay aligned (existing
  F26 behavior).
- **One bottom-sheet component** for Text and Details (and used elsewhere):
  rounded top, drag handle, max ~70% height, its own scroll; one sheet at a
  time; `Back` or dragging down closes it.
- **OCR text sheet — one selectable document:**
  - Header: title `Text in this photo`, `Copy all` button (exists only when
    lines are non-empty).
  - Body: the recognized lines rendered as one clean, readable document inside
    a single `SelectionContainer` (native long-press selection, handles, and
    system Copy menu work normally because there are **no per-line click
    handlers**). No confidence percentages, no tap-to-copy, no per-line
    highlight state; line breaks follow OCR lines.
  - While the sheet is open, faint boxes for all kept lines are drawn over
    the photo (existing `LineOverlay` `showAll` behavior); search-hit boxes
    (F6/F18) stay amber when relevant.
  - Empty state: `No text recognized` + `Recognize this photo` button (calls
    the existing single-photo OCR). While running, a progress line.
  - Videos never show the Text action.
- **Details sheet:** the existing info lines (date, compression status and
  savings when compressed, size, dimensions, folder, path) in the same sheet
  component; no separate floating panel over the photo.

### 4.5 Find similar

- Entry: `Find similar` in the viewer bottom bar. Pushes the grouped results
  screen (existing `SimilarResultsScreen` bands); the photo stays in the back
  stack so Back returns to it.
- The sensitivity threshold lives in **one place**: a compact `Sensitivity:
  78%` row in the results screen header that expands to the existing slider
  and explanation. Remove the duplicate slider from the viewer's similar mode
  and the threshold slider from Settings.
- Tapping a result opens the viewer over the similar list with a small
  `74% similar` chip in the top bar; Back returns to the results grid; Back
  again returns to the original photo.
- Grouping, score badges, folding of below-threshold bands, and the threshold
  setting key stay (existing tests). Search's `Related by meaning` uses the
  same badge and the same wording family.

### 4.6 Settings (pushed screen, grouped)

Top bar: back arrow + `Settings`. Body is one `LazyColumn`; consistent
section headers and row styles (standard `ListItem` rows, sliders with value
captions, switches trailing, dividers only between sections).

1. **Library** — `Sync now` (with running indicator), `Rescan media` (rare,
   confirmation), `Ignored folders ›` (dedicated sub-screen: add field, list
   with remove, duplicate/invalid error inline).
2. **Indexing** — `Auto OCR after sync`, `Auto semantic index`; short plain
   captions. (Rebuild lives under Advanced.)
3. **Compression** — target size slider with live `100 KB / photo` caption;
   safety card restating the promise, the Originals album size, and how to
   reclaim space in the system Gallery app. No retention/discard control.
4. **Appearance & language** — language row opening the existing picker.
5. **Permissions** — write access status (`Manage media access`) with a clear
   granted / action-needed state; only shown as actionable when not granted.
6. **Advanced** (collapsed by default) — `Rules ›` (short description:
   batch OCR/compress by criteria with dry-run preview), `Rebuild semantic
   index` (confirm + progress). No schedule, interval, or run-now controls.
7. **About** — version (`0.xx.x (code)`), build date/type, author, project
   link; compact, no wall of small text.

Removed from Settings entirely: auto-compress scheduling and "run once",
viewer action ordering, similarity threshold slider (moved to Find similar),
and the old ungrouped dividers/standalone `TextButton`s.

### 4.7 Rules (Advanced, manual only)

- Engine and dry-run preview stay; the editor offers only **OCR** and
  **Compress** actions and conditions on size, date, style, folder, and OCR
  stats. Album and archive conditions/actions leave the editor.
- Legacy stored rules stay decodable and safe: unsupported action types are
  ignored at execution and clearly flagged in the rule list so the user can
  review/delete them. No archive, album-move, or delete action ever runs.
- Scheduled compression is deleted: `AutoCompressScheduler`, its worker,
  Settings keys, strings, and the `PocketGalleryApp` registration. Manual
  compression is the Compress hub; Rules keep their explicit `Apply` / dry-run
  on a selection or from the Rules screen.

## 5. Phases

Each phase is one user-visible request → one feature/fix commit (with the
sanctioned ledger-hash follow-up), its own version bump and ledger row.
Feature/behavior changes bump MINOR and `versionCode` +1; pure internal
refactors bump PATCH and +1; docs-only changes do not bump.

### F45 — Remove the Albums section — **done** (`0.33.0`, `a14292c`)

Removed the Albums tab, album screens, chooser, route, custom-album
repository/UI code, add-to-album action, orphaned strings in all four locales,
and the tests for deleted code. Kept the `albums` / `album_members` tables,
`addToAlbum` compatibility, and system-bucket indexing for search docs/rules.
Installed on the phone; device verification box in `docs/TODO.md` is open.

### F46 — App frame and library chrome

- Replace the floating dock + pushed search with the opaque three-item bottom
  navigation (`Photos`, `Compress`, `Search`); move Settings to a pushed
  screen from the Photos gear; update `MainActivity` routes and back behavior.
- Build the Compress tab shell: hub summary, primary action wired to the
  existing estimate/progress flow, choose-photos link into selection mode
  (full semantics arrive in F50).
- Photos: remove All/Archived chips, task chips, auto-hiding dock; add the
  single indexing status strip; simplify the top bar. Remove the archive
  filter and archive/unarchive actions everywhere (selection, viewer, rule
  execution is neutralized here); show all non-backup photos in the grid.
- Selection mode: contextual top bar (close, count, Select all) and one
  bottom action bar (Compress, OCR, More); remove "Show selected only" and
  `onBottomBarVisible` plumbing; nav bar hidden while selecting.
- Acceptance: no screen duplicates an action across top and bottom; no
  Albums, Archived filter, archive action, or floating dock remains; every
  root destination reachable with one tap; existing search/compression/similar
  flows still work from their new doors; gate green.

### F47 — Selection gesture reliability

- Introduce a pure `SelectionGesture` state machine (idle / pressed /
  long-press-armed / painting / tap) and feed it from one pointer layer on the
  grid; delete `swallowTap`, the 250 ms timer, and the gesture patches that
  only existed because click handling was separate. Single taps are dispatched
  by the same machine, so the release of a paint gesture cannot be a tap and
  the next tap is never swallowed.
- Long-press arms only after the timeout with movement within touch slop;
  starting movement before the timeout is a scroll and cancels the timer.
- Unit tests: scroll/drag past slop never selects, even with a pause; a
  stationary long-press selects the down cell; release after long-press does
  not toggle; tap toggles added and selected cells; paint adds/removes across
  a span; a tap immediately after a paint gesture works.
- Acceptance on device: pausing mid-scroll never selects; re-tapping a
  selected photo deselects instantly; painting from an unselected or selected
  cell behaves consistently; selection survives rotation.

### F48 — Viewer backdrop, chrome and OCR sheet

- Blurred photo backdrop with neutral fallback; remove `Color.Black`
  scaffold/bars; icon contrast follows the backdrop.
- Bottom bar becomes three labeled actions; overflow in the top bar for
  Details/Restore/Adjacent; remove archive; remove `HintIconButton` Toast hints
  and the configurable viewer order UI/state (`ViewerAction` order setting).
- Details and OCR panels become the shared bottom sheet; OCR is one
  `SelectionContainer` document with `Copy all`, no confidence %, no
  per-line click/highlight code; empty state offers OCR for this photo;
  overlays for all lines and search hits remain.
- Remove now-unused OCR line-toggle state/helpers and `ViewerActionOrderTest`
  (or replace with fixed-action test).
- Acceptance on device: no black surround on normal photos; long-press text
  selection works smoothly across lines; tapping the photo closes a sheet;
  no action requires a hidden long-press hint; Back/pull-down/dismiss flows
  unchanged; search-hit highlights still tracked through zoom.

### F49 — Settings redesign, remove cron, trim Rules

- Rebuild Settings with the grouped sections and consistent components of
  §4.6; extract `Ignored folders` sub-screen; remove schedule/interval/run-now,
  viewer action order, threshold slider.
- Delete `AutoCompressScheduler`, `AutoCompressWorker`, its app-start
  registration, settings keys (`autoCompress`, `autoCompressIntervalDays`) and
  strings. Keep `autoOcr` / `autoEmbedIndex` as Indexing switches.
- Trim Rules to OCR + Compress actions, manual execution only; move under
  Settings → Advanced; legacy rules with album/archive actions skip those
  actions safely and show a review note. Update `RuleEngine` /
  `RuleModels` / `RuleRunner` and tests.
- Acceptance: Settings is scannable by section; no periodic work is enqueued
  at launch; no rule can archive/move/delete; manual rule dry-run and apply
  still work; no orphan strings.

### F50 — Compress hub and safe-by-default compression

- Complete the hub (§4.2): eligibility-based summary, confirmation sheet with
  safety statement, progress with cancel, inline write-access action, done
  summary, Originals card.
- Make retention unconditional in `Compressor`: drop `retainOriginal` and the
  `discardOriginal` flow; remove the estimate checkbox, viewer discard action,
  and user-facing batch discard paths; keep restore and internal rollback.
- Rewrite estimate/saving copy and `CompressEstimate` so the numbers never
  imply bytes are freed while originals are kept; show reclaimable size and
  the system-Gallery instruction. Update `CompressEstimateTest`.
- Acceptance: compressing leaves compressed photo + recoverable original;
  no app control can delete a photo or original; hub numbers match device
  storage; cancel stops promptly; already-compressed / small photos are
  skipped; restore still works.

### F51 — Search destination polish

- Bottom-anchored field above the navigation bar with IME insets, no
  auto-keyboard on tab entry, clear button, IME Search records history.
- Results layout: summary line + full-width two-tab switch, live indexing
  status using the shared slim strip, empty/loading/no-result copy, related
  score pill; keep live updates and history.
- Add the direct `Find similar` handoff from a result (viewer primary action)
  and the single-place `Sensitivity` control on the similar grid; remove the
  viewer similar-mode slider (with F48/F49 leftovers).
- Acceptance on device: field never hidden by keyboard, remains reachable
  with a thumb, results update live while indexing, query survives returning
  from a result, history/clear-all work, related vs text groups stay
  separated, Chinese/English semantic search unchanged.

### F52 — Data and dead-code cleanup

- Registered Room migration (recreate-table style; Android 12/13 SQLite
  predates `DROP COLUMN`): drop the `albums` / `album_members` tables and the
  `archived` flag column. `SearchDocWriter` takes system-bucket names from the
  photo rows' `bucketName` instead of the album table; keep the backup-link
  columns (`originalBackupId`, `backupOfPhotoId`, …) that restore relies on;
  drop `OriginalsRepository.ensureAlbumRow` and the archive helper.
- Delete dead code/tests: `ui/scan/*`, archive helpers/entities, custom-album
  DAO/entities, obsolete `SelectionSwipe` patches replaced by
  `SelectionGesture`, old settings keys (`archiveAlbumName`, viewer order,
  auto-compress), `HintIconButton` toast machinery if unreachable, unused
  strings.
- Restore full locale key parity in all four locales (including the 13
  zh-rTW keys currently missing for search/similarity).
- Acceptance: migration test passes on a populated v-old schema; no
  `archive`/custom-album/cron/scan code paths remain; locale key sets match
  across all four files; full gate green.

## 6. Decisions and confirmation points

### Decided (implement unless the user objects)

1. **Navigation:** `Photos · Compress · Search` as three bottom destinations;
   Settings pushed from the Photos gear. This gives each core job a direct
   door and stops treating configuration as a job. (Rejected: keeping Settings
   as a third tab with Compress buried in dialogs; keeping a floating dock.)
2. **Compression and space:** originals always kept in `PocketGallery
   Originals`; no in-app deletion of originals; space is reclaimed in the
   system Gallery app. This is the only way to honor "we do not delete photos
   for any of the operations" literally, and the hub states the trade-off.
3. **Archive:** no app-level archive; the Originals system album is the only
   archive. Existing archived-flagged photos return to the library as-is.
4. **Cron:** scheduled compression removed entirely (including "run once now").
   Manual compression covers the need.
5. **Rules:** keep the engine as a trimmed, manual OCR/compress tool under
   Settings → Advanced; never archive, move, or delete.

### Confirm before F50 (defaults apply if there is no objection)

- **Reclaiming space inside the app:** the default is zero in-app deletion
  (delete `PocketGallery Originals` in the system gallery). If one-tap space
  recovery inside PocketGallery is preferred, F50 can add a single explicitly
  confirmed `Release originals (frees X MB)` action — but that is a deletion by
  the app and breaks the literal promise, so it is off by default.
- **Retiring Rules entirely:** the default is to keep the trimmed manual
  rules. If the user prefers only three-job surfaces with no rule builder,
  F49 can remove the Rules entry and F52 drops the rules table/engine instead.
- **Tab label:** `Compress` (clear verb) vs `Free up space` (outcome). Default
  is `Compress`; copy in the hub can say "Free up space".

## 7. Preserved behaviour (regression guards)

Keep these existing features through every phase; verify after F46–F52:

- Pinch grid density 3/4/8/16 persisted; month headers with year separation;
  fast-scroll thumb + month hint; pull-to-sync; double-tap Photos tab sync /
  jump to latest; gallery position survives back navigation.
- OCR: bundled ML Kit, watermark filter, auto-OCR after sync with cancel,
  single-photo OCR, search-hit highlight rectangles aligned through zoom/pan,
  copy-all and native multi-line selection; search history (5), live search
  while indexing, Chinese semantic bridging, exact-vs-related split, score
  pills.
- Similar: grouped confidence bands, folded below-threshold bands, threshold
  persistence, viewer score chip; viewer pull-down/zoom/double-tap and
  search-hit “browse adjacent” from Search.
- Compression: quality floor, target ladder, preserved capture date, date
  restore, write consent/one-time grant, parallel batches, cancel between
  stages, restore original, idempotent skip for already-compressed photos.
- Offline: never add `INTERNET`; no new network/downloaded dependencies; all
  four locales updated whenever strings change.

## 8. Testing, device checks and risks

- **Pure unit tests per phase:** `SelectionGesture` transitions; compress
  eligibility/estimate math and copy mapping; rule action sanitization; sheet
  / OCR document model if extracted; migration SQL/validation; locale key
  parity (consider a JVM test parsing the four `strings.xml` files).
- **Gate:** `./gradlew testDebugUnitTest assembleDebug` before every commit;
  release build (`./scripts/build-release.sh`) and install on the connected
  phone after each app commit; record the exact outcome in the ledger.
- **Device checks are required** for: selection feel while slow-scrolling and
  re-tapping; nav/IME insets on Search; bottom-sheet text selection with
  handles vs. scrolling; blurred backdrop legibility and memory; text panel
  with empty OCR / running OCR; anonymous long sessions over a large library.
- **Risks and mitigations:**
  - *Blurred backdrop memory/latency* → decode a tiny downscaled bitmap only
    for the current page, cache, fall back to `surface`; never full-size.
  - *Sheet selection vs. scroll conflict* → single `SelectionContainer`
    document, test on device; do not nest clickable rows inside it.
  - *Gesture rewrite regressions* → state machine + unit tests; keep existing
    `SelectionSwipe` geometry helpers as inputs until F52.
  - *Archive/album data loss* → F46 only hides/neutralizes; F52 migrates with
    a tested non-destructive Room migration, never destructive fallback.
  - *Legacy rules* → unknown/unsupported actions decoded but skipped; dry-run
    preview shows only what will happen.
  - *Locale gaps* → add a string-parity test in F52; all new copy in all four
    locales.

## 9. Versioning and commit plan

| Phase | Type | Version | Status |
|---|---|---|---|
| Plan doc revision | docs-only | no bump | this commit |
| F45 Remove Albums section | feature (removal) | MINOR → `0.33.0` / `108` | done, installed; device check open |
| F46 App frame and library chrome | feature | MINOR → `0.34.0` / `109` | planned |
| F47 Selection gestures | fix/refactor | PATCH (MINOR if behavior adds selection entry) | planned |
| F48 Viewer and OCR sheet | feature | MINOR | planned |
| F49 Settings, cron removal, Rules trim | feature | MINOR | planned |
| F50 Compress hub and safety semantics | feature | MINOR | planned |
| F51 Search destination polish | feature | MINOR | planned |
| F52 Data cleanup, migration, locale parity | refactor/fix | PATCH | planned |

One phase = one commit plus the sanctioned ledger-hash follow-up. Do not
bundle phases; update `docs/FEATURES.md` (features) or `docs/FIXES.md` (fixes)
and the phase boxes in `docs/TODO.md` as each one ships.
