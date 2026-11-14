package com.pocketgallery

import com.pocketgallery.data.ocr.OcrBox
import com.pocketgallery.data.ocr.OcrLineResult
import com.pocketgallery.data.ocr.WatermarkFilter
import androidx.exifinterface.media.ExifInterface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatermarkFilterTest {

    private fun line(
        text: String,
        box: OcrBox = OcrBox(400, 400, 900, 430),
        confidence: Float? = null,
        index: Int = 0,
    ) = OcrLineResult(text, null, confidence, box, index)

    private val W = 1000
    private val H = 1000

    @Test
    fun `date and time watermarks are dropped`() {
        assertFalse(WatermarkFilter.keep(listOf(line("2022/10/01 12:00")), W, H).isNotEmpty())
        assertFalse(WatermarkFilter.keep(listOf(line("2022年10月1日 周六")), W, H).isNotEmpty())
        assertFalse(WatermarkFilter.keep(listOf(line("拍摄于 12:34")), W, H).isNotEmpty())
    }

    @Test
    fun `short lines are dropped`() {
        assertFalse(WatermarkFilter.keep(listOf(line("ab")), W, H).isNotEmpty())
        // CJK counts double: two chars = 4 units → kept.
        assertTrue(WatermarkFilter.keep(listOf(line("水印")), W, H).isNotEmpty())
    }

    @Test
    fun `low confidence lines are dropped when confidence exists`() {
        assertFalse(WatermarkFilter.keep(listOf(line("技术分享文章", confidence = 0.3f)), W, H).isNotEmpty())
        assertTrue(WatermarkFilter.keep(listOf(line("技术分享文章", confidence = 0.8f)), W, H).isNotEmpty())
        // Unknown confidence → kept (ML Kit provides none at line level).
        assertTrue(WatermarkFilter.keep(listOf(line("技术分享文章", confidence = null)), W, H).isNotEmpty())
    }

    @Test
    fun `corner text is dropped when few other lines survive`() {
        // Everything sits in corners → filtered.
        val corner = line("Logo text", box = OcrBox(0, 0, 200, 60))
        val result = WatermarkFilter.keep(listOf(corner, line("2022/10/01 12:00")), W, H)
        assertEquals(0, result.size)
    }

    @Test
    fun `corner text is kept when enough non-corner lines exist`() {
        val corner = line("Logo text", box = OcrBox(0, 0, 200, 60))
        val center = (0 until 4).map {
            line("正文内容第${it}行", box = OcrBox(400, 300 + it * 100, 900, 340 + it * 100), index = it + 1)
        }
        val result = WatermarkFilter.keep(center + corner, W, H)
        // 4 center lines survive → corner text is trusted too.
        assertEquals(5, result.size)
    }

    @Test
    fun `empty input yields empty output`() {
        assertEquals(0, WatermarkFilter.keep(emptyList(), W, H).size)
    }
}
