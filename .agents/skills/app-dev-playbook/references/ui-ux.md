# UI/UX design and improvement (`polish`)

Trigger word: **`polish`**. When the user says just "polish <screen/flow>" (or
asks for UI/UX design, redesign, or feel improvements without a long brief),
run this loop instead of asking for a pixel-by-pixel spec. It is deliberately
product-agnostic: plug in each project's design tokens, components, prototype
and device flow from its profile.

## 1. Decode the request into concrete moves

Vague quality words are instructions, not compliments. Translate them:

| User says | Do this |
|---|---|
| "calm", "beautiful", "modern" | Fewer competing surfaces, consistent spacing, one accent color, one primary action per card, muted labels above grouped cards. |
| "feels like <OS/feature>" | Copy the *interaction model* (placement, motion, hit area, grouping), not just the color. A dock sits close to the edge, hugs its content and stays within thumb reach. |
| "confusing", "anti-intuitive" | Remove steps before adding hints. If an action needs a mode button, make the direct gesture the default and drop the mode. |
| "ugly" | Identify what it signals. A checkmark on an entry button reads as "already selected"; icons carry implied state. Prefer plain labels or state-free icons for neutral entry points. |
| "collides", "crowded" | Separate layout regions (bars own chrome, content is inset between them); never overlay controls on primary content. |
| "slow", "laggy" | Look for state that re-creates heavy objects, restart-inducing config changes, or unnecessary confirmation/loading steps. |
| "flashes no results first", "results pop in", "feels broken while loading" | Model the async flow as explicit phases (idle / pending / settled-empty / results) instead of data alone; show a calm progress or loading affordance at once and render a settled empty/negative state only after the answer for the current input has actually arrived. |
| "doesn't work on one hand" | Keep primary controls in the lower third, cluster related tabs, avoid full-width bars with distant targets. |

If a genuine product trade-off remains after decoding, pick the simplest
option that removes the complaint and state the choice in the summary.

## 2. Screen review heuristics

Run these checks on every touched screen and flow:

1. **One home per control.** If the same setting exists on two screens, keep
   the one next to the work it affects and leave a single link/row on the
   other. Links that leave a screen must return to it on Back.
2. **Reachability.** Destinations used across the app (search, settings) are
   reachable from every top-level tab. Primary actions sit low and centered;
   destructive actions sit apart and need one explicit confirmation.
3. **Stateful chrome.** Entry buttons must not look selected. Selection
   checkmarks, active pills and counters appear only while the state is real.
4. **Direct manipulation over modes.** Typing should start from a tap on the
   field; selecting pictures should start from a tap in selection mode and
   drag across them; selecting text should start from a long-press at the
   exact touched character. Modes that only unlock a gesture are a smell.
5. **Scroll safety.** Normal scrolling must never accidentally trigger an
   action (selection, open, delete). Distinguish a scroll from a press with
   touch slop; only explicit entry points (a Select pill, a long stationary
   press) start selection. Inside a mode, allow scrolling from non-item areas
   and hint where to drag if needed.
6. **Persistence while browsing.** Panels and overlays that describe the
   current item follow the pager/carousel without closing; background scrims
   must not block swiping. Info belongs last in a bottom bar, not only buried
   in a menu.
7. **Progress and cancellation.** Any long job shows progress and a cancel
   control; cancel takes effect promptly, keeps completed work consistent, and
   never lets a second job overlap workers still stopping. Report partial
   results honestly.
8. **Chunking and defaults.** Offer sensible slices (month, folder, amount)
   next to a recommended default; show counts and before/after sizes using
   grouped, human-readable units. Grouping/selection headers should toggle
   whole groups.
9. **Honest numbers and copy.** Counts use thousands separators, sizes roll
   over KB → MB → GB, and prefixes use "+" / "≥" consistently for thresholds.
10. **Language and theme.** Switching language or theme applies in-process
    with no restart; sheets, dialogs and tooltips follow immediately. All
    strings exist in every supported locale and survive length changes
    (ellipsis / max lines).
11. **Prototype parity.** When the project has an interactive prototype, it is
    part of the deliverable: update it to match shipped screens, flows and
    copy, and link it from the README so people can try the experience first.
12. **Pending is not empty.** Treat "not known yet" and "known to be empty"
    as different states, never as two visual skins of the same data. For any
    view whose content comes from a debounced, asynchronous or background
    computation: carry which input the data belongs to, show a loading state
    the moment the input changes, and admit an empty/negative/zero state only
    when a settled response matches the current input. Stale data from an
    earlier input must not be presented as the current answer; background
    refreshes of already-shown data update in place without dropping back to
    loading.
13. **Programmatic input fills keep editing intent.** When a tap fills an
    editable field (history item, suggestion, template), move the caret to the
    end of the inserted text and keep the rest of the field state consistent;
    never let a programmatic fill silently reset the caret to the start.

## 3. Visual rules of thumb

- Group related settings/controls into rounded cards (one card per job) with
  muted section labels above; soft tinted icon tiles; inset dividers; a single
  trailing chevron for navigation.
- Floating chrome hugs its content and sits near the edge with a translucent
  glass fill, thin light rim and soft shadow; do not stretch a dock across the
  full width or leave an extra gap under it.
- Keep typography to 3–4 roles: screen title, card title, body, muted caption.
  Bold section labels need slightly increased letter spacing.
- Touch targets ≥ 44–48 dp; adjacent controls ≥ 8 dp apart; one-highlight-per-
  state (selected pill, active tab) with animated transitions ≤ 200 ms.
- Prefer top-center transient chips for contextual hints (e.g. current month)
  over clutter near scrollbars; the scrollbar appears while scrolling only and
  disappears on release.

## 4. Process

1. Read the affected screen, its ViewModel/state, shared design components,
   strings in every locale, and the prototype if present.
2. List each complaint and the concrete state/interaction change; update the
   pure logic helpers (gesture machines, selection math, grouping) with tests
   first where possible.
3. Implement UI changes with existing shared components; add new shared
   components to the design file rather than duplicating.
4. Update all locales, ledgers (`FEATURES.md` / `FIXES.md`), README, and the
   prototype in the same delivery.
5. Verify: unit tests + build gate, then on-device flows for the touched
   gestures (tap, drag, swipe, back) when a device is available. Report
   honestly what was verified.

## 5. Anti-patterns

- Adding a mode button to unlock a gesture that could be direct.
- Toast/tooltip patches instead of fixing the interaction model.
- Duplicate controls on two screens "for convenience".
- Blocking taps with invisible full-screen scrims.
- Clearing selection mode as soon as the last item is deselected.
- Floating bars with full-width backgrounds and large empty margins.
- Flashing an empty, "not found" or zero state while the work for the current
  input is still pending, or showing results that still belong to an earlier
  input.
- Letting a programmatic fill of an editable field jump the caret back to the
  start.
- Renaming user-facing concepts loosely (keep terminology consistent, e.g.
  similarity means similarity, not sensitivity).
