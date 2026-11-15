package com.pocketgallery

import com.pocketgallery.data.settings.GridDensity
import org.junit.Assert.assertEquals
import org.junit.Test

class GridDensityTest {

    @Test
    fun `cycles 3 to 4 to 8 to 16 and back to 3`() {
        assertEquals(4, GridDensity.next(3))
        assertEquals(8, GridDensity.next(4))
        assertEquals(16, GridDensity.next(8))
        assertEquals(3, GridDensity.next(16))
    }

    @Test
    fun `unknown stored values fall back to the default`() {
        assertEquals(3, GridDensity.sanitize(0))
        assertEquals(3, GridDensity.sanitize(7))
        assertEquals(16, GridDensity.sanitize(16))
        assertEquals(4, GridDensity.next(7))
    }

    @Test
    fun `previous walks the ladder in reverse`() {
        assertEquals(3, GridDensity.previous(4))
        assertEquals(4, GridDensity.previous(8))
        assertEquals(8, GridDensity.previous(16))
        assertEquals(16, GridDensity.previous(3))
    }
}
