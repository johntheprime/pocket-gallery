package com.pocketgallery

import com.pocketgallery.ui.detail.OcrClipboard
import org.junit.Assert.assertEquals
import org.junit.Test

class OcrClipboardTest {

    @Test
    fun `single line is copied verbatim`() {
        assertEquals("发票号码 123", OcrClipboard.oneLine("发票号码 123"))
    }

    @Test
    fun `copy all joins lines with newlines`() {
        assertEquals("a\nb\nc", OcrClipboard.allLines(listOf("a", "b", "c")))
    }

    @Test
    fun `copy all of an empty list is empty`() {
        assertEquals("", OcrClipboard.allLines(emptyList()))
    }
}
