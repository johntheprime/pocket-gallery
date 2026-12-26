package com.pocketgallery.ui.compress

import android.app.Activity
import android.app.Application
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketgallery.R
import com.pocketgallery.data.compress.OriginalsSummary
import com.pocketgallery.ui.common.AppAlertDialog
import com.pocketgallery.ui.common.DockMetrics
import com.pocketgallery.ui.common.Format
import com.pocketgallery.ui.common.SectionLabel
import com.pocketgallery.ui.common.VMFactory
import com.pocketgallery.ui.gallery.CompressEstimator

/**
 * Compress hub in the calm, sectioned Settings visual language:
 *
 *  - Storage & originals and Hand-pick: fast static cards painted first so
 *    the page is useful before candidate scanning finishes.
 *  - Overview and Match conditions: dynamic candidate cards in the lower half;
 *    previous values stay visible with a refreshing pill while recalculating,
 *    and the first load shows a stable placeholder instead of flashing states.
 *
 * While a batch runs only its progress card is shown (with Cancel and a note
 * that other tabs are safe); after it finishes the primary action is replaced
 * by "View originals" and a quiet "Open Photos" so a stray tap cannot fall
 * through into the gallery.
 */
@Composable
fun CompressScreen(
    app: Application,
    onChoosePhotos: () -> Unit,
    onOpenPhotos: () -> Unit,
    onOpenOriginals: () -> Unit = {},
    onBack: (() -> Unit)? = null,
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
    val phase = compressPhase(
        running = running != null,
        finished = finished,
        loaded = state.loaded,
        candidateCount = candidates.size,
    )
    // As a tab the page must clear the floating dock; pushed from Settings
    // there is no dock and only a normal bottom margin is needed.
    val bottomClearance = if (onBack == null) DockMetrics.ContentClearance else 32.dp

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CompressTopBar(
                title = stringResource(R.string.tab_compress),
                onBack = onBack,
            )
        },
        snackbarHost = {
            // As a root tab the floating dock overlaps this Scaffold, so lift
            // messages clear of it; pushed from Settings there is no dock.
            SnackbarHost(
                snackbar,
                modifier = Modifier.padding(
                    bottom = DockMetrics.snackbarLift(dockVisible = onBack == null),
                ),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(top = 2.dp, bottom = bottomClearance),
        ) {
            when (phase) {
                CompressPhase.Running -> {
                    item { SectionLabel(stringResource(R.string.compress_section_progress)) }
                    item {
                        if (running != null) {
                            ProgressCard(
                                progress = running,
                                onCancel = vm::cancelCompression,
                            )
                        }
                    }
                }
                else -> {
                    // Static cards (fast queries, no candidate scanning) paint
                    // first so the page is useful immediately.
                    item { SectionLabel(stringResource(R.string.compress_section_storage)) }
                    item {
                        OriginalsCard(
                            originals = originals,
                            onRelease = vm::requestReleaseOriginals,
                            onOpenOriginals = onOpenOriginals,
                        )
                    }
                    if (phase != CompressPhase.Done) {
                        item { SectionLabel(stringResource(R.string.compress_section_handpick)) }
                        item { HandPickCard(onChoosePhotos = onChoosePhotos) }
                    }
                    // Dynamic cards sit below the static region; stale values
                    // stay visible with a refreshing pill while recalculating.
                    item {
                        DynamicSectionLabel(
                            text = stringResource(R.string.compress_section_overview),
                            refreshing = state.refreshing && state.loaded,
                        )
                    }
                    when (phase) {
                        CompressPhase.Loading, CompressPhase.AllDone -> {
                            item {
                                if (phase == CompressPhase.Loading) OverviewLoadingCard()
                                else AllDoneCard()
                            }
                        }
                        CompressPhase.Done -> {
                            item {
                                DoneCard(
                                    compressed = finished ?: 0,
                                    originalsCount = originals?.count ?: 0,
                                    onOpenOriginals = onOpenOriginals,
                                    onOpenPhotos = onOpenPhotos,
                                )
                            }
                        }
                        CompressPhase.Ready -> {
                            item {
                                val estimate = remember(state.matched, state.targetKb) {
                                    CompressEstimator.of(state.matched, state.targetKb)
                                }
                                OverviewCard(
                                    state = state,
                                    estimate = estimate,
                                    onCompressMatched = vm::requestCompressMatched,
                                    onCompressAll = vm::requestCompressAll,
                                )
                            }
                        }
                        CompressPhase.Running -> Unit
                    }
                    if (phase == CompressPhase.Loading || phase == CompressPhase.Ready) {
                        item {
                            DynamicSectionLabel(
                                text = stringResource(R.string.compress_section_conditions),
                                refreshing = state.refreshing && state.loaded,
                            )
                        }
                        item {
                            ConditionsCard(
                                state = state,
                                onPickChars = vm::setCharsFilter,
                                onClearMonths = vm::clearMonthFilter,
                                onToggleMonth = vm::toggleMonthFilter,
                                onClearFolders = vm::clearFolderFilter,
                                onToggleFolder = vm::toggleFolderFilter,
                                onReset = vm::resetFilter,
                            )
                        }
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
        val o = originals ?: OriginalsSummary()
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
) {
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(56.dp)
            .padding(start = if (onBack != null) 4.dp else 20.dp, end = 16.dp),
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
    }
}
