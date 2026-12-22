package com.pocketgallery.ui.compress

import android.app.Activity
import android.app.Application
import androidx.compose.animation.animateColorAsState
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketgallery.R
import com.pocketgallery.data.compress.OriginalsSummary
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.ui.common.AppAlertDialog
import com.pocketgallery.ui.common.DockMetrics
import com.pocketgallery.ui.common.Format
import com.pocketgallery.ui.common.SectionLabel
import com.pocketgallery.ui.common.SettingsCard
import com.pocketgallery.ui.common.SettingsRow
import com.pocketgallery.ui.common.TrailingChevron
import com.pocketgallery.ui.common.VMFactory
import com.pocketgallery.ui.gallery.CompressEstimate
import com.pocketgallery.ui.gallery.CompressEstimator

/**
 * Compress hub, organised as a calm, sectioned page in the Settings visual
 * language:
 *
 *  - Overview: one summary card (count, Now → After, savings, target, safety)
 *    that owns the primary recommended batch and the secondary "all" batch.
 *  - Batch options: the text-amount threshold card plus collapsible Month and
 *    Folder lists, each row a compact tonal Compress pill.
 *  - Storage & originals: one row to the kept-originals manager; releasing
 *    originals sits inside the card as a quiet outlined error action.
 *  - Hand-pick: a deliberate, separately labelled row at the bottom that opens
 *    Photos in selection mode, so the gallery is never one stray tap away
 *    from the primary actions.
 *
 * The running state shows only a progress card (progress, percent, Cancel and
 * a note that other tabs are safe), and the finished state replaces the
 * primary button with a tonal "View originals" and a quiet text "Open Photos"
 * so a lingering tap cannot fall through into the gallery.
 */
