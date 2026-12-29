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
        assertFalse(ViewerControls.showExitAll(0, similarMode = false, similarGrid = false))
        assertTrue(ViewerControls.showExitAll(1, similarMode = false, similarGrid = false))
        assertTrue(ViewerControls.showExitAll(6, similarMode = false, similarGrid = false))
    }

    @Test
    fun `exit-all shortcut is hidden in the similar photo detail view`() {
        assertFalse(ViewerControls.showExitAll(3, similarMode = true, similarGrid = false))
        assertFalse(ViewerControls.showExitAll(1, similarMode = true, similarGrid = false))
    }

    @Test
    fun `exit-all shortcut stays on the similar results grid`() {
        assertTrue(ViewerControls.showExitAll(1, similarMode = true, similarGrid = true))
        assertFalse(ViewerControls.showExitAll(0, similarMode = true, similarGrid = true))
    }

    @Test
    fun `original shortcut shows only on an opened similar photo with a known source`() {
        assertTrue(ViewerControls.showOriginalShortcut(similarMode = true, similarGrid = false, hasSource = true))
        assertFalse(ViewerControls.showOriginalShortcut(similarMode = true, similarGrid = true, hasSource = true))
        assertFalse(ViewerControls.showOriginalShortcut(similarMode = true, similarGrid = false, hasSource = false))
        assertFalse(ViewerControls.showOriginalShortcut(similarMode = false, similarGrid = false, hasSource = true))
    }

    @Test
    fun `compare layout is side by side only in landscape`() {
        assertTrue(ViewerControls.compareSideBySide(maxWidthPx = 2400, maxHeightPx = 1080))
        assertFalse(ViewerControls.compareSideBySide(maxWidthPx = 1080, maxHeightPx = 2400))
        assertFalse(ViewerControls.compareSideBySide(maxWidthPx = 1200, maxHeightPx = 1200))
    }
}
