package com.pocketgallery.data.ocr

/**
 * One raw OCR fragment returned by the MIUI Paddle recognizer. The native model
 * splits a visual row into separate labels for distant word/column groups and
 * reports a four-point quad; [box] is the axis-aligned envelope in the
 * displayed image's pixel space.
 */
data class MiuiOcrItem(
    val text: String,
    val confidence: Float,
    val box: OcrBox,
)

/**
 * Converts MIUI Paddle fragments into line rows: fragments on the same
 * vertical band are read left-to-right and joined when the horizontal gap is
 * small enough (Termux/table columns), while far-apart UI blocks stay as
 * separate lines. Pure Kotlin so the grouping is unit-tested without root.
 */
object MiuiLineBuilder {
    /** Gap (in row heights) still treated as the same visual line. */
    private const val MAX_GAP_HEIGHT_FACTOR = 2.6f
    /** Vertical overlap/band tolerance for fragments on one row. */
    private const val SAME_ROW_HEIGHT_FACTOR = 0.55f

    fun build(items: List<MiuiOcrItem>): List<OcrLineResult> {
        val clean = items
            .mapNotNull { item ->
                val text = item.text.trim()
                if (text.isEmpty()) return@mapNotNull null
                val box = item.box
                if (box.right <= box.left || box.bottom <= box.top) return@mapNotNull null
                item.copy(text = text, box = box)
            }
            .sortedWith(compareBy({ it.box.top }, { it.box.left }))
        if (clean.isEmpty()) return emptyList()

        val rows = ArrayList<MutableList<MiuiOcrItem>>()
        val rowCenterY = ArrayList<Float>()
        val rowHeight = ArrayList<Float>()
        for (item in clean) {
            val itemHeight = (item.box.bottom - item.box.top).toFloat()
            val centerY = (item.box.top + item.box.bottom) / 2f
            var bestRow = -1
            var bestDistance = Float.MAX_VALUE
            for (i in rows.indices) {
                val tolerance = SAME_ROW_HEIGHT_FACTOR * minOf(itemHeight, rowHeight[i])
                val distance = kotlin.math.abs(centerY - rowCenterY[i])
                if (distance <= tolerance && distance < bestDistance) {
                    bestDistance = distance
                    bestRow = i
                }
            }
            if (bestRow < 0) {
                rows.add(mutableListOf(item))
                rowCenterY.add(centerY)
                rowHeight.add(itemHeight)
            } else {
                val row = rows[bestRow]
                row.add(item)
                val n = row.size.toFloat()
                rowCenterY[bestRow] = rowCenterY[bestRow] + (centerY - rowCenterY[bestRow]) / n
                rowHeight[bestRow] = rowHeight[bestRow] + (itemHeight - rowHeight[bestRow]) / n
            }
        }

        val lines = ArrayList<OcrLineResult>()
        for (row in rows) {
            val sorted = row.sortedWith(compareBy({ it.box.left }, { it.box.top }))
            val avgHeight = sorted.map { it.box.bottom - it.box.top }.average().toFloat()
            val maxGap = maxOf(1f, MAX_GAP_HEIGHT_FACTOR * avgHeight)
            var current = sorted.first()
            val currentItems = arrayListOf(current)
            fun flush() {
                lines.add(toLine(currentItems))
            }
            for (i in 1 until sorted.size) {
                val next = sorted[i]
                val gap = next.box.left - current.box.right
                if (gap <= maxGap) {
                    currentItems.add(next)
                    current = MiuiOcrItem(
                        text = current.text,
                        confidence = current.confidence,
                        box = union(current.box, next.box),
                    )
                } else {
                    flush()
                    currentItems.clear()
                    currentItems.add(next)
                    current = next
                }
            }
            flush()
        }

        return lines
            .sortedWith(compareBy({ it.box.top }, { it.box.left }))
            .mapIndexed { index, line -> line.copy(lineIndex = index) }
    }

    private fun toLine(items: List<MiuiOcrItem>): OcrLineResult {
        val text = buildString {
            var previous: String? = null
            for (item in items) {
                if (previous != null && needsSpace(previous.last(), item.text.first())) {
                    append(' ')
                }
                append(item.text)
                previous = item.text
            }
        }
        val box = items.map { it.box }.reduce { a, b -> union(a, b) }
        val confidence = items.map { it.confidence }.average().toFloat()
        return OcrLineResult(
            text = text,
            language = null,
            confidence = confidence,
            box = box,
            lineIndex = 0,
        )
    }

    private fun union(a: OcrBox, b: OcrBox): OcrBox = OcrBox(
        left = minOf(a.left, b.left),
        top = minOf(a.top, b.top),
        right = maxOf(a.right, b.right),
        bottom = maxOf(a.bottom, b.bottom),
    )

    /**
     * Latin fragments need a word space; CJK fragments are joined tightly so
     * Chinese words remain searchable as the same substring.
     */
    private fun needsSpace(left: Char, right: Char): Boolean =
        !isCjk(left) && !isCjk(right) &&
            !left.isWhitespace() && !right.isWhitespace()

    private fun isCjk(c: Char): Boolean {
        val code = c.code
        return code in 0x3040..0x30FF ||
            code in 0x3400..0x9FFF ||
            code in 0xF900..0xFAFF ||
            code in 0x3000..0x303F ||
            code in 0xFF00..0xFFEF
    }
}
