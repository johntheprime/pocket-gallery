package com.pocketgallery.ui.settings

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketgallery.LocaleManager
import com.pocketgallery.R
import com.pocketgallery.data.compress.OriginalsSummary
import com.pocketgallery.data.media.MediaManageAccess
import com.pocketgallery.data.settings.AppLanguage
import com.pocketgallery.ui.common.Format
import com.pocketgallery.ui.common.ManageMediaPolicy
import com.pocketgallery.ui.common.SectionLabel
import com.pocketgallery.ui.common.SettingsCard
import com.pocketgallery.ui.common.SettingsRow
import com.pocketgallery.ui.common.TrailingChevron
import com.pocketgallery.ui.common.TrailingValue
import com.pocketgallery.ui.common.AppAlertDialog
import com.pocketgallery.ui.common.VMFactory
import com.pocketgallery.ui.theme.ThemeStyle
import com.pocketgallery.ui.theme.colorSchemeFor
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Settings — grouped cards in the prototype's visual language: muted section
 * labels, soft icon tiles, inset dividers, tinted safety card. Language and
 * style open polished bottom sheets; language applies in-process without an
 * Activity recreate.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    app: Application,
    onBack: () -> Unit,
    onOpenOriginals: () -> Unit = {},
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
    var languageSheet by remember { mutableStateOf(false) }
    var styleSheet by remember { mutableStateOf(false) }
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
                context.resources.getString(msg, *args.toTypedArray()),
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

    val background = MaterialTheme.colorScheme.background
    val selectedLanguage = AppLanguage.fromTag(state.languageTag)
    val sheetContext = remember(selectedLanguage, context) {
        LocaleManager.contextFor(context, selectedLanguage)
    }
    val sheetConfig = remember(sheetContext) { sheetContext.resources.configuration }
    Scaffold(
        modifier = modifier.imePadding(),
        containerColor = background,
        topBar = {
            SettingsTopBar(
                title = stringResource(R.string.tab_settings),
                onBack = onBack,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(top = 2.dp, bottom = 28.dp),
        ) {
            item { SectionLabel(stringResource(R.string.settings_section_library)) }
            item {
                SettingsCard {
                    SettingsRow(
                        icon = Icons.Default.Refresh,
                        title = stringResource(R.string.settings_sync_now),
                        subtitle = stringResource(R.string.settings_sync_hint),
                        trailing = {
                            if (syncState.running) {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                TrailingChevron()
                            }
                        },
                        onClick = vm::syncNow,
                        enabled = !syncState.running,
                    )
                    SettingsRow(
                        icon = Icons.Default.Sync,
                        title = stringResource(R.string.settings_full_rescan),
                        subtitle = stringResource(R.string.settings_full_rescan_hint),
                        trailing = { TrailingChevron() },
                        onClick = { rescanConfirm = true },
                        enabled = !syncState.running,
                        dividerAbove = true,
                    )
                    SettingsRow(
                        icon = Icons.Default.FolderOff,
                        title = stringResource(R.string.settings_folders_title),
                        subtitle = stringResource(
                            R.string.settings_folders_summary,
                            state.blocklist.size,
                        ),
                        trailing = { TrailingChevron() },
                        onClick = { showFolders = true },
                        dividerAbove = true,
                    )
                }
            }

            item { SectionLabel(stringResource(R.string.settings_section_indexing)) }
            item {
                SettingsCard {
                    SettingsRow(
                        icon = Icons.Default.TextSnippet,
                        title = stringResource(R.string.settings_auto_ocr_title),
                        subtitle = stringResource(R.string.settings_auto_ocr_summary),
                        trailing = {
                            Switch(
                                checked = state.automation.autoOcr,
                                onCheckedChange = vm::setAutoOcr,
                            )
                        },
                    )
                    SettingsRow(
                        icon = Icons.Default.PhotoLibrary,
                        title = stringResource(R.string.settings_auto_embed_title),
                        subtitle = stringResource(R.string.settings_auto_embed_summary),
                        trailing = {
                            Switch(
                                checked = state.automation.autoEmbedIndex,
                                onCheckedChange = vm::setAutoEmbedIndex,
                            )
                        },
                        dividerAbove = true,
                    )
                }
            }

            item { SectionLabel(stringResource(R.string.settings_section_compression)) }
            item {
                SettingsCard {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.settings_compress_title),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                Format.kb(state.compression.targetKb.toLong()),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                ),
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
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
                        Text(
                            stringResource(R.string.settings_compress_caption),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item {
                SafetyCard(
                    originals = originals,
                    onRelease = { releaseConfirm = true },
                    onOpenOriginals = onOpenOriginals,
                )
            }

            item { SectionLabel(stringResource(R.string.settings_section_appearance)) }
            item {
                SettingsCard {
                    val languageLabel = stringResource(
                        AppLanguage.fromTag(state.languageTag).labelRes(),
                    )
                    SettingsRow(
                        icon = Icons.Default.Language,
                        title = stringResource(R.string.settings_language),
                        trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TrailingValue(languageLabel)
                                TrailingChevron()
                            }
                        },
                        onClick = { languageSheet = true },
                    )
                    val style = ThemeStyle.fromKey(state.styleKey)
                    SettingsRow(
                        icon = Icons.Default.Palette,
                        title = stringResource(R.string.settings_style_title),
                        subtitle = stringResource(R.string.settings_style_summary),
                        trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                StyleDots(style)
                                Spacer(Modifier.size(8.dp))
                                TrailingChevron()
                            }
                        },
                        onClick = { styleSheet = true },
                        dividerAbove = true,
                    )
                }
            }

            item { SectionLabel(stringResource(R.string.settings_section_permissions)) }
            item {
                SettingsCard {
                    SettingsRow(
                        icon = Icons.Default.Lock,
                        title = stringResource(R.string.settings_manage_media_title),
                        subtitle = stringResource(
                            ManageMediaPolicy.settingsSummaryRes(state.manageMediaGranted),
                        ),
                        trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (state.manageMediaGranted) {
                                    Icon(
                                        Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                } else {
                                    Text(
                                        stringResource(R.string.manage_media_grant),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                Spacer(Modifier.size(4.dp))
                                TrailingChevron()
                            }
                        },
                        onClick = { MediaManageAccess.openSettings(context) },
                    )
                }
            }

            item {
                SettingsCard(Modifier.padding(top = 12.dp)) {
                    SettingsRow(
                        icon = Icons.Default.Tune,
                        title = stringResource(R.string.settings_section_advanced),
                        trailing = {
                            Icon(
                                if (advancedExpanded) Icons.Default.ExpandLess
                                else Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        onClick = { advancedExpanded = !advancedExpanded },
                    )
                    if (advancedExpanded) {
                        SettingsRow(
                            icon = Icons.Default.Refresh,
                            title = stringResource(R.string.settings_rebuild_embed_index),
                            subtitle = if (rebuilding) {
                                stringResource(R.string.settings_rebuild_running)
                            } else {
                                stringResource(R.string.settings_rebuild_summary)
                            },
                            trailing = {
                                if (rebuilding) {
                                    CircularProgressIndicator(
                                        Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    TrailingChevron()
                                }
                            },
                            onClick = { rebuildConfirm = true },
                            enabled = !rebuilding,
                            dividerAbove = true,
                        )
                        SettingsRow(
                            icon = Icons.Default.Palette,
                            title = stringResource(R.string.settings_style_more),
                            subtitle = stringResource(R.string.settings_style_summary),
                            trailing = { TrailingChevron() },
                            onClick = { styleSheet = true },
                            dividerAbove = true,
                        )
                    }
                }
            }

            item { SectionLabel(stringResource(R.string.settings_section_about)) }
            item {
                SettingsCard {
                    Column(Modifier.padding(vertical = 4.dp)) {
                        AboutRow(
                            stringResource(R.string.settings_about_version),
                            stringResource(
                                R.string.settings_about_body,
                                state.appVersion,
                                state.versionCode,
                            ),
                        )
                        AboutRow(
                            stringResource(R.string.settings_about_build),
                            stringResource(
                                R.string.settings_about_built_type,
                                state.buildDate,
                                state.buildType,
                            ),
                        )
                        AboutRow(
                            stringResource(R.string.settings_about_author_label),
                            state.author,
                        )
                        AboutRow(
                            stringResource(R.string.settings_about_project_label),
                            state.projectUrl,
                        )
                    }
                }
            }
        }
    }

    if (languageSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { languageSheet = false },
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
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 24.dp),
                ) {
                    Text(
                        stringResource(R.string.settings_language),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                    )
                    Text(
                        stringResource(R.string.settings_language_sheet_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
                    )
                    AppLanguage.entries.forEach { lang ->
                        LanguageOptionRow(
                            label = stringResource(lang.labelRes()),
                            selected = lang == selectedLanguage,
                            onClick = {
                                vm.setLanguage(lang)
                                languageSheet = false
                            },
                        )
                    }
                }
            }
        }
    }

    if (styleSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val current = ThemeStyle.fromKey(state.styleKey)
        ModalBottomSheet(
            onDismissRequest = { styleSheet = false },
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
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 24.dp),
                ) {
                    Text(
                        stringResource(R.string.settings_style_sheet_title),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                    )
                    Text(
                        stringResource(R.string.settings_style_sheet_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
                    )
                    StyleOptionRow(
                        style = ThemeStyle.MEADOW,
                        selected = current == ThemeStyle.MEADOW,
                        onClick = {
                            vm.setThemeStyle(ThemeStyle.MEADOW.key)
                            styleSheet = false
                        },
                    )
                    StyleOptionRow(
                        style = ThemeStyle.DYNAMIC,
                        selected = current == ThemeStyle.DYNAMIC,
                        onClick = {
                            vm.setThemeStyle(ThemeStyle.DYNAMIC.key)
                            styleSheet = false
                        },
                    )
                    Text(
                        stringResource(R.string.settings_style_more),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 14.dp, bottom = 6.dp, start = 4.dp),
                    )
                    listOf(ThemeStyle.OCEAN, ThemeStyle.SUNSET, ThemeStyle.INK).forEach { style ->
                        StyleOptionRow(
                            style = style,
                            selected = current == style,
                            onClick = {
                                vm.setThemeStyle(style.key)
                                styleSheet = false
                            },
                        )
                    }
                }
            }
        }
    }

    if (releaseConfirm) {
        AppAlertDialog(
            onDismissRequest = { releaseConfirm = false },
            title = { Text(stringResource(R.string.compress_release_title)) },
            text = {
                Column {
                    Text(
                        stringResource(
                            R.string.compress_release_body,
                            Format.count(originals.count),
                            Format.bytes(originals.bytes),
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

    if (rescanConfirm) {
        AppAlertDialog(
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
        AppAlertDialog(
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
private fun SettingsTopBar(title: String, onBack: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.background) {
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(56.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.Default.ArrowBack,
                    contentDescription = stringResource(R.string.action_cancel),
                )
            }
            Text(
                title,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.padding(start = 2.dp),
            )
        }
    }
}

@Composable
private fun AboutRow(label: String, value: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 9.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.34f),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.66f),
        )
    }
}

@Composable
private fun LanguageOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
        } else {
            Color.Transparent
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                ),
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.weight(1f),
            )
            Icon(
                if (selected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                },
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun StyleOptionRow(
    style: ThemeStyle,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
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
            StyleDots(style, size = 16)
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(style.labelRes()),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (style == ThemeStyle.DYNAMIC) {
                    Text(
                        stringResource(R.string.settings_style_dynamic_summary),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Icon(
                if (selected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                },
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun StyleDots(style: ThemeStyle, size: Int = 9) {
    val scheme = colorSchemeFor(style, isSystemInDarkTheme())
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(
            Modifier
                .size(size.dp)
                .background(scheme.primary, CircleShape),
        )
        Box(
            Modifier
                .size(size.dp)
                .background(scheme.primaryContainer, CircleShape),
        )
        Box(
            Modifier
                .size(size.dp)
                .background(scheme.surfaceVariant, CircleShape)
                .border(1.dp, scheme.outlineVariant, CircleShape),
        )
    }
}

@Composable
private fun SafetyCard(
    originals: OriginalsSummary,
    onRelease: () -> Unit,
    onOpenOriginals: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 12.dp),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(34.dp)
                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(11.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.VerifiedUser,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(19.dp),
                    )
                }
                Text(
                    stringResource(R.string.settings_safety_title),
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(start = 10.dp),
                )
            }
            Text(
                stringResource(R.string.settings_safety_body),
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 10.dp),
            )
            if (originals.count > 0) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                        .height(1.dp)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                )
                Text(
                    stringResource(
                        R.string.compress_originals_meta,
                        Format.count(originals.count),
                        Format.bytes(originals.bytes),
                    ),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 12.dp),
                )
                Spacer(Modifier.height(6.dp))
                TextButton(
                    onClick = onOpenOriginals,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.compress_originals_view))
                }
                Button(
                    onClick = onRelease,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                ) {
                    Text(
                        stringResource(
                            R.string.compress_hub_release,
                            Format.bytes(originals.bytes),
                        ),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                Text(
                    stringResource(R.string.compress_release_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            } else {
                Text(
                    stringResource(R.string.compress_originals_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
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
        modifier = modifier.imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            SettingsTopBar(
                title = stringResource(R.string.settings_folders_title),
                onBack = onBack,
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding(),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text(
                    stringResource(R.string.settings_folders_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                )
            }
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    var input by remember(state.blocklistInput) {
                        mutableStateOf(state.blocklistInput)
                    }
                    OutlinedTextField(
                        value = input,
                        onValueChange = {
                            input = it
                            onInput(it)
                        },
                        placeholder = {
                            Text(
                                stringResource(R.string.settings_blocklist_hint),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        isError = state.blocklistError,
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.size(8.dp))
                    Button(
                        onClick = onAdd,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.height(48.dp),
                    ) {
                        Text(stringResource(R.string.settings_blocklist_add))
                    }
                }
                if (state.blocklistError) {
                    Text(
                        stringResource(R.string.settings_blocklist_duplicate),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(start = 24.dp, top = 4.dp),
                    )
                }
            }
            if (state.blocklist.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.settings_blocklist_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 32.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            } else {
                item {
                    SettingsCard {
                        state.blocklist.forEachIndexed { index, entry ->
                            SettingsRow(
                                icon = Icons.Default.FolderOff,
                                title = entry,
                                trailing = {
                                    IconButton(onClick = { onRemove(entry) }) {
                                        Icon(
                                            Icons.Default.Close,
                                            contentDescription = stringResource(
                                                R.string.search_history_remove,
                                                entry,
                                            ),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                },
                                dividerAbove = index > 0,
                            )
                        }
                    }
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

private fun ThemeStyle.labelRes(): Int = when (this) {
    ThemeStyle.MEADOW -> R.string.style_meadow
    ThemeStyle.DYNAMIC -> R.string.style_dynamic
    ThemeStyle.OCEAN -> R.string.style_ocean
    ThemeStyle.SUNSET -> R.string.style_sunset
    ThemeStyle.INK -> R.string.style_ink
}
