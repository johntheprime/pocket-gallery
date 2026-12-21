# UX refactor plan — three core jobs, one calm surface

Status: **proposed** (2026-12-21). This document is the plan of record for the
UI/UX refactor. It is implemented in small feature requests, one commit per
request, each with its own verification and version bump. F45 starts
immediately; later phases wait for review.

## 1. Why this refactor

The app grew by adding controls where the last feature landed. The result is
not one product but several overlapping ones:

- the gallery has a filter-chip row **and** task-progress chips **and** a search
  icon in its top bar, while the floating dock sits at the bottom and a second
  selection bar replaces it in selection mode;
- the viewer has its own bottom action strip, plus an OCR panel, plus an info
  panel, so the photo is surrounded by chrome;
- Settings is a single long scroll with language, sync, rescan, rules, media
  access, blocklist, compression, automation, viewer order, and about in one
  undifferentiated list;
- albums and archived photos are app-level concepts that duplicate what the
  system gallery already does;
- scheduled compression (a cron-like periodic WorkManager job) runs without a
  clear user story;
- gestures compete: a pause while scrolling can become a long-press selection,
  and re-tapping a selected photo can feel unresponsive.

The product should be understandable in one sentence: **find text in photos,
make photos smaller safely, and find photos that look alike.**

## 2. Product principles

1. **Three jobs, not a control panel.** OCR search, compression, and similarity
   are the primary jobs. Everything else is supporting detail.
2. **One action surface.** Top bars navigate and title; bottom bars act. Never
   duplicate the same action in both places. Contextual actions appear only
   when there is a selection.
3. **Thumb-first.** Search, selection actions, and primary buttons live near
   the bottom of the screen. The top bar stays short.
4. **Safe by default.** The app never deletes a photo. Compression keeps the
   original by default in a real system album; the UI says so before, during,
   and after the operation. Destructive-looking actions are explicit and
   separated.
5. **Progressive disclosure.** Common settings are visible; advanced controls
   (rules, thresholds, rebuilds) are collapsed or moved behind "Advanced".
6. **One state, one source.** No app-level "archived" filter when MediaStore
   already has albums. No duplicated progress chips when one status line can
   explain what is running.
7. **Large targets, deliberate gestures.** A scroll must never become a
   selection. Selection is an explicit mode; a tap toggles; a long-press starts
   the mode with haptic feedback.

## 3. Target information architecture

```
Photos  ── month grid, select mode, compress action, indexing status
Search  ── bottom-anchored search field, text + similarity results
Settings ─ grouped preferences, safety statement, advanced disclosure
```

- **Photos** is the default destination. It shows the month-grouped grid with
  one compact top bar: title, select/clear, and an overflow. The old "All /
  Archived" chips disappear; archived is not an app concept anymore. A single
  indexing status line (sync / OCR / embeddings) replaces the task-chip row and
  is tappable for details.
- **Search** becomes a full destination, not a pushed screen. The field is
  anchored above the bottom navigation (or rises with the keyboard), so it is
  reachable with a thumb and no longer glued under the status bar. Results keep
  the text / related-by-meaning split and update live while indexing.
- **Compress** is a contextual action from Photos (selection or a dedicated
  "Free up space" entry), not a fourth tab. It opens a single sheet with the
  estimate, target, safety statement, and one primary button.
- **Find similar** is a contextual action from the viewer and from search.
  The similarity grid stays a pushed screen.
- **Settings** is grouped and short: Library & indexing, Compression, Search &
  AI, Appearance & language, Safety & data, About. Rules and scheduled
  compression leave the primary surface (see §6).
- **Viewer** uses the theme surface (or a blurred photo backdrop), not a black
  frame around every photo. OCR text becomes a proper selectable sheet with
  copy, line highlight, and no accidental taps.

## 4. Phases (each phase is its own feature request)

Every phase below is a user-visible feature or a behavior-preserving refactor,
so it gets its own ledger row and commit. Feature phases bump MINOR; a pure
internal refactor bumps PATCH. The plan document itself is docs-only (no
version bump).

### F45 — Remove the Albums section (start now)

**Request.** Remove the albums section from the app.

