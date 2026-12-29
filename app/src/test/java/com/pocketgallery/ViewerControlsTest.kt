package com.pocketgallery

import com.pocketgallery.ui.detail.ExitAction
import com.pocketgallery.ui.detail.LinkAction
import com.pocketgallery.ui.detail.ViewerControls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerControlsTest {

    @Test
    fun `exit-all shortcut never appears in linked neighbors or similar detail`() {
        assertFalse(ViewerControls.showExitAll(0, false, false, false))
        assertFalse(ViewerControls.showExitAll(3, false, false, true))
        assertFalse(ViewerControls.showExitAll(3, similarMode = true, similarGrid = false, neighborsMode = false))
        assertFalse(ViewerControls.showExitAll(3, similarMode = true, similarGrid = true, neighborsMode = true))
    }

    @Test
    fun `exit label is exit search from search and back to gallery from gallery`() {
        assertEquals(ExitAction.EXIT_SEARCH, ViewerControls.exitAction(fromSearch = true))
        assertEquals(ExitAction.BACK_TO_GALLERY, ViewerControls.exitAction(fromSearch = false))
    }

    @Test
    fun `compare action shows only on an opened similar photo with a known source`() {
        assertTrue(ViewerControls.showCompareAction(similarMode = true, similarGrid = false, hasSource = true))
        assertFalse(ViewerControls.showCompareAction(similarMode = true, similarGrid = true, hasSource = true))
        assertFalse(ViewerControls.showCompareAction(similarMode = true, similarGrid = false, hasSource = false))
        assertFalse(ViewerControls.showCompareAction(similarMode = false, similarGrid = false, hasSource = true))
    }

    @Test
    fun `compare layout is side by side only in landscape`() {
        assertTrue(ViewerControls.compareSideBySide(maxWidthPx = 2400, maxHeightPx = 1080))
        assertFalse(ViewerControls.compareSideBySide(maxWidthPx = 1080, maxHeightPx = 2400))
        assertFalse(ViewerControls.compareSideBySide(maxWidthPx = 1200, maxHeightPx = 1200))
    }

    @Test
    fun `link replaces compress in search and similar results but gallery keeps compress`() {
        assertTrue(ViewerControls.useLinkSecondaryAction(fromSearch = true, similarMode = false, neighborsMode = false))
        assertTrue(ViewerControls.useLinkSecondaryAction(fromSearch = false, similarMode = true, neighborsMode = false))
        assertTrue(ViewerControls.useLinkSecondaryAction(fromSearch = false, similarMode = false, neighborsMode = true))
        assertFalse(ViewerControls.useLinkSecondaryAction(fromSearch = false, similarMode = false, neighborsMode = false))
    }

    @Test
    fun `link action targets original from similar, neighbors from search, and back from neighbors`() {
        assertEquals(LinkAction.OPEN_ORIGINAL, ViewerControls.linkAction(neighborsMode = false, similarMode = true))
        assertEquals(LinkAction.ENTER_NEIGHBORS, ViewerControls.linkAction(neighborsMode = false, similarMode = false))
        assertEquals(LinkAction.EXIT_NEIGHBORS, ViewerControls.linkAction(neighborsMode = true, similarMode = false))
        assertEquals(LinkAction.EXIT_NEIGHBORS, ViewerControls.linkAction(neighborsMode = true, similarMode = true))
    }

    @Test
    fun `link is only available without compare activated and with known original source`() {
        assertTrue(ViewerControls.linkEnabled(compareActive = false, action = LinkAction.OPEN_ORIGINAL, hasSource = true))
        assertFalse(ViewerControls.linkEnabled(compareActive = true, action = LinkAction.OPEN_ORIGINAL, hasSource = true))
        assertFalse(ViewerControls.linkEnabled(compareActive = true, action = LinkAction.ENTER_NEIGHBORS, hasSource = false))
        assertFalse(ViewerControls.linkEnabled(compareActive = false, action = LinkAction.OPEN_ORIGINAL, hasSource = false))
        assertTrue(ViewerControls.linkEnabled(compareActive = false, action = LinkAction.ENTER_NEIGHBORS, hasSource = false))
    }

    @Test
    fun `filename badge applies to similarity results and linked views not plain gallery`() {
        assertTrue(
            ViewerControls.showFileNameBadge(
                enabled = true, hasPhoto = true, compareActive = false,
                fromSearch = false, similarMode = true, neighborsMode = false,
            ),
        )
        assertTrue(
            ViewerControls.showFileNameBadge(
                enabled = true, hasPhoto = true, compareActive = false,
                fromSearch = true, similarMode = false, neighborsMode = false,
            ),
        )
        assertTrue(
            ViewerControls.showFileNameBadge(
                enabled = true, hasPhoto = true, compareActive = false,
                fromSearch = false, similarMode = false, neighborsMode = true,
            ),
        )
        assertFalse(
            ViewerControls.showFileNameBadge(
                enabled = true, hasPhoto = true, compareActive = false,
                fromSearch = false, similarMode = false, neighborsMode = false,
            ),
        )
        assertFalse(
            ViewerControls.showFileNameBadge(
                enabled = true, hasPhoto = true, compareActive = true,
                fromSearch = false, similarMode = true, neighborsMode = false,
            ),
        )
        assertFalse(
            ViewerControls.showFileNameBadge(
                enabled = false, hasPhoto = true, compareActive = false,
                fromSearch = true, similarMode = true, neighborsMode = true,
            ),
        )
    }
}
