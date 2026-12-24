## B39 — OCR scan could hang forever on a single photo (1.12.1 / 142)

**Symptom.** An OCR batch could stay stuck mid-scan on the phone indefinitely,
with the foreground notification and progress strip never finishing; a killed
process could also leave rows as `RUNNING` and a stale scan total.

**Root cause.** `OcrPipeline.scanAll` / `ParallelBatch.forEach` had no timeout
around a photo: a hung native model call (ML Kit `Task.await()`, ONNX Runtime
`OrtSession.run`, MIUI helper blocking `BufferedReader.readLine()`, or
`ContentResolver.openInputStream`) blocked its worker forever, so
`jobs.awaitAll()` never returned. `MiuiSystemOcrEngine` had a startup timeout
only, not for its per-image protocol reads. Session creation had no timeout and
its fallback could share one native recognizer across workers. Stale `RUNNING`
rows and `pendingOcrScanTotal` were only reset at the start of a *new* scan,
with no startup recovery.

**Fix.** Bounded every photo with `OcrTimeout.run` (60 s) in
`OcrPipeline.recognizePhotoOutcome`, marking a timed-out photo `FAILED` in a
`NonCancellable` context so manual one-off OCR and batch scans can never wait
forever. `scanAll` bounds session creation (30 s), retires and replaces a
worker's session after a timeout (closing the old one on a daemon thread with a
bounded wait), and runs a 3-minute inactivity watchdog. `OcrScanWorker` adds a
matching watchdog, shows a distinct "OCR paused" notification on stall, and
calls `OcrRecovery.recoverStaleRows()` on cancellation/stall. `OcrRecovery`
(`PocketGalleryApp.onCreate`) clears stale `RUNNING` rows and scan totals when
no OCR work is active. `MiuiSystemOcrEngine` bounds every protocol line read
(45 s) and kills the helper process on timeout. Added `OcrTimeoutTest` covering
bounded hung operations.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `PENDING`

---

## B38 — Standalone "2026" year header shown for the current year (1.11.1 / 140)

**Symptom.** The gallery rendered a standalone year header ("2026") above the
current year's months, duplicating the year that every month label below it
already shows (e.g. "2026年12月" / "12/2026").

**Fix.** Added `MonthSections.forGallery()`: same month grouping as `group()`,
but the current year's first section is marked `firstOfYear = false`, so the
big year divider only appears for past years ("history"); the current year's
months are headed by their month labels alone. `group()` itself is unchanged
(other callers keep the old semantics) and `sectionAtItem` stays consistent
with the grid because it consumes the same flags. Unit tests added for
current-year-only, mixed-year and single-month-year cases.

---

## B37 — Cancelling OCR left the last photos stuck as RUNNING (1.10.0 / 138)

**Symptom.** Cancelling an OCR scan from the background-task dialog could
leave the two to four photos that were being processed marked `RUNNING`
indefinitely; reopening one showed it as recognizing with no scan running.

**Cause.** `OcrPipeline.recognizePhoto` updated the failed status from a
cancelled coroutine, so the suspend DAO write immediately threw
`CancellationException` again and never reached the database.

**Fix.** Handle `CancellationException` explicitly and write the status inside
`withContext(NonCancellable)`: cancelled in-flight photos return to
`NOT_RUN` so the next scan picks them up again; ordinary failures still become
`FAILED`. Verified on device by cancelling a PaddleOCR run and confirming zero
`RUNNING` rows in `photos`.

---

## B36 — Transitive libraries declared INTERNET and ACCESS_NETWORK_STATE (1.8.1 / 136)

**Symptom.** Although the app is designed to be fully offline and
`app/src/main/AndroidManifest.xml` declared no network permission, the merged
manifest and installed APK requested `android.permission.INTERNET` and
`android.permission.ACCESS_NETWORK_STATE`.

**Cause.** Manifest merging pulled `INTERNET` from
`com.google.android.datatransport:transport-backend-cct:2.3.3` (transitive via
the bundled ML Kit OCR dependency) and `ACCESS_NETWORK_STATE` from
`androidx.work:work-runtime:2.9.0`.

**Fix.** Added explicit `tools:node="remove"` entries for both permissions in
the main manifest so manifest merging strips them from every variant. The app
requests no network permissions at all; WorkManager jobs use no network
constraints.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.
`./scripts/build-release.sh --no-copy` — signed release v1.8.1 / code 136;
`aapt2 dump permissions` and the merged debug/release manifests list no
`INTERNET` or `ACCESS_NETWORK_STATE`. Installed release on the phone (version
1.8.1 / 136) and confirmed `dumpsys package com.pocketgallery` requests neither
permission and the app launches normally.

---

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
