package com.pocketgallery.ui.detail

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pocketgallery.LocaleManager
import com.pocketgallery.R
import com.pocketgallery.data.db.entity.OcrLineEntity
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.ocr.OcrAttributionSummary
import com.pocketgallery.data.ocr.OcrComparison
import com.pocketgallery.data.ocr.OcrEngineAttribution
import com.pocketgallery.data.ocr.OcrEngineAttributionParser
import com.pocketgallery.data.ocr.OcrEngineChoice
import com.pocketgallery.data.ocr.OcrEngines
import com.pocketgallery.data.ocr.OcrPreview
import com.pocketgallery.ui.common.Format
import com.pocketgallery.ui.common.shortLabelRes

@Composable
private fun OcrEngineAttribution.displayLabel(): String {
    val base = choice?.let { stringResource(it.shortLabelRes()) } ?: rawToken
    val detail = when {
        customModel -> stringResource(R.string.ocr_custom_model_label)
        choice == OcrEngineChoice.PADDLE -> modelDetail
        choice == OcrEngineChoice.MLKIT -> modelDetail
        else -> null
    }
    return if (detail.isNullOrBlank() || detail == base) base else "$base · $detail"
}

@Composable
fun ocrEngineSummaryLabel(summary: OcrAttributionSummary): String = when (summary) {
    OcrAttributionSummary.None -> stringResource(R.string.ocr_info_no_ocr)
    is OcrAttributionSummary.Single -> summary.engine.displayLabel()
    is OcrAttributionSummary.Mixed -> {
        val labels = summary.engines.map { it.displayLabel() }
        stringResource(R.string.ocr_info_mixed_prefix, labels.joinToString(" + "))
    }
}

