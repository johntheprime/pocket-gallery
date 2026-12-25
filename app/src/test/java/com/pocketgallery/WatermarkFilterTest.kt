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
        assertFalse(WatermarkFilter.keep(listOf(line("12:34")), W, H).isNotEmpty())
        assertFalse(WatermarkFilter.keep(listOf(line("2022.10.01 12:00:35")), W, H).isNotEmpty())
    }

    @Test
    fun `content lines containing times or dates are kept`() {
        // Regression: a trading-session line after "交易时段为北京..." was
        // dropped because it merely contained clock times.
        val content = listOf(
            line("交易时段为北京", box = OcrBox(100, 200, 500, 230), index = 1),
            line("9:30-11:30", box = OcrBox(100, 240, 400, 270), index = 2),
            line("13:00-15:00", box = OcrBox(100, 280, 420, 310), index = 3),
            line("交易时段为北京时间9:30-11:30、13:00-15:00", box = OcrBox(100, 320, 900, 350), index = 4),
            line("会议 10:00 开始", box = OcrBox(100, 360, 600, 390), index = 5),
            line("2026/12/26 发布公告", box = OcrBox(100, 400, 700, 430), index = 6),
        )
        val kept = WatermarkFilter.keep(content, W, H)
        assertEquals(content.map { it.text }, kept.map { it.text })
    }

    @Test
    fun `short meaningful lines are kept and punctuation-only fragments dropped`() {
        assertTrue(WatermarkFilter.keep(listOf(line("短。")), W, H).isNotEmpty())
        assertTrue(WatermarkFilter.keep(listOf(line("完。")), W, H).isNotEmpty())
        assertTrue(WatermarkFilter.keep(listOf(line("OK")), W, H).isNotEmpty())
        assertFalse(WatermarkFilter.keep(listOf(line("。")), W, H).isNotEmpty())
        assertFalse(WatermarkFilter.keep(listOf(line("...")), W, H).isNotEmpty())
    }

    @Test
    fun `wrapped sentence tail on its own line is kept`() {
        // Regression: a short final line with CJK sentence punctuation after a
        // wrapped body line used to be dropped by the <4 visible-character rule.
        val wrapped = line(
            "这是一句正常长度的示例文本，在屏幕上自动换行结束",
            box = OcrBox(245, 1151, 959, 1190),
            confidence = 0.97f,
            index = 19,
        )
        val tail = line(
            "短。",
            box = OcrBox(245, 1200, 380, 1240),
            confidence = 0.97f,
            index = 20,
        )
        val kept = WatermarkFilter.keep(listOf(wrapped, tail), 1080, 2400)
        assertEquals(listOf(wrapped.text, "短。"), kept.map { it.text })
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
