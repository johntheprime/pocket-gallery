package com.pocketgallery.ui.compress

import android.app.Activity
import android.app.Application
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketgallery.R
import com.pocketgallery.ui.common.AppAlertDialog
import com.pocketgallery.ui.common.Format
import com.pocketgallery.ui.common.VMFactory
import com.pocketgallery.ui.gallery.CompressEstimator

/**
 * Compress hub: one honest summary of the default text-heavy batch, extra
 * slices by month / folder / recognized-character threshold, cancelable
 * progress and the kept-originals card. Pushed from Settings with a back
 * arrow; as a tab it carries the Settings orb instead.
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

    Scaffold(
        modifier = modifier,
        topBar = {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .height(56.dp)
                        .padding(start = if (onBack != null) 4.dp else 16.dp, end = 10.dp),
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
                        stringResource(R.string.tab_compress),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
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
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 12.dp,
                bottom = 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                val candidates = state.candidates
                when {
                    progress != null -> {
                        val p = progress!!
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                    )
                                    Spacer(Modifier.size(10.dp))
                                    Text(
                                        if (p.cancelling) {
                                            stringResource(R.string.compress_stopping)
                                        } else {
                                            stringResource(
                                                R.string.compress_hub_compressing,
                                                Format.count(p.done),
                                                Format.count(p.total),
                                            )
                                        },
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                Spacer(Modifier.height(12.dp))
                                LinearProgressIndicator(
                                    progress = if (p.total > 0) p.done.toFloat() / p.total else 0f,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Spacer(Modifier.height(12.dp))
                                OutlinedButton(
                                    onClick = vm::cancelCompression,
                                    enabled = !p.cancelling,
                                ) {
                                    Text(
                                        stringResource(
                                            if (p.cancelling) R.string.compress_stopping
                                            else R.string.action_cancel,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                    finished != null && candidates.isEmpty() -> {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                Icon(
                                    Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(28.dp),
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    stringResource(
                                        R.string.compress_hub_done,
                                        Format.count(finished ?: 0),
                                    ),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    stringResource(R.string.compress_hub_safety),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(12.dp))
                                Button(onClick = onOpenPhotos) {
                                    Text(stringResource(R.string.compress_hub_open_photos))
                                }
                            }
                        }
                    }
                    candidates.isNotEmpty() -> {
                        val recommended = state.recommended
                        val offered = if (recommended.isNotEmpty()) recommended else candidates
                        val estimate = CompressEstimator.of(offered, state.targetKb)
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            ),
                        ) {
                            Column(Modifier.padding(16.dp)) {
                                Text(
                                    if (recommended.isNotEmpty()) {
                                        stringResource(
                                            R.string.compress_hub_recommended_title,
                                            Format.count(estimate.count),
                                        )
                                    } else {
                                        stringResource(
                                            R.string.compress_hub_title,
                                            Format.count(estimate.count),
                                        )
                                    },
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    if (recommended.isNotEmpty()) {
                                        stringResource(
                                            R.string.compress_hub_recommended_note,
                                            Format.count(state.minChars),
                                        )
                                    } else {
                                        stringResource(
                                            R.string.compress_hub_no_text_note,
                                            Format.count(state.minChars),
                                        )
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(16.dp))
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column {
                                        Text(
                                            stringResource(R.string.compress_hub_now),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            Format.bytes(estimate.currentBytes),
                                            style = MaterialTheme.typography.titleMedium,
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            stringResource(R.string.compress_hub_after),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            "≤ " + Format.bytes(estimate.targetCeilingBytes),
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    stringResource(
                                        R.string.compress_hub_target,
                                        state.targetKb,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    stringResource(R.string.compress_hub_safety),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (recommended.isNotEmpty()) {
                            Button(
                                onClick = vm::requestCompressRecommended,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp),
                                shape = RoundedCornerShape(25.dp),
                            ) {
                                Icon(Icons.Default.Compress, contentDescription = null)
                                Spacer(Modifier.size(8.dp))
                                Text(
                                    stringResource(
                                        R.string.compress_hub_compress_recommended,
                                        Format.count(estimate.count),
                                    ),
                                )
                            }
                            OutlinedButton(
                                onClick = vm::requestCompressAll,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp),
                                shape = RoundedCornerShape(23.dp),
                            ) {
                                Text(
                                    stringResource(
                                        R.string.compress_hub_compress_all,
                                        Format.count(candidates.size),
                                    ),
                                )
                            }
                        } else {
                            Button(
                                onClick = vm::requestCompressAll,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp),
                                shape = RoundedCornerShape(25.dp),
                            ) {
                                Icon(Icons.Default.Compress, contentDescription = null)
                                Spacer(Modifier.size(8.dp))
                                Text(
                                    stringResource(
                                        R.string.compress_estimate_lines,
                                        Format.count(estimate.count),
                                    ),
                                )
                            }
                        }
                        TextButton(
                            onClick = onChoosePhotos,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.compress_choose_photos))
                        }
                    }
                    else -> {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                Text(
                                    stringResource(R.string.compress_hub_all_done),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    stringResource(R.string.compress_hub_all_done_body),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            if (progress == null && state.candidates.isNotEmpty()) {
                item {
                    CharsThresholdCard(
                        minChars = state.minChars,
                        recommendedCount = state.recommended.size,
                        onPick = vm::setMinChars,
                    )
                }
                item {
                    MonthGroupsCard(
                        groups = state.months,
                        targetKb = state.targetKb,
                        onCompress = vm::requestCompressMonth,
                    )
                }
                item {
                    FolderGroupsCard(
                        groups = state.folders,
                        targetKb = state.targetKb,
                        onCompress = vm::requestCompressFolder,
                    )
                }
            }

            if (progress == null) {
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

/** Minimum recognized-character threshold for the recommended batch. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CharsThresholdCard(
    minChars: Int,
    recommendedCount: Int,
    onPick: (Int) -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.compress_options_chars_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    stringResource(R.string.compress_chars_value, Format.count(minChars)),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                stringResource(R.string.compress_options_chars_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CompressCandidates.CHAR_CHOICES.forEach { choice ->
                    FilterChip(
                        selected = minChars == choice,
                        onClick = { onPick(choice) },
                        label = {
                            Text(
                                stringResource(
                                    R.string.compress_chars_choice,
                                    Format.count(choice),
                                ),
                            )
                        },
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.compress_options_chars_result, Format.count(recommendedCount)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MonthGroupsCard(
    groups: List<CompressGroup>,
    targetKb: Int,
    onCompress: (String) -> Unit,
) {
    GroupCard(
        title = stringResource(R.string.compress_options_month_title),
        summary = stringResource(
            R.string.compress_options_group_summary,
            Format.count(groups.size),
            Format.count(groups.sumOf { it.photos.size }),
        ),
        expandedKey = "months",
    ) {
        val pattern = stringResource(R.string.month_pattern)
        groups.forEach { group ->
            GroupRow(
                primary = String.format(pattern, group.year, group.month),
                secondary = group.path,
                photos = group.photos,
                targetKb = targetKb,
                onCompress = { onCompress(group.key) },
            )
        }
    }
}

@Composable
private fun FolderGroupsCard(
    groups: List<CompressGroup>,
    targetKb: Int,
    onCompress: (String) -> Unit,
) {
    GroupCard(
        title = stringResource(R.string.compress_options_folder_title),
        summary = stringResource(
            R.string.compress_options_group_summary,
            Format.count(groups.size),
            Format.count(groups.sumOf { it.photos.size }),
        ),
        expandedKey = "folders",
    ) {
        groups.forEach { group ->
            GroupRow(
                primary = group.folder,
                secondary = group.path,
                photos = group.photos,
                targetKb = targetKb,
                onCompress = { onCompress(group.key) },
            )
        }
    }
}

@Composable
private fun GroupCard(
    title: String,
    summary: String,
    expandedKey: String,
    content: @Composable () -> Unit,
) {
    var expanded by rememberSaveable(expandedKey) { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (expanded) {
                content()
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

@Composable
private fun GroupRow(
    primary: String,
    secondary: String,
    photos: List<com.pocketgallery.data.db.entity.PhotoEntity>,
    targetKb: Int,
    onCompress: () -> Unit,
) {
    val estimate = remember(photos, targetKb) { CompressEstimator.of(photos, targetKb) }
    Column {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp)
                .height(1.dp)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    primary,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    secondary,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(
                        R.string.compress_group_meta,
                        Format.count(estimate.count),
                        Format.bytes(estimate.currentBytes),
                        Format.bytes(estimate.targetCeilingBytes),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onCompress) {
                Text(stringResource(R.string.action_compress))
            }
        }
    }
}

@Composable
private fun OriginalsCard(
    originals: com.pocketgallery.data.compress.OriginalsSummary,
    onRelease: () -> Unit,
    onOpenOriginals: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.compress_originals_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onOpenOriginals) {
                    Text(stringResource(R.string.compress_originals_view))
                }
            }
            Spacer(Modifier.height(2.dp))
            if (originals.count > 0) {
                Text(
                    stringResource(
                        R.string.compress_originals_meta,
                        Format.count(originals.count),
                        Format.bytes(originals.bytes),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                Text(
                    stringResource(R.string.compress_originals_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.compress_originals_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (originals.count > 0) {
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = onRelease,
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    shape = RoundedCornerShape(22.dp),
                ) {
                    Text(
                        stringResource(
                            R.string.compress_hub_release,
                            Format.bytes(originals.bytes),
                        ),
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.compress_release_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
