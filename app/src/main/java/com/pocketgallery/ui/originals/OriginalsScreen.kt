package com.pocketgallery.ui.originals

import android.app.Activity
import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketgallery.R
import com.pocketgallery.data.media.AllFilesAccess
import com.pocketgallery.ui.common.Format
import com.pocketgallery.ui.common.AppAlertDialog
import com.pocketgallery.ui.common.VMFactory
import com.pocketgallery.ui.gallery.PhotoCell

/**
 * Originals manager (entered from Compress hub or Settings): view kept backup
 * originals, group by month / year / folder, select whole groups, restore in
 * one batch (no-op for non-compressed or unlinked) or delete selected backups
 * after one confirmation. Compressed photos themselves are never touched.
 */
@Composable
fun OriginalsScreen(
    app: Application,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    vm: OriginalsViewModel = viewModel(factory = VMFactory.of { OriginalsViewModel(app) }),
) {
    val state by vm.state.collectAsState()
    val gridColumns by vm.gridColumns.collectAsState()
    val writeRequest by vm.writeRequest.collectAsState()
    val allFilesConfirm by vm.allFilesConfirm.collectAsState()
    val allFilesFallbackBatches by vm.allFilesFallbackBatches.collectAsState()
    val allFilesSettingsRequest by vm.allFilesSettingsRequest.collectAsState()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current
    var deleteConfirm by remember { mutableStateOf(false) }

    val writeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result -> vm.onWriteResult(result.resultCode == Activity.RESULT_OK) }

    LaunchedEffect(writeRequest) {
        writeRequest?.let { pending ->
            try {
                writeLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
            } catch (e: Exception) {
                vm.onWriteResult(false)
            }
        }
    }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(
            context.resources.getString(message.res, *message.args.toTypedArray()),
        )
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

    BackHandler(enabled = state.selection.isNotEmpty()) {
        vm.clearSelection()
    }

    val groups = remember(state.entries, state.grouping) {
        OriginalGroups.group(state.entries, state.grouping)
    }
    val allSelected = state.entries.isNotEmpty() &&
        state.entries.all { it.backupId in state.selection }
    val selectedEntries = state.entries.filter { it.backupId in state.selection }
    val selectedBytes = selectedEntries.sumOf { it.bytes }
    val density = LocalDensity.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val thumbSizePx = remember(gridColumns, screenWidthDp, density) {
        with(density) { (screenWidthDp.toFloat() / gridColumns).dp.roundToPx() }
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Surface(color = MaterialTheme.colorScheme.background) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .height(56.dp)
                        .padding(start = 4.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.Default.ArrowBack,
                            contentDescription = stringResource(R.string.action_cancel),
                        )
                    }
                    Text(
                        stringResource(R.string.compress_originals_title),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    if (state.entries.isNotEmpty()) {
                        TextButton(onClick = vm::toggleSelectAll) {
                            Text(
                                stringResource(
                                    if (allSelected) R.string.action_clear_selection
                                    else R.string.action_select_all,
                                ),
                            )
                        }
                    }
                }
            }
        },
        bottomBar = {
            if (state.entries.isNotEmpty() || state.working != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 8.dp,
                    tonalElevation = 0.dp,
                ) {
                    Column(Modifier.navigationBarsPadding()) {
                        state.working?.let { progress ->
                            Column(
                                Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    stringResource(
                                        R.string.originals_working,
                                        Format.count(progress.done),
                                        Format.count(progress.total),
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(4.dp))
                                LinearProgressIndicator(
                                    progress = if (progress.total > 0) {
                                        progress.done.toFloat() / progress.total
                                    } else {
                                        0f
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(3.dp),
                                )
                            }
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilledTonalButton(
                                onClick = vm::requestRestore,
                                enabled = state.selection.isNotEmpty() && state.working == null,
                                shape = RoundedCornerShape(24.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp),
                            ) {
                                Icon(
                                    Icons.Default.Restore,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    stringResource(
                                        R.string.originals_restore_selected,
                                        Format.count(state.selection.size),
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Button(
                                onClick = { deleteConfirm = true },
                                enabled = state.selection.isNotEmpty() && state.working == null,
                                shape = RoundedCornerShape(24.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp),
                            ) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    stringResource(
                                        R.string.originals_delete_selected,
                                        Format.count(state.selection.size),
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (state.entries.isEmpty()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    Icons.Default.PhotoLibrary,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(44.dp),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.compress_originals_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            val monthPattern = stringResource(R.string.month_pattern)
            LazyVerticalGrid(
                columns = GridCells.Fixed(gridColumns),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                item(key = "summary", span = { GridItemSpan(maxLineSpan) }) {
                    val totalBytes = state.entries.sumOf { it.bytes }
                    Text(
                        stringResource(
                            R.string.compress_originals_meta,
                            Format.count(state.entries.size),
                            Format.bytes(totalBytes),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 4.dp),
                    )
                }
                item(key = "grouping", span = { GridItemSpan(maxLineSpan) }) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        GroupingChip(
                            label = stringResource(R.string.originals_group_month),
                            selected = state.grouping == OriginalGrouping.MONTH,
                            onClick = { vm.setGrouping(OriginalGrouping.MONTH) },
                        )
                        GroupingChip(
                            label = stringResource(R.string.originals_group_year),
                            selected = state.grouping == OriginalGrouping.YEAR,
                            onClick = { vm.setGrouping(OriginalGrouping.YEAR) },
                        )
                        GroupingChip(
                            label = stringResource(R.string.originals_group_folder),
                            selected = state.grouping == OriginalGrouping.FOLDER,
                            onClick = { vm.setGrouping(OriginalGrouping.FOLDER) },
                        )
                    }
                }
                groups.forEach { group ->
                    item(key = group.key, span = { GridItemSpan(maxLineSpan) }) {
                        val groupSelected = group.entries.isNotEmpty() &&
                            group.entries.all { it.backupId in state.selection }
                        val title = when (state.grouping) {
                            OriginalGrouping.MONTH -> String.format(
                                monthPattern,
                                group.year,
                                group.month,
                            )
                            OriginalGrouping.YEAR -> group.year.toString()
                            OriginalGrouping.FOLDER -> group.folder
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { vm.toggleGroup(group.ids) }
                                .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                if (state.grouping == OriginalGrouping.FOLDER) {
                                    val path = group.entries.firstOrNull()?.folderPath.orEmpty()
                                    if (path.isNotBlank()) {
                                        Text(
                                            path,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            Text(
                                stringResource(
                                    R.string.originals_group_meta,
                                    Format.count(group.entries.size),
                                    Format.bytes(group.bytes),
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(8.dp))
                            Icon(
                                if (groupSelected) Icons.Default.CheckCircle
                                else Icons.Default.RadioButtonUnchecked,
                                contentDescription = null,
                                tint = if (groupSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                },
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    items(group.entries, key = { it.backupId }) { entry ->
                        PhotoCell(
                            photo = entry.backup,
                            selected = entry.backupId in state.selection,
                            onClick = { vm.toggleItem(entry.backupId) },
                            thumbSizePx = thumbSizePx,
                        )
                    }
                }
            }
        }
    }

    if (deleteConfirm) {
        AppAlertDialog(
            onDismissRequest = { deleteConfirm = false },
            title = { Text(stringResource(R.string.originals_delete_confirm_title)) },
            text = {
                Column {
                    Text(
                        stringResource(
                            R.string.originals_delete_confirm_body,
                            Format.count(selectedEntries.size),
                            Format.bytes(selectedBytes),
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
                TextButton(onClick = {
                    deleteConfirm = false
                    vm.confirmDiscard()
                }) {
                    Text(
                        stringResource(R.string.originals_delete_confirm),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun GroupingChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.9f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
        },
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick),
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
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}
