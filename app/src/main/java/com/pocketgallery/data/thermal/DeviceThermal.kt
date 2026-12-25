package com.pocketgallery.data.thermal

import android.content.Context
import android.os.PowerManager

/** Reads the platform's current thermal pressure level (API 29+). */
object DeviceThermal {
    fun governor(context: Context?): ThermalGovernor {
        val power = context?.getSystemService(PowerManager::class.java)
        if (power == null) return ThermalGovernor.unlimited()
        return ThermalGovernor({ power.currentThermalStatus })
    }
}
