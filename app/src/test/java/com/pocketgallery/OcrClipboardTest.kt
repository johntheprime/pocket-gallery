package com.pocketgallery

import com.pocketgallery.ui.detail.OcrClipboard
import com.pocketgallery.ui.detail.OcrSmartJoin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrClipboardTest {

    @Test
    fun `single line is copied verbatim`() {
        assertEquals("发票号码 123", OcrClipboard.oneLine("发票号码 123"))
    }

    @Test
    fun `copy all keeps breaks around short lines and list items`() {
        assertEquals("a\nb\nc", OcrClipboard.allLines(listOf("a", "b", "c")))
    }

    @Test
    fun `copy all joins similar-length continuation lines`() {
        val joined = OcrClipboard.allLines(
            listOf("The quick brown fox", "jumps over the lazy"),
        )
        assertEquals("The quick brown fox jumps over the lazy", joined)
    }

    @Test
    fun `copy all of an empty list is empty`() {
        assertEquals("", OcrClipboard.allLines(emptyList()))
    }

    @Test
    fun `short lines stay standalone`() {
        assertTrue(OcrSmartJoin.isShort("abc"))
        assertTrue(OcrSmartJoin.isShort("  abc  "))
        assertFalse(OcrSmartJoin.isShort("abcde"))
        assertTrue(OcrSmartJoin.isHardBreak("abc", "Longer line here", geometryHardBreak = false))
        assertTrue(OcrSmartJoin.isHardBreak("Longer line here", "xyz", geometryHardBreak = false))
    }

    @Test
    fun `numbered and bulleted list markers force breaks`() {
        val markers = listOf(
            "1. First",
            "2) Second",
            "3、第三项",
            "4 Third",
            "5）第五项",
            "(6) Sixth",
            "（7）第七项",
            "一、第一",
            "① 第一",
            "• bullet",
            "- dash bullet",
        )
        for (line in markers) {
            assertTrue("expected list marker: $line", OcrSmartJoin.startsListMarker(line))
            assertTrue(
                "expected break before: $line",
                OcrSmartJoin.isHardBreak("A normal long line", line, geometryHardBreak = false),
            )
        }
        assertFalse(OcrSmartJoin.startsListMarker("123 Main Street"))
        assertFalse(OcrSmartJoin.startsListMarker("2024 was a good year"))
        assertFalse(OcrSmartJoin.startsListMarker("1.5kg is heavy"))
    }

    @Test
    fun `similar length lines join over geometry but brief differences keep geometry`() {
        assertTrue(OcrSmartJoin.similarLength("1234567890", "1234567"))
        assertFalse(OcrSmartJoin.similarLength("1234567890", "123456"))
        assertFalse(OcrSmartJoin.isHardBreak("1234567890", "1234567", geometryHardBreak = true))
        assertTrue(OcrSmartJoin.isHardBreak("1234567890", "123456", geometryHardBreak = true))
        assertFalse(OcrSmartJoin.isHardBreak("1234567890", "123456", geometryHardBreak = false))
    }

    @Test
    fun `side-by-side columns never join even with similar lengths`() {
        assertTrue(
            OcrSmartJoin.isHardBreak(
                "Amount due now",
                "Total amount ok",
                geometryHardBreak = false,
                sideBySide = true,
            ),
        )
    }

    @Test
    fun `sentence endings break and continuation punctuation joins`() {
        assertTrue(OcrSmartJoin.isHardBreak("This is done.", "Next paragraph!", geometryHardBreak = false))
        assertTrue(OcrSmartJoin.isHardBreak("已完成。", "下一段内容", geometryHardBreak = false))
        assertFalse(OcrSmartJoin.isHardBreak("This line ends,", "continues right here", geometryHardBreak = true))
        assertFalse(OcrSmartJoin.isHardBreak("这是一句，", "接下来的内容", geometryHardBreak = true))
        assertFalse(OcrSmartJoin.isHardBreak("hyphenated-", "word continues", geometryHardBreak = true))
    }

    @Test
    fun `much shorter former line signals a line break before a long line`() {
        assertTrue(OcrSmartJoin.isMuchShorter("Title", "This is the long first line of a paragraph"))
        assertTrue(
            OcrSmartJoin.isHardBreak(
                "发票",
                "这是一段更长的正文内容，需要另起一行显示",
                geometryHardBreak = false,
            ),
        )
        assertEquals(
            "标题\n这是一段更长的正文内容，需要另起一行显示",
            OcrClipboard.allLines(listOf("标题", "这是一段更长的正文内容，需要另起一行显示")),
        )
    }

    @Test
    fun `shorter next line with sentence punctuation joins the current line`() {
        assertTrue(OcrSmartJoin.isSentenceTail(
            "The quick brown fox jumps over the lazy",
            "dog.",
        ))
        assertFalse(
            OcrSmartJoin.isHardBreak(
                "The quick brown fox jumps over the lazy",
                "dog.",
                geometryHardBreak = true,
            ),
        )
        assertEquals(
            "The quick brown fox jumps over the lazy dog.",
            OcrClipboard.allLines(listOf("The quick brown fox jumps over the lazy", "dog.")),
        )
        // Chinese, full-width punctuation and trailing quote.
        assertEquals(
            "这是一个较长的句子被识别分成两行并显示。",
            OcrClipboard.allLines(listOf("这是一个较长的句子被识别分成两行", "并显示。")),
        )
        assertEquals(
            "He said hello.”",
            OcrClipboard.allLines(listOf("He said", "hello.”")),
        )
    }

    @Test
    fun `sentence tail never joins list markers or side-by-side columns`() {
        assertTrue(
            OcrSmartJoin.isHardBreak(
                "A long explanatory line before the list",
                "1. First item.",
                geometryHardBreak = true,
            ),
        )
        assertTrue(
            OcrSmartJoin.isHardBreak(
                "A long explanatory line before the list",
                "Short cell.",
                geometryHardBreak = true,
                sideBySide = true,
            ),
        )
    }
}
