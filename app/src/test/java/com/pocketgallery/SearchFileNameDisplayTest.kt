package com.pocketgallery

import com.pocketgallery.data.settings.SearchFileNameDisplay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SearchFileNameDisplayTest {

    @Test
    fun `filename overlay is off by default with readable defaults`() {
        val defaults = SearchFileNameDisplay()
        assertFalse(defaults.enabled)
        assertEquals(12, defaults.sizeSp)
        assertEquals(0xFFFFFFFFL, defaults.colorArgb)
    }

    @Test
    fun `size is clamped to the supported range`() {
        assertEquals(8, SearchFileNameDisplay.sanitizeSize(1))
        assertEquals(24, SearchFileNameDisplay.sanitizeSize(99))
        assertEquals(16, SearchFileNameDisplay.sanitizeSize(16))
    }

    @Test
    fun `color is always forced opaque and presets stay opaque`() {
        assertEquals(0xFF123456L, SearchFileNameDisplay.sanitizeColor(0x00123456L))
        assertEquals(8, SearchFileNameDisplay.COLOR_PRESETS.size)
        assertEquals(8, SearchFileNameDisplay.COLOR_PRESETS.distinct().size)
        SearchFileNameDisplay.COLOR_PRESETS.forEach { argb ->
            assertEquals(0xFF000000L, argb and 0xFF000000L)
        }
    }
}
