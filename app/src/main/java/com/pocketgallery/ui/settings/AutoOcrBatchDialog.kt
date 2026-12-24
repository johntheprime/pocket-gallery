package com.pocketgallery.ui.settings

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pocketgallery.R
import com.pocketgallery.data.ocr.OcrBatchAdvice
import com.pocketgallery.data.ocr.OcrEngineChoice
import com.pocketgallery.data.ocr.OcrEngines
import com.pocketgallery.ui.common.AppAlertDialog
import com.pocketgallery.ui.common.OcrEngineOptionRow
import com.pocketgallery.ui.common.Format

/**
 * Reminder shown before enabling automatic OCR on a huge library: choose the
 * engine (default fast ML Kit vs. more accurate PaddleOCR) and note the power
 * cost with a >80% battery recommendation.
 */
@Composable
fun AutoOcrBatchDialog(
    photoCount: Int,
    selected: OcrEngineChoice,
    sheetContext: Context,
    onSelect: (OcrEngineChoice) -> Unit,
    onEnable: () -> Unit,
    onDismiss: () -> Unit,
) {
    val battery = remember { readBattery(sheetContext) }
    val chargingLabel = stringResource(
        if (battery.second) R.string.settings_auto_ocr_batch_charging
        else R.string.settings_auto_ocr_batch_not_charging,
    )
    val batteryText = if (battery.first >= 0) {
        stringResource(
            R.string.settings_auto_ocr_batch_battery,
            battery.first,
            chargingLabel,
        )
    } else {
        chargingLabel
    }
    val batterySufficient = OcrBatchAdvice.isBatterySufficient(battery.first)
    val choices = remember(sheetContext) { OcrEngines.available(sheetContext) }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_auto_ocr_batch_title)) },
        text = {
            CompositionLocalProvider(
                LocalContext provides sheetContext,
                LocalConfiguration provides sheetContext.resources.configuration,
            ) {
                Column {
                    Text(
                        stringResource(
                            R.string.settings_auto_ocr_batch_body,
                            Format.count(photoCount),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        batteryText,
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = if (batterySufficient) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                        ),
                        modifier = Modifier.padding(top = 6.dp, bottom = 8.dp),
                    )
                    choices.forEach { choice ->
                        OcrEngineOptionRow(
                            choice = choice,
                            selected = selected == choice,
                            onClick = { onSelect(choice) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onEnable) {
                Text(stringResource(R.string.settings_auto_ocr_batch_enable))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

/** Sticky battery broadcast: level percentage and whether a charger is connected. */
private fun readBattery(context: Context): Pair<Int, Boolean> {
    val intent = runCatching {
        context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }.getOrNull()
    val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
    val percent = if (level >= 0 && scale > 0) level * 100 / scale else -1
    val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
    return percent to (plugged != 0)
}
