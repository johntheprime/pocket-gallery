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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketgallery.R
import com.pocketgallery.data.compress.OriginalsSummary
import com.pocketgallery.data.media.AllFilesAccess
import com.pocketgallery.ui.common.AppAlertDialog
import com.pocketgallery.ui.common.DockMetrics
import com.pocketgallery.ui.common.Format
import com.pocketgallery.ui.common.ReportScrollDirection
import com.pocketgallery.ui.common.SectionLabel
import com.pocketgallery.ui.common.VMFactory
import com.pocketgallery.ui.gallery.CompressEstimate
import com.pocketgallery.ui.gallery.CompressEstimator

/**
 * Compress hub ordered by the user's task:
 *
 *  1. Ways to compress (Manual → All → Conditions), with the condition
 *     configuration folded by default under its way and a short description.
 *  2. Compress action, with the last calculated summary shown immediately on
 *     open and a "Refresh" hint while the live figures update in place. No
 *     "Compress all" alternative once any condition is selected.
 *  3. Separate, clearly secondary area for removing kept originals (only when
 *     there are any, so the Compress page never leads with storage cleanup).
 *
 * While a batch runs only its progress card is shown; after it finishes the
 * primary action is replaced by "View originals" and a quiet "Open Photos" so
 * a stray tap cannot fall through into the gallery.
 */
