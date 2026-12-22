package com.pocketgallery.ui.settings

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Divider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.TextButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketgallery.R
import com.pocketgallery.data.media.MediaManageAccess
import com.pocketgallery.data.settings.AppLanguage
import com.pocketgallery.data.settings.ViewerAction
import com.pocketgallery.ui.common.ManageMediaPolicy
import com.pocketgallery.ui.common.VMFactory
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Settings (phase 2): folder blocklist. Compression target and backup
 * retention are shown now and take effect in phase 4.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    app: Application,
    onOpenRules: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    vm: SettingsViewModel = viewModel(factory = VMFactory.of { SettingsViewModel(app) }),
) {
    val state by vm.state.collectAsState()
    val syncState by vm.sync.collectAsState()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current
    var languageDialog by remember { mutableStateOf(false) }

    // Returning from the media-management page has no result callback.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) vm.refreshManageMedia()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(syncState.banner) {
        val banner = syncState.banner ?: return@LaunchedEffect
        val (msg, args) = banner.value
        // Sync results should not linger: dismiss after ~1 s.
        withTimeoutOrNull(1_000L) {
            snackbar.showSnackbar(
                context.getString(msg, *args.toTypedArray()),
                duration = SnackbarDuration.Short,
            )
        }
        // Shown once — returning to Settings must not replay it.
        vm.consumeSyncMessage()
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.tab_settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.Default.ArrowBack,
                            contentDescription = stringResource(R.string.action_cancel),
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            // --- language --------------------------------------------------
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_language)) },
                supportingContent = {
                    Text(stringResource(AppLanguage.fromTag(state.languageTag).labelRes()))
                },
                leadingContent = { Icon(Icons.Default.Language, contentDescription = null) },
                modifier = Modifier.clickable { languageDialog = true },
            )
            Divider()

            // --- indexing -------------------------------------------------
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_sync_now)) },
                supportingContent = { Text(stringResource(R.string.settings_sync_hint)) },
                leadingContent = { Icon(Icons.Default.Refresh, contentDescription = null) },
                trailingContent = {
                    if (syncState.running) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                },
                modifier = Modifier.clickable(enabled = !syncState.running) { vm.syncNow() },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_full_rescan)) },
                supportingContent = { Text(stringResource(R.string.settings_full_rescan_hint)) },
                leadingContent = { Icon(Icons.Default.Sync, contentDescription = null) },
                trailingContent = {
                    if (syncState.running) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                },
                modifier = Modifier.clickable(enabled = !syncState.running) { vm.fullRescan() },
            )
            Divider()

            // --- rules entry (moved out of the bottom navigation) ----------
            ListItem(
                headlineContent = { Text(stringResource(R.string.tab_rules)) },
                supportingContent = { Text(stringResource(R.string.settings_rules_hint)) },
                leadingContent = { Icon(Icons.Default.List, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onOpenRules),
            )

            // --- write access (compression + archive moves) --------------
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_manage_media_title)) },
                supportingContent = {
                    Text(
                        stringResource(
                            ManageMediaPolicy.settingsSummaryRes(state.manageMediaGranted),
                        ),
                    )
                },
                leadingContent = { Icon(Icons.Default.Security, contentDescription = null) },
                trailingContent = {
                    Icon(
                        if (state.manageMediaGranted) Icons.Default.Check else Icons.Default.ChevronRight,
                        contentDescription = null,
                    )
                },
                modifier = Modifier.clickable { MediaManageAccess.openSettings(context) },
            )
            Divider()

            // --- blocklist ------------------------------------------------
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Icon(Icons.Default.FolderOff, contentDescription = null)
                Text(
                    stringResource(R.string.settings_blocklist_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
            var input by remember(state.blocklistInput) {
                mutableStateOf(state.blocklistInput)
            }
            OutlinedTextField(
                value = input,
                onValueChange = {
                    input = it
                    vm.setInput(it)
                },
                label = { Text(stringResource(R.string.settings_blocklist_hint)) },
                isError = state.blocklistError,
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            )
            Button(
                onClick = vm::addBlocklistEntry,
                modifier = Modifier.padding(start = 16.dp, top = 8.dp),
            ) {
                Text(stringResource(R.string.settings_blocklist_add))
            }
            if (state.blocklist.isEmpty()) {
                Text(
                    stringResource(R.string.settings_blocklist_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, top = 8.dp),
                )
            } else {
                for (entry in state.blocklist) {
                    ListItem(
                        headlineContent = { Text(entry) },
                        trailingContent = {
                            IconButton(onClick = { vm.removeBlocklistEntry(entry) }) {
                                Icon(Icons.Default.Close, stringResource(R.string.action_cancel))
                            }
                        },
                    )
                }
            }

            Divider(Modifier.padding(vertical = 12.dp))

            // --- compression defaults (phase 4 consumes these) ------------
            Text(
                stringResource(R.string.settings_compress_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Text(
                stringResource(R.string.settings_compress_summary, state.compression.targetKb),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            var targetKb by remember(state.compression.targetKb) {
                mutableFloatStateOf(state.compression.targetKb.toFloat())
            }
            Slider(
                value = targetKb,
                onValueChange = { targetKb = it },
                onValueChangeFinished = { vm.setCompressionTargetKb(targetKb.toInt()) },
                valueRange = 40f..500f,
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            Divider(Modifier.padding(vertical = 12.dp))

            // --- background automation (round 10) -------------------------
            Text(
                stringResource(R.string.settings_automation_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_auto_ocr_title)) },
                supportingContent = { Text(stringResource(R.string.settings_auto_ocr_summary)) },
                trailingContent = {
                    androidx.compose.material3.Switch(
                        checked = state.automation.autoOcr,
                        onCheckedChange = vm::setAutoOcr,
                    )
                },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_auto_embed_title)) },
                supportingContent = { Text(stringResource(R.string.settings_auto_embed_summary)) },
                trailingContent = {
                    androidx.compose.material3.Switch(
                        checked = state.automation.autoEmbedIndex,
                        onCheckedChange = vm::setAutoEmbedIndex,
                    )
                },
            )
            androidx.compose.material3.TextButton(
                onClick = vm::rebuildEmbeddingIndex,
                modifier = Modifier.padding(horizontal = 8.dp),
            ) {
                Text(stringResource(R.string.settings_rebuild_embed_index))
            }
            Text(
                text = stringResource(R.string.settings_similar_threshold_title),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Text(
                text = stringResource(R.string.settings_similar_threshold_summary, state.similarMinScorePercent),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            var similarThreshold by remember(state.similarMinScorePercent) {
                mutableFloatStateOf(state.similarMinScorePercent.toFloat())
            }
            Slider(
                value = similarThreshold,
                onValueChange = { similarThreshold = it },
                onValueChangeFinished = { vm.setSimilarMinScorePercent(similarThreshold.toInt()) },
                valueRange = 50f..99f,
                steps = 48,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_auto_compress_title)) },
                supportingContent = { Text(stringResource(R.string.settings_auto_compress_summary)) },
                trailingContent = {
                    androidx.compose.material3.Switch(
                        checked = state.automation.autoCompress,
                        onCheckedChange = vm::setAutoCompress,
                    )
                },
            )
            if (state.automation.autoCompress) {
                Text(
                    stringResource(
                        R.string.settings_auto_compress_interval,
                        state.automation.autoCompressIntervalDays,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
                var intervalDays by remember(state.automation.autoCompressIntervalDays) {
                    mutableFloatStateOf(state.automation.autoCompressIntervalDays.toFloat())
                }
                Slider(
                    value = intervalDays,
                    onValueChange = { intervalDays = it },
                    onValueChangeFinished = { vm.setAutoCompressIntervalDays(intervalDays.toInt()) },
                    valueRange = 1f..30f,
                    steps = 28,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_auto_compress_run_now)) },
                supportingContent = { Text(stringResource(R.string.settings_auto_compress_run_now_hint)) },
                leadingContent = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                modifier = Modifier.clickable { vm.runAutoCompressNow() },
            )

            Divider(Modifier.padding(vertical = 12.dp))

            // --- viewer bottom-bar order ----------------------------------
            Text(
                stringResource(R.string.settings_viewer_actions_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Text(
                stringResource(R.string.settings_viewer_actions_summary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            state.viewerActionOrder.forEachIndexed { index, action ->
                val label = when (action) {
                    ViewerAction.NEIGHBORS -> stringResource(R.string.action_view_adjacent)
                    ViewerAction.SIMILAR -> stringResource(R.string.detail_find_similar)
                    ViewerAction.TEXT -> stringResource(R.string.text_tab)
                    ViewerAction.PROCESS -> stringResource(R.string.settings_viewer_action_process)
                    ViewerAction.ARCHIVE -> stringResource(R.string.action_archive)
                    ViewerAction.INFO -> stringResource(R.string.detail_info)
                }
                ListItem(
                    headlineContent = { Text(label) },
                    trailingContent = {
                        Row {
                            IconButton(
                                onClick = { vm.moveViewerAction(action, towardEnd = false) },
                                enabled = index > 0,
                            ) {
                                Icon(
                                    Icons.Default.ArrowUpward,
                                    stringResource(R.string.settings_viewer_action_up),
                                )
                            }
                            IconButton(
                                onClick = { vm.moveViewerAction(action, towardEnd = true) },
                                enabled = index < state.viewerActionOrder.lastIndex,
                            ) {
                                Icon(
                                    Icons.Default.ArrowDownward,
                                    stringResource(R.string.settings_viewer_action_down),
                                )
                            }
                        }
                    },
                )
            }

            Divider(Modifier.padding(vertical = 12.dp))

            // --- about ----------------------------------------------------
            Text(
                stringResource(R.string.settings_about),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Text(
                stringResource(
                    R.string.settings_about_body,
                    state.appVersion,
                    state.versionCode,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Text(
                stringResource(R.string.settings_about_author, state.author),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
            Text(
                stringResource(R.string.settings_about_project, state.projectUrl),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
            Text(
                stringResource(R.string.settings_about_built, state.buildDate),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
            Text(
                stringResource(R.string.settings_about_build_type, state.buildType),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
        }
    }

    if (languageDialog) {
        AlertDialog(
            onDismissRequest = { languageDialog = false },
            title = { Text(stringResource(R.string.settings_language)) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.settings_language_restart),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    for (lang in AppLanguage.entries) {
                        val label = stringResource(lang.labelRes())
                        ListItem(
                            headlineContent = { Text(label) },
                            leadingContent = {
                                RadioButton(
                                    selected = lang.tag == state.languageTag,
                                    onClick = null,
                                )
                            },
                            modifier = Modifier.clickable {
                                vm.setLanguage(lang)
                                languageDialog = false
                                context.findActivity()?.recreate()
                            },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { languageDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

private fun AppLanguage.labelRes(): Int = when (this) {
    AppLanguage.SYSTEM -> R.string.settings_language_system
    AppLanguage.ENGLISH -> R.string.settings_language_en
    AppLanguage.SIMPLIFIED_CHINESE -> R.string.settings_language_zh_cn
    AppLanguage.TRADITIONAL_CHINESE -> R.string.settings_language_zh_tw
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
