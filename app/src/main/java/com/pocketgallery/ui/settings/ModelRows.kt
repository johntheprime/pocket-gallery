package com.pocketgallery.ui.settings

import android.content.Context
import android.content.res.Configuration
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pocketgallery.R
import com.pocketgallery.data.detection.YoloModelInfo
import com.pocketgallery.data.embedding.ClipModelInfo
import com.pocketgallery.ui.common.AppAlertDialog
import com.pocketgallery.ui.common.Format
import com.pocketgallery.ui.common.SettingsRow
import com.pocketgallery.ui.common.TrailingChevron
import kotlin.math.roundToInt

/**
 * Advanced rows + import/reset sheets for the two replaceable models
 * (MobileCLIP semantic embeddings and optional YOLO object detection), kept in
 * their own file so SettingsScreen stays focused on everyday controls.
 */
@Composable
fun SemanticModelRow(
    vm: SettingsViewModel,
    sheetContext: Context,
    sheetConfig: Configuration,
    dividerAbove: Boolean = true,
) {
    val info by vm.clipModelInfo.collectAsState()
    val importing by vm.clipImporting.collectAsState()
    var sheet by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            sheet = false
            vm.importClipModel(uri)
        }
    }
    SettingsRow(
        icon = Icons.Default.PhotoLibrary,
        title = stringResource(R.string.settings_clip_model_title),
        subtitle = clipModelSubtitle(info, importing),
        trailing = {
            if (importing) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            } else {
                TrailingChevron()
            }
        },
        onClick = { sheet = true },
        enabled = !importing,
        dividerAbove = dividerAbove,
    )
    if (sheet) {
        val currentInfo = info
        ModelImportSheet(
            title = stringResource(R.string.settings_clip_model_sheet_title),
            hint = stringResource(R.string.settings_clip_model_sheet_hint),
            summary = clipModelSubtitle(currentInfo, importing),
            importing = importing,
            importLabel = stringResource(R.string.settings_clip_model_import),
            importingLabel = stringResource(R.string.settings_clip_model_importing),
            resetLabel = stringResource(R.string.settings_clip_model_reset),
            showReset = currentInfo?.custom == true,
            onPick = {
                launcher.launch(
                    arrayOf(
                        "application/zip",
                        "application/x-zip-compressed",
                        "application/octet-stream",
                    ),
                )
            },
            onReset = {
                sheet = false
                confirmReset = true
            },
            onDismiss = { sheet = false },
            sheetContext = sheetContext,
            sheetConfig = sheetConfig,
        )
    }
    if (confirmReset) {
        ModelResetConfirm(
            title = stringResource(R.string.settings_clip_model_reset_confirm_title),
            body = stringResource(R.string.settings_clip_model_reset_confirm_body),
            action = stringResource(R.string.settings_clip_model_reset_action),
            onConfirm = {
                confirmReset = false
                vm.resetClipModel()
            },
            onDismiss = { confirmReset = false },
        )
    }
}

