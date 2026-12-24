package com.pocketgallery.data.ocr

/**
 * Aggressive watermark filter (locked decision, docs/CONTEXT.md §2) — the
 * classifier between "has meaningful text" and "date stamp wallpaper".
 *
 * Order of rules (all applied before anything is stored):
 * 1. empty / whitespace lines;
 * 2. date/time patterns (MIUI watermark formats like `2022/10/01 12:00`,
 *    `2022年10月1日`, `12:34`);
 * 3. contentless fragments (punctuation/symbols only, no letter/digit/CJK) —
 *    short genuine text such as `OK` or a CJK sentence tail is content and is
 *    kept;
 * 4. low-confidence lines (< 0.5) when the engine provides confidence;
 * 5. corner-band text — dropped UNLESS enough other lines survived (>= 4),
 *    in which case corner text is trusted as real content.
 */
object WatermarkFilter {

    /** 2: keep short meaningful lines instead of dropping <4 visible chars. */
    const val FILTER_VERSION = 2

    private val DATE_TIME_PATTERNS = listOf(
        // 2022/10/01, 2022-10-01, 2022.10.01 (with optional time part)
        Regex("""\d{4}[-/.年]\s?\d{1,2}[-/.月]\s?\d{1,2}"""),
        // 12:00 / 12:00:35
        Regex("""\d{1,2}:\d{2}(:\d{2})?"""),
        // 2022年10月1日 or 2022.10.1 followed by weekday tokens
        Regex("""\d{4}\s?年\s?\d{1,2}\s?月\s?\d{1,2}\s?日?"""),
    )

    fun isDateTimeLine(text: String): Boolean =
        DATE_TIME_PATTERNS.any { it.containsMatchIn(text) }

    private const val LOW_CONFIDENCE = 0.5f
    private const val CORNER_MIN_SURVIVORS = 4

    /**
     * Corner bands: fraction of each dimension counted as "corner" — a line
     * whose box center falls inside one of the four corner rectangles.
     */
    private const val CORNER_X_FRAC = 0.4f
    private const val CORNER_Y_FRAC = 0.25f

    fun keep(
        lines: List<OcrLineResult>,
        imageWidth: Int,
        imageHeight: Int,
    ): List<OcrLineResult> {
        val meaningful = lines.filter { line ->
            val text = line.text.trim()
            text.isNotEmpty() &&
                !isDateTimeLine(text) &&
                hasTextContent(text) &&
                (line.confidence == null || line.confidence >= LOW_CONFIDENCE)
        }
        if (meaningful.isEmpty() || imageWidth <= 0 || imageHeight <= 0) return emptyList()

        val nonCorner = meaningful.filterNot { inCornerBand(it, imageWidth, imageHeight) }
        return if (nonCorner.size >= CORNER_MIN_SURVIVORS) {
            meaningful
        } else {
            nonCorner
        }
    }

    private fun inCornerBand(line: OcrLineResult, width: Int, height: Int): Boolean {
        val cx = (line.box.left + line.box.right) / 2f
        val cy = (line.box.top + line.box.bottom) / 2f
        val nx = cx / width
        val ny = cy / height
        val inLeftX = nx <= CORNER_X_FRAC
        val inRightX = nx >= 1f - CORNER_X_FRAC
        val inTopY = ny <= CORNER_Y_FRAC
        val inBottomY = ny >= 1f - CORNER_Y_FRAC
        return (inLeftX || inRightX) && (inTopY || inBottomY)
    }

    /**
     * Letters, digits and CJK ideographs make a fragment real text; lines made
     * only of punctuation/symbols (e.g. "。", "...") carry no OCR content.
     */
    private fun hasTextContent(text: String): Boolean =
        text.any { it.isLetterOrDigit() }
}
