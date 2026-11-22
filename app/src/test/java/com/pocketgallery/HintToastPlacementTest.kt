package com.pocketgallery

import com.pocketgallery.ui.common.HintToastPlacement
import org.junit.Assert.assertEquals
import org.junit.Test

class HintToastPlacementTest {
    @Test
    fun `hint toast offset scales with density`() {
        assertEquals(72, HintToastPlacement.topOffsetPx(1f))
        assertEquals(216, HintToastPlacement.topOffsetPx(3f))
    }
}
