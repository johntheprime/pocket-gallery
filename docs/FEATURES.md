

## F65 — OCR copy joins soft-wrapped lines and keeps real line breaks (1.4.0 / 130)

**Request.** Copied OCR text should not carry a newline at every OCR row;
only real line breaks should remain. Real breaks can be told from line
geometry: wrapped rows share the left edge and normal pitch, while new lines
start at a different left offset or leave a clearly larger gap.

**Change.**
- Added `OcrSelection.isHardBreak(prev, next)`: geometry relative to line
  height marks a hard break when the next line starts at a left offset
  differing by more than 0.5 × height, steps down by more than 1.85 × height,
  or sits beside the previous line (columns/cells); same-left rows at normal
  pitch are soft wraps.
- `OcrSelection.text(...)` (Copy selection) and new `OcrSelection.allText(...)`
  (Copy all) use that classification: soft wraps join directly for CJK or
  with one space between Latin words/punctuation (`needsSpaceBetween`, keeping
  hyphen/slash tokens intact), and hard breaks insert `\n`. `DetailScreen`
  Copy all now uses `allText(ocrBoxes)` (falling back to plain line join only
  when geometry is unavailable).
- Tests cover Latin soft wrap + paragraph gap, CJK wrap without spaces, left
  offset and side-by-side columns, hyphenation, and a selection spanning a
  soft wrap.

**Verified.** `./gradlew testDebugUnitTest assembleDebug` — BUILD SUCCESSFUL
(`OcrSelectionTest` green, locale parity green).

**Commit.** `57249f5`
