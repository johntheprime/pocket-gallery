

## F61 — Adjustable compression target in Advanced settings (1.2.1 / 126)

**Request.** The compression target size was no longer adjustable after the
Settings refactor; expose it under Advanced.

**Change.**
- Settings → Advanced now contains a **Compression target** control: icon tile,
  title, caption, live KB value and a 40–500 KB slider stepping in 10 KB with
  scale labels. Releasing snaps to the nearest 10 KB and persists through
  `SettingsViewModel.setCompressionTargetKb` → `SettingsStore`.
- The Compress hub updates immediately (recommended batch, sizes and targets
  follow the chosen KB); existing localized `settings_compress_*` strings are
  reused. Prototype Settings mirrors the slider and its estimate math follows
  the chosen target.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL
(54 test classes, locale parity green). On-device: Settings → Advanced shows
the slider; changing it updates the Compress hub target.

**Commit.** `PENDING`
