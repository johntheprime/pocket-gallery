

## B33 — Compress options overlapped and were loosely grouped (1.2.3 / 128)

**Symptom.** "By text amount", "By month" and "By folder" competed as three
similar collapsible cards, the same decision was presented three times, and
the threshold chips row clipped its last chip.

**Cause.** Each capability had been appended as its own card; wide Material
`FilterChip`s exceeded the card width.

**Fix.** One Batch options card with a Text · Month · Folder segmented switch
showing only the active mode; compact custom threshold chips fit five across;
month/folder rows sit directly in the card with consistent dividers. Verified
in the prototype and build gate.
