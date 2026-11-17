package com.pocketgallery

import com.pocketgallery.data.ocr.OcrHighlight
import org.junit.Assert.assertEquals
import org.junit.Test

class OcrHighlightTest {

    private val lines = listOf(
        "Invoice No. 2023-001",
        "TOTAL AMOUNT: 129.00",
        "扫码支付二维码",
        "unrelated line",
    )

    @Test
    fun `ascii words match case-insensitively`() {
        assertEquals(setOf(0), OcrHighlight.matchedPositions(lines, "invoice"))
        assertEquals(setOf(1), OcrHighlight.matchedPositions(lines, "amount"))
    }

    @Test
    fun `cjk queries match their bigrams in the line`() {
        // "扫码" is contiguous in line 2 — the bigram token matches literally.
        assertEquals(setOf(2), OcrHighlight.matchedPositions(lines, "扫码"))
        // Full contiguous CJK query.
        assertEquals(setOf(2), OcrHighlight.matchedPositions(lines, "二维码"))
    }

    @Test
    fun `blank or null queries highlight nothing`() {
        assertEquals(emptySet<Int>(), OcrHighlight.matchedPositions(lines, null))
        assertEquals(emptySet<Int>(), OcrHighlight.matchedPositions(lines, ""))
        assertEquals(emptySet<Int>(), OcrHighlight.matchedPositions(lines, "   "))
    }

    @Test
    fun `no hit stays empty`() {
        assertEquals(emptySet<Int>(), OcrHighlight.matchedPositions(lines, "nomatchxyz"))
    }

    @Test
    fun `every matched line is reported`() {
        val multi = listOf("fee total", "TOTAL due", "nothing")
        assertEquals(setOf(0, 1), OcrHighlight.matchedPositions(multi, "total"))
    }
}