**Scope.**
- Remove the Albums bottom tab, the album-detail route, and the album screens.
- Remove the custom-album chooser and "Add to album" from the selection bar.
- Keep the `albums` / `album_members` tables and the system-bucket indexing for
  now: search still indexes bucket names, and rules still use album ids. A
  destructive schema change waits for F52.
- Remove the now-unused album UI strings in all four locales and update the
  search hint / video copy that mention albums.

**Acceptance.** No Albums tab or album screen is reachable; the selection
overflow no longer offers albums; the app builds and all tests pass; system
album names still appear in search docs.

### F46 — Navigation and chrome

- Replace the three-tab floating dock with a calm bottom navigation
  (`Photos`, `Search`, `Settings`); Settings moves out of the primary tab row
  if the final design uses a gear instead.
- One top bar per screen: title + at most one action. Move the All/Archived
  filters and grid density into a single "View" sheet; remove the task-chip row
  in favor of one indexing status line.
- Selection mode gets a contextual top bar (close, count, select all) and one
  bottom action bar (compress, OCR, more). No floating dock while selecting.
- Search moves from a pushed route to the Search destination with a
  bottom-anchored field.
- Acceptance: no screen has the same action in both top and bottom bars; all
  primary actions are reachable one-handed; back behavior is unchanged.

### F47 — Scroll and selection reliability

- Separate scrolling from selection: long-press starts selection mode only
  after a stationary press; moving beyond touch slop cancels it. Drag-to-paint
  is enabled only inside selection mode.
- Re-tapping a selected photo always deselects it. Replace the 250 ms
  `swallowTap` timer with a gesture token so only the release of the
  long-press gesture is swallowed.
- Increase effective hit targets and add haptic feedback at mode entry and
  toggle.
- Add a pure `SelectionGesture` state machine and unit tests for: scroll never
  selects, long-press enters selection, tap toggles off, drag paints add/remove.
- Acceptance: a pause during a fling/scroll does not select; tapping a selected
  cell removes it immediately; selection survives rotation where expected.

### F48 — Viewer and OCR text

- Replace the always-black viewer background with the theme surface or a
  blurred/dimmed photo backdrop; keep the photo `ContentScale.Fit` but avoid a
  hard black frame. Bars use opaque surfaces and clear insets.
- Redesign the OCR sheet: one scrollable selectable text surface, line tap
  highlights on the image, explicit copy/copy-all, no nested gesture conflicts.
  Long-press selection handles must not fight the pager or the line tap.
- Simplify the viewer action strip to the current photo's real actions
  (similar, text, compress/restore, info) and move rare actions into overflow.
- Acceptance: no black surround on a normal photo; text selection is
  predictable; tapping the photo dismisses the sheet; all OCR actions are
  reachable without mistaps.

### F49 — Settings redesign, remove cron

- Group Settings into short sections with headers and consistent row patterns.
- Remove scheduled compression and its periodic WorkManager job (`cron jobs`)
  from the UI and scheduler; keep manual compression and the explicit
  "run once" path if it still has a user story.
- Move rules out of the primary surface. Either retire the rule engine with a
  compatibility path for existing rules, or keep it under an "Advanced"
  disclosure. This is a product decision recorded before implementation.
- Keep language, sync, rescan, blocklist, compression target, similarity
  threshold, media access, and about, but in their groups.
- Acceptance: Settings is scannable in one screen of section headers; no
  periodic job is scheduled; every advanced action is explicitly labeled.

### F50 — Compression flow and archive semantics

- Remove the app-level "show archived" filter and the archive/unarchive
  actions from the gallery and viewer. Archived is no longer a second library.
- Compression keeps the pre-compression original in a real system album
  (`PocketGallery Originals`, already implemented) by default. The compressed
  photo stays in its original folder. No app-side "archived" state is needed.
- Make the safety statement prominent in the estimate sheet and Settings:
  **"PocketGallery never deletes your photos. Compression keeps the original
  unless you explicitly discard it."**
- Remove or bury the "remove original directly" option; if kept, it is an
  explicit destructive choice with a confirmation.
