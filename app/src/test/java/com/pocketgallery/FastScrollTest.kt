package com.pocketgallery

import com.pocketgallery.ui.gallery.FastScroll
import com.pocketgallery.ui.gallery.PullToSync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FastScrollTest {

    @Test
    fun fractionMapsToFirstAndLastItem() {
        assertEquals(0, FastScroll.itemForFraction(0f, 120))
        assertEquals(119, FastScroll.itemForFraction(1f, 120))
        assertEquals(60, FastScroll.itemForFraction(0.5f, 121))
    }

    @Test
    fun fractionIsClampedOutsideTheLane() {
        assertEquals(0, FastScroll.itemForFraction(-2f, 50))
        assertEquals(49, FastScroll.itemForFraction(3f, 50))
    }

    @Test
    fun emptyAndSingleItemGridsStayAtZero() {
        assertEquals(0, FastScroll.itemForFraction(0.7f, 0))
        assertEquals(0, FastScroll.itemForFraction(1f, 1))
        assertEquals(0f, FastScroll.fractionForItem(5, 1), 0f)
    }

    @Test
    fun itemMapsBackToFraction() {
        assertEquals(0f, FastScroll.fractionForItem(0, 11), 0f)
        assertEquals(1f, FastScroll.fractionForItem(10, 11), 0f)
        assertEquals(0.5f, FastScroll.fractionForItem(50, 101), 0f)
        // Out-of-range indices clamp to the lane.
        assertEquals(0f, FastScroll.fractionForItem(-3, 11), 0f)
        assertEquals(1f, FastScroll.fractionForItem(99, 11), 0f)
    }

    @Test
    fun pullToSyncResistsAndClamps() {
        assertEquals(25f, PullToSync.next(0f, 50f), 0f)
        assertEquals(PullToSync.MAX_PULL, PullToSync.next(150f, 100f), 0f)
        assertFalse(PullToSync.reached(0f))
        assertTrue(PullToSync.reached(PullToSync.THRESHOLD))
    }
}
