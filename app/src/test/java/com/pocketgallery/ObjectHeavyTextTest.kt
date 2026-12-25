package com.pocketgallery

import com.pocketgallery.data.detection.ObjectHeavyText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ObjectHeavyTextTest {

    @Test
    fun `default threshold skips photos at or above three OCR lines`() {
        assertEquals(3, ObjectHeavyText.DEFAULT_LINES)
        assertTrue(ObjectHeavyText.isEligibleForAutomatic(0, ObjectHeavyText.DEFAULT_LINES))
        assertTrue(ObjectHeavyText.isEligibleForAutomatic(2, ObjectHeavyText.DEFAULT_LINES))
        assertFalse(ObjectHeavyText.isEligibleForAutomatic(3, ObjectHeavyText.DEFAULT_LINES))
        assertFalse(ObjectHeavyText.isEligibleForAutomatic(10, ObjectHeavyText.DEFAULT_LINES))
    }

    @Test
    fun `threshold one marks any OCR line as heavy`() {
        assertFalse(ObjectHeavyText.isHeavy(0, 1))
        assertTrue(ObjectHeavyText.isHeavy(1, 1))
        assertTrue(ObjectHeavyText.isHeavy(4, 1))
    }

    @Test
    fun `threshold ten keeps photos below ten lines eligible`() {
        assertTrue(ObjectHeavyText.isEligibleForAutomatic(9, 10))
        assertTrue(ObjectHeavyText.isHeavy(10, 10))
    }

    @Test
    fun `threshold zero disables heavy-text skipping`() {
        assertFalse(ObjectHeavyText.isHeavy(0, 0))
        assertFalse(ObjectHeavyText.isHeavy(50, 0))
        assertTrue(ObjectHeavyText.isEligibleForAutomatic(50, 0))
    }

    @Test
    fun `sanitize clamps thresholds to supported range`() {
        assertEquals(0, ObjectHeavyText.sanitize(-5))
        assertEquals(0, ObjectHeavyText.sanitize(0))
        assertEquals(3, ObjectHeavyText.sanitize(3))
        assertEquals(10, ObjectHeavyText.sanitize(10))
        assertEquals(10, ObjectHeavyText.sanitize(99))
    }
}