- Acceptance: compressing a photo leaves both a usable compressed photo and a
  recoverable original; no delete action exists anywhere; the archive filter
  and archive actions are gone.

### F51 — Search experience

- Bottom-anchored search field with clear focus/keyboard behavior; query
  history and live indexing status.
- Keep text matches and related-by-meaning results separate; add a direct
  "find similar" entry from a result.
- Ensure search works while indexing (already shipped in F44) and that empty
  states explain what will appear.
- Acceptance: search is reachable without reaching the top of the screen;
  results update live; similarity entry is one tap from a result.

### F52 — Data and code cleanup

- Remove the custom-album tables/entities/DAO methods and the `archived` photo
  flag with a registered Room migration (no destructive fallback), or keep
  read-only compatibility if the migration risk is not worth it.
- Remove the rule engine if F49 retires it; otherwise trim album-only rule
  conditions/actions.
- Delete dead screens, tests, strings, and settings keys; keep the locale
  parity test green.
- Acceptance: schema migration tested; no dead album/archive/cron code or
  strings remain; full gate green.

## 5. UX acceptance checklist (applies to every phase)

- [ ] Every screen has one clear primary action.
- [ ] No duplicate action in top and bottom bars.
- [ ] Primary controls are in the lower half of the screen where practical.
- [ ] Touch targets are at least 48 dp and visually separated.
- [ ] A scroll or fling never changes selection.
- [ ] Tapping a selected item deselects it.
- [ ] Empty states explain the state and the next action.
- [ ] No operation deletes a photo; the safety statement is visible where
      compression/restore/discard are offered.
- [ ] All user-visible strings exist in `values/`, `values-en/`,
      `values-zh-rCN/`, `values-zh-rTW/`.
- [ ] `./gradlew testDebugUnitTest assembleDebug` passes before commit.
- [ ] Device install and manual check when a phone is connected; otherwise the
      skip is recorded in the ledger.

## 6. Open product decisions (resolve before F49/F50)

1. **Rules:** retire the rule engine, or keep it under Advanced? The three-job
   product does not need a rule builder, but existing rules and scheduled
   compression depend on it.
2. **Scheduled compression:** remove entirely, or keep a single "while
   charging" opt-in? The request calls cron jobs unnecessary; the plan defaults
   to removing the periodic job.
3. **Archive:** remove the app archive concept entirely, or keep a read-only
   "originals" entry? The plan removes it and relies on the system album.
4. **Bottom navigation:** `Photos / Search / Settings`, or `Photos / Search`
   with Settings as a top-bar gear? The plan starts with three destinations and
   can collapse to two if the dock feels heavy.
5. **Original retention:** keep originals by default forever (current
   behavior), or offer an explicit "discard originals older than…" action?
   The plan keeps the current safe default and does not reintroduce automatic
   purge.

## 7. Test strategy

- Pure helpers first: selection gesture state machine, search field placement
  logic, compression safety copy/state, archive-removal migrations.
- Existing tests stay green; delete tests only with the code they cover.
- Locale parity test remains the guard for string cleanup.
- Device checks are required for gesture feel, viewer background, OCR text
  selection, and one-handed reach; no screenshots of release builds.
- Each phase records the exact command and outcome in `docs/FEATURES.md`
  (feature) or `docs/FIXES.md` (fix), with a `PENDING` hash followed by a
  docs-only hash commit per the playbook.

## 8. Versioning and commit plan

| Phase | Type | Version |
|---|---|---|
| Plan doc | docs-only | no bump |
| F45 albums removal | feature (removal) | MINOR, `versionCode` +1 |
| F46 navigation/chrome | feature | MINOR, +1 |
| F47 gestures | fix/feature | PATCH if no new capability, MINOR if selection mode changes |
| F48 viewer/OCR | feature | MINOR, +1 |
| F49 settings/cron | feature | MINOR, +1 |
| F50 compression/archive | feature | MINOR, +1 |
| F51 search | feature | MINOR, +1 |
| F52 cleanup/migration | refactor/fix | PATCH, +1 |

Each row is one commit (plus the sanctioned ledger-hash follow-up). Do not
bundle phases.
