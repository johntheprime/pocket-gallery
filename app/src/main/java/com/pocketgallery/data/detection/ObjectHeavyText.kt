package com.pocketgallery.data.detection

/**
 * User-configurable OCR line count that marks a photo as heavy-text for
 * automatic object detection. The count is based on kept OCR lines (the same
 * data used for search), so changing the threshold reclassifies existing
 * photos immediately without re-running OCR.
 *
 * A threshold of [MIN_LINES] (0) disables heavy-text skipping: automatic
 * detection may scan any OCR-complete photo.
 */
object ObjectHeavyText {
    const val DEFAULT_LINES = 3
    const val MIN_LINES = 0
    const val MAX_LINES = 10

    fun sanitize(lines: Int): Int = lines.coerceIn(MIN_LINES, MAX_LINES)

    fun isHeavy(lineCount: Int, thresholdLines: Int): Boolean {
        val threshold = sanitize(thresholdLines)
        return threshold > 0 && lineCount >= threshold
    }

    fun isEligibleForAutomatic(lineCount: Int, thresholdLines: Int): Boolean =
        !isHeavy(lineCount, thresholdLines)
}
