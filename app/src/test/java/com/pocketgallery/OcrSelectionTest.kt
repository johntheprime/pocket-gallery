package com.pocketgallery

import com.pocketgallery.data.db.entity.OcrLineEntity
import com.pocketgallery.ui.detail.OcrPos
import com.pocketgallery.ui.detail.OcrSelection
import com.pocketgallery.ui.detail.OcrTextSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrSelectionTest {

    private fun line(
        id: Long,
        index: Int,
        text: String,
        top: Int,
        bottom: Int,
        left: Int = 1000,
        right: Int = 9000,
    ) = OcrLineEntity(
        id = id,
        photoId = 1,
        lineIndex = index,
        text = text,
        language = "zh",
        confidence = 0.9f,
        boxLeft = left,
        boxTop = top,
        boxRight = right,
        boxBottom = bottom,
        displayRotation = 0,
        engineVersion = "test",
    )

    private val zhLines = listOf(
        line(10, 0, "第一行", top = 1000, bottom = 2000),
        line(11, 1, "第二行", top = 3000, bottom = 4000),
        line(12, 2, "第三行", top = 5000, bottom = 6000),
    )

    private val ltrLines = listOf(
        line(20, 0, "hello world", top = 1000, bottom = 2000, left = 0, right = 10000),
        line(21, 1, "second line", top = 3000, bottom = 4000, left = 0, right = 10000),
        line(22, 2, "third", top = 5000, bottom = 6000, left = 0, right = 10000),
    )

    @Test
    fun `boxes are normalized to displayed image space`() {
        val boxes = OcrSelection.boxes(zhLines, 100, 100)
        assertEquals(3, boxes.size)
        assertEquals(0.1f, boxes[0].left, 0.0001f)
        assertEquals(0.9f, boxes[0].right, 0.0001f)
        assertEquals(0.1f, boxes[0].top, 0.0001f)
        assertEquals(0.2f, boxes[0].bottom, 0.0001f)
    }

    @Test
    fun `fit centers the image inside the page`() {
        val fit = OcrSelection.fit(1000f, 800f, 100, 100)!!
        assertEquals(100f, fit.left, 0.01f)
        assertEquals(0f, fit.top, 0.01f)
        assertEquals(800f, fit.width, 0.01f)
        assertEquals(800f, fit.height, 0.01f)
        assertNull(OcrSelection.fit(0f, 800f, 100, 100))
    }

    @Test
    fun `locate hits the exact character under the finger`() {
        val boxes = OcrSelection.boxes(zhLines, 100, 100)
        // "第一行" is three equal CJK glyphs across 0.1..0.9.
        assertEquals(OcrPos(10, 0), OcrSelection.locate(boxes, 0.2f, 0.14f))
        assertEquals(OcrPos(10, 1), OcrSelection.locate(boxes, 0.5f, 0.14f))
        assertEquals(OcrPos(10, 2), OcrSelection.locate(boxes, 0.8f, 0.15f))
        assertEquals(OcrPos(11, 1), OcrSelection.locate(boxes, 0.5f, 0.36f))
        // Near the bottom edge of line 0 stays on line 0, not the line below.
        assertEquals(OcrPos(10, 0), OcrSelection.locate(boxes, 0.2f, 0.205f))
        // Far in the blank area between lines and outside the image.
        assertNull(OcrSelection.locate(boxes, 0.5f, 0.25f))
        assertNull(OcrSelection.locate(boxes, 1.2f, 0.5f))
    }

    @Test
    fun `char positions follow weighted latin glyph widths`() {
        val boxes = OcrSelection.boxes(ltrLines, 100, 100)
        val box = boxes[0] // "hello world" 11 chars across 0..1
        val h = OcrSelection.charAt(box, 0.05f)
        assertEquals(0, h)
        // Center of 'o' (index 4) and center of 'o' (index 7).
        val x4 = (OcrSelection.charX(box, 4) + OcrSelection.charX(box, 5)) / 2f
        assertEquals(4, OcrSelection.charAt(box, x4))
        val x7 = (OcrSelection.charX(box, 7) + OcrSelection.charX(box, 8)) / 2f
        assertEquals(7, OcrSelection.charAt(box, x7))
        assertEquals(box.left, OcrSelection.charX(box, 0), 0.0001f)
        assertEquals(box.right, OcrSelection.charX(box, 11), 0.0001f)
    }

    @Test
    fun `wordAt grabs the word under the touch or the single punctuation char`() {
        val boxes = OcrSelection.boxes(ltrLines, 100, 100)
        val hello = OcrSelection.wordAt(boxes, OcrPos(20, 1))!!
        assertEquals(OcrPos(20, 0), hello.start)
        assertEquals(OcrPos(20, 5), hello.end)
        val world = OcrSelection.wordAt(boxes, OcrPos(20, 8))!!
        assertEquals(OcrPos(20, 6), world.start)
        assertEquals(OcrPos(20, 11), world.end)
        val space = OcrSelection.wordAt(boxes, OcrPos(20, 5))!!
        assertEquals(OcrPos(20, 5), space.start)
        assertEquals(OcrPos(20, 6), space.end)
    }

    @Test
    fun `drag grows forward from the word start and backward keeping the word`() {
        val boxes = OcrSelection.boxes(ltrLines, 100, 100)
        val word = OcrSelection.wordAt(boxes, OcrPos(20, 1))!! // hello

        // Dragging inside the word keeps it intact.
        val inside = OcrSelection.dragSpan(boxes, word, OcrPos(20, 2))
        assertEquals("hello", OcrSelection.text(boxes, inside))

        // Dragging right expands character by character.
        val right = OcrSelection.dragSpan(boxes, word, OcrPos(20, 8))
        assertEquals("hello wor", OcrSelection.text(boxes, right))

        // Dragging left of the word keeps the word and grows leftwards.
        val world = OcrSelection.wordAt(boxes, OcrPos(20, 8))!!
        val left = OcrSelection.dragSpan(boxes, world, OcrPos(20, 1))
        assertEquals("ello world", OcrSelection.text(boxes, left))

        // Dragging onto a following line selects whole lines in between.
        // Equal-length lines are joined as a continuation.
        val across = OcrSelection.dragSpan(boxes, word, OcrPos(21, 1))
        assertEquals("hello world se", OcrSelection.text(boxes, across))
    }

    @Test
    fun `selected text spans partial first and last lines`() {
        val boxes = OcrSelection.boxes(ltrLines, 100, 100)
        val word = OcrSelection.wordAt(boxes, OcrPos(20, 0))!!
        val span = OcrSelection.dragSpan(boxes, word, OcrPos(21, 2))
        assertEquals("hello world sec", OcrSelection.text(boxes, span))

        val toThird = OcrSelection.dragSpan(boxes, word, OcrPos(22, 0))
        assertEquals("hello world second line\nt", OcrSelection.text(boxes, toThird))
    }

    @Test
    fun `rects cover only the selected characters`() {
        val boxes = OcrSelection.boxes(ltrLines, 100, 100)
        val word = OcrSelection.wordAt(boxes, OcrPos(20, 1))!!
        val span = OcrSelection.dragSpan(boxes, word, OcrPos(21, 1))
        val rects = OcrSelection.rects(boxes, span)
        assertEquals(2, rects.size)
        assertEquals(0f, rects[0].left, 0.0001f)
        assertEquals(1f, rects[0].right, 0.0001f)
        assertEquals(0.1f, rects[0].top, 0.0001f)
        assertEquals(0.2f, rects[0].bottom, 0.0001f)
        assertEquals(21L, rects[1].lineId)
        assertEquals(0f, rects[1].left, 0.0001f)
        assertEquals(OcrSelection.charX(boxes[1], 2), rects[1].right, 0.0001f)
        assertNotNull(OcrSelection.text(boxes, span))
    }

    @Test
    fun `empty boxes and missing ids are harmless`() {
        assertEquals(emptyList<Any>(), OcrSelection.boxes(emptyList(), 100, 100))
        assertNull(OcrSelection.locate(emptyList(), 0.5f, 0.5f))
        assertNull(OcrSelection.wordAt(emptyList(), OcrPos(1, 0)))
        val boxes = OcrSelection.boxes(zhLines, 100, 100)
        assertEquals("", OcrSelection.text(boxes, com.pocketgallery.ui.detail.OcrTextSpan(OcrPos(999, 0), OcrPos(999, 1))))
        assertEquals(emptyList<Any>(), OcrSelection.rects(boxes, com.pocketgallery.ui.detail.OcrTextSpan(OcrPos(999, 0), OcrPos(999, 1))))
    }

    @Test
    fun `soft-wrapped latin lines join with a space and keep real breaks`() {
        val lines = listOf(
            line(30, 0, "The quick brown", top = 1000, bottom = 2000, left = 1000, right = 9000),
            line(31, 1, "fox jumps over", top = 2250, bottom = 3250, left = 1000, right = 9000),
            line(32, 2, "the lazy dog", top = 3500, bottom = 4500, left = 1000, right = 9000),
            line(33, 3, "Second paragraph", top = 6400, bottom = 7400, left = 1000, right = 9000),
        )
        val boxes = OcrSelection.boxes(lines, 100, 100)
        assertEquals(
            "The quick brown fox jumps over the lazy dog\nSecond paragraph",
            OcrSelection.allText(boxes),
        )
    }

    @Test
    fun `soft-wrapped cjk lines join without spaces`() {
        val lines = listOf(
            line(40, 0, "第一行的内容", top = 1000, bottom = 2000, left = 1000, right = 9000),
            line(41, 1, "继续写在下一行", top = 2200, bottom = 3200, left = 1000, right = 9000),
            line(42, 2, "新的一段", top = 4300, bottom = 5300, left = 1000, right = 9000),
        )
        val boxes = OcrSelection.boxes(lines, 100, 100)
        assertEquals("第一行的内容继续写在下一行\n新的一段", OcrSelection.allText(boxes))
    }

    @Test
    fun `changed left offset and side-by-side columns are hard breaks`() {
        val lines = listOf(
            line(50, 0, "Indented first", top = 1000, bottom = 2000, left = 1000, right = 8000),
            line(51, 1, "new left", top = 2200, bottom = 3200, left = 3000, right = 8000),
            line(52, 2, "Amount", top = 2260, bottom = 3160, left = 8200, right = 9800),
        )
        val boxes = OcrSelection.boxes(lines, 100, 100)
        assertEquals("Indented first\nnew left\nAmount", OcrSelection.allText(boxes))
    }

    @Test
    fun `soft wraps join across a selection and hyphenated words stay intact`() {
        val lines = listOf(
            line(60, 0, "photo-", top = 1000, bottom = 2000, left = 1000, right = 3000),
            line(61, 1, "graph album", top = 2200, bottom = 3200, left = 1000, right = 9000),
            line(62, 2, "next move", top = 3400, bottom = 4400, left = 1000, right = 9000),
        )
        val boxes = OcrSelection.boxes(lines, 100, 100)
        assertEquals("photo-graph album next move", OcrSelection.allText(boxes))
        assertEquals(
            "album next",
            OcrSelection.text(boxes, OcrTextSpan(OcrPos(61, 6), OcrPos(62, 4))),
        )
    }

    @Test
    fun `space rules cover punctuation and cjk boundaries`() {
        assertTrue(OcrSelection.needsSpaceBetween('d', 'w'))
        assertTrue(OcrSelection.needsSpaceBetween(',', 'n'))
        assertTrue(OcrSelection.needsSpaceBetween('.', '('))
        assertFalse(OcrSelection.needsSpaceBetween('-', 'g'))
        assertFalse(OcrSelection.needsSpaceBetween('你', '好'))
        assertFalse(OcrSelection.needsSpaceBetween('好', 'w'))
        assertFalse(OcrSelection.needsSpaceBetween('a', ' '))
        assertFalse(OcrSelection.needsSpaceBetween(' ', 'a'))
    }

    @Test
    fun `same-length lines join even across a geometric break but lists stay split`() {
        val lines = listOf(
            line(70, 0, "The paragraph starts here", top = 1000, bottom = 2000, left = 1000, right = 9000),
            line(71, 1, "and continues on this row", top = 3000, bottom = 4000, left = 3000, right = 9000),
            line(72, 2, "1. First numbered item", top = 5000, bottom = 6000, left = 1000, right = 9000),
            line(73, 3, "2. Second numbered item", top = 5100, bottom = 6100, left = 9300, right = 9800),
        )
        val boxes = OcrSelection.boxes(lines, 100, 100)
        // Similar length joins over the left-offset/gap geometry break; the
        // numbered item starts a new line and the side-by-side cell breaks too.
        assertEquals(
            "The paragraph starts here and continues on this row\n1. First numbered item\n2. Second numbered item",
            OcrSelection.allText(boxes),
        )
    }

    @Test
    fun `short lines and sentence endings keep their breaks`() {
        val lines = listOf(
            line(80, 0, "This is a full sentence.", top = 1000, bottom = 2000),
            line(81, 1, "Next line of body text", top = 2200, bottom = 3200),
            line(82, 2, "Tail", top = 3400, bottom = 4400),
            line(83, 3, "More body text here", top = 4600, bottom = 5600),
        )
        val boxes = OcrSelection.boxes(lines, 100, 100)
        assertEquals(
            "This is a full sentence.\nNext line of body text\nTail\nMore body text here",
            OcrSelection.allText(boxes),
        )
    }

    @Test
    fun `positioners anchor at both ends of the selected characters`() {
        val boxes = OcrSelection.boxes(ltrLines, 100, 100)
        val span = OcrTextSpan(OcrPos(20, 6), OcrPos(21, 6))
        val handles = OcrSelection.handlePositions(boxes, span)
        assertNotNull(handles)
        handles!!
        assertEquals(true, handles.startX > 0.4f && handles.startX < 0.6f)
        assertEquals(true, handles.endX > 0.4f && handles.endX < 0.6f)
        assertEquals(true, handles.startY < handles.endY)
        assertEquals("world second", OcrSelection.text(boxes, span))
    }

    @Test
    fun `dragging start and end positioners adjusts character boundaries`() {
        val boxes = OcrSelection.boxes(ltrLines, 100, 100)
        val span = OcrTextSpan(OcrPos(20, 0), OcrPos(20, 5))
        val extended = OcrSelection.withEnd(boxes, span, OcrPos(20, 11))
        assertEquals("hello world", OcrSelection.text(boxes, extended))
        val trimmed = OcrSelection.withStart(boxes, extended, OcrPos(20, 6))
        assertEquals("world", OcrSelection.text(boxes, trimmed))
        // Crossing the other end swaps the two bounds.
        val swapped = OcrSelection.withStart(boxes, trimmed, OcrPos(21, 6))
        assertEquals("second", OcrSelection.text(boxes, swapped))
    }

    @Test
    fun `boundaryAt reaches the end of a line when dragging past its right edge`() {
        val boxes = OcrSelection.boxes(ltrLines, 100, 100)
        val pos = OcrSelection.boundaryAt(boxes, 0.98f, 0.15f)
        assertEquals(OcrPos(20, 11), pos)
    }
}
