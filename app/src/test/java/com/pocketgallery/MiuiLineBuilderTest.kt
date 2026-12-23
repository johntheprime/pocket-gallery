package com.pocketgallery

import com.pocketgallery.data.ocr.MiuiLineBuilder
import com.pocketgallery.data.ocr.MiuiOcrItem
import com.pocketgallery.data.ocr.OcrBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MiuiLineBuilderTest {

    @Test
    fun mergesTermuxColumnsOnSameRow() {
        val items = listOf(
            MiuiOcrItem("drwxr-xr-x.", 0.96f, OcrBox(91, 560, 324, 594)),
            MiuiOcrItem("24 root root", 0.99f, OcrBox(314, 560, 553, 594)),
            MiuiOcrItem("3452 Nov 15 16:54", 0.97f, OcrBox(622, 556, 973, 590)),
            MiuiOcrItem("total 3460", 0.99f, OcrBox(93, 519, 288, 556)),
        )
        val lines = MiuiLineBuilder.build(items)
        assertEquals(2, lines.size)
        assertEquals("total 3460", lines[0].text)
        assertEquals("drwxr-xr-x. 24 root root 3452 Nov 15 16:54", lines[1].text)
        assertEquals(0, lines[0].lineIndex)
        assertEquals(1, lines[1].lineIndex)
        assertEquals(91, lines[1].box.left)
        assertEquals(973, lines[1].box.right)
    }

    @Test
    fun joinsCjkFragmentsWithoutSpacesAndKeepsLatinSpacing() {
        val items = listOf(
            MiuiOcrItem("蜂王", 0.98f, OcrBox(100, 100, 200, 140)),
            MiuiOcrItem("电竞", 0.97f, OcrBox(210, 100, 320, 140)),
            MiuiOcrItem("4K", 0.99f, OcrBox(340, 100, 410, 140)),
            MiuiOcrItem("超清", 0.99f, OcrBox(420, 100, 540, 140)),
        )
        val lines = MiuiLineBuilder.build(items)
        assertEquals(1, lines.size)
        assertEquals("蜂王电竞4K超清", lines[0].text)
        val confidence = lines[0].confidence ?: 0f
        assertTrue(confidence in 0.97f..0.99f)
    }

    @Test
    fun splitsFarApartBlocksOnSameRow() {
        val items = listOf(
            MiuiOcrItem("Delete all", 0.99f, OcrBox(50, 100, 200, 140)),
            MiuiOcrItem("Settings", 0.99f, OcrBox(850, 102, 1030, 142)),
        )
        val lines = MiuiLineBuilder.build(items)
        assertEquals(2, lines.size)
        assertEquals("Delete all", lines[0].text)
        assertEquals("Settings", lines[1].text)
    }

    @Test
    fun sortsRowsTopToBottomAndIgnoresEmptyOrDegenerateItems() {
        val items = listOf(
            MiuiOcrItem("second line", 0.9f, OcrBox(50, 300, 400, 340)),
            MiuiOcrItem("first line", 0.9f, OcrBox(50, 100, 400, 140)),
            MiuiOcrItem("  ", 0.9f, OcrBox(50, 50, 400, 90)),
            MiuiOcrItem("bad box", 0.9f, OcrBox(100, 200, 100, 240)),
        )
        val lines = MiuiLineBuilder.build(items)
        assertEquals(2, lines.size)
        assertEquals("first line", lines[0].text)
        assertEquals("second line", lines[1].text)
    }
}
