package com.pocketgallery

import com.pocketgallery.data.ocr.OcrBatteryAction
import com.pocketgallery.data.ocr.OcrBatteryGate
import com.pocketgallery.data.ocr.OcrBatterySnapshot
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class OcrBatteryGateTest {

    @Test
    fun `unplugged battery below 30 percent warns to charge`() {
        assertEquals(
            OcrBatteryAction.WARN_CHARGE,
            OcrBatteryGate.actionFor(OcrBatterySnapshot(percent = 29, isCharging = false)),
        )
        assertEquals(
            OcrBatteryAction.WARN_CHARGE,
            OcrBatteryGate.actionFor(OcrBatterySnapshot(percent = 26, isCharging = false)),
        )
    }

    @Test
    fun `exactly 30 percent is still normal and 25 percent stops automatic OCR`() {
        assertEquals(
            OcrBatteryAction.NORMAL,
            OcrBatteryGate.actionFor(OcrBatterySnapshot(percent = 30, isCharging = false)),
        )
        assertEquals(
            OcrBatteryAction.STOP_AUTO_OCR,
            OcrBatteryGate.actionFor(OcrBatterySnapshot(percent = 25, isCharging = false)),
        )
        assertEquals(
            OcrBatteryAction.STOP_AUTO_OCR,
            OcrBatteryGate.actionFor(OcrBatterySnapshot(percent = 5, isCharging = false)),
        )
    }

    @Test
    fun `charging never warns or stops even at very low battery`() {
        for (pct in listOf(5, 20, 25, 29)) {
            assertEquals(
                OcrBatteryAction.NORMAL,
                OcrBatteryGate.actionFor(OcrBatterySnapshot(percent = pct, isCharging = true)),
            )
        }
    }

    @Test
    fun `unknown battery reading is treated as normal`() {
        assertEquals(
            OcrBatteryAction.NORMAL,
            OcrBatteryGate.actionFor(OcrBatterySnapshot(percent = -1, isCharging = false)),
        )
        assertFalse(
            OcrBatteryGate.blocksAutoStart(
                OcrBatterySnapshot(percent = -1, isCharging = false),
                gateEnabled = true,
            ),
        )
    }

    @Test
    fun `blocksAutoStart respects the advanced gate switch and only blocks at stop level`() {
        val at24 = OcrBatterySnapshot(percent = 24, isCharging = false)
        val at28 = OcrBatterySnapshot(percent = 28, isCharging = false)
        val at24Charging = OcrBatterySnapshot(percent = 24, isCharging = true)

        assertTrue(OcrBatteryGate.blocksAutoStart(at24, gateEnabled = true))
        assertFalse(OcrBatteryGate.blocksAutoStart(at24, gateEnabled = false))
        assertFalse(OcrBatteryGate.blocksAutoStart(at28, gateEnabled = true))
        assertFalse(OcrBatteryGate.blocksAutoStart(at24Charging, gateEnabled = true))
    }
}
