package com.pocketgallery.ui.compress

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketgallery.LocaleManager
import com.pocketgallery.R
import com.pocketgallery.ui.common.Format
import java.util.Locale

/** Which multi-select picker sheet is open from the Match conditions card. */
internal sealed interface CompressPicker {
    data object Months : CompressPicker
    data object Folders : CompressPicker
}

/**
 * Bottom sheets for choosing months or directories without scrolling through a
 * single horizontal chip strip. Selection applies on tap (with "Any" and
 * "Select all" shortcuts) so many months/folders can be picked quickly.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CompressPickerSheet(
    picker: CompressPicker,
    state: CompressHubState,
    onDismiss: () -> Unit,
    onClearMonths: () -> Unit,
    onSelectAllMonths: (Set<String>) -> Unit,
    onToggleMonth: (String) -> Unit,
    onClearFolders: () -> Unit,
    onSelectFolders: (Set<String>) -> Unit,
    onToggleFolder: (String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val language = LocaleManager.language
    val sheetContext = remember(language, context) { LocaleManager.contextFor(context, language) }
    val sheetConfig = remember(sheetContext) { sheetContext.resources.configuration }
    val labels = folderLabels(state.folders)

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
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 20.dp),
            ) {
                when (picker) {
                    CompressPicker.Months -> {
                        PickerHeader(
                            title = stringResource(R.string.compress_picker_month_title),
                            hint = stringResource(R.string.compress_picker_month_hint),
                        )
                        PickerQuickActions(
                            onAny = onClearMonths,
                            onAll = { onSelectAllMonths(state.months.mapTo(LinkedHashSet()) { it.key }) },
                        )
                        val years = remember(state.months) {
                            CompressPickerData.monthsByYear(state.months)
                        }
                        val locale = Locale.getDefault()
                        LazyColumn(Modifier.heightIn(max = 420.dp)) {
                            items(years, key = { it.year }) { year ->
                                Text(
                                    year.year.toString(),
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.6.sp,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 12.dp, bottom = 6.dp),
                                )
                                year.groups.chunked(3).forEach { row ->
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        row.forEach { group ->
                                            MonthTile(
                                                modifier = Modifier.weight(1f),
                                                label = CompressPickerData.shortMonthLabel(group.month, locale),
                                                count = group.photos.size,
                                                selected = group.key in state.filter.months,
                                                onToggle = { onToggleMonth(group.key) },
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(8.dp))
                                }
                            }
                        }
                    }
                    CompressPicker.Folders -> {
                        PickerHeader(
                            title = stringResource(R.string.compress_picker_folder_title),
                            hint = stringResource(R.string.compress_picker_folder_hint),
                        )
                        var query by remember { mutableStateOf("") }
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            leadingIcon = {
                                Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                            },
                            placeholder = {
                                Text(stringResource(R.string.compress_picker_folder_search))
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp),
                        )
                        val visible = CompressPickerData.filterFolders(state.folders, query)
                        PickerQuickActions(
                            onAny = onClearFolders,
                            onAll = {
                                onSelectFolders(
                                    CompressPickerData.selectAllFolders(visible, state.filter.folders),
                                )
                            },
                        )
                        if (visible.isEmpty()) {
                            Text(
                                stringResource(R.string.compress_picker_folder_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 24.dp),
                            )
                        } else {
                            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                                items(visible, key = { it.key }) { group ->
                                    FolderRow(
                                        label = labels[group.key] ?: group.folder,
                                        count = group.photos.size,
                                        selected = group.key in state.filter.folders,
                                        onToggle = { onToggleFolder(group.key) },
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(24.dp),
                ) {
                    Text(stringResource(R.string.compress_picker_done))
                }
            }
        }
    }
}

@Composable
private fun PickerHeader(title: String, hint: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    )
    Text(
        hint,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 3.dp),
    )
}

@Composable
private fun PickerQuickActions(onAny: () -> Unit, onAll: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedButton(
            onClick = onAny,
            modifier = Modifier
                .weight(1f)
                .height(40.dp),
            shape = RoundedCornerShape(20.dp),
        ) {
            Text(stringResource(R.string.compress_filter_any))
        }
        FilledTonalButton(
            onClick = onAll,
            modifier = Modifier
                .weight(1f)
                .height(40.dp),
            shape = RoundedCornerShape(20.dp),
        ) {
            Text(stringResource(R.string.compress_picker_all))
        }
    }
}

@Composable
private fun MonthTile(
    modifier: Modifier,
    label: String,
    count: Int,
    selected: Boolean,
    onToggle: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier
            .height(64.dp)
            .clip(shape)
            .background(if (selected) scheme.primaryContainer else scheme.surfaceVariant.copy(alpha = 0.45f))
            .border(
                1.dp,
                if (selected) scheme.primary.copy(alpha = 0.35f) else scheme.outline.copy(alpha = 0.4f),
                shape,
            )
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(horizontal = 10.dp, vertical = 10.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    label,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (selected) {
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        Icons.Default.Check,
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            Text(
                stringResource(R.string.compress_way_count, Format.count(count)),
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun FolderRow(
    label: String,
    count: Int,
    selected: Boolean,
    onToggle: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle() })
            .heightIn(min = 54.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = selected,
            onCheckedChange = null,
            modifier = Modifier.size(36.dp),
        )
        Column(Modifier.weight(1f).padding(start = 6.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(R.string.compress_way_count, Format.count(count)),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}
