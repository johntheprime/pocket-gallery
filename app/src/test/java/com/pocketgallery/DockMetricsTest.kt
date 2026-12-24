package com.pocketgallery

import androidx.compose.ui.unit.dp
import com.pocketgallery.ui.common.DockMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DockMetricsTest {

    @Test
    fun `snackbar lift clears the floating dock capsule`() {
        val lift = DockMetrics.snackbarLift(dockVisible = true)
        assertEquals(DockMetrics.ContentClearance, lift)
        assertTrue(lift > DockMetrics.Height + DockMetrics.BottomMargin)
    }

    @Test
    fun `no snackbar lift when the dock is hidden`() {
        assertEquals(0.dp, DockMetrics.snackbarLift(dockVisible = false))
    }
}
