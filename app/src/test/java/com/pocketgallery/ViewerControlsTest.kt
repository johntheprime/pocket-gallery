package com.pocketgallery

import com.pocketgallery.ui.detail.ViewerControls
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerControlsTest {

    @Test
    fun `opened directly from gallery hides link button`() {
        assertFalse(ViewerControls.showNeighborsLink(null, false, false))
        assertFalse(ViewerControls.showNeighborsLink("", false, false))
    }

    @Test
    fun `search results show link button`() {
        assertTrue(ViewerControls.showNeighborsLink("invoice", false, false))
    }

    @Test
    fun `neighbors or similar mode keep link button to return or roam`() {
        assertTrue(ViewerControls.showNeighborsLink(null, true, false))
        assertTrue(ViewerControls.showNeighborsLink(null, false, true))
    }

    @Test
    fun `exit-all shortcut appears only when the trail is nested`() {
        assertFalse(ViewerControls.showExitAll(0))
        assertTrue(ViewerControls.showExitAll(1))
        assertTrue(ViewerControls.showExitAll(6))
    }
}