@Composable
fun CompressScreen(
    app: Application,
    onChoosePhotos: () -> Unit,
    onOpenPhotos: () -> Unit,
    onOpenOriginals: () -> Unit = {},
    onBack: (() -> Unit)? = null,
    /** Forwarded scroll direction for the floating dock auto-hide policy. */
    onScrollDirection: (Int) -> Unit = {},
    modifier: Modifier = Modifier,
    vm: CompressViewModel = viewModel(factory = VMFactory.of { CompressViewModel(app) }),
) {
    val state by vm.state.collectAsState()
    val cachedSummary by vm.cachedSummary.collectAsState()
    val confirm by vm.confirm.collectAsState()
    val estimateLoading by vm.estimateLoading.collectAsState()
    val showEstimateProgress = rememberDelayedFlag(
        active = estimateLoading && confirm == null,
        delayMs = 120L,
    )
    val progress by vm.progress.collectAsState()
    val finished by vm.finished.collectAsState()
    val message by vm.message.collectAsState()
    val originals by vm.originals.collectAsState()
    val removeConfirm by vm.removeConfirm.collectAsState()
    val writeRequest by vm.writeRequest.collectAsState()
    val allFilesConfirm by vm.allFilesConfirm.collectAsState()
    val allFilesFallbackBatches by vm.allFilesFallbackBatches.collectAsState()
    val allFilesSettingsRequest by vm.allFilesSettingsRequest.collectAsState()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current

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

    // MANAGE_MEDIA settings have no result callback: re-probe on return.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) vm.onWriteAccessResume()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(allFilesSettingsRequest) {
        if (!allFilesSettingsRequest) return@LaunchedEffect
        vm.consumeAllFilesSettingsRequest()
        AllFilesAccess.openSettings(context)
    }

    if (allFilesConfirm) {
        AppAlertDialog(
            onDismissRequest = { vm.onAllFilesDialogResult(false) },
            title = { Text(stringResource(R.string.write_access_title)) },
            text = {
                if (allFilesFallbackBatches > 0) {
                    Text(stringResource(R.string.write_access_fallback_message, allFilesFallbackBatches))
                } else {
                    Text(stringResource(R.string.write_access_all_files_message))
                }
            },
            confirmButton = {
                if (allFilesFallbackBatches > 0) {
                    TextButton(onClick = vm::onAllFilesUseChunks) {
                        Text(stringResource(R.string.write_access_use_chunks))
                    }
                } else {
                    TextButton(onClick = { vm.onAllFilesDialogResult(true) }) {
                        Text(stringResource(R.string.write_access_grant_all_files))
                    }
                }
            },
            dismissButton = {
                Column(horizontalAlignment = Alignment.End) {
                    if (allFilesFallbackBatches > 0) {
                        TextButton(onClick = { vm.onAllFilesDialogResult(true) }) {
                            Text(stringResource(R.string.write_access_grant_all_files))
                        }
                    }
                    TextButton(onClick = { vm.onAllFilesDialogResult(false) }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            },
        )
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
    var conditionsExpanded by rememberSaveable { mutableStateOf(false) }
    val refreshing = state.refreshing && state.loaded
    val pattern = stringResource(R.string.month_pattern)
    val conditionNote = conditionSummary(state, pattern)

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
        val listState = rememberLazyListState()
        ReportScrollDirection(listState, onScrollDirection)
        LazyColumn(
            state = listState,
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
                    // 1. Three distinct ways: Manual → All (direct) → Conditions (folded).
                    val conditionsActive = state.filter.isCustom(state.minChars)
                    item { SectionLabel(stringResource(R.string.compress_section_ways)) }
                    item {
                        CompressWaysCard(
                            conditionsActive = conditionsActive,
                            conditionsExpanded = conditionsExpanded,
                            matchedCount = if (state.loaded) state.matched.size else null,
                            candidateCount = if (state.loaded) state.candidates.size else null,
                            conditionSummary = conditionNote,
                            onPickManual = onChoosePhotos,
                            onCompressAll = vm::requestCompressAll,
                            onToggleConditions = { conditionsExpanded = !conditionsExpanded },
                            conditions = {
                                if (phase == CompressPhase.Loading || phase == CompressPhase.Ready) {
                                    ConditionsPanel(
                                        state = state,
                                        onPickChars = vm::setCharsFilter,
                                        onClearMonths = vm::clearMonthFilter,
                                        onSelectAllMonths = vm::setMonthFilter,
                                        onToggleMonth = vm::toggleMonthFilter,
                                        onClearFolders = vm::clearFolderFilter,
                                        onSelectFolders = vm::setFolderFilter,
                                        onToggleFolder = vm::toggleFolderFilter,
                                        onReset = vm::resetFilter,
                                    )
                                }
                            },
                        )
                    }
                    // 2. Compress action: last calculated figures first, then live updates.
                    item {
                        DynamicSectionLabel(
                            text = stringResource(R.string.compress_section_action),
                            refreshing = refreshing,
                        )
                    }
                    when (phase) {
                        CompressPhase.Loading -> {
                            item {
                                val cached = cachedSummary?.takeIf {
                                    it.matchesConfig(state.targetKb, state.minChars)
                                }
                                if (cached != null) {
                                    CompressActionCard(
                                        data = CompressActionData(
                                            count = cached.matchedCount,
                                            estimate = CompressEstimate(
                                                count = cached.matchedCount,
                                                currentBytes = cached.matchedBytes,
                                                targetKb = cached.targetKb,
                                            ),
                                            recommended = true,
                                            note = stringResource(R.string.compress_hub_stale_hint),
                                            stale = true,
                                            actionsEnabled = false,
                                        ),
                                        onRefresh = vm::refresh,
                                        onCompress = vm::requestCompressMatched,
                                    )
                                } else {
                                    OverviewLoadingCard()
                                }
                            }
                        }
                        CompressPhase.Ready -> {
                            item {
                                val matchedEstimate = remember(state.matched, state.targetKb) {
                                    CompressEstimator.of(state.matched, state.targetKb)
                                }
                                val recommended = state.filter == CompressFilter(minChars = state.minChars)
                                val activeChars = state.filter.minChars
                                val note = when {
                                    state.matched.isEmpty() &&
                                        state.filter.months.isEmpty() &&
                                        state.filter.folders.isEmpty() &&
                                        activeChars != null ->
                                        stringResource(
                                            R.string.compress_hub_no_text_note,
                                            Format.count(activeChars),
                                        )
                                    state.matched.isEmpty() ->
                                        stringResource(R.string.compress_hub_no_match_note)
                                    recommended -> stringResource(
                                        R.string.compress_hub_recommended_note,
                                        Format.count(state.minChars),
                                    )
                                    else -> conditionNote
                                }
                                CompressActionCard(
                                    data = CompressActionData(
                                        count = state.matched.size,
                                        estimate = matchedEstimate,
                                        recommended = recommended,
                                        note = note,
                                    ),
                                    onRefresh = vm::refresh,
                                    onCompress = vm::requestCompressMatched,
                                )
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
                        CompressPhase.AllDone -> {
                            item { AllDoneCard() }
                        }
                        CompressPhase.Running -> Unit
                    }
                    // 3. The other side: removing kept originals, kept out of the
                    // main compression flow and shown only once backups exist.
                    if ((originals?.count ?: 0) > 0) {
                        item { SectionLabel(stringResource(R.string.compress_section_originals)) }
                        item {
                            OriginalsCard(
                                originals = originals,
                                onRemove = vm::requestRemoveOriginals,
                                onOpenOriginals = onOpenOriginals,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showEstimateProgress) {
        AppAlertDialog(
            onDismissRequest = vm::cancelEstimate,
            title = { Text(stringResource(R.string.compress_estimate_title)) },
            text = {
                Row(
                    Modifier.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.compress_estimate_calculating))
                }
            },
            confirmButton = {
                TextButton(onClick = vm::cancelEstimate) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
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

    if (removeConfirm) {
        val o = originals ?: OriginalsSummary()
        AppAlertDialog(
            onDismissRequest = vm::cancelRemoveOriginals,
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
                TextButton(onClick = vm::confirmRemoveOriginals) {
                    Text(
                        stringResource(R.string.compress_release_confirm),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = vm::cancelRemoveOriginals) {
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
