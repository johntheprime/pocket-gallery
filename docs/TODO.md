# TODO — fixes + features in flight

Workflow (see AGENTS.md): one item per commit — implement → unit test where the
logic is testable → `./gradlew testDebugUnitTest assembleDebug` → release build
+ install → user verifies → check the box.

**Status: every item below is implemented, tested, built and installed
(release 0.5.1 / versionCode 6). Checked boxes await your on-device check.**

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
