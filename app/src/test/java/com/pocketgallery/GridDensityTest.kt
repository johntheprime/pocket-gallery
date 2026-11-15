package com.pocketgallery

import com.pocketgallery.data.settings.GridDensity
import org.junit.Assert.assertEquals
import org.junit.Test

class GridDensityTest {

    @Test
    fun `steps up from 3 to 4 to 8 and clamps at 16`() {
        assertEquals(4, GridDensity.next(3))
        assertEquals(8, GridDensity.next(4))
        assertEquals(16, GridDensity.next(8))
        assertEquals(16, GridDensity.next(16))
    }

    @Test
    fun `unknown stored values fall back to the default`() {
        assertEquals(3, GridDensity.sanitize(0))
        assertEquals(3, GridDensity.sanitize(7))
        assertEquals(16, GridDensity.sanitize(16))
        assertEquals(4, GridDensity.next(7))
    }

    @Test
    fun `previous steps down and clamps at 3`() {
        assertEquals(3, GridDensity.previous(4))
        assertEquals(4, GridDensity.previous(8))
        assertEquals(8, GridDensity.previous(16))
        assertEquals(3, GridDensity.previous(3))
    }
}
