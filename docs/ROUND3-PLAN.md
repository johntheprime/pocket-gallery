# Round 3 — plan, tests, and status

Requested 2026-11-17. One item = one implementation + unit test (where the logic
is testable) + build/install + commit + version bump. Checked = installed and
awaiting device verification.

Current base: 0.6.13 (versionCode 20).

## A. Required fixes

- [x] F1 — Compression must not freeze the app
  - Symptom: batch compression spikes memory/CPU; the OS suggests killing the app.
  - Fix: decode bounded (never decode above a max dimension — the KB target
    makes full resolution pointless), single-threaded pipeline with a yield +
    short pause between photos, and progress surfaced per photo.
  - Tests: `DecodeBudget` (max-dimension math incl. EXIF-rotated swap) and
    sequential `BatchLoop` pacing.
  - Acceptance: compressing 20+ photos keeps the UI responsive; no kill dialog.
  - **Done (0.6.16/code 23).** Compress batch moved to `Dispatchers.Default`;
    decode capped at 4096 px; 150 ms pause between photos (`BatchLoop`
    `pauseBetweenMs`, virtual-time tested).

- [x] F2 — Search clears when leaving the screen
  - Query and results reset on dispose; reopening search starts blank.
  - Tests: query reset helper.
  - Acceptance: second visit to Search never shows the previous query.
  - **Done (0.6.17/code 24).** `SearchScreen` clears the VM on dispose; blank
    queries short-circuit to empty results (`SearchResults.flow`, tested).

- [x] F3 — Viewer from search hides the top bar fully
  - The search top bar must not stay visible behind/above the viewer.
  - Acceptance: opening a result hides the search bar completely.
  - **Done (0.6.18/code 25).** The viewer now hides the system status bar for
    its whole lifetime (DisposableEffect) and restores it on exit, so the top
    is fully hidden while checking a result.

- [x] F4 — Search results highlight the matched text position
  - When opening a result, the OCR line(s) matching the query are highlighted
    (the existing tap-to-highlight overlay), plus the matched lines are
    pre-selected in the text panel.
  - Implementation: viewer route carries the query; `OcrHighlight.linesMatching`
    re-uses the tokenizer; DetailViewModel seeds the selection.
  - Tests: `OcrHighlightTest` (ASCII case-insensitive, CJK bigram containment).
  - Acceptance: opening a hit draws the overlay rectangle on the matched line.
  - **Done (0.6.19/code 26).** `Route.Viewer` carries the query; `OcrHighlight`
    reverse-lookups matching lines (tested); matched boxes render amber in the
    overlay.

- [x] F5 — Search bar redesign
  - Compact rounded one-line search field (native search-bar look), aligned
    under the status bar; clear button; no oversized outlined field.
  - Acceptance: visually compact, standard position.
  - **Done (0.6.20/code 27).** 44 dp pill field (BasicTextField + inline
    placeholder), back chevron, IME search action.

- [x] F6 — Sync snackbar must not replay in Settings
  - The sync result is consumed after showing; returning to Settings no longer
    pops the old message.
  - Tests: consume-once semantics on the settings state holder.
  - Acceptance: message shows once, never again on re-entry.
  - **Done (0.6.21/code 28).** `OneShotMessage` banner (tested): the UI shows
    it and consumes immediately, so re-entering Settings shows nothing.

## B. Requested features

- [x] G1 — Remove the redundant year header text
  - The yearly gap keeps its spacing but no longer renders the year line
    (the following month header already includes the year).
  - Acceptance: no "2026" line above "2026 · March".
  - **Done (0.6.22/29).** Year items render an 8 dp `Spacer`; no year text.

- [x] G2 — Fast scroll thumb in the gallery
  - A slim draggable thumb appears while scrolling and lingers ~1.5 s after;
    dragging jumps proportionally through the grid (older photos fast).
  - Tests: `FastScroll` position mapping (fraction → item index).
  - Acceptance: dragging the thumb reaches the oldest photos quickly.
  - **Done (0.6.22/29).** `FastScrollBar` + `FastScroll` (clamping tested).

- [x] G3 — Double-tap the Gallery tab to sync
  - Tapping the already-selected Gallery tab runs an incremental sync and
    reports the result (even when everything is already up to date).
  - Acceptance: second tap on Gallery syncs and shows "already up to date"
    or the change counts.
  - **Done (0.6.22/29).** Double-tap flag + pull-to-sync; empty diffs report
    “已是最新 / Already up to date”.

## C. Notes

- F1 decode cap: compression targets are ≤ a few hundred KB, so a 4096 px
  max-dimension decode preserves perceived quality while cutting memory ~4–8×
  on 50 MP photos.
- F4 highlight matching: ASCII terms match case-insensitively; CJK queries
  match if the line contains the raw query (bigram segmentation is a superset
  of contiguous text).
