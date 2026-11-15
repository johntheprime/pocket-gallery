# Round 2 — plan, tests, and status

Requested 2026-11-15. One item = one implementation + unit test (where the logic
is testable) + build/install + commit + version bump. Checked = installed and
awaiting device verification.

Current base: 0.5.1 (versionCode 6).

## A. Required fixes

- [x] R1 — Search
  - FTS UI: search entry in the gallery bar; dedicated screen with query field,
    debounced FTS results grid, empty/no-match states, tap opens the viewer on
    the tapped result.
  - Implementation: `GalleryRepository.search`, `SearchViewModel`, `SearchScreen`,
    `Route.Search`; query via `BigramTokenizer.segmentForQuery`.
  - Tests: blank query → no MATCH; tokenizer query contract; result-id order is
    preserved by `photos(ids)` (already tested indirectly).
  - Acceptance: “IMG”/a CJK word returns photos; tapping result N opens N.
  - **Done (0.6.0/code 7).**
  - **Done (0.6.0/code 7).**

- [x] R2 — Grid density by two-finger pinch (remove the top-bar button)
  - Screen-wide pinch-in increases columns, pinch-out decreases; single-finger
    scrolling unaffected; ladder stays 16→8→4→3.
  - Tests: `GridPinch` accumulator thresholds + `GridDensity.previous`.
  - Acceptance: pinch changes density; scroll still works.
  - **Done (0.6.1/code 8).**
  - **Follow-up R2a (0.6.13/code 20):** pinch now clamps at 3 columns
    (max zoom-in) and 16 columns (max zoom-out) instead of wrapping around.

- [x] R3 — Viewer double-tap + pinch zoom
  - Double-tap toggles 1×/2.5×; pinch zooms 1×–5×; pan while zoomed; resets per
    photo and when leaving 1×.
  - Tests: `ViewerZoom` toggle/clamp.
  - Acceptance: both gestures work; no crash at min/max scale.
  - **Done (0.6.2/code 9).**

- [x] R4 — Viewer delete: no app confirmation by default + configurable
  - Settings toggle `confirmTrash` (default **off**). Delete goes straight to the
    OS trash request; app dialog only when enabled. A cancelled OS request is
    not treated as deleted.
  - Tests: setting default + pure `TrashPolicy.shouldConfirm(setting)`.
  - Acceptance: default delete shows only the OS trash sheet; photo stays if
    cancelled.
  - **Done (0.6.3/code 10).**

- [x] R5 — Sync: no UNIQUE crash, incremental by default, full rescan in Settings
  - Fix `syncSystemAlbums`: never rename into an existing name, never let an
    album constraint abort the whole sync; idempotent insert with a unique
    fallback name.
  - Normal sync skips unchanged rows (already incremental). Settings gains
    “Sync now” and “Full rescan” (resets the index checkpoint).
  - Friendly failure text; no raw SQLite messages.
  - Tests: `UNIQUE` name policy helper (`AlbumNames.uniqueFor`) with collisions;
    repository full-rescan flag.
  - Acceptance: repeated sync never shows UNIQUE; full rescan reindexes.
  - **Done (0.6.4/code 11).**

- [x] R6 — Albums archivable
  - `albums.archived` (schema v3 migration); archive/unarchive action per row;
    archived albums collapse into an “Archived albums” section.
  - Tests: active/archived partition helper.
  - Acceptance: archive hides from the main list; expand shows it.
  - **Done (0.6.5/code 12).**

- [x] R7 — Better OCR/“text” icon
  - Replace the notes icon with a text-lines icon (`TextSnippet`) in the viewer
    bottom action bar.
  - Acceptance: visually distinct from OCR-scan.
  - **Done (0.6.6/code 13).**

- [x] R8 — OCR text copy
  - Tap a line → copy that line; “Copy all” copies every line; long-press opens
    a word-level `SelectionContainer` dialog (partial selection + copy).
  - Tests: `OcrClipboard.joinLines` / single-line helper.
  - Acceptance: all three copy paths work.
  - **Done (0.6.7/code 14).**

- [x] R9 — Info + OCR overlay stacking
  - Bottom column: OCR text panel stacked **above** the info panel; info is
    always at the bottom; no overlap when both are open.
  - Acceptance: toggle both → both fully readable.
  - **Done (0.6.8/code 15).**

## B. New features

- [x] N1 — Viewer controls all at the bottom
  - Top bar keeps only back + counter; OCR text, info, archive, delete move to
    the bottom bar.
  - Acceptance: all editing reachable from the bottom row.
  - **Done (0.6.9/code 16).**

- [x] N2 — Compression visibility + expected savings
  - `photos.compressedAtMs` / `photos.originalSizeBytes` (schema v4 migration),
    preserved across metadata syncs, reset when the file changes.
  - Viewer info shows Original/Compressed + saved bytes; grid cells get a
    compressed badge. Compress-selection opens a confirm sheet before the OS
    write request: N photos, current total, target per photo and total ceiling.
  - Tests: `CompressEstimate` totals; DB field preserved by indexer policy.
  - Acceptance: compressed photo is identifiable and shows savings; estimate is
    shown before compressing.
  - **Done (0.6.10/code 17).**

- [x] N3 — Clear OCR vs compress identity in the top bar
  - Top bar actions become Search / OCR scan / Compress (selection); sync moves
    to Settings (normal + full) to stop the refresh icon being mistaken for
    compression.
  - Acceptance: no sync icon in the gallery; OCR and compress have distinct,
    recognisable icons.
  - **Done (0.6.11/code 18).**

- [x] N4 — About section: author, project address, build date
  - Settings About shows app version/code, author, repo URL
    (`github.com/johntheprime/pocket-gallery`), build date from
    `BuildConfig.BUILD_DATE`.
  - Acceptance: values visible and correct.
  - **Done (0.6.12/code 19).**

## C. Notes / known limits

- OCR search matches the bigram index (whole ASCII words, CJK bigrams); there is
  no ranking yet, results are newest-first where possible.
- Expected savings is a ceiling based on the per-photo KB target, not a
  re-encode measurement (that would require decoding every selected photo).
- Rule runs and batch compress use the same MediaStore write-consent flow.
