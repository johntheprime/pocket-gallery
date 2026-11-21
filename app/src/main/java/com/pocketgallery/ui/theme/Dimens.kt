package com.pocketgallery.ui.theme

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Extra bottom space (above the system navigation bar) that scrollable screens
 * must reserve so their last content can scroll clear of the floating dock that
 * is overlaid on top of the content. Keep in sync with the dock's own height in
 * MainActivity (Surface ~68dp + 10dp vertical padding top and bottom = ~88dp).
 */
val DockBottomClearance = 88.dp

/**
 * Returns these Scaffold content insets with extra bottom room for the floating
 * dock, so a list's last item can scroll above the translucent dock.
 */
@Composable
fun PaddingValues.withDockClearance(extra: Dp = DockBottomClearance): PaddingValues {
    val ld = LocalLayoutDirection.current
    return PaddingValues(
        start = calculateStartPadding(ld),
        top = calculateTopPadding(),
        end = calculateEndPadding(ld),
        bottom = calculateBottomPadding() + extra,
    )
}
