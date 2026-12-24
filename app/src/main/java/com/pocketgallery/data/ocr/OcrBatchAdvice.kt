package com.pocketgallery.data.ocr

/**
 * Pure policy for the high-volume automatic OCR reminder: above 5000 photos,
 * ask the user to choose an engine (fast default vs. more accurate PaddleOCR)
 * and recommend running on >80% battery.
 */
object OcrBatchAdvice {
    const val PHOTO_THRESHOLD = 5000
    const val RECOMMENDED_BATTERY_PERCENT = 80

    fun shouldWarn(photoCount: Int): Boolean = photoCount > PHOTO_THRESHOLD

    fun isBatterySufficient(batteryPercent: Int): Boolean =
        batteryPercent >= RECOMMENDED_BATTERY_PERCENT
}
