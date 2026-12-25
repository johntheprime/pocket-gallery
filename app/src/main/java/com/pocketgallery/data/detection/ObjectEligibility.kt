package com.pocketgallery.data.detection

/**
 * Photo counts that decide whether automatic object detection may run:
 * - [needsOcr]: images without a finished OCR pass (NOT_RUN/RUNNING/FAILED);
 * - [eligible]: OCR-finished images with little or no text (not HEAVY_TEXT);
 * - [heavyText]: OCR-finished heavy-text images skipped by automatic scans.
 */
data class ObjectEligibilitySummary(
    val needsOcr: Int = 0,
    val eligible: Int = 0,
    val heavyText: Int = 0,
) {
    /** At least one OCR-ready low-text photo exists for automatic detection. */
    val canStartAutomatic: Boolean get() = eligible > 0

    /** The only remaining blockers are photos whose OCR has not finished. */
    val needsOcrFirst: Boolean get() = eligible == 0 && needsOcr > 0
}
