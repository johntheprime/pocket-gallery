package com.pocketgallery

import com.pocketgallery.data.db.entity.OcrLineEntity
import com.pocketgallery.ui.detail.OcrPos
import com.pocketgallery.ui.detail.OcrSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
        val across = OcrSelection.dragSpan(boxes, word, OcrPos(21, 1))
        assertEquals("hello world\nse", OcrSelection.text(boxes, across))
    }

    @Test
    fun `selected text spans partial first and last lines`() {
        val boxes = OcrSelection.boxes(ltrLines, 100, 100)
        val word = OcrSelection.wordAt(boxes, OcrPos(20, 0))!!
        val span = OcrSelection.dragSpan(boxes, word, OcrPos(21, 2))
        assertEquals("hello world\nsec", OcrSelection.text(boxes, span))

        val toThird = OcrSelection.dragSpan(boxes, word, OcrPos(22, 0))
        assertEquals("hello world\nsecond line\nt", OcrSelection.text(boxes, toThird))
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
}
