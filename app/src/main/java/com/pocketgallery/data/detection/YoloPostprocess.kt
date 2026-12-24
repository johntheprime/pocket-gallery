package com.pocketgallery.data.detection

import kotlin.math.max
import kotlin.math.min

/**
 * Pure YOLO detection decoding + non-max suppression. Supports the common
 * ONNX export layouts:
 * - YOLOv8/YOLO11: `(1, 4+classes, anchors)` — channel-major, no objectness
 * - `(1, anchors, 4+classes)` — row-per-anchor, no objectness
 * - YOLOv5-style: `(1, anchors, 5+classes)` / `(1, 5+classes, anchors)` with
 *   an objectness score multiplied into the class score.
 *
 * Coordinates are mapped back from letterboxed model space to normalized
 * original-image coordinates and clamped to 0..1.
 */
object YoloPostprocess {

    fun decode(
        output: FloatArray,
        dim1: Int,
        dim2: Int,
        labels: List<String>,
        sourceWidth: Int,
        sourceHeight: Int,
        modelWidth: Int = 640,
        modelHeight: Int = 640,
        confidenceThreshold: Float = 0.25f,
        iouThreshold: Float = 0.45f,
        maxDetections: Int = 30,
    ): List<DetectedObject> {
        val classes = labels.size
        require(dim1 > 0 && dim2 > 0 && output.size >= dim1 * dim2)
        val rowPerAnchor = dim2 == 4 + classes || dim2 == 5 + classes
        val channelMajor = dim1 == 4 + classes || dim1 == 5 + classes
        if (!rowPerAnchor && !channelMajor) return emptyList()
        val anchors = if (rowPerAnchor) dim1 else dim2
        val hasObjectness = if (rowPerAnchor) dim2 == 5 + classes else dim1 == 5 + classes
        val classOffset = if (hasObjectness) 5 else 4
        val plan = YoloPreprocess.plan(sourceWidth, sourceHeight, modelWidth, modelHeight)

        fun at(anchor: Int, channel: Int): Float =
            if (rowPerAnchor) output[anchor * dim2 + channel] else output[channel * anchors + anchor]

        val candidates = ArrayList<DetectedObject>()
        for (anchor in 0 until anchors) {
            val cx = at(anchor, 0)
            val cy = at(anchor, 1)
            val w = at(anchor, 2)
            val h = at(anchor, 3)
            if (!cx.isFinite() || !cy.isFinite() || !w.isFinite() || !h.isFinite()) continue
            if (w <= 0f || h <= 0f) continue
            val objectness = if (hasObjectness) at(anchor, 4) else 1f
            if (!objectness.isFinite() || objectness <= 0f) continue
            var bestClass = -1
            var bestScore = 0f
            for (c in 0 until classes) {
                val raw = at(anchor, classOffset + c)
                if (raw > bestScore) {
                    bestScore = raw
                    bestClass = c
                }
            }
            if (bestClass < 0) continue
            val confidence = objectness * bestScore
            if (!confidence.isFinite() || confidence < confidenceThreshold) continue

            val x1 = ((cx - w / 2f) - plan.padLeft) / plan.scale / sourceWidth
            val y1 = ((cy - h / 2f) - plan.padTop) / plan.scale / sourceHeight
            val x2 = ((cx + w / 2f) - plan.padLeft) / plan.scale / sourceWidth
            val y2 = ((cy + h / 2f) - plan.padTop) / plan.scale / sourceHeight
            val nx1 = x1.coerceIn(0f, 1f)
            val ny1 = y1.coerceIn(0f, 1f)
            val nx2 = x2.coerceIn(0f, 1f)
            val ny2 = y2.coerceIn(0f, 1f)
            if (nx2 - nx1 <= 0f || ny2 - ny1 <= 0f) continue
            candidates.add(
                DetectedObject(
                    label = labels[bestClass],
                    confidence = confidence.coerceIn(0f, 1f),
                    x1 = nx1,
                    y1 = ny1,
                    x2 = nx2,
                    y2 = ny2,
                ),
            )
        }
        return nms(candidates, iouThreshold, maxDetections)
    }

    private fun nms(
        candidates: List<DetectedObject>,
        iouThreshold: Float,
        maxDetections: Int,
    ): List<DetectedObject> {
        val sorted = candidates.sortedWith(
            compareByDescending<DetectedObject> { it.confidence }.thenBy { it.label },
        )
        val kept = ArrayList<DetectedObject>(min(maxDetections, sorted.size))
        for (candidate in sorted) {
            if (kept.size >= maxDetections) break
            val suppressed = kept.any { existing ->
                existing.label == candidate.label && iou(existing, candidate) > iouThreshold
            }
            if (!suppressed) kept.add(candidate)
        }
        return kept
    }

    internal fun iou(a: DetectedObject, b: DetectedObject): Float {
        val ix1 = max(a.x1, b.x1)
        val iy1 = max(a.y1, b.y1)
        val ix2 = min(a.x2, b.x2)
        val iy2 = min(a.y2, b.y2)
        val iw = ix2 - ix1
        val ih = iy2 - iy1
        if (iw <= 0f || ih <= 0f) return 0f
        val intersection = iw * ih
        val areaA = (a.x2 - a.x1) * (a.y2 - a.y1)
        val areaB = (b.x2 - b.x1) * (b.y2 - b.y1)
        val union = areaA + areaB - intersection
        return if (union <= 0f) 0f else intersection / union
    }
}
