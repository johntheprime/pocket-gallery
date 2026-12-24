package com.pocketgallery.data.detection

/** One detected object with a normalized (0..1) box in original image coordinates. */
data class DetectedObject(
    val label: String,
    val confidence: Float,
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
)
