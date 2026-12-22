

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

**Commit.** `PENDING`
