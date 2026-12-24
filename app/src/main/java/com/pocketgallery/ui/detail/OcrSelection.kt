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

/** A character position inside one OCR line (`char` is a 0-based string index). */
data class OcrPos(val lineId: Long, val char: Int)

/** Ordered selection: [start] inclusive, [end] exclusive (char index, reading order). */
data class OcrTextSpan(val start: OcrPos, val end: OcrPos)

/** Which end of a text selection is being adjusted by a positioner handle. */
enum class OcrSelectionHandle { START, END }

/** Normalized image-space anchor points of the two selection positioners. */
data class OcrHandlePositions(
    val startX: Float,
    val startY: Float,
    val endX: Float,
    val endY: Float,
)

/** Highlight rectangle of the selected part of one line (normalized image space). */
data class OcrRect(
    val lineId: Long,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

/**
 * Pure OCR text-selection geometry. Selection is character-precise: a
 * long-press picks the word under the finger, dragging follows the touched
 * character across lines, and the highlight/copy text reflect the exact
 * characters selected instead of whole lines. Kept free of Compose so the
 * interaction rules are unit-tested on the JVM.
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

    /** Approximate advance weight: CJK/full-width glyphs take twice a Latin char. */
    fun charWeight(c: Char): Float = when {
        Character.isWhitespace(c) -> 0.5f
        c.code >= 0x2E80 -> 2f
        else -> 1f
    }

    fun isWordChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_'

    private fun totalWeight(text: String): Float {
        var total = 0f
        for (c in text) total += charWeight(c)
        return total
    }

    /** Character index (0..last) under a normalized x within this line's box. */
    fun charAt(box: OcrLineBox, xNorm: Float): Int {
        val text = box.text
        if (text.isEmpty()) return 0
        val span = box.right - box.left
        val frac = if (span <= 0f) 0f else ((xNorm - box.left) / span).coerceIn(0f, 0.9999f)
        val total = totalWeight(text)
        if (total <= 0f) return (frac * text.length).toInt().coerceIn(0, text.lastIndex)
        val target = frac * total
        var acc = 0f
        for (i in text.indices) {
            acc += charWeight(text[i])
            if (target < acc) return i
        }
        return text.lastIndex
    }

    /** Normalized x of the boundary before [char] (0..length) in this line. */
    fun charX(box: OcrLineBox, char: Int): Float {
        val n = box.text.length
        if (n == 0) return box.left
        val idx = char.coerceIn(0, n)
        val total = totalWeight(box.text)
        val frac = if (total <= 0f) {
            idx.toFloat() / n
        } else {
            var acc = 0f
            for (i in 0 until idx) acc += charWeight(box.text[i])
            acc / total
        }
        return box.left + (box.right - box.left) * frac
    }

    /**
     * Exact character position under a normalized image point, or null when
     * the point is not on/within [margin] of recognized text. The touched
     * line is the one whose box is closest to the finger, so touching the
     * lower edge of a line never jumps to the next one.
     */
    fun locate(
        boxes: List<OcrLineBox>,
        xNorm: Float,
        yNorm: Float,
        margin: Float = HIT_MARGIN,
    ): OcrPos? {
        if (boxes.isEmpty()) return null
        if (xNorm < -margin || xNorm > 1f + margin || yNorm < -margin || yNorm > 1f + margin) {
            return null
        }
        val box = boxes
            .filter { b ->
                xNorm >= b.left - margin && xNorm <= b.right + margin &&
                    yNorm >= b.top - margin && yNorm <= b.bottom + margin &&
                    b.text.isNotEmpty()
            }
            .minByOrNull { b ->
                val dy = when {
                    yNorm < b.top -> b.top - yNorm
                    yNorm > b.bottom -> yNorm - b.bottom
                    else -> 0f
                }
                val dx = when {
                    xNorm < b.left -> b.left - xNorm
                    xNorm > b.right -> xNorm - b.right
                    else -> 0f
                }
                // Vertical proximity dominates so a touch near a line's lower
                // edge stays on that line instead of its neighbor.
                dy * dy * 4f + dx * dx
            } ?: return null
        return OcrPos(box.id, charAt(box, xNorm))
    }

    /** Word around [pos], or the single punctuation/space character. */
    fun wordAt(boxes: List<OcrLineBox>, pos: OcrPos): OcrTextSpan? {
        val box = boxes.firstOrNull { it.id == pos.lineId } ?: return null
        val text = box.text
        if (text.isEmpty()) return null
        val i = pos.char.coerceIn(0, text.lastIndex)
        if (!isWordChar(text[i])) {
            return OcrTextSpan(OcrPos(pos.lineId, i), OcrPos(pos.lineId, i + 1))
        }
        var start = i
        var end = i + 1
        while (start > 0 && isWordChar(text[start - 1])) start--
        while (end < text.length && isWordChar(text[end])) end++
        return OcrTextSpan(OcrPos(pos.lineId, start), OcrPos(pos.lineId, end))
    }

    private fun ordered(boxes: List<OcrLineBox>): List<OcrLineBox> =
        boxes.sortedWith(compareBy({ it.lineIndex }, { it.id }))

    private fun comparePos(ordered: List<OcrLineBox>, a: OcrPos, b: OcrPos): Int {
        val ai = ordered.indexOfFirst { it.id == a.lineId }
        val bi = ordered.indexOfFirst { it.id == b.lineId }
        if (ai != bi) return ai.compareTo(bi)
        if (ai < 0) return 0
        return a.char.compareTo(b.char)
    }

    private fun clampPos(ordered: List<OcrLineBox>, pos: OcrPos): OcrPos {
        val box = ordered.firstOrNull { it.id == pos.lineId } ?: return pos
        if (box.text.isEmpty()) return OcrPos(pos.lineId, 0)
        return OcrPos(pos.lineId, pos.char.coerceIn(0, box.text.lastIndex))
    }

    /** Position just after the character at [pos] (capped at the line end). */
    private fun afterChar(ordered: List<OcrLineBox>, pos: OcrPos): OcrPos {
        val box = ordered.firstOrNull { it.id == pos.lineId } ?: return pos
        val next = (pos.char + 1).coerceAtMost(box.text.length)
        return OcrPos(pos.lineId, next)
    }

    /**
     * Extend a word selection to the touched character: dragging forward grows
     * from the word start, dragging backward grows to the left while keeping
     * the original word selected, and staying inside keeps the word.
     */
    fun dragSpan(
        boxes: List<OcrLineBox>,
        word: OcrTextSpan,
        focus: OcrPos,
    ): OcrTextSpan {
        val ordered = ordered(boxes)
        val f = clampPos(ordered, focus)
        return when {
            comparePos(ordered, f, word.end) >= 0 ->
                OcrTextSpan(word.start, afterChar(ordered, f))
            comparePos(ordered, f, word.start) < 0 ->
                OcrTextSpan(f, word.end)
            else -> word
        }
    }

    /**
     * Selected text in reading order; partial first/last lines, full middle
     * lines. Line geometry decides whether an OCR line boundary is a real
     * line break (see [isHardBreak]); soft-wrapped continuations are joined
     * with a space between Latin words and no space between CJK characters.
     */
    fun text(boxes: List<OcrLineBox>, span: OcrTextSpan): String {
        val ordered = ordered(boxes)
        val startIdx = ordered.indexOfFirst { it.id == span.start.lineId }
        val endIdx = ordered.indexOfFirst { it.id == span.end.lineId }
        if (startIdx < 0 || endIdx < 0) return ""
        if (startIdx == endIdx) {
            val b = ordered[startIdx]
            val len = b.text.length
            val s = span.start.char.coerceIn(0, len)
            val e = span.end.char.coerceIn(s, len)
            return b.text.substring(s, e)
        }
        val out = StringBuilder()
        var prevBox: OcrLineBox? = null
        fun append(box: OcrLineBox, part: String) {
            if (part.isEmpty()) return
            val prev = prevBox
            if (out.isNotEmpty() && prev != null) {
                if (smartHardBreak(prev, box)) {
                    out.append('\n')
                } else if (needsSpaceBetween(out.last(), part.first())) {
                    out.append(' ')
                }
            }
            out.append(part)
            prevBox = box
        }
        val first = ordered[startIdx]
        append(first, first.text.substring(span.start.char.coerceIn(0, first.text.length)))
        for (i in startIdx + 1 until endIdx) append(ordered[i], ordered[i].text)
        val last = ordered[endIdx]
        val endChar = span.end.char.coerceIn(0, last.text.length)
        if (endChar > 0) append(last, last.text.substring(0, endChar))
        return out.toString()
    }

    /**
     * Every recognized line in reading order, joined the same way [text]
     * joins a selection: soft-wrapped visual lines flow together, real line
     * breaks survive as newlines.
     */
    fun allText(boxes: List<OcrLineBox>): String {
        val out = StringBuilder()
        var prevBox: OcrLineBox? = null
        for (box in ordered(boxes)) {
            if (box.text.isEmpty()) continue
            val prev = prevBox
            if (out.isNotEmpty() && prev != null) {
                if (smartHardBreak(prev, box)) {
                    out.append('\n')
                } else if (needsSpaceBetween(out.last(), box.text.first())) {
                    out.append(' ')
                }
            }
            out.append(box.text)
            prevBox = box
        }
        return out.toString()
    }

    /** Geometry break overridden/extended by the content rules in [OcrSmartJoin]. */
    private fun smartHardBreak(prev: OcrLineBox, next: OcrLineBox): Boolean =
        OcrSmartJoin.isHardBreak(
            prevText = prev.text,
            nextText = next.text,
            geometryHardBreak = isHardBreak(prev, next),
            sideBySide = isSideBySide(prev, next),
        )

    private fun lineHeight(prev: OcrLineBox, next: OcrLineBox): Float {
        val prevH = (prev.bottom - prev.top).coerceAtLeast(0f)
        val nextH = (next.bottom - next.top).coerceAtLeast(0f)
        return ((prevH + nextH) / 2f).coerceAtLeast(1e-4f)
    }

    /** Columns / table cells sit beside each other; that is never a wrap. */
    fun isSideBySide(prev: OcrLineBox, next: OcrLineBox): Boolean {
        val height = lineHeight(prev, next)
        return next.left > prev.right - 0.1f * height
    }

    /**
     * Whether [next] starts a real new line instead of continuing a visual
     * wrap of [prev].
     *
     * OCR splits every visual row. A wrapped continuation keeps the same left
     * edge and the normal line pitch, while a new content line starts at a
     * different left position, leaves a clearly larger vertical gap, or sits
     * beside the previous line (columns/cells). Thresholds are relative to the
     * line height so they hold at any image resolution.
     */
    fun isHardBreak(prev: OcrLineBox, next: OcrLineBox): Boolean {
        val height = lineHeight(prev, next)
        val leftDelta = kotlin.math.abs(next.left - prev.left)
        if (leftDelta > 0.5f * height) return true
        val step = next.top - prev.top
        if (step > 1.85f * height) return true
        if (isSideBySide(prev, next)) return true
        return false
    }

    /**
     * Whether two soft-wrapped text fragments need a space where they meet:
     * Latin words do, CJK text and hyphenated/slashed tokens do not.
     */
    fun needsSpaceBetween(last: Char, first: Char): Boolean {
        if (last.isWhitespace() || first.isWhitespace()) return false
        if (last.code >= 0x2E80 || first.code >= 0x2E80) return false
        if (last == '-' || last == '\u2013' || last == '\u2014' || last == '/') return false
        val left = last.isLetterOrDigit() || last == ',' || last == '.' || last == ';' ||
            last == ':' || last == '!' || last == '?' || last == ')' || last == ']' || last == '}'
        val right = first.isLetterOrDigit() || first == '(' || first == '[' || first == '{' ||
            first == '"' || first == '\''
        return left && right
    }

    /** Character boundary (0..length) under a normalized image point. */
    fun boundaryAt(
        boxes: List<OcrLineBox>,
        xNorm: Float,
        yNorm: Float,
    ): OcrPos? {
        val pos = locate(boxes, xNorm, yNorm, margin = HIT_MARGIN * 3f) ?: return null
        val box = boxes.firstOrNull { it.id == pos.lineId } ?: return null
        val char = if (xNorm >= box.right - HIT_MARGIN) box.text.length else pos.char
        return OcrPos(box.id, char)
    }

    private fun clampBoundary(ordered: List<OcrLineBox>, pos: OcrPos): OcrPos {
        val box = ordered.firstOrNull { it.id == pos.lineId } ?: return pos
        return OcrPos(pos.lineId, pos.char.coerceIn(0, box.text.length))
    }

    /** Move the selection start to [pos], swapping ends if dragged past the end. */
    fun withStart(boxes: List<OcrLineBox>, span: OcrTextSpan, pos: OcrPos): OcrTextSpan {
        val ordered = ordered(boxes)
        val start = clampBoundary(ordered, pos)
        val end = span.end
        return if (comparePos(ordered, start, end) > 0) {
            OcrTextSpan(end, start)
        } else {
            OcrTextSpan(start, end)
        }
    }

    /** Move the selection end to [pos], swapping ends if dragged past the start. */
    fun withEnd(boxes: List<OcrLineBox>, span: OcrTextSpan, pos: OcrPos): OcrTextSpan {
        val ordered = ordered(boxes)
        val end = clampBoundary(ordered, pos)
        val start = span.start
        return if (comparePos(ordered, end, start) < 0) {
            OcrTextSpan(end, start)
        } else {
            OcrTextSpan(start, end)
        }
    }

    /** Anchor points for the two draggable selection positioners. */
    fun handlePositions(
        boxes: List<OcrLineBox>,
        span: OcrTextSpan,
    ): OcrHandlePositions? {
        val selected = rects(boxes, span)
        val first = selected.firstOrNull() ?: return null
        val last = selected.last()
        return OcrHandlePositions(
            startX = first.left,
            startY = first.bottom,
            endX = last.right,
            endY = last.bottom,
        )
    }

    /** Highlight rectangles for the selected character ranges. */
    fun rects(boxes: List<OcrLineBox>, span: OcrTextSpan): List<OcrRect> {
        val ordered = ordered(boxes)
        val startIdx = ordered.indexOfFirst { it.id == span.start.lineId }
        val endIdx = ordered.indexOfFirst { it.id == span.end.lineId }
        if (startIdx < 0 || endIdx < 0) return emptyList()
        val out = ArrayList<OcrRect>()
        fun add(box: OcrLineBox, from: Int, to: Int) {
            val len = box.text.length
            val f = from.coerceIn(0, len)
            val t = to.coerceIn(f, len)
            if (t <= f) return
            val left = charX(box, f)
            val right = charX(box, t)
            if (right > left) {
                out.add(OcrRect(box.id, left, box.top, right, box.bottom))
            }
        }
        if (startIdx == endIdx) {
            val b = ordered[startIdx]
            add(b, span.start.char, span.end.char)
            return out
        }
        val first = ordered[startIdx]
        add(first, span.start.char, first.text.length)
        for (i in startIdx + 1 until endIdx) add(ordered[i], 0, ordered[i].text.length)
        val last = ordered[endIdx]
        add(last, 0, span.end.char)
        return out
    }
}
