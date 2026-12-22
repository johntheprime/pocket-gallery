

## B35 — Empty-gallery hint referenced the removed top-right Sync button (1.6.0 / 133)

**Symptom.** With no photos indexed, the gallery hint said to tap “Sync” in
the top right, but that button was removed in the floating-dock redesign.

**Fix.** Updated `grid_empty` in all four locales to point at double-tapping
the Photos tab or using Settings → Sync now.

---

## B34 — Grid cannot scroll after selecting photos (1.4.1 / 131)

**Symptom.** In selection mode, touching any photo painted immediately, so an
up/down drag selected a column instead of scrolling; only headers/gaps could
drag to scroll.

**Cause.** `SelectionGesture.onDown(paintImmediately = true)` switched to
PAINTING on pointer-down in selection mode, and PAINTING consumed every move
event, leaving `LazyVerticalGrid` no drag to scroll.

**Fix.** Defer the decision to the first movement past slop: in selection mode
left/right-dominant drags start painting (`MoveResult.StartPaint`), while
up/down-dominant drags become `MoveResult.Scroll` and are never consumed so
the grid scrolls. Taps still pick; long presses never block scrolling.
Verified by unit tests and on device.
