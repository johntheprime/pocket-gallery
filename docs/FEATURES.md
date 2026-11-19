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
