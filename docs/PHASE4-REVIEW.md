# Phase 4 review — compression + rules

Reviewed commit: `39cc78a` ("compress+rules: WebP ladder, original backups,
rule engine + builder (phase 4)").
Review date: 2026-11-15
Device: rooted Android phone (Android 13 / China ROM), wireless ADB.

**Verdict: phase 4 is feature-complete on paper, but not shippable as-is.**
The compressor has a P0 quality bug (it always lands on the smallest rung of the
downscale ladder), in-place writes need a `MANAGE_MEDIA` grant the app never
asks for, and the release build breaks rule persistence because R8 rewrites the
Gson-serialized models. The multi-select actions promised by phase 2 (OCR /
compress / apply-rules) are still missing from the gallery bar, so the only way
to compress anything today is to build a rule.

The release build and the Wi-Fi install script were also broken; both are fixed
in the commit that adds this document (see §7).

---

## 1. What was verified

```bash
./gradlew test assembleDebug          # green
./scripts/build-release.sh            # green after the manifest fix below
./scripts/adb-wireless.sh install-debug    # debug 0.4.0 installed + launched
./scripts/adb-wireless.sh install-release  # signed release 0.4.0 installed + launched
adb logcat -d 'AndroidRuntime:E' '*:S'      # no crash after launch
```

Confirmed on-device after install: `versionName=0.4.0`, `versionCode=4`, app
process alive after launch.

Not exercised end-to-end on-device (review is static for these): actually
compressing a photo, applying a rule, and reloading rules after an upgrade.
Those are the areas with the highest findings below.

---

## 2. P0 — ship blockers / data-loss class

### P0-1 The compression ladder runs smallest-first, so every photo becomes ≤384 px

`CompressionMath.dimensionsFor()` builds the ladder **ascending**:

```kotlin
DIMENSION_LADDER = intArrayOf(4000, 3000, 2048, 1600, 1200, 960, 768, 640, 512, 384)
fun dimensionsFor(maxDim: Int) = DIMENSION_LADDER.filter { it < maxDim } + listOf(maxDim)
```

For a 4000 px photo that returns `[384, 512, …, 3000, 4000]`. `Compressor.compress()`
then iterates that list and **returns on the first encoding that meets the
target** (`Compressor.kt:58–90`). At 384 px almost any quality meets 100 KB, so
the very first rung wins and the app writes a ~0.1 MP WebP for nearly every
photo. That contradicts the doc comment ("original → progressively smaller")
and the locked decision "readability beats the size target".

The unit test only asserts that the original appears last
(`CompressionMathTest.kt:38–42`), so it codifies the wrong order.

Fix: build the ladder descending (`listOf(maxDim) + DIMENSION_LADDER.filter { it < maxDim }`),
or iterate `reversed()`, and add a test that the first rung is the original.

### P0-2 The no-target fallback ignores the best candidate

`Compressor.kt:92–115`: after the loops, `best` is required but then discarded;
the code re-encodes **384 px @ quality 40** unconditionally. The reported
`newBytes/quality/width/height` therefore may not be the smallest or best result
the ladder found, and the output can be worse than the ladder's actual best.
Pick a concrete `best` configuration, re-encode *that*, and return its values.

### P0-3 In-place overwrite needs MANAGE_MEDIA, but the app never requests it

`AndroidManifest.xml:19` declares `MANAGE_MEDIA`, and the comment says "granted
via Settings > Special app access". There is no UI or intent in the app that
sends the user there (`grep MANAGE_MEDIA` finds only comments). `Compressor.writeThrough()`
opens the original `MediaStore` URI with `openOutputStream(uri, "wt")`; unless
the app owns the file or has the app-op, MediaProvider throws
`RecoverableSecurityException` / `SecurityException`.

`RuleRunner.execute()` wraps compression in `runCatching` and only increments
`failed` (`RuleRunner.kt:89–93`), so the user sees "失败 N" with no reason and
no way to fix it. The locked decision explicitly allows a functional non-root
path via `MANAGE_MEDIA` + SAF — that path is not implemented.

Fix: request `MANAGE_MEDIA` from Settings (or handle
`RecoverableSecurityException` with the per-item `IntentSender`), surface the
exception text in the rule-run result, and test compression on a file created by
another app (e.g. MIUI Camera).

### P0-4 Release APK cannot persist rules: R8 rewrites the Gson models

`proguard-rules.pro` keeps only ML Kit. Rule payloads are Gson-serialized data
classes stored as opaque strings in `rules.conditions_json` / `actions_json`.
In the release `mapping.txt` from the APK built for this review:

```
com.pocketgallery.data.rules.RuleCondition -> h3.f:
    ...$Type type -> a
    java.lang.Long minKb -> b
    ...
com.pocketgallery.data.rules.RuleCondition$Type -> h3.e:
    ...$Type SIZE -> m        # DATE_MONTH / DATE_YEAR / … removed
com.pocketgallery.data.rules.RuleAction$Type -> h3.c:
    ...$Type COMPRESS -> m
    ...$Type ADD_TO_ALBUM -> n  # OCR / ARCHIVE / DELETE removed
```

Consequences in a release build (or when a debug-created rule survives into a
release install):

- field names change (`type` → `a`, `minKb` → `b`, …), so the JSON written by
  one build is not decodable by the next;
- enum constants are unboxed/removed, so `DATE_MONTH` etc. deserialize to
  `null`, and `RuleCondition.matches()` can NPE or silently match nothing.

Because `decodeConditions()` falls back to `emptyList()` on failure and an
empty condition list matches everything (`RuleEngine.kt:22–28, 50`), a decode
failure turns a targeted rule into a **match-all rule** — dangerous when the
action list contains DELETE.

Fix: keep the rule models and enums (`-keep class com.pocketgallery.data.rules.** { *; }`,
`-keep enum com.pocketgallery.data.model.** { *; }`, plus Gson's own rules), and
better: put explicit `@SerializedName` on every persisted field and a stable
enum adapter. Add an instrumented/release smoke test that saves a rule, kills
the app, reloads it.

### P0-5 Release build itself failed (fixed in this commit)

`./scripts/build-release.sh` failed at `lintVitalRelease`:

```
OcrScanWorker.kt:63: Error: Missing dataSync foregroundServiceType in the
AndroidManifest.xml [SpecifyForegroundServiceType from androidx.work]
```

targetSdk 34 requires the merged WorkManager service to declare its foreground
type. Added to `AndroidManifest.xml`:

```xml
<service
    android:name="androidx.work.impl.foreground.SystemForegroundService"
    android:foregroundServiceType="dataSync"
    tools:node="merge" />
```

---

## 3. P1 — missing promised behaviour

### P1-1 Multi-select OCR / compress / apply-rules never landed

PLAN.md phase 2 says multi-select covers "delete / archive / album / OCR /
compress / apply-rules"; `GalleryScreen.kt:85` still says those "join the bar in
phases 3–4". The selection bar (`GalleryScreen.kt:248–288`) only has album,
archive, delete and clear. There is also no per-photo compress in the detail
view. Net effect: the only compression entry point is creating/running a rule.

Fix: add the three actions to the selection bar; compress should use the global
target and go through the same backup path.

### P1-2 Rule runs are not WorkManager jobs

CONTEXT.md §5 / PLAN.md say scans and compress batches are resumable WorkManager
jobs with foreground progress. `RulesViewModel.confirmRun()` runs the whole
batch in `viewModelScope` (`RulesViewModel.kt:138–149`); OCR scan uses
WorkManager but rule runs do not. Killing/backgrounding the app kills the batch;
there is no resume marker, no progress notification, and no cancellation.

Fix: move `RuleRunner.execute()` into a `CoroutineWorker` with a persisted plan
(or at least a per-photo progress row) and a foreground notification. Also
request POST_NOTIFICATIONS at runtime on Android 13+ (currently never requested).

### P1-3 Backup purge only happens after a rule run

`RuleRunner.purgeOldBackups()` is called only from `RulesViewModel.confirmRun()`
(`RulesViewModel.kt:146`). If the user stops using rules, `filesDir/originals/`
grows forever, and there is no startup/periodic purge. Also no restore/list UI
for backups (not required, but the blast radius of a bad compression is high).

Fix: purge on app start and/or schedule a periodic worker; optionally add a
"restore original" action in the detail info tab.

### P1-4 `CompressionSettings.qualityFloor` is dead

`SettingsStore` exposes `qualityFloor = 40` (`SettingsStore.kt:29`), but
`Compressor` uses the constant `CompressionMath.QUALITY_FLOOR` and the settings
UI only mentions 40 in a string. Either wire it through (per the settings model)
or remove the field and stop implying it is configurable.

### P1-5 No "already small enough" short-circuit; output can grow

`Compressor.compress()` always re-encodes, even when `photo.sizeBytes <= target`.
A 40 KB screenshot can be replaced by a larger WebP, and an already-optimised
WebP/JPEG is recompressed with generational loss. Skip when the original is
already at/below target (or when the new encoding is not smaller) and report
that as "skipped".

### P1-6 Output is WebP bytes inside a `.jpg`/`.png` file

`writeThrough()` truncates the original MediaStore stream and writes WebP bytes
but never changes `DISPLAY_NAME` or `MIME_TYPE`. The DB refresh then re-reads
the stale MIME/extension. Some galleries/decoders trust the extension; a future
MediaStore rescan can reclassify the file, and the `.jpg` name is now a lie.
Prefer writing actual JPEG for `.jpg` sources, or rename to `.webp` and update
`DISPLAY_NAME`/`MIME_TYPE` through MediaStore and the DB.

### P1-7 EXIF handling is partial

- `scaleAndRotate()` handles only rotate 90/180/270; mirrored orientations
  (`ORIENTATION_FLIP_HORIZONTAL`, `FLIP_VERTICAL`, transpose/transverse) are
  ignored, so some selfie/scan orientations change.
- `copyExif()` is `runCatching { … }` with no fallback or log. If ExifInterface
  fails on the target WebP, capture dates/GPS silently vanish, violating the
  "EXIF date preserved" decision.
- The compression outcome does not expose which EXIF tags were kept, and the
  backup is the only fallback.

### P1-8 Memory / OOM risk on large images

The original file is read fully into a `ByteArray`, and the ladder can decode
the full-resolution bitmap (first rung `maxDim == original`) before scaling.
A 108 MP panorama on this phone can allocate hundreds of MB and crash the
process mid-run. Bound `inSampleSize` to a sensible maximum decoded size even
for the first rung, and/or use `ImageDecoder` with a target size.

### P1-9 Rules fail open on malformed / empty conditions

`RuleCondition.matches()` uses conjunction at the rule level, but:

- a rule with zero conditions matches **every** photo (`conditions.all { … }` on
  an empty list);
- malformed JSON is decoded to `emptyList()`, which also matches every photo;
- a SIZE condition with both fields blank matches every size.

A rule with DELETE + an empty condition list is a one-click "trash everything"
(mandatory dry-run is the only guard). Reject saving rules with no conditions
(or state clearly that they mean "all photos"), and make decode failures
fail-closed (disable the rule + report).

### P1-10 Dry-run preview is action-only, not a change estimate

The requirement is "what would change, then confirm". `DryRunDialog` lists the
photo name + action summary but not current size → projected size, space saved,
skip/no-op reasons, or per-photo failures. For a compression feature whose whole
point is disk space, the preview should at least show total MB before/after.
It also cannot show that a compression will fail due to permissions (P0-3).

---

## 4. P2 — correctness/UX details

- `RuleEngine.evaluate()` re-parses the JSON of every rule for every photo
  (`O(photos × rules)` Gson parses). For a few hundred rules/photos this is fine;
  for a full library it is avoidable. Cache decoded rules per run.
- `DATE_MONTH` ignores the year by design; the UI accepts any integer
  (`RuleEditDialogs.kt:100–109`), so month 0/13 simply never matches. Same for
  year/range validation (range dates are validated, integers are not).
- `ALBUM` condition matches both custom membership and implicit bucket albums;
  the builder does not explain that system albums are bucket-derived.
- `FOLDER` matching is a path-segment/prefix rule, not a glob; the hint does not
  explain it (users may type `DCIM/Camera` and expect recursion).
- Reordering swaps `sortOrder` values, which is fine, but a newly added rule
  always gets `state.rules.size`; after deletions there can be gaps/ties until
  the next reorder. `ORDER BY sortOrder, id` keeps it deterministic.
- `deleteRule` has no confirmation; a rule with many photos is one tap away.
- Rule editor has no "discard unsaved changes?" guard, and it is backed by the
  same activity-scoped `RulesViewModel` as the list; navigating away loses edits.
- `RuleRunner.execute()` reports only counts (`processed/ocrDone/compressed/…`)
  and swallows per-action exceptions. Add a per-photo error list to the result
  and show it after the run.
- The rule-run modal progress dialog is not cancellable.
- `notifyTrashDone()` is called from the launcher callback without inspecting
  `resultCode`, so a failed/cancelled trash request still reports "moved to
  trash".
- `Compressor` writes a backup on every run; compressing the same photo twice
  leaves two backups with no link from the DB. Consider one backup per photo.

## 5. Docs / plan drift

- `README.md:27` still says "Phase 0 (repo scaffold)"; phases 1–4 are built.
- PLAN.md only ticks the phase 0 boxes; phases 1–4 checklists are unchecked even
  though committed.
- README "What it does" §5 describes root toggles and the Paddle engine as if
  available; they are phase 5 and not implemented (the code has no `su` path at
  all, despite manifest/comment hints).
- CONTEXT.md §7's install commands are now accurate with the script fix below.

## 6. Test coverage gaps

- `CompressionMathTest` asserts ladder membership but not order (would have
  caught P0-1).
- No test for the compressor fallback (P0-2), skip-if-small (P1-5), or backup
  retention boundary.
- `RuleEngineTest` has no malformed-JSON, empty-condition, or invalid-enum
  cases (P1-9), and no release/R8 round-trip.
- No test for `RuleRunner.execute()` ordering, partial failure, or delete
  deferral.

## 7. Fixes landed in this commit (install path)

Only install/release blockers are fixed here; the phase-4 behaviour findings
above are intentionally left for the next change so they can be reviewed as a
unit.

- `app/src/main/AndroidManifest.xml`: declare WorkManager's
  `SystemForegroundService` with `foregroundServiceType="dataSync"` — release
  build (`lintVitalRelease`) was failing.
- `scripts/adb-wireless.sh`:
  - resolve the repo root as the parent of `scripts/` (it used to `cd` into
    `scripts/` and then run `./gradlew`, so every install died with
    `./gradlew: No such file or directory`);
  - recognise Android 11+ mDNS serials (`adb-<serial>-…. _adb-tls-connect._tcp`)
    as Wi-Fi devices instead of scanning ports / reconnecting unnecessarily;
  - never cache an mDNS alias as the reconnect host (only `ip:port`);
  - install with `assembleDebug`/`assembleRelease` + `adb -s <serial> install -r`
    instead of Gradle's `installDebug`/`installRelease`, so the explicit serial
    is always used and no Gradle daemon device selection can pick the wrong
    transport;
  - detect debug↔release signing clashes (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`)
    and print the exact remedy; `ALLOW_UNINSTALL=1` uninstalls the app once and
    retries (loudly warns that index/OCR/rules are wiped);
  - give a clear error when the release APK is unsigned;
  - fix the cache directory name (`pocketgallery-adb`, was the earlier template's cache),
    the repo-root assumption in the legacy subnet probe (`$0` → `$SELF`), and
    the hardcoded usage line range;
  - launch the app after a successful install.

## 8. Suggested fix order

1. P0-1/P0-2 (ladder order + fallback) — smallest change, biggest quality win.
2. P0-4 (R8/Gson keep rules + stable JSON) — otherwise release is unusable.
3. P0-3 (`MANAGE_MEDIA` grant / per-item `IntentSender`) — otherwise compress
   never works on foreign media.
4. P1-1 (selection-bar actions) — restores the promised phase-2 workflow.
5. P1-2/P1-3 (WorkManager + purge) and P1-5/P1-6 (skip + container format).
6. P1-9 (fail-closed rules) — safety, before any wider rule usage.
7. Tests listed in §6, then docs/plan tick-off.

---

## 9. Appendix — general engineering review (2026-11-21)

Historical snapshot merged from the former `docs/ENGINEERING-REVIEW.md`
(same-topic consolidation). Strengths noted at the time: offline-only (no
INTERNET permission), bundled ML Kit, Room + Compose M3, tested core logic,
strong i18n (zh-CN/zh-TW/en), thorough docs.

Suggestions register (status is tracked in `docs/FEATURES.md` /
`docs/FIXES.md`; two items have clearly landed since: CI per #10 runs the
test/assemble/lint gate, and the bundled PaddleOCR engine per #7 shipped as
F72):

1. Modularize: split single `:app` module into `:core`, `:data`, `:ui`.
2. Testing: add Compose UI tests + Room migration tests; raise coverage.
3. Compression: verify background dispatcher, cancellation, progress granularity.
4. MediaStore writes: centralize in `MediaWriter` with retry + consent flow.
5. OCR pipeline: WorkManager auto-scan retry/backoff + resumable chunking.
6. Search: FTS5 hit highlighting + pagination + query sanitization tests.
7. Root extras: implement or cut experimental Paddle engine.
8. Performance: Coil cache sizing, memory pressure handling, scroll jank profiling.
9. Security/privacy: audit `su` shell + backup purge retention; verify ProGuard.
10. CI: GitHub Actions running test + assemble + lint on PRs.
11. Docs: architecture diagram + module boundaries; keep TODO/FEATURES in sync.
12. Versioning: validate versionCode increment in release script.