@Composable
fun ObjectModelRow(
    vm: SettingsViewModel,
    sheetContext: Context,
    sheetConfig: Configuration,
    dividerAbove: Boolean = true,
) {
    val info by vm.yoloModelInfo.collectAsState()
    val importing by vm.yoloImporting.collectAsState()
    val objectActive by vm.objectActive.collectAsState()
    val ocrActive by vm.ocrActive.collectAsState()
    val eligibility by vm.objectEligibility.collectAsState()
    val heavyLines by vm.objectHeavyTextLines.collectAsState()
    var heavyDraft by remember(heavyLines) { mutableFloatStateOf(heavyLines.toFloat()) }
    var sheet by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            sheet = false
            vm.importYoloModel(uri)
        }
    }
    SettingsRow(
        icon = Icons.Default.Search,
        title = stringResource(R.string.settings_yolo_model_title),
        subtitle = yoloModelSubtitle(info, importing),
        trailing = {
            if (importing) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            } else {
                TrailingChevron()
            }
        },
        onClick = { sheet = true },
        enabled = !importing,
        dividerAbove = dividerAbove,
    )
    if (sheet) {
        val currentInfo = info
        ModelImportSheet(
            title = stringResource(R.string.settings_yolo_model_sheet_title),
            hint = stringResource(R.string.settings_yolo_model_benefit),
            details = stringResource(R.string.settings_yolo_model_details_benefit) +
                "\n\n" +
                stringResource(R.string.settings_yolo_model_sheet_hint),
            summary = yoloModelSubtitle(currentInfo, importing),
            importing = importing,
            importLabel = stringResource(R.string.settings_yolo_model_import),
            importingLabel = stringResource(R.string.settings_yolo_model_importing),
            resetLabel = stringResource(R.string.settings_yolo_model_reset),
            showReset = currentInfo != null,
            onPick = {
                launcher.launch(
                    arrayOf(
                        "application/zip",
                        "application/x-zip-compressed",
                        "application/octet-stream",
                    ),
                )
            },
            onReset = {
                sheet = false
                confirmReset = true
            },
            onDismiss = { sheet = false },
            sheetContext = sheetContext,
            sheetConfig = sheetConfig,
            footer = if (currentInfo != null) {
                {
                    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        if (objectActive) {
                            Text(
                                stringResource(R.string.settings_yolo_detect_running),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 4.dp),
                            )
                            TextButton(
                                onClick = { vm.cancelObjectIndexing() },
                                enabled = !importing,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.settings_yolo_detect_stop))
                            }
                        } else {
                            Text(
                                stringResource(R.string.settings_yolo_auto_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                                val snapped = heavyDraft.roundToInt()
                                Text(
                                    if (snapped == 0) {
                                        stringResource(R.string.settings_yolo_heavy_threshold_off)
                                    } else {
                                        stringResource(
                                            R.string.settings_yolo_heavy_threshold_lines,
                                            snapped,
                                        )
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Slider(
                                    value = heavyDraft,
                                    onValueChange = { heavyDraft = it },
                                    onValueChangeFinished = {
                                        val value = heavyDraft.roundToInt()
                                        heavyDraft = value.toFloat()
                                        vm.setObjectHeavyTextLines(value)
                                    },
                                    valueRange = 0f..10f,
                                    steps = 9,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Text(
                                    stringResource(R.string.settings_yolo_heavy_threshold_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (eligibility.needsOcr > 0) {
                                Text(
                                    if (ocrActive) {
                                        stringResource(R.string.settings_yolo_ocr_running)
                                    } else {
                                        stringResource(
                                            R.string.settings_yolo_ocr_needed,
                                            Format.count(eligibility.needsOcr),
                                        )
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                                TextButton(
                                    onClick = { vm.runOcrForObjects() },
                                    enabled = !importing && !ocrActive,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(stringResource(R.string.settings_yolo_run_ocr))
                                }
                            }
                            if (eligibility.heavyText > 0) {
                                Text(
                                    stringResource(
                                        R.string.settings_yolo_heavy_skipped,
                                        Format.count(eligibility.heavyText),
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                            TextButton(
                                onClick = {
                                    sheet = false
                                    vm.startObjectIndexing()
                                },
                                enabled = !importing && eligibility.canStartAutomatic,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.settings_yolo_detect_start))
                            }
                        }
                    }
                }
            } else {
                null
            },
        )
    }
    if (confirmReset) {
        ModelResetConfirm(
            title = stringResource(R.string.settings_yolo_model_reset_confirm_title),
            body = stringResource(R.string.settings_yolo_model_reset_confirm_body),
            action = stringResource(R.string.settings_yolo_model_reset_action),
            onConfirm = {
                confirmReset = false
                vm.resetYoloModel()
            },
            onDismiss = { confirmReset = false },
        )
    }
}

@Composable
private fun clipModelSubtitle(info: ClipModelInfo?, importing: Boolean): String = when {
    importing -> stringResource(R.string.settings_clip_model_importing)
    info == null -> ""
    info.custom -> stringResource(
        R.string.settings_clip_model_summary_custom,
        info.label,
        info.dim,
        Format.bytes(info.imageBytes + info.textBytes + info.tokenizerBytes),
    )
    else -> stringResource(
        R.string.settings_clip_model_summary_bundled,
        info.label,
        info.dim,
    )
}

@Composable
private fun yoloModelSubtitle(info: YoloModelInfo?, importing: Boolean): String = when {
    importing -> stringResource(R.string.settings_yolo_model_importing)
    info == null -> stringResource(R.string.settings_yolo_model_summary_none)
    else -> stringResource(
        R.string.settings_yolo_model_summary_installed,
        info.label,
        info.labelsCount,
        Format.bytes(info.modelBytes),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelImportSheet(
    title: String,
    hint: String,
    summary: String,
    details: String? = null,
    importing: Boolean,
    importLabel: String,
    importingLabel: String,
    resetLabel: String,
    showReset: Boolean,
    onPick: () -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
    sheetContext: Context,
    sheetConfig: Configuration,
    footer: (@Composable () -> Unit)? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var detailsOpen by remember { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        CompositionLocalProvider(
            LocalContext provides sheetContext,
            LocalConfiguration provides sheetConfig,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                )
                Text(
                    hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(
                        top = 4.dp,
                        bottom = if (details == null) 12.dp else 2.dp,
                    ),
                )
                if (details != null) {
                    TextButton(
                        onClick = { detailsOpen = !detailsOpen },
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Text(
                            stringResource(
                                if (detailsOpen) R.string.settings_model_details_hide
                                else R.string.settings_model_details_show,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                        )
                        Spacer(Modifier.size(4.dp))
                        Icon(
                            if (detailsOpen) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    if (detailsOpen) {
                        Text(
                            details,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 12.dp),
                        )
                    }
                }
                if (summary.isNotBlank()) {
                    Text(
                        summary,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(bottom = 12.dp),
                    )
                }
                Button(
                    onClick = onPick,
                    enabled = !importing,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    if (importing) {
                        CircularProgressIndicator(
                            Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(Modifier.size(8.dp))
                    }
                    Text(if (importing) importingLabel else importLabel)
                }
                footer?.invoke()
                if (showReset) {
                    TextButton(
                        onClick = onReset,
                        enabled = !importing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                    ) {
                        Text(resetLabel)
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelResetConfirm(
    title: String,
    body: String,
    action: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(action) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}
