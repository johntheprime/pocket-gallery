package com.pocketgallery.ui.gallery

/**
 * Tracks whether the current gallery selection was opened from Compress
 * "Hand-pick photos" so cancelling (X or system Back) can return to Compress.
 *
 * Plain state machine (no Compose state) so transitions are deterministic and
 * unit-testable: when Compress switches to the Photos tab, GalleryScreen first
 * composes with selectMode=false and reports it before its enterSelectionTick
 * effect calls enterSelection(). Treating that initial false report as "the
 * hand-pick session ended" wiped the return flag before selection ever started
 * (B64 regression).
 */
internal class HandPickReturnTracker {
    private var selectionActive = false
    private var fromCompress = false

    /** Called by Compress hand-pick right before switching to the Photos tab. */
    fun startHandPick() {
        fromCompress = true
    }

    /**
     * Mirrors gallery selectMode changes. Only the end of an already-active
     * session clears a pending hand-pick (covers action paths like OCR/Compress
     * that finish selection without going through cancelSelection).
     */
    fun onSelectionModeChanged(active: Boolean) {
        if (selectionActive && !active) fromCompress = false
        selectionActive = active
    }

    /**
     * Cancel (X or Back). Consumes the hand-pick flag and returns true when the
     * caller should navigate back to the Compress tab.
     */
    fun onCancelled(): Boolean {
        val returnToCompress = fromCompress
        fromCompress = false
        return returnToCompress
    }

    /** External navigation (e.g. dock switch) abandons any pending hand-pick. */
    fun reset() {
        fromCompress = false
    }
}
