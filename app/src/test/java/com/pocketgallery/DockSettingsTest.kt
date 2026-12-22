package com.pocketgallery

import com.pocketgallery.data.settings.DockItemStyle
import com.pocketgallery.data.settings.DockSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class DockSettingsTest {

    @Test
    fun `defaults are 50 percent transparency with symbol and text`() {
        val settings = DockSettings()
        assertEquals(50, settings.transparencyPercent)
        assertEquals(DockItemStyle.ICON_AND_LABEL, settings.itemStyle)
    }

    @Test
    fun `transparency sanitizes out-of-range values`() {
        assertEquals(0, DockSettings.sanitizeTransparency(-20))
        assertEquals(50, DockSettings.sanitizeTransparency(50))
        assertEquals(100, DockSettings.sanitizeTransparency(180))
    }

    @Test
    fun `glass opacity maps 0 to solid and 100 to clear`() {
        assertEquals(1f, DockSettings.glassTopAlpha(0), 0.001f)
        assertEquals(0.96f, DockSettings.glassBottomAlpha(0), 0.001f)
        assertEquals(0f, DockSettings.glassTopAlpha(100), 0.001f)
        assertEquals(0f, DockSettings.glassBottomAlpha(100), 0.001f)
    }

    @Test
    fun `50 percent default stays slightly more solid than a raw half blend`() {
        assertEquals(0.62f, DockSettings.glassTopAlpha(50), 0.001f)
        assertEquals(0.48f, DockSettings.glassBottomAlpha(50), 0.001f)
        val average = (DockSettings.glassTopAlpha(50) + DockSettings.glassBottomAlpha(50)) / 2f
        assertEquals(0.55f, average, 0.001f)
    }

    @Test
    fun `item style keys round-trip and unknown keys fall back`() {
        DockItemStyle.entries.forEach { style ->
            assertEquals(style, DockItemStyle.fromKey(style.key))
        }
        assertEquals(DockItemStyle.ICON_AND_LABEL, DockItemStyle.fromKey(null))
        assertEquals(DockItemStyle.ICON_AND_LABEL, DockItemStyle.fromKey("unknown"))
    }
}
