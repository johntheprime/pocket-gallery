package com.pocketgallery.ui.common

import androidx.compose.ui.unit.dp

/**
 * Shared geometry of the floating tab dock. The dock overlays screen content
 * (there is no opaque bottom bar), so screens add [ContentClearance] below
 * their last scrollable item and the translucent capsule shows content
 * scrolling behind it.
 */
object DockMetrics {
    /** Capsule height. */
    val Height = 58.dp

    /** Gap between the capsule and the system navigation inset. */
    val BottomMargin = 6.dp

    /** Breathing room between scrollable content and the capsule. */
    val ContentGap = 14.dp

    /** Extra bottom space a scrollable root-tab list reserves for the dock. */
    val ContentClearance = Height + BottomMargin + ContentGap

    /**
     * Bottom padding that lifts a root-tab snackbar above the floating capsule,
     * or zero when the dock is hidden (selection mode, keyboard, pushed screen).
     */
    fun snackbarLift(dockVisible: Boolean) = if (dockVisible) ContentClearance else 0.dp
}
