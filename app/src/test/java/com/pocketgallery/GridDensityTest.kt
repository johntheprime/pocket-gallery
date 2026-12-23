package com.pocketgallery

import com.pocketgallery.data.settings.GridDensity
import org.junit.Assert.assertEquals
import org.junit.Test

class GridDensityTest {

    @Test
    fun `steps up from 3 to 4 to 8 and clamps at 8`() {
        assertEquals(4, GridDensity.next(3))
        assertEquals(8, GridDensity.next(4))
        assertEquals(8, GridDensity.next(8))
        assertEquals(8, GridDensity.next(16))
    }

    @Test
    fun `unknown stored values fall back to the default`() {
        assertEquals(3, GridDensity.sanitize(0))
        assertEquals(3, GridDensity.sanitize(7))
        assertEquals(4, GridDensity.next(7))
    }

    @Test
    fun `legacy 16-column preference clamps to the 8-column maximum`() {
        assertEquals(8, GridDensity.sanitize(16))
        assertEquals(8, GridDensity.sanitize(32))
        assertEquals(4, GridDensity.previous(16))
    }

    @Test
    fun `previous steps down and clamps at 3`() {
        assertEquals(3, GridDensity.previous(4))
        assertEquals(4, GridDensity.previous(8))
        assertEquals(3, GridDensity.previous(3))
    }

    @Test
    fun `ladder never exceeds 8 columns per row`() {
        assertEquals(listOf(3, 4, 8), GridDensity.LEVELS)
        assertEquals(8, GridDensity.LEVELS.max())
    }
}
