package com.pocketgallery

import com.pocketgallery.data.db.entity.OcrLineEntity
import com.pocketgallery.ui.detail.OcrSelection
import org.junit.Assert.assertEquals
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

    private val lines = listOf(
        line(10, 0, "第一行", top = 1000, bottom = 2000),
        line(11, 1, "第二行", top = 3000, bottom = 4000),
        line(12, 2, "第三行", top = 5000, bottom = 6000),
    )

    @Test
    fun `boxes are normalized to displayed image space`() {
        val boxes = OcrSelection.boxes(lines, 100, 100)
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
    fun `hit picks the touched line with a small tolerance`() {
        val boxes = OcrSelection.boxes(lines, 100, 100)
        assertEquals(10L, OcrSelection.hit(boxes, 0.5f, 0.14f))
        assertEquals(11L, OcrSelection.hit(boxes, 0.5f, 0.36f))
        // Just below line 0's box (bottom .2) is still line 0 within margin.
        assertEquals(10L, OcrSelection.hit(boxes, 0.5f, 0.21f))
        // Far in the blank area between lines.
        assertNull(OcrSelection.hit(boxes, 0.5f, 0.25f, margin = 0.02f))
        // Outside the image entirely.
        assertNull(OcrSelection.hit(boxes, 1.2f, 0.5f))
    }

    @Test
    fun `range selects contiguous reading-order lines in either drag direction`() {
        val boxes = OcrSelection.boxes(lines, 100, 100)
        assertEquals(setOf(10L, 11L, 12L), OcrSelection.rangeIds(boxes, 10L, 12L))
        assertEquals(setOf(10L, 11L, 12L), OcrSelection.rangeIds(boxes, 12L, 10L))
        assertEquals(setOf(11L), OcrSelection.rangeIds(boxes, 11L, null))
        assertEquals(setOf(11L, 12L), OcrSelection.rangeIds(boxes, 11L, 12L))
        assertTrue(OcrSelection.rangeIds(boxes, 999L, 10L).isEmpty())
    }

    @Test
    fun `selected text joins lines in reading order`() {
        val boxes = OcrSelection.boxes(lines, 100, 100)
        val selected = setOf(12L, 10L)
        assertEquals("第一行\n第三行", OcrSelection.text(boxes, selected))
        assertEquals("", OcrSelection.text(boxes, emptySet()))
        assertNotNull(OcrSelection.text(boxes, setOf(11L)))
    }
}
