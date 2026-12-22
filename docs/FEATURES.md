

## F63 — Compress batch options reorganized into one segmented card (1.2.3 / 128)

**Request.** The Compress page had overlapping "by text / by month / by
folder" options and the grouping did not feel organized; polish it.

**Change.**
- Replaced the three stacked collapsible option cards (text amount, by month,
  by folder) with a single **Batch options** card topped by a 3-way segmented
  switch (`Text` · `Month` · `Folder`). Only the active mode is shown below
  the switch: threshold row + chips + recommended count for text; a muted
  "N groups · M photos" header and the group rows for month or folder. The
  choice is remembered with `rememberSaveable`.
- Replaced wide `FilterChip`s with compact `ThresholdChip` pills so all five
  threshold choices sit on one line without clipping; month/folder rows now
  live inside the card with inset dividers, tighter padding and the compact
  tonal Compress pill.
- New localized segments `compress_mode_text/month/folder`; the prototype
  mirrors the segmented card and its three modes.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL
(locale parity green). Prototype in headless Chrome: Text/Month/Folder switch
renders 4 months / 3 folders with no JS errors; screenshots reviewed.

**Commit.** `a686ad7`
