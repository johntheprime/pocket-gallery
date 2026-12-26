package com.pocketgallery

import com.pocketgallery.ui.gallery.HandPickReturnTracker
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandPickReturnTrackerTest {

    @Test
    fun `initial gallery selectMode=false report before entering selection keeps hand-pick`() {
        val tracker = HandPickReturnTracker()
        tracker.startHandPick()
        // GalleryScreen first composes with selectMode=false and reports it in
        // LaunchedEffect before enterSelectionTick runs vm.enterSelection().
        tracker.onSelectionModeChanged(false)
        tracker.onSelectionModeChanged(true)

        assertTrue(tracker.onCancelled())
        assertFalse(tracker.onCancelled())
    }

    @Test
    fun `dispose false after cancel does not trigger another return`() {
        val tracker = HandPickReturnTracker()
        tracker.startHandPick()
        tracker.onSelectionModeChanged(false)
        tracker.onSelectionModeChanged(true)

        assertTrue(tracker.onCancelled())
        tracker.onSelectionModeChanged(false)
        assertFalse(tracker.onCancelled())
    }

    @Test
    fun `selection finishing through an action instead of cancel clears hand-pick`() {
        val tracker = HandPickReturnTracker()
        tracker.startHandPick()
        tracker.onSelectionModeChanged(true)
        // Action path (e.g. compress/OCR/export) ended selection without cancel.
        tracker.onSelectionModeChanged(false)

        // A later ordinary gallery selection must not jump to Compress.
        tracker.onSelectionModeChanged(true)
        assertFalse(tracker.onCancelled())
    }

    @Test
    fun `ordinary gallery selection cancel stays on Photos`() {
        val tracker = HandPickReturnTracker()
        tracker.onSelectionModeChanged(true)

        assertFalse(tracker.onCancelled())
        tracker.onSelectionModeChanged(false)
    }

    @Test
    fun `reset abandons pending hand-pick before selection activates`() {
        val tracker = HandPickReturnTracker()
        tracker.startHandPick()
        tracker.reset()
        tracker.onSelectionModeChanged(false)
        tracker.onSelectionModeChanged(true)

        assertFalse(tracker.onCancelled())
    }
}