@Composable
fun CompressScreen(
    app: Application,
    onChoosePhotos: () -> Unit,
    onOpenPhotos: () -> Unit,
    onOpenOriginals: () -> Unit = {},
    onBack: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    vm: CompressViewModel = viewModel(factory = VMFactory.of { CompressViewModel(app) }),
) {
    val state by vm.state.collectAsState()
    val confirm by vm.confirm.collectAsState()
    val progress by vm.progress.collectAsState()
    val finished by vm.finished.collectAsState()
    val message by vm.message.collectAsState()
    val originals by vm.originals.collectAsState()
    val releaseConfirm by vm.releaseConfirm.collectAsState()
    val writeRequest by vm.writeRequest.collectAsState()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    val writeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result -> vm.onWriteRequestResult(result.resultCode == Activity.RESULT_OK) }

    LaunchedEffect(writeRequest) {
        writeRequest?.let { pending ->
            try {
                writeLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
            } catch (e: Exception) {
                vm.onWriteRequestResult(false)
            }
        }
    }

    LaunchedEffect(message) {
        val msg = message ?: return@LaunchedEffect
        snackbar.showSnackbar(context.resources.getString(msg.res, *msg.args.toTypedArray()))
        vm.consumeMessage()
    }

    val candidates = state.candidates
    val running = progress
    val done = running == null && finished != null && candidates.isEmpty()
    // As a tab the page must clear the floating dock; pushed from Settings
    // there is no dock and only a normal bottom margin is needed.
    val bottomClearance = if (onOpenSettings != null) DockMetrics.ContentClearance else 32.dp

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CompressTopBar(
                title = stringResource(R.string.tab_compress),
                onBack = onBack,
                onOpenSettings = onOpenSettings,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(top = 2.dp, bottom = bottomClearance),
        ) {
            when {
                running != null -> {
                    item { SectionLabel(stringResource(R.string.compress_section_progress)) }
                    item {
                        ProgressCard(progress = running, onCancel = vm::cancelCompression)
                    }
                }
                done -> {
                    item { SectionLabel(stringResource(R.string.compress_section_overview)) }
                    item {
                        DoneCard(
                            compressed = finished ?: 0,
                            originalsCount = originals.count,
                            onOpenOriginals = onOpenOriginals,
                            onOpenPhotos = onOpenPhotos,
                        )
                    }
                }
                candidates.isNotEmpty() -> {
                    item { SectionLabel(stringResource(R.string.compress_section_overview)) }
                    item {
                        val recommended = state.recommended
                        val offered = if (recommended.isNotEmpty()) recommended else candidates
                        val estimate = remember(offered, state.targetKb) {
                            CompressEstimator.of(offered, state.targetKb)
                        }
                        OverviewCard(
                            estimate = estimate,
                            recommended = recommended.isNotEmpty(),
                            showCompressAll = recommended.isNotEmpty() && candidates.size > estimate.count,
                            minChars = state.minChars,
                            targetKb = state.targetKb,
                            allCount = candidates.size,
                            onCompressRecommended = vm::requestCompressRecommended,
                            onCompressAll = vm::requestCompressAll,
                        )
                    }
                    item { SectionLabel(stringResource(R.string.compress_section_options)) }
                    item {
                        BatchOptionsCard(
                            state = state,
                            onPickThreshold = vm::setMinChars,
                            onCompressMonth = vm::requestCompressMonth,
                            onCompressFolder = vm::requestCompressFolder,
                        )
                    }
                    item { SectionLabel(stringResource(R.string.compress_section_storage)) }
                    item {
                        OriginalsCard(
                            originals = originals,
                            onRelease = vm::requestReleaseOriginals,
                            onOpenOriginals = onOpenOriginals,
                        )
                    }
                    item { SectionLabel(stringResource(R.string.compress_section_handpick)) }
                    item { HandPickCard(onChoosePhotos = onChoosePhotos) }
                }
                else -> {
                    item { SectionLabel(stringResource(R.string.compress_section_overview)) }
                    item { AllDoneCard() }
                    item { SectionLabel(stringResource(R.string.compress_section_storage)) }
                    item {
                        OriginalsCard(
                            originals = originals,
                            onRelease = vm::requestReleaseOriginals,
                            onOpenOriginals = onOpenOriginals,
                        )
                    }
                }
            }
        }
    }

    confirm?.let { estimate ->
        AppAlertDialog(
            onDismissRequest = vm::cancelConfirm,
            title = { Text(stringResource(R.string.compress_estimate_title)) },
            text = {
                Column {
                    Text(
                        stringResource(
                            R.string.compress_estimate_lines,
                            Format.count(estimate.count),
                        ),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(
                            R.string.compress_estimate_current,
                            Format.bytes(estimate.currentBytes),
                        ),
                    )
                    Text(
                        stringResource(
                            R.string.compress_estimate_ceiling,
                            estimate.targetKb,
                            Format.bytes(estimate.targetCeilingBytes),
                        ),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.compress_hub_safety),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = vm::confirmCompress) {
                    Text(stringResource(R.string.action_compress))
                }
            },
            dismissButton = {
                TextButton(onClick = vm::cancelConfirm) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (releaseConfirm) {
        val o = originals
        AppAlertDialog(
            onDismissRequest = vm::cancelReleaseOriginals,
            title = { Text(stringResource(R.string.compress_release_title)) },
            text = {
                Column {
                    Text(
                        stringResource(
                            R.string.compress_release_body,
                            Format.count(o.count),
                            Format.bytes(o.bytes),
                        ),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.compress_release_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = vm::confirmReleaseOriginals) {
                    Text(
                        stringResource(R.string.compress_release_confirm),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = vm::cancelReleaseOriginals) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun CompressTopBar(
    title: String,
    onBack: (() -> Unit)?,
    onOpenSettings: (() -> Unit)?,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(56.dp)
            .padding(start = if (onBack != null) 4.dp else 20.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.Default.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                )
            }
        }
        Text(
            title,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.weight(1f),
        )
        if (onOpenSettings != null) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onOpenSettings),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Default.Settings,
                        contentDescription = stringResource(R.string.tab_settings),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

/** Soft rounded icon tile shared by this screen's cards and rows. */
@Composable
private fun IconTile(
    icon: ImageVector,
    modifier: Modifier = Modifier.size(36.dp),
    iconSize: Dp = 20.dp,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    background: Color = MaterialTheme.colorScheme.surfaceVariant,
) {
    Box(
        modifier.background(background, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(iconSize))
    }
}

/** Standalone card surface matching the rounded, low-shadow look of Settings. */
@Composable
private fun CompressSurface(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 1.dp,
        tonalElevation = 0.dp,
        content = content,
    )
}

@Composable
private fun OverviewCard(
    estimate: CompressEstimate,
    recommended: Boolean,
    showCompressAll: Boolean,
    minChars: Int,
    targetKb: Int,
    allCount: Int,
    onCompressRecommended: () -> Unit,
    onCompressAll: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    CompressSurface {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(
                    icon = Icons.Default.Compress,
                    modifier = Modifier.size(42.dp),
                    iconSize = 22.dp,
                    tint = scheme.onPrimaryContainer,
                    background = scheme.primaryContainer.copy(alpha = 0.9f),
                )
                Column(
                    Modifier
                        .weight(1f)
                        .padding(start = 12.dp),
                ) {
                    Text(
                        text = if (recommended) {
                            stringResource(
                                R.string.compress_hub_recommended_title,
                                Format.count(estimate.count),
                            )
                        } else {
                            stringResource(R.string.compress_hub_title, Format.count(estimate.count))
                        },
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                    Text(
                        text = if (recommended) {
                            stringResource(
                                R.string.compress_hub_recommended_note,
                                Format.count(minChars),
                            )
                        } else {
                            stringResource(R.string.compress_hub_no_text_note, Format.count(minChars))
                        },
                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = scheme.surfaceVariant.copy(alpha = 0.55f),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Row(Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.compress_hub_now),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 0.8.sp,
                                ),
                                color = scheme.onSurfaceVariant,
                            )
                            Text(
                                Format.bytes(estimate.currentBytes),
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                stringResource(R.string.compress_hub_after),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 0.8.sp,
                                ),
                                color = scheme.onSurfaceVariant,
                            )
                            Text(
                                "≤ " + Format.bytes(estimate.targetCeilingBytes),
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = scheme.primary,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.compress_hub_target, targetKb),
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        if (estimate.expectedSavingBytes > 0) {
                            Text(
                                stringResource(
                                    R.string.compress_hub_saves,
                                    Format.bytes(estimate.expectedSavingBytes),
                                ),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = scheme.primary,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Button(
                onClick = if (recommended) onCompressRecommended else onCompressAll,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(25.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
            ) {
                Icon(
                    Icons.Default.Compress,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    if (recommended) {
                        stringResource(
                            R.string.compress_hub_compress_recommended,
                            Format.count(estimate.count),
                        )
                    } else {
                        stringResource(R.string.compress_estimate_lines, Format.count(estimate.count))
                    },
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (showCompressAll) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onCompressAll,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                    shape = RoundedCornerShape(23.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                ) {
                    Text(
                        stringResource(R.string.compress_hub_compress_all, Format.count(allCount)),
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Medium,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.compress_hub_safety),
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ProgressCard(
    progress: CompressViewModel.Progress,
    onCancel: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val fraction = if (progress.total > 0) {
        progress.done.toFloat() / progress.total
    } else {
        0f
    }
    CompressSurface {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(
                    icon = Icons.Default.Compress,
                    modifier = Modifier.size(42.dp),
                    iconSize = 22.dp,
                    tint = scheme.onPrimaryContainer,
                    background = scheme.primaryContainer.copy(alpha = 0.9f),
                )
                Column(
                    Modifier
                        .weight(1f)
                        .padding(start = 12.dp),
                ) {
                    Text(
                        if (progress.cancelling) {
                            stringResource(R.string.compress_stopping)
                        } else {
                            stringResource(
                                R.string.compress_hub_compressing,
                                Format.count(progress.done),
                                Format.count(progress.total),
                            )
                        },
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                    if (!progress.cancelling) {
                        Text(
                            "${(fraction * 100).toInt()}%",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
                if (!progress.cancelling) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.2.dp,
                        color = scheme.primary,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            LinearProgressIndicator(
                progress = fraction,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = scheme.primary,
                trackColor = scheme.surfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            OutlinedButton(
                onClick = onCancel,
                enabled = !progress.cancelling,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
                shape = RoundedCornerShape(23.dp),
            ) {
                Text(
                    stringResource(
                        if (progress.cancelling) R.string.compress_stopping
                        else R.string.action_cancel,
                    ),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(R.string.compress_hub_background_note),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun DoneCard(
    compressed: Int,
    originalsCount: Int,
    onOpenOriginals: () -> Unit,
    onOpenPhotos: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    CompressSurface {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(
                    icon = Icons.Default.CheckCircle,
                    modifier = Modifier.size(42.dp),
                    iconSize = 24.dp,
                    tint = scheme.onPrimaryContainer,
                    background = scheme.primaryContainer.copy(alpha = 0.9f),
                )
                Text(
                    stringResource(R.string.compress_hub_done, Format.count(compressed)),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(R.string.compress_hub_safety),
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            if (originalsCount > 0) {
                FilledTonalButton(
                    onClick = onOpenOriginals,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(24.dp),
                ) {
                    Text(
                        stringResource(R.string.compress_originals_view),
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }
                Spacer(Modifier.height(4.dp))
            }
            TextButton(
                onClick = onOpenPhotos,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text(
                    stringResource(R.string.compress_hub_open_photos),
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.primary,
                )
            }
        }
    }
}

@Composable
private fun AllDoneCard() {
    val scheme = MaterialTheme.colorScheme
    CompressSurface {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTile(
                icon = Icons.Default.CheckCircle,
                modifier = Modifier.size(42.dp),
                iconSize = 24.dp,
                tint = scheme.onPrimaryContainer,
                background = scheme.primaryContainer.copy(alpha = 0.9f),
            )
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 12.dp),
            ) {
                Text(
                    stringResource(R.string.compress_hub_all_done),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
                Text(
                    stringResource(R.string.compress_hub_all_done_body),
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

/** How the user wants to slice the eligible batch: one mode at a time. */
private enum class BatchMode { TEXT, MONTH, FOLDER }

/**
 * One organized card for choosing what to compress: a segmented switch
 * between text amount, month and folder, with only the active mode's controls
 * (threshold chips or the month/folder list) shown below it. This replaces
 * the three stacked collapsible cards so the options never compete or repeat.
 */
@Composable
private fun BatchOptionsCard(
    state: CompressHubState,
    onPickThreshold: (Int) -> Unit,
    onCompressMonth: (String) -> Unit,
    onCompressFolder: (String) -> Unit,
) {
    var modeName by rememberSaveable { mutableStateOf(BatchMode.TEXT.name) }
    val mode = BatchMode.valueOf(modeName)
    val scheme = MaterialTheme.colorScheme
    val pattern = stringResource(R.string.month_pattern)
    SettingsCard {
        Column(Modifier.fillMaxWidth()) {
            BatchModeSelector(
                mode = mode,
                onMode = { modeName = it.name },
                modifier = Modifier.padding(12.dp),
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(scheme.surfaceVariant),
            )
            when (mode) {
                BatchMode.TEXT -> ThresholdContent(
                    minChars = state.minChars,
                    recommendedCount = state.recommended.size,
                    onPick = onPickThreshold,
                )
                BatchMode.MONTH -> {
                    val photos = state.months.sumOf { it.photos.size }
                    BatchListHeader(
                        stringResource(
                            R.string.compress_options_group_summary,
                            Format.count(state.months.size),
                            Format.count(photos),
                        ),
                    )
                    state.months.forEach { group ->
                        GroupRow(
                            primary = String.format(pattern, group.year, group.month),
                            secondary = null,
                            photos = group.photos,
                            targetKb = state.targetKb,
                            onCompress = { onCompressMonth(group.key) },
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                }
                BatchMode.FOLDER -> {
                    val photos = state.folders.sumOf { it.photos.size }
                    BatchListHeader(
                        stringResource(
                            R.string.compress_options_group_summary,
                            Format.count(state.folders.size),
                            Format.count(photos),
                        ),
                    )
                    state.folders.forEach { group ->
                        GroupRow(
                            primary = group.folder,
                            secondary = group.path,
                            photos = group.photos,
                            targetKb = state.targetKb,
                            onCompress = { onCompressFolder(group.key) },
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }
        }
    }
}

/** Three-way segmented switch: text amount · by month · by folder. */
@Composable
private fun BatchModeSelector(
    mode: BatchMode,
    onMode: (BatchMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceVariant.copy(alpha = 0.65f))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        BatchMode.entries.forEach { m ->
            val selected = m == mode
            val bg by animateColorAsState(
                if (selected) scheme.surface else Color.Transparent,
                label = "batchModeBg",
            )
            val fg by animateColorAsState(
                if (selected) scheme.primary else scheme.onSurfaceVariant,
                label = "batchModeFg",
            )
            Box(
                Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(bg)
                    .clickable { onMode(m) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(
                        when (m) {
                            BatchMode.TEXT -> R.string.compress_mode_text
                            BatchMode.MONTH -> R.string.compress_mode_month
                            BatchMode.FOLDER -> R.string.compress_mode_folder
                        },
                    ),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = fg,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Text-amount mode: threshold value, explanation, crisp chips and result. */
@Composable
private fun ThresholdContent(
    minChars: Int,
    recommendedCount: Int,
    onPick: (Int) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.compress_options_chars_title),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                ),
                modifier = Modifier.weight(1f),
            )
            Text(
                stringResource(R.string.compress_chars_value, Format.count(minChars)),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = scheme.primary,
            )
        }
        Text(
            stringResource(R.string.compress_options_chars_note),
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CompressCandidates.CHAR_CHOICES.forEach { choice ->
                ThresholdChip(
                    label = stringResource(
                        R.string.compress_chars_choice,
                        Format.count(choice),
                    ),
                    selected = minChars == choice,
                    onClick = { onPick(choice) },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.compress_options_chars_result, Format.count(recommendedCount)),
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ThresholdChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier
            .height(34.dp)
            .clip(shape)
            .background(if (selected) scheme.primaryContainer else Color.Transparent)
            .border(
                width = 1.dp,
                color = if (selected) Color.Transparent else scheme.outline.copy(alpha = 0.55f),
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
            maxLines = 1,
        )
    }
}

@Composable
private fun BatchListHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun GroupRow(
    primary: String,
    secondary: String?,
    photos: List<PhotoEntity>,
    targetKb: Int,
    onCompress: () -> Unit,
) {
    val estimate = remember(photos, targetKb) { CompressEstimator.of(photos, targetKb) }
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp)
                .height(1.dp)
                .background(scheme.surfaceVariant),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    primary,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!secondary.isNullOrBlank()) {
                    Text(
                        secondary,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
                Text(
                    stringResource(
                        R.string.compress_group_meta,
                        Format.count(estimate.count),
                        Format.bytes(estimate.currentBytes),
                        Format.bytes(estimate.targetCeilingBytes),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            FilledTonalButton(
                onClick = onCompress,
                modifier = Modifier.height(38.dp),
                shape = RoundedCornerShape(19.dp),
                contentPadding = PaddingValues(horizontal = 14.dp),
            ) {
                Text(
                    stringResource(R.string.action_compress),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
            }
        }
    }
}

@Composable
private fun OriginalsCard(
    originals: OriginalsSummary,
    onRelease: () -> Unit,
    onOpenOriginals: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    SettingsCard {
        Column(Modifier.fillMaxWidth()) {
            SettingsRow(
                icon = Icons.Default.Restore,
                title = stringResource(R.string.compress_originals_title),
                subtitle = if (originals.count > 0) {
                    stringResource(
                        R.string.compress_originals_meta,
                        Format.count(originals.count),
                        Format.bytes(originals.bytes),
                    )
                } else {
                    stringResource(R.string.compress_originals_empty)
                },
                trailing = if (originals.count > 0) {
                    { TrailingChevron() }
                } else {
                    null
                },
                onClick = if (originals.count > 0) onOpenOriginals else null,
            )
            if (originals.count > 0) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 65.dp)
                        .height(1.dp)
                        .background(scheme.surfaceVariant),
                )
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Text(
                        stringResource(R.string.compress_originals_note),
                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                        color = scheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = onRelease,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp),
                        shape = RoundedCornerShape(22.dp),
                        border = BorderStroke(1.dp, scheme.error.copy(alpha = 0.5f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = scheme.error),
                        contentPadding = PaddingValues(horizontal = 14.dp),
                    ) {
                        Text(
                            stringResource(
                                R.string.compress_hub_release,
                                Format.bytes(originals.bytes),
                            ),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.compress_release_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/**
 * Deliberate, clearly labelled exit to Photos: one settings-style row in its
 * own section below the compression options, far from the primary buttons.
 */
@Composable
private fun HandPickCard(onChoosePhotos: () -> Unit) {
    SettingsCard {
        SettingsRow(
            icon = Icons.Default.PhotoLibrary,
            title = stringResource(R.string.compress_handpick_title),
            subtitle = stringResource(R.string.compress_handpick_subtitle),
            trailing = { TrailingChevron() },
            onClick = onChoosePhotos,
        )
    }
}
