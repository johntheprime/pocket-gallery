

## F62 — Floating dock overlays content again with no opaque layer (1.2.2 / 127)

**Request.** Restore the pre-Dec-12 dock behavior: remove the layer below the
bottom dock and make the dock transparent, with its own commit.

**Change.**
- `MainActivity` no longer hosts the dock in a Scaffold `bottomBar` (which
  reserved an opaque band and stopped content above it). The dock now lives in
  a full-size `Box` aligned `BottomCenter` inside `AnimatedVisibility` (fade +
  slide), matching the pre-Dec-12 0.12.5 layout, so tab content fills the
  screen and scrolls behind the capsule.
- `LiquidDock` is the capsule `Row` itself (no full-width wrapper) with more
  translucent glass (light 0.78→0.60, dark 0.62→0.48) and a lighter rim;
  geometry is shared through `DockMetrics` (height 58dp, bottom margin 6dp,
  content gap 14dp, clearance 78dp).
- Root tabs reserve dock clearance themselves: the Gallery grid adds 78dp to
  its inner bottom padding (except in selection mode, where the selection bar
  owns the bottom), Compress uses `DockMetrics.ContentClearance`, and Search
  keeps its field above the dock with `navigationBarsPadding` + clearance
  while the dock is visible (`dockVisible`), dropping it while the IME is up.
  Prototype dock capsule now mirrors the translucency.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.
Signed release 1.2.2 / 127 installed on device: Photos grid scrolls behind the
translucent dock with no opaque band; Search field sits above the dock; the
Compress list's last card clears the dock by ~14dp.

**Commit.** `e7ce24d`
