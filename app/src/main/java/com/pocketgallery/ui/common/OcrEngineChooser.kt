package com.pocketgallery.ui.common

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pocketgallery.R
import com.pocketgallery.data.ocr.OcrEngineChoice
import com.pocketgallery.data.ocr.OcrEngines

@StringRes
fun OcrEngineChoice.labelRes(): Int = when (this) {
    OcrEngineChoice.PADDLE -> R.string.ocr_engine_paddle_label
    OcrEngineChoice.MLKIT -> R.string.ocr_engine_mlkit_label
    OcrEngineChoice.MIUI -> R.string.ocr_engine_miui_label
}

@StringRes
fun OcrEngineChoice.shortLabelRes(): Int = when (this) {
    OcrEngineChoice.PADDLE -> R.string.ocr_engine_short_paddle
    OcrEngineChoice.MLKIT -> R.string.ocr_engine_short_mlkit
    OcrEngineChoice.MIUI -> R.string.ocr_engine_short_miui
}

@StringRes
fun OcrEngineChoice.summaryRes(): Int = when (this) {
    OcrEngineChoice.PADDLE -> R.string.ocr_engine_paddle_summary
    OcrEngineChoice.MLKIT -> R.string.ocr_engine_mlkit_summary
    OcrEngineChoice.MIUI -> R.string.ocr_engine_miui_summary
}

/** Selectable engine row shared by the settings sheet and the manual-OCR chooser. */
@Composable
fun OcrEngineOptionRow(
    choice: OcrEngineChoice,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(choice.labelRes()),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold
                        else androidx.compose.ui.text.font.FontWeight.Medium,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    stringResource(choice.summaryRes()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Icon(
                if (selected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                },
                modifier = Modifier
                    .padding(start = 10.dp)
                    .size(22.dp),
            )
        }
    }
}

/**
 * Engine picker for one-off manual OCR (viewer photo, gallery selection, or a
 * bulk re-run). Lists only engines available on this device, so MIUI system
 * OCR never appears on non-MIUI phones.
 */
@Composable
fun OcrEngineChooserDialog(
    title: String,
    onSelect: (OcrEngineChoice) -> Unit,
    onDismiss: () -> Unit,
    hint: String? = null,
    selected: OcrEngineChoice? = null,
) {
    val context = LocalContext.current
    val choices = remember(context) { OcrEngines.available(context) }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (!hint.isNullOrBlank()) {
                    Text(
                        hint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                choices.forEach { choice ->
                    OcrEngineOptionRow(
                        choice = choice,
                        selected = selected == choice,
                        onClick = { onSelect(choice) },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
