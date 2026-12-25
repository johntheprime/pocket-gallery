package com.pocketgallery.data.ocr

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

/** Point-in-time battery reading; [percent] is -1 when unknown. */
data class OcrBatterySnapshot(
    val percent: Int,
    val isCharging: Boolean,
) {
    val isKnown: Boolean get() = percent in 0..100
}

enum class OcrBatteryAction { NORMAL, WARN_CHARGE, STOP_AUTO_OCR }

/**
 * Battery gate policy for OCR (feature F89):
 * - Unplugged battery below [WARN_PERCENT]: notify the user to charge.
 * - Unplugged battery at or below [STOP_PERCENT]: stop automatic OCR (manual
 *   OCR is left running).
 * - A plugged-in charger or unknown battery level never triggers warnings or stops.
 */
object OcrBatteryGate {

    const val WARN_PERCENT = 30
    const val STOP_PERCENT = 25

    fun actionFor(snapshot: OcrBatterySnapshot): OcrBatteryAction {
        if (!snapshot.isKnown || snapshot.isCharging) return OcrBatteryAction.NORMAL
        if (snapshot.percent <= STOP_PERCENT) return OcrBatteryAction.STOP_AUTO_OCR
        if (snapshot.percent < WARN_PERCENT) return OcrBatteryAction.WARN_CHARGE
        return OcrBatteryAction.NORMAL
    }

    /** True when automatic OCR must not (re)start right now because of the gate. */
    fun blocksAutoStart(snapshot: OcrBatterySnapshot, gateEnabled: Boolean): Boolean =
        gateEnabled && actionFor(snapshot) == OcrBatteryAction.STOP_AUTO_OCR

    /** Reads the sticky battery broadcast (no runtime permission, no INTERNET). */
    fun readSnapshot(context: Context): OcrBatterySnapshot {
        val intent = runCatching {
            context.applicationContext.registerReceiver(
                null,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            )
        }.getOrNull()
            ?: return OcrBatterySnapshot(percent = -1, isCharging = false)
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val percent = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val isCharging = plugged > 0 ||
            status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return OcrBatterySnapshot(percent = percent, isCharging = isCharging)
    }
}
