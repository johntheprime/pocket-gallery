package com.pocketgallery

import com.pocketgallery.ui.detail.ExitAction
import com.pocketgallery.ui.detail.LinkAction
import com.pocketgallery.ui.detail.PaneTransform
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
    fun `compare chevrons show while scrolling and hide after the idle delay`() {
        assertTrue(ViewerControls.compareOrbsVisible(scrolling = true, idleMs = 0))
        assertTrue(ViewerControls.compareOrbsVisible(scrolling = false, idleMs = 0))
        assertTrue(
            ViewerControls.compareOrbsVisible(
                scrolling = false,
                idleMs = ViewerControls.COMPARE_ORBS_HIDE_DELAY_MS - 1,
            ),
        )
        assertFalse(
            ViewerControls.compareOrbsVisible(
                scrolling = false,
                idleMs = ViewerControls.COMPARE_ORBS_HIDE_DELAY_MS,
            ),
        )
    }

    @Test
    fun `link replaces compress in search and similar results but gallery keeps compress`() {
        assertTrue(ViewerControls.useLinkSecondaryAction(fromSearch = true, similarMode = false, neighborsMode = false))
        assertTrue(ViewerControls.useLinkSecondaryAction(fromSearch = false, similarMode = true, neighborsMode = false))
        assertTrue(ViewerControls.useLinkSecondaryAction(fromSearch = false, similarMode = false, neighborsMode = true))
        assertFalse(ViewerControls.useLinkSecondaryAction(fromSearch = false, similarMode = false, neighborsMode = false))
    }

    @Test
    fun `link anchors current result photo from both search and similar, and back from neighbors`() {
        assertEquals(LinkAction.ENTER_NEIGHBORS, ViewerControls.linkAction(neighborsMode = false))
        assertEquals(LinkAction.EXIT_NEIGHBORS, ViewerControls.linkAction(neighborsMode = true))
    }

    @Test
    fun `link is only available without compare activated`() {
        assertTrue(ViewerControls.linkEnabled(compareActive = false))
        assertFalse(ViewerControls.linkEnabled(compareActive = true))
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

    @Test
    fun `area search is offered on photos outside similar mode and hidden for videos`() {
        assertTrue(ViewerControls.showAreaSearchAction(similarMode = false, isVideo = false, regionSelecting = false))
        assertFalse(ViewerControls.showAreaSearchAction(similarMode = true, isVideo = false, regionSelecting = false))
        assertFalse(ViewerControls.showAreaSearchAction(similarMode = false, isVideo = true, regionSelecting = false))
        assertFalse(ViewerControls.showAreaSearchAction(similarMode = false, isVideo = false, regionSelecting = true))
    }

    @Test
    fun `single finger drag at 1x is not consumed so pager swipe works`() {
        val start = PaneTransform()
        val (next, consume) = ViewerControls.paneTransform(
            current = start, panX = -120f, panY = 4f, zoom = 1f, pointerCount = 1,
        )
        assertFalse(consume)
        assertEquals(start, next)
    }

    @Test
    fun `two finger pinch zooms and consumes and pan while zoomed consumes`() {
        val (zoomed, pinchConsume) = ViewerControls.paneTransform(
            current = PaneTransform(), panX = 0f, panY = 0f, zoom = 2f, pointerCount = 2,
        )
        assertTrue(pinchConsume)
        assertEquals(2f, zoomed.scale, 0.001f)

        val (panned, panConsume) = ViewerControls.paneTransform(
            current = zoomed, panX = 30f, panY = -20f, zoom = 1f, pointerCount = 1,
        )
        assertTrue(panConsume)
        assertEquals(2f, panned.scale, 0.001f)
        assertEquals(30f, panned.offsetX, 0.001f)
        assertEquals(-20f, panned.offsetY, 0.001f)
    }

    @Test
    fun `zooming back to 1x resets offset and scale stays within bounds`() {
        val (reset, consume) = ViewerControls.paneTransform(
            current = PaneTransform(1.2f, 50f, 50f), panX = 0f, panY = 0f, zoom = 0.5f, pointerCount = 2,
        )
        assertTrue(consume)
        assertEquals(PaneTransform(), reset)

        val (maxed, _) = ViewerControls.paneTransform(
            current = PaneTransform(5f, 0f, 0f), panX = 0f, panY = 0f, zoom = 4f, pointerCount = 2,
        )
        assertEquals(6f, maxed.scale, 0.001f)
    }
}