/** "OCR engine" row for the viewer's Photo info panel. */
@Composable
fun OcrInfoEngineRow(lines: List<OcrLineEntity>) {
    val summary = remember(lines) {
        OcrEngineAttributionParser.summarize(lines.map { it.engineVersion })
    }
    Row(Modifier.fillMaxWidth()) {
        Text(
            stringResource(R.string.ocr_info_engine_label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 12.dp),
        )
        Text(
            ocrEngineSummaryLabel(summary),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/**
 * Non-destructive comparison sheet: "Saved" pill plus one pill per available
 * engine. Engine previews are cached in [controller] for this photo and never
 * overwrite saved OCR until "Use this result" is tapped.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun OcrCompareSheet(
    photo: PhotoEntity,
    savedLines: List<OcrLineEntity>,
    controller: OcrCompareController,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val language = LocaleManager.language
    val sheetContext = remember(language, context) { LocaleManager.contextFor(context, language) }
    val sheetConfig = remember(sheetContext) { sheetContext.resources.configuration }
    val state by controller.state.collectAsState()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val available = remember(context) { OcrEngines.available(context) }
    val baselineTexts = remember(savedLines) { savedLines.map { it.text } }
    val savedSummary = remember(savedLines) {
        OcrEngineAttributionParser.summarize(savedLines.map { it.engineVersion })
    }

    LaunchedEffect(photo.id) {
        if (controller.state.value.selected == null && controller.state.value.previews.isEmpty()) {
            val savedChoice = (savedSummary as? OcrAttributionSummary.Single)?.engine?.choice
            val firstOther = available.firstOrNull { it != savedChoice } ?: available.firstOrNull()
            if (firstOther != null) controller.select(photo, firstOther)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        CompositionLocalProvider(
            LocalContext provides sheetContext,
            LocalConfiguration provides sheetConfig,
        ) {
            val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.86f).dp
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxHeight)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.ocr_compare_title),
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                        )
                        Text(
                            stringResource(R.string.ocr_compare_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    IconButton(onClick = onClose) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = stringResource(R.string.action_close),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))

                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    EnginePill(
                        label = stringResource(R.string.ocr_compare_saved_chip),
                        selected = state.selected == null,
                        cached = false,
                        onClick = { controller.selectSaved() },
                    )
                    available.forEach { choice ->
                        EnginePill(
                            label = stringResource(choice.shortLabelRes()),
                            selected = state.selected == choice,
                            cached = state.previews.containsKey(choice),
                            onClick = { controller.select(photo, choice) },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))

                val selectedChoice = state.selected
                val preview = selectedChoice?.let { state.previews[it] }
                val selectedDiff = remember(preview, baselineTexts) {
                    preview?.let { OcrComparison.compare(baselineTexts, it.lines) }
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = true)
                        .verticalScroll(rememberScrollState()),
                ) {
                    if (selectedChoice == null) {
                        SavedSummaryCard(linesCount = baselineTexts.size, chars = baselineTexts.sumOf { it.length })
                        Spacer(Modifier.height(8.dp))
                        if (baselineTexts.isEmpty()) {
                            EmptyTextMessage(stringResource(R.string.ocr_compare_no_text))
                        } else {
                            PlainLines(baselineTexts)
                        }
                    } else {
                        val label = stringResource(selectedChoice.shortLabelRes())
                        if (state.running == selectedChoice && preview == null) {
                            RunningBox(
                                runningText = stringResource(R.string.ocr_compare_running, label),
                                onCancel = controller::cancelRun,
                            )
                        } else if (state.failed == selectedChoice && preview == null) {
                            FailedBox(
                                message = stringResource(
                                    if (state.timedOut) R.string.ocr_compare_timeout
                                    else R.string.ocr_compare_failed,
                                    label,
                                ),
                                hint = if (selectedChoice == OcrEngineChoice.MIUI) {
                                    stringResource(R.string.ocr_compare_miui_root_hint)
                                } else {
                                    null
                                },
                                retryLabel = stringResource(R.string.ocr_compare_retry),
                                onRetry = { controller.select(photo, selectedChoice, forceRerun = true) },
                            )
                        } else if (preview != null && selectedDiff != null) {
                            val diff = selectedDiff
                            var highlightDiffs by remember(photo.id) { mutableStateOf(true) }
                            CandidateSummaryCard(
                                preview = preview,
                                engineLabel = preview.choice.shortLabelRes().let { stringResource(it) } +
                                    attributionModelSuffix(preview),
                                diff = diff,
                                running = state.running != null,
                                onRerun = { controller.select(photo, selectedChoice, forceRerun = true) },
                            )
                            Spacer(Modifier.height(8.dp))
                            if (preview.lines.isEmpty()) {
                                EmptyTextMessage(stringResource(R.string.ocr_compare_no_text))
                            } else {
                                if (diff.hasDifferences) {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 44.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable { highlightDiffs = !highlightDiffs },
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            stringResource(R.string.ocr_compare_highlight),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Switch(
                                            checked = highlightDiffs,
                                            onCheckedChange = { highlightDiffs = it },
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                }
                                DiffLines(
                                    lines = preview.lines,
                                    statuses = diff.statuses,
                                    highlight = highlightDiffs && diff.hasDifferences,
                                )
                                if (highlightDiffs && diff.missingLines.isNotEmpty()) {
                                    Text(
                                        stringResource(
                                            R.string.ocr_compare_missing_header,
                                            diff.missingLines.size,
                                        ),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                                    )
                                    diff.missingLines.forEach { text ->
                                        Text(
                                            text,
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                textDecoration = TextDecoration.LineThrough,
                                            ),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                val candidateText = remember(preview) {
                    preview?.let { OcrClipboard.allLines(it.lines) }.orEmpty()
                }
                val clipboard = LocalClipboardManager.current
                val copyToast = stringResource(R.string.ocr_copied)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            if (candidateText.isNotEmpty()) {
                                clipboard.setText(AnnotatedString(candidateText))
                                Toast.makeText(context, copyToast, Toast.LENGTH_SHORT).show()
                            }
                        },
                        enabled = candidateText.isNotEmpty(),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Default.ContentCopy, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.ocr_compare_copy), maxLines = 1)
                    }
                    if (selectedChoice != null) {
                        Button(
                            onClick = { controller.applySelected(photo) },
                            // Identical text has nothing to replace, so applying
                            // the same result as the saved version is unavailable.
                            enabled = preview != null &&
                                preview.lines.isNotEmpty() &&
                                selectedDiff?.hasDifferences == true &&
                                state.running == null &&
                                !state.applying,
                            modifier = Modifier.weight(1.5f).heightIn(min = 48.dp),
                        ) {
                            if (state.applying) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            } else {
                                Text(stringResource(R.string.ocr_compare_use_result), maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun attributionModelSuffix(preview: OcrPreview): String {
    val attr = remember(preview.engineVersion) {
        OcrEngineAttributionParser.fromVersion(preview.engineVersion)
    }
    if (attr.customModel) return ""
    val detail = attr.modelDetail ?: return ""
    return " · $detail"
}

@Composable
private fun EnginePill(
    label: String,
    selected: Boolean,
    cached: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        },
        modifier = Modifier
            .heightIn(min = 44.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
            )
            if (cached) {
                Spacer(Modifier.width(5.dp))
                Icon(
                    Icons.Default.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
private fun SavedSummaryCard(linesCount: Int, chars: Int) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(
                stringResource(R.string.ocr_compare_saved_chip),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            )
            Text(
                stringResource(R.string.ocr_compare_stats_lines_chars, linesCount, Format.count(chars)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}

@Composable
private fun CandidateSummaryCard(
    preview: OcrPreview,
    engineLabel: String,
    diff: OcrComparison.Result,
    running: Boolean,
    onRerun: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    engineLabel,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(onClick = onRerun, enabled = !running) {
                    Icon(
                        Icons.Default.Refresh,
                        contentDescription = stringResource(R.string.ocr_compare_rerun_cd),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            if (running) LinearProgressIndicator(Modifier.fillMaxWidth().padding(bottom = 6.dp))
            val meta = buildList {
                add(
                    stringResource(
                        R.string.ocr_compare_stats_lines_chars,
                        preview.lines.size,
                        Format.count(preview.lines.sumOf { it.length }),
                    ),
                )
                add(String.format(java.util.Locale.getDefault(), "%.1f s", preview.durationMs / 1000f))
                preview.averageConfidence?.let {
                    add(stringResource(R.string.ocr_compare_conf, (it * 100).toInt()))
                }
            }.joinToString(" · ")
            Text(
                meta,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                if (!diff.hasDifferences) {
                    stringResource(R.string.ocr_compare_diff_same)
                } else {
                    stringResource(
                        R.string.ocr_compare_diff_summary,
                        diff.similarityPercent,
                        diff.modifiedCount + diff.addedCount,
                        diff.missingLines.size,
                    )
                },
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = if (diff.hasDifferences) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.primary
                },
                modifier = Modifier.padding(top = 6.dp, bottom = 4.dp),
            )
        }
    }
}

@Composable
private fun PlainLines(lines: List<String>) {
    lines.forEach { line ->
        Text(
            line,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        )
    }
}

@Composable
private fun DiffLines(
    lines: List<String>,
    statuses: List<OcrComparison.LineStatus>,
    highlight: Boolean,
) {
    lines.forEachIndexed { index, line ->
        val changed = statuses.getOrNull(index) != OcrComparison.LineStatus.UNCHANGED
        Text(
            line,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp)
                .then(
                    if (highlight && changed) {
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    } else {
                        Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    },
                ),
        )
    }
}

@Composable
private fun EmptyTextMessage(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
    )
}

@Composable
private fun RunningBox(runningText: String, onCancel: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp)
        Spacer(Modifier.height(12.dp))
        Text(runningText, style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = onCancel, modifier = Modifier.padding(top = 4.dp)) {
            Text(stringResource(R.string.action_cancel))
        }
    }
}

@Composable
private fun FailedBox(
    message: String,
    retryLabel: String,
    onRetry: () -> Unit,
    hint: String? = null,
) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
        if (!hint.isNullOrBlank()) {
            Text(
                hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp, start = 12.dp, end = 12.dp),
            )
        }
        TextButton(onClick = onRetry, modifier = Modifier.padding(top = 8.dp)) {
            Text(retryLabel)
        }
    }
}
