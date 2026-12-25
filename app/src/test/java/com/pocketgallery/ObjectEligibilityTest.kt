package com.pocketgallery

import com.pocketgallery.data.detection.ObjectEligibilitySummary
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ObjectEligibilityTest {

    @Test
    fun `automatic scan starts only when an OCR-ready low-text photo exists`() {
        val empty = ObjectEligibilitySummary()
        assertFalse(empty.canStartAutomatic)
        assertFalse(empty.needsOcrFirst)

        val needsOcrOnly = ObjectEligibilitySummary(needsOcr = 12, eligible = 0, heavyText = 5)
        assertFalse(needsOcrOnly.canStartAutomatic)
        assertTrue(needsOcrOnly.needsOcrFirst)

        val eligibleSubset = ObjectEligibilitySummary(needsOcr = 12, eligible = 3, heavyText = 5)
        assertTrue(eligibleSubset.canStartAutomatic)
        assertFalse(eligibleSubset.needsOcrFirst)

        val heavyOnly = ObjectEligibilitySummary(eligible = 0, heavyText = 8)
        assertFalse(heavyOnly.canStartAutomatic)
        assertFalse(heavyOnly.needsOcrFirst)

        val ready = ObjectEligibilitySummary(eligible = 8)
        assertTrue(ready.canStartAutomatic)
        assertFalse(ready.needsOcrFirst)
    }
}
