package com.pocketgallery

import com.pocketgallery.data.ocr.OcrAttributionSummary
import com.pocketgallery.data.ocr.OcrComparison
import com.pocketgallery.data.ocr.OcrEngineAttributionParser
import com.pocketgallery.data.ocr.OcrEngineChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrComparisonTest {

    @Test
    fun `engine version tokens parse into choice and model detail`() {
        val paddle = OcrEngineAttributionParser.fromVersion("paddleocr-v5-mobile/filter-1")
        assertEquals(OcrEngineChoice.PADDLE, paddle.choice)
        assertEquals("PP-OCRv5 mobile", paddle.modelDetail)
        assertFalse(paddle.customModel)

        val paddleV6 = OcrEngineAttributionParser.fromVersion("paddleocr-v6-tiny/filter-1")
        assertEquals(OcrEngineChoice.PADDLE, paddleV6.choice)
        assertEquals("PP-OCRv6 tiny", paddleV6.modelDetail)
        assertFalse(paddleV6.customModel)

        val custom = OcrEngineAttributionParser.fromVersion("paddleocr-custom-1a2b/filter-1")
        assertEquals(OcrEngineChoice.PADDLE, custom.choice)
        assertTrue(custom.customModel)
        assertEquals("custom-1a2b", custom.modelDetail)

        val mlkit = OcrEngineAttributionParser.fromVersion("mlkit-zh-16.0.1/filter-1")
        assertEquals(OcrEngineChoice.MLKIT, mlkit.choice)
        assertEquals("16.0.1", mlkit.modelDetail)

        val miui = OcrEngineAttributionParser.fromVersion("miui-paddle-1/filter-1")
        assertEquals(OcrEngineChoice.MIUI, miui.choice)

        val legacy = OcrEngineAttributionParser.fromVersion("tesseract-4")
        assertNull(legacy.choice)
        assertEquals("tesseract-4", legacy.rawToken)
    }

    @Test
    fun `summarize merges same engine rows and flags mixed engines`() {
        assertEquals(
            OcrAttributionSummary.None,
            OcrEngineAttributionParser.summarize(emptyList()),
        )
        val single = OcrEngineAttributionParser.summarize(
            listOf("mlkit-zh-16.0.1/filter-1", "mlkit-zh-16.0.1/filter-1"),
        )
        assertTrue(single is OcrAttributionSummary.Single)
        val mixed = OcrEngineAttributionParser.summarize(
            listOf("mlkit-zh-16.0.1/filter-1", "paddleocr-v5-mobile/filter-1"),
        )
        assertTrue(mixed is OcrAttributionSummary.Mixed)
        assertEquals(2, (mixed as OcrAttributionSummary.Mixed).engines.size)
    }

    @Test
    fun `identical line lists have full similarity and no differences`() {
        val lines = listOf("Hello world", "第二行文字")
        val result = OcrComparison.compare(lines, lines)
        assertEquals(100, result.similarityPercent)
        assertEquals(List(2) { OcrComparison.LineStatus.UNCHANGED }, result.statuses)
        assertFalse(result.hasDifferences)
        assertTrue(result.missingLines.isEmpty())
    }

    @Test
    fun `an edited line is marked modified while surrounding lines stay unchanged`() {
        val baseline = listOf("第一章 总则", "第一条 为了规范行为", "第二条 适用范围")
        val candidate = listOf("第一章 总则", "第一条 为了规范秩序", "第二条 适用范围")
        val result = OcrComparison.compare(baseline, candidate)
        assertEquals(
            listOf(
                OcrComparison.LineStatus.UNCHANGED,
                OcrComparison.LineStatus.MODIFIED,
                OcrComparison.LineStatus.UNCHANGED,
            ),
            result.statuses,
        )
        assertEquals(1, result.modifiedCount)
        assertEquals(0, result.addedCount)
        assertTrue(result.missingLines.isEmpty())
        assertTrue(result.hasDifferences)
        assertTrue(result.similarityPercent in 50 until 100)
    }

    @Test
    fun `added candidate lines and baseline-only lines are separated`() {
        val baseline = listOf("Alpha", "Only in baseline", "Beta")
        val candidate = listOf("Alpha", "Beta", "Extra line")
        val result = OcrComparison.compare(baseline, candidate)
        // Exact anchors Alpha/Beta bracket the gaps so removed baseline line
        // is reported missing and the trailing extra line is reported added.
        assertEquals(
            listOf(
                OcrComparison.LineStatus.UNCHANGED,
                OcrComparison.LineStatus.UNCHANGED,
                OcrComparison.LineStatus.ADDED,
            ),
            result.statuses,
        )
        assertEquals(1, result.addedCount)
        assertEquals(listOf("Only in baseline"), result.missingLines)
        assertTrue(result.hasDifferences)
    }

    @Test
    fun `removed baseline-only line appears in missingLines`() {
        val baseline = listOf("Alpha", "Removed line", "Beta")
        val candidate = listOf("Alpha", "Beta")
        val result = OcrComparison.compare(baseline, candidate)
        assertEquals(listOf("Removed line"), result.missingLines)
        assertEquals(listOf(OcrComparison.LineStatus.UNCHANGED, OcrComparison.LineStatus.UNCHANGED), result.statuses)
        assertTrue(result.hasDifferences)
    }

    @Test
    fun `empty results compare cleanly`() {
        val bothEmpty = OcrComparison.compare(emptyList(), emptyList())
        assertEquals(100, bothEmpty.similarityPercent)
        assertFalse(bothEmpty.hasDifferences)

        val newText = OcrComparison.compare(emptyList(), listOf("New text"))
        assertEquals(0, newText.similarityPercent)
        assertEquals(listOf(OcrComparison.LineStatus.ADDED), newText.statuses)
    }
}
