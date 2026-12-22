package com.pocketgallery.ui.detail

import com.pocketgallery.data.db.entity.OcrLineEntity
import com.pocketgallery.data.ocr.BoxNormalizer
import kotlin.math.min

/** One OCR line mapped into displayed-image coordinates (0..1, top-left origin). */
data class OcrLineBox(
    val id: Long,
    val lineIndex: Int,
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

/** Rect of the fitted (ContentScale.Fit) image inside the viewer page, in pixels. */
data class OcrImageFit(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
)

/**
 * Pure OCR selection geometry: boxes in displayed-image space, touch hit
 * testing, contiguous reading-order range and selected text join. Kept free of
 * Compose so the interaction rules are unit-tested on the JVM.
 */
object OcrSelection {

    /** Touch tolerance around a line box, in normalized image units. */
    const val HIT_MARGIN = 0.02f

    fun boxes(
        lines: List<OcrLineEntity>,
        photoWidth: Int,
        photoHeight: Int,
    ): List<OcrLineBox> {
        if (lines.isEmpty() || photoWidth <= 0 || photoHeight <= 0) return emptyList()
        val rotation = lines.firstOrNull()?.displayRotation ?: 0
        val (dw, dh) = BoxNormalizer.displayedSize(photoWidth, photoHeight, rotation)
        if (dw <= 0 || dh <= 0) return emptyList()
        return lines.map { line ->
            val disp = BoxNormalizer.toDisplayedSpace(
                BoxNormalizer.NormalizedBox(
                    line.boxLeft,
                    line.boxTop,
                    line.boxRight,
                    line.boxBottom,
                ),
                line.displayRotation,
            )
            OcrLineBox(
                id = line.id,
                lineIndex = line.lineIndex,
                text = line.text,
                left = disp.left / BoxNormalizer.SCALE.toFloat(),
                top = disp.top / BoxNormalizer.SCALE.toFloat(),
                right = disp.right / BoxNormalizer.SCALE.toFloat(),
                bottom = disp.bottom / BoxNormalizer.SCALE.toFloat(),
            )
        }
    }

    /** ContentScale.Fit placement of a displayedWidth × displayedHeight image. */
    fun fit(
        canvasWidth: Float,
        canvasHeight: Float,
        displayedWidth: Int,
        displayedHeight: Int,
    ): OcrImageFit? {
        if (canvasWidth <= 0f || canvasHeight <= 0f ||
            displayedWidth <= 0 || displayedHeight <= 0
        ) return null
        val scale = min(
            canvasWidth / displayedWidth.toFloat(),
            canvasHeight / displayedHeight.toFloat(),
        )
        val w = displayedWidth * scale
        val h = displayedHeight * scale
        return OcrImageFit(
            left = (canvasWidth - w) / 2f,
            top = (canvasHeight - h) / 2f,
            width = w,
            height = h,
        )
    }

    /** Line under a normalized point (within [margin]); null outside text. */
    fun hit(
        boxes: List<OcrLineBox>,
        xNorm: Float,
        yNorm: Float,
        margin: Float = HIT_MARGIN,
    ): Long? {
        if (boxes.isEmpty()) return null
        if (xNorm < -margin || xNorm > 1f + margin || yNorm < -margin || yNorm > 1f + margin) {
            return null
        }
        val hits = boxes.filter { box ->
            xNorm >= box.left - margin && xNorm <= box.right + margin &&
                yNorm >= box.top - margin && yNorm <= box.bottom + margin
        }
        return hits.minByOrNull { box ->
            val cx = (box.left + box.right) / 2f
            val cy = (box.top + box.bottom) / 2f
            val dx = cx - xNorm
            val dy = cy - yNorm
            dx * dx + dy * dy
        }?.id
    }

    /** Contiguous reading-order line ids between anchor and focus (inclusive). */
    fun rangeIds(
        boxes: List<OcrLineBox>,
        anchorId: Long,
        focusId: Long?,
    ): Set<Long> {
        val ordered = boxes.sortedWith(compareBy({ it.lineIndex }, { it.id }))
        val anchor = ordered.indexOfFirst { it.id == anchorId }
        if (anchor < 0) return emptySet()
        val focus = if (focusId == null) anchor else ordered.indexOfFirst { it.id == focusId }
        if (focus < 0) return setOf(anchorId)
        val from = min(anchor, focus)
        val to = maxOf(anchor, focus)
        return ordered.subList(from, to + 1).map { it.id }.toSet()
    }

    /** Selected text in reading order, one line per row. */
    fun text(boxes: List<OcrLineBox>, selectedIds: Set<Long>): String =
        boxes.filter { it.id in selectedIds }
            .sortedWith(compareBy({ it.lineIndex }, { it.id }))
            .joinToString("\n") { it.text }
}
