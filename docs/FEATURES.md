

## F64 — Remove the Settings orb from Compress and Search (1.3.0 / 129)

**Request.** The Settings button on the Compress and Search pages did not look
nice; remove it.

**Change.**
- `CompressScreen` and `SearchScreen` no longer accept `onOpenSettings` and no
  longer render the circular Settings orb in their top bars; `MainActivity`
  stops passing it for those tabs (Photos keeps its orb). This supersedes the
  "Settings reachable from every tab" part of F59 — Settings opens from the
  Photos top bar, and the Settings → Compress link still returns to Settings.
- Search's 52dp top utility row existed only for the orb; it was removed and
  the content column applies `statusBarsPadding()` directly, reclaiming the
  space. Compress's top bar ends with its title (the back arrow remains on the
  pushed Settings → Compress route).
- Compress derives dock clearance from the pushed state (`onBack == null`)
  instead of the removed orb callback; the prototype Compress/Search top bars
  match.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL.

**Commit.** `af88c66`
