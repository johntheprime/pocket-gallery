package com.pocketgallery.data.settings

import android.content.pm.ActivityInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class AppOrientationTest {

    @Test
    fun `keys round-trip through fromKey`() {
        AppOrientation.entries.forEach { orientation ->
            assertEquals(orientation, AppOrientation.fromKey(orientation.key))
        }
    }

    @Test
    fun `null and unknown keys fall back to SYSTEM`() {
        assertEquals(AppOrientation.SYSTEM, AppOrientation.fromKey(null))
        assertEquals(AppOrientation.SYSTEM, AppOrientation.fromKey(""))
        assertEquals(AppOrientation.SYSTEM, AppOrientation.fromKey("reversed"))
    }

    @Test
    fun `maps to the expected ActivityInfo constants`() {
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
            AppOrientation.SYSTEM.requestedOrientationValue,
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
            AppOrientation.PORTRAIT.requestedOrientationValue,
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            AppOrientation.LANDSCAPE.requestedOrientationValue,
        )
    }

    @Test
    fun `default is SYSTEM`() {
        assertEquals(AppOrientation.SYSTEM, AppOrientation.DEFAULT)
    }
}
