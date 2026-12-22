package com.pocketgallery

import com.pocketgallery.ui.common.Format
import com.pocketgallery.ui.theme.ThemeStyle
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {

    @Test
    fun `bytes roll over kb to mb to gb with grouped thousands`() {
        assertEquals("0 KB", Format.bytes(0))
        assertEquals("512 B", Format.bytes(512))
        assertEquals("1,023 KB", Format.bytes(1024L * 1024L - 1))
        assertEquals("1.5 MB", Format.bytes(1_572_864))
        assertEquals("12.3 MB", Format.bytes((12.3 * 1024 * 1024).toLong()))
        assertEquals("1.25 GB", Format.bytes((1.25 * 1024 * 1024 * 1024).toLong()))
        assertEquals("2.50 GB", Format.bytes((2.5 * 1024 * 1024 * 1024).toLong()))
        assertEquals("52.4 GB", Format.bytes((52.41 * 1024 * 1024 * 1024).toLong()))
        assertEquals("21,210", Format.count(21210))
    }

    @Test
    fun `kilobyte helper uses the same rollover`() {
        assertEquals("100 KB", Format.kb(100))
        assertEquals("1.0 MB", Format.kb(1024))
        assertEquals("1.00 GB", Format.kb(1024L * 1024L))
    }

    @Test
    fun `unknown style keys fall back to meadow`() {
        assertEquals(ThemeStyle.MEADOW, ThemeStyle.fromKey(null))
        assertEquals(ThemeStyle.MEADOW, ThemeStyle.fromKey("nope"))
        assertEquals(ThemeStyle.OCEAN, ThemeStyle.fromKey("ocean"))
    }
}
