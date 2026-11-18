# TODO — fixes + features in flight

Workflow (see AGENTS.md): one item per commit — implement → unit test where the
logic is testable → `./gradlew testDebugUnitTest assembleDebug` → release build
+ install → user verifies → check the box.

**Status: 0.7.0 / versionCode 30 (round 5) — implemented, tested, built and
installed. Checked boxes await your on-device check.**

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
