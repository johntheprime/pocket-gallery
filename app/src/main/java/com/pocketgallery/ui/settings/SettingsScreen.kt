package com.pocketgallery.ui.settings

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import com.pocketgallery.data.media.MediaManageAccess
import com.pocketgallery.data.settings.AppLanguage
import com.pocketgallery.ui.common.ManageMediaPolicy
import com.pocketgallery.ui.common.VMFactory
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Settings (F49): a pushed, grouped single LazyColumn. Everyday controls are
 * visible; rebuilds live under Advanced; Rules and automation scheduling are
 * gone.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    app: Application,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    vm: SettingsViewModel = viewModel(factory = VMFactory.of { SettingsViewModel(app) }),
) {
    val state by vm.state.collectAsState()
    val syncState by vm.sync.collectAsState()
    val rebuilding by vm.rebuilding.collectAsState()
    val originals by vm.originals.collectAsState()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current
    var languageDialog by remember { mutableStateOf(false) }
    var showFolders by rememberSaveable { mutableStateOf(false) }
    var rescanConfirm by remember { mutableStateOf(false) }
    var rebuildConfirm by remember { mutableStateOf(false) }
    var releaseConfirm by remember { mutableStateOf(false) }
    var advancedExpanded by rememberSaveable { mutableStateOf(false) }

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
        withTimeoutOrNull(1_000L) {
            snackbar.showSnackbar(
                context.getString(msg, *args.toTypedArray()),
                duration = SnackbarDuration.Short,
            )
        }
        vm.consumeSyncMessage()
    }

    if (showFolders) {
        BackHandler { showFolders = false }
        FoldersScreen(
            state = state,
            onBack = { showFolders = false },
            onInput = vm::setInput,
            onAdd = vm::addBlocklistEntry,
            onRemove = vm::removeBlocklistEntry,
            modifier = modifier,
        )
        return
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
        LazyColumn(
            Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 4.dp,
                bottom = 28.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { SectionLabel(stringResource(R.string.settings_section_library)) }
            item {
                SettingsGroup {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.settings_sync_now)) },
                        supportingContent = { Text(stringResource(R.string.settings_sync_hint)) },
                        leadingContent = { Icon(Icons.Default.Refresh, null) },
                        trailingContent = {
                            if (syncState.running) {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.ChevronRight, null)
                            }
                        },
                        modifier = Modifier.clickable(enabled = !syncState.running) { vm.syncNow() },
                    )
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.settings_full_rescan)) },
                        supportingContent = { Text(stringResource(R.string.settings_full_rescan_hint)) },
                        leadingContent = { Icon(Icons.Default.Sync, null) },
                        trailingContent = { Icon(Icons.Default.ChevronRight, null) },
                        modifier = Modifier.clickable(enabled = !syncState.running) {
                            rescanConfirm = true
                        },
                    )
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.settings_folders_title)) },
                        supportingContent = {
                            Text(
                                stringResource(
                                    R.string.settings_folders_summary,
                                    state.blocklist.size,
                                ),
                            )
                        },
                        leadingContent = { Icon(Icons.Default.FolderOff, null) },
                        trailingContent = { Icon(Icons.Default.ChevronRight, null) },
                        modifier = Modifier.clickable { showFolders = true },
                    )
                }
            }

            item { SectionLabel(stringResource(R.string.settings_section_indexing)) }
            item {
                SettingsGroup {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.settings_auto_ocr_title)) },
                        supportingContent = { Text(stringResource(R.string.settings_auto_ocr_summary)) },
                        leadingContent = { Icon(Icons.Default.TextSnippet, null) },
                        trailingContent = {
                            Switch(
                                checked = state.automation.autoOcr,
                                onCheckedChange = vm::setAutoOcr,
                            )
                        },
                    )
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.settings_auto_embed_title)) },
                        supportingContent = { Text(stringResource(R.string.settings_auto_embed_summary)) },
                        leadingContent = { Icon(Icons.Default.PhotoLibrary, null) },
                        trailingContent = {
                            Switch(
                                checked = state.automation.autoEmbedIndex,
                                onCheckedChange = vm::setAutoEmbedIndex,
                            )
                        },
                    )
                }
            }

            item { SectionLabel(stringResource(R.string.settings_section_compression)) }
            item {
                SettingsGroup {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.settings_compress_title),
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                stringResource(R.string.settings_compress_value, state.compression.targetKb),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        var targetKb by remember(state.compression.targetKb) {
                            mutableFloatStateOf(state.compression.targetKb.toFloat())
                        }
                        Slider(
                            value = targetKb,
                            onValueChange = { targetKb = it },
                            onValueChangeFinished = { vm.setCompressionTargetKb(targetKb.toInt()) },
                            valueRange = 40f..500f,
                            steps = 45,
                        )
                        Text(
                            stringResource(R.string.settings_compress_summary, state.compression.targetKb),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item {
                SafetyCard(originals = originals, onRelease = { releaseConfirm = true })
            }

            item { SectionLabel(stringResource(R.string.settings_section_appearance)) }
            item {
                SettingsGroup {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.settings_language)) },
                        supportingContent = {
                            Text(stringResource(AppLanguage.fromTag(state.languageTag).labelRes()))
                        },
                        leadingContent = { Icon(Icons.Default.Language, null) },
                        trailingContent = { Icon(Icons.Default.ChevronRight, null) },
                        modifier = Modifier.clickable { languageDialog = true },
                    )
                }
            }

            item { SectionLabel(stringResource(R.string.settings_section_permissions)) }
            item {
                SettingsGroup {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.settings_manage_media_title)) },
                        supportingContent = {
                            Text(
                                stringResource(
                                    ManageMediaPolicy.settingsSummaryRes(state.manageMediaGranted),
                                ),
                            )
                        },
                        leadingContent = { Icon(Icons.Default.Lock, null) },
                        trailingContent = {
                            Icon(
                                if (state.manageMediaGranted) Icons.Default.Check
                                else Icons.Default.ChevronRight,
                                contentDescription = null,
                            )
                        },
                        modifier = Modifier.clickable { MediaManageAccess.openSettings(context) },
                    )
                }
            }

            item {
                SettingsGroup {
                    ListItem(
                        headlineContent = {
                            Text(stringResource(R.string.settings_section_advanced))
                        },
                        leadingContent = {
                            Icon(
                                if (advancedExpanded) Icons.Default.ExpandLess
                                else Icons.Default.ExpandMore,
                                contentDescription = null,
                            )
                        },
                        modifier = Modifier.clickable { advancedExpanded = !advancedExpanded },
                    )
                    if (advancedExpanded) {
                        ListItem(
                            headlineContent = {
                                Text(stringResource(R.string.settings_rebuild_embed_index))
                            },
                            supportingContent = {
                                Text(
                                    if (rebuilding) {
                                        stringResource(R.string.settings_rebuild_running)
                                    } else {
                                        stringResource(R.string.settings_rebuild_summary)
                                    },
                                )
                            },
                            leadingContent = { Icon(Icons.Default.Refresh, null) },
                            trailingContent = {
                                if (rebuilding) {
                                    CircularProgressIndicator(
                                        Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Icon(Icons.Default.ChevronRight, null)
                                }
                            },
                            modifier = Modifier.clickable(enabled = !rebuilding) {
                                rebuildConfirm = true
                            },
                        )
                    }
                }
            }

            item { SectionLabel(stringResource(R.string.settings_section_about)) }
            item {
                SettingsGroup {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            stringResource(
                                R.string.settings_about_body,
                                state.appVersion,
                                state.versionCode,
                            ),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            stringResource(R.string.settings_about_author, state.author),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            stringResource(R.string.settings_about_project, state.projectUrl),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            stringResource(
                                R.string.settings_about_built_type,
                                state.buildDate,
                                state.buildType,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    if (releaseConfirm) {
        AlertDialog(
            onDismissRequest = { releaseConfirm = false },
            title = { Text(stringResource(R.string.compress_release_title)) },
            text = {
                Column {
                    Text(
                        stringResource(
                            R.string.compress_release_body,
                            originals.count,
                            formatSettingsBytes(originals.bytes),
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
                    releaseConfirm = false
                    vm.releaseOriginals()
                }) {
                    Text(
                        stringResource(R.string.compress_release_confirm),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { releaseConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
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

    if (rescanConfirm) {
        AlertDialog(
            onDismissRequest = { rescanConfirm = false },
            title = { Text(stringResource(R.string.settings_rescan_confirm_title)) },
            text = { Text(stringResource(R.string.settings_rescan_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    rescanConfirm = false
                    vm.fullRescan()
                }) {
                    Text(stringResource(R.string.settings_rescan_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { rescanConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (rebuildConfirm) {
        AlertDialog(
            onDismissRequest = { rebuildConfirm = false },
            title = { Text(stringResource(R.string.settings_rebuild_confirm_title)) },
            text = { Text(stringResource(R.string.settings_rebuild_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    rebuildConfirm = false
                    vm.rebuildEmbeddingIndex()
                }) {
                    Text(stringResource(R.string.settings_rebuild_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { rebuildConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp),
    )
}

@Composable
private fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        ),
    ) {
        Column(content = content)
    }
}

@Composable
private fun SafetyCard(
    originals: OriginalsSummary,
    onRelease: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.09f),
        ),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(R.string.settings_safety_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                stringResource(R.string.settings_safety_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            if (originals.count > 0) {
                Text(
                    stringResource(
                        R.string.compress_originals_meta,
                        originals.count,
                        formatSettingsBytes(originals.bytes),
                    ),
                    style = MaterialTheme.typography.labelLarge,
                )
                Spacer(Modifier.height(4.dp))
                OutlinedButton(onClick = onRelease) {
                    Text(
                        stringResource(
                            R.string.compress_hub_release,
                            formatSettingsBytes(originals.bytes),
                        ),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text(
                    stringResource(R.string.compress_release_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    stringResource(R.string.compress_originals_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun formatSettingsBytes(bytes: Long): String {
    val kb = bytes / 1024
    return if (kb >= 1024) String.format("%.1f MB", kb / 1024.0) else "$kb KB"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FoldersScreen(
    state: SettingsViewModel.UiState,
    onBack: () -> Unit,
    onInput: (String) -> Unit,
    onAdd: () -> Unit,
    onRemove: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_folders_title)) },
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
    ) { padding ->
        LazyColumn(
            Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                bottom = 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text(
                    stringResource(R.string.settings_folders_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item {
                var input by remember(state.blocklistInput) {
                    mutableStateOf(state.blocklistInput)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = {
                            input = it
                            onInput(it)
                        },
                        label = { Text(stringResource(R.string.settings_blocklist_hint)) },
                        isError = state.blocklistError,
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.size(8.dp))
                    OutlinedButton(onClick = onAdd) {
                        Text(stringResource(R.string.settings_blocklist_add))
                    }
                }
                if (state.blocklistError) {
                    Text(
                        stringResource(R.string.settings_blocklist_duplicate),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            if (state.blocklist.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.settings_blocklist_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            } else {
                items(state.blocklist, key = { it }) { entry ->
                    ListItem(
                        headlineContent = { Text(entry) },
                        trailingContent = {
                            IconButton(onClick = { onRemove(entry) }) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = stringResource(
                                        R.string.action_cancel,
                                    ),
                                )
                            }
                        },
                    )
                }
            }
        }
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
    else -> (this as? ContextWrapper)?.baseContext?.findActivity()
}
