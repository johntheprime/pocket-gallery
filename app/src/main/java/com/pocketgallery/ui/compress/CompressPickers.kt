package com.pocketgallery.ui.compress

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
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

/** Which multi-select picker sheet is open from the conditions panel. */
internal sealed interface CompressPicker {
    data object Months : CompressPicker
    data object Folders : CompressPicker
}

/**
 * Bottom sheets for choosing months or directories without scrolling through a
 * single horizontal chip strip. Selection applies on tap (with "Any" and
 * "Select all" shortcuts); months can be picked a whole year at a time, and
 * folders sort by photo count (or name) with no search field to fiddle with.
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
                            selectedCount = state.filter.months.size,
                        )
                        PickerQuickActions(
                            onAny = onClearMonths,
                            onAll = { onSelectAllMonths(state.months.mapTo(LinkedHashSet()) { it.key }) },
                        )
                        val years = remember(state.months) {
                            CompressPickerData.monthsByYear(state.months)
                        }
                        val locale = Locale.getDefault()
                        LazyColumn(Modifier.heightIn(max = 430.dp)) {
                            items(years, key = { it.year }) { year ->
                                YearHeader(
                                    year = year,
                                    allSelected = CompressPickerData.isYearSelected(
                                        state.filter.months,
                                        year.groups,
                                    ),
                                    onToggleYear = {
                                        onSelectAllMonths(
                                            CompressPickerData.toggleYear(
                                                state.filter.months,
                                                year.groups,
                                            ),
                                        )
                                    },
                                )
                                year.groups.chunked(3).forEach { row ->
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        row.forEach { group ->
                                            MonthTile(
                                                modifier = Modifier.weight(1f),
                                                label = CompressPickerData.shortMonthLabel(
                                                    group.month,
                                                    locale,
                                                ),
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
                        DoneButton(
                            selectedCount = state.filter.months.size,
                            onDone = onDismiss,
                        )
                    }
                    CompressPicker.Folders -> {
                        PickerHeader(
                            title = stringResource(R.string.compress_picker_folder_title),
                            hint = stringResource(R.string.compress_picker_folder_hint),
                            selectedCount = state.filter.folders.size,
                        )
                        var sort by remember { mutableStateOf(FolderSort.COUNT) }
                        SortRow(sort = sort, onSort = { sort = it })
                        PickerQuickActions(
                            onAny = onClearFolders,
                            onAll = {
                                onSelectFolders(state.folders.mapTo(LinkedHashSet()) { it.key })
                            },
                        )
                        val sorted = remember(state.folders, sort) {
                            CompressPickerData.sortFolders(state.folders, sort)
                        }
                        LazyColumn(Modifier.heightIn(max = 360.dp)) {
                            items(sorted, key = { it.key }) { group ->
                                FolderRow(
                                    label = labels[group.key] ?: group.folder,
                                    path = group.path,
                                    count = group.photos.size,
                                    selected = group.key in state.filter.folders,
                                    onToggle = { onToggleFolder(group.key) },
                                )
                            }
                        }
                        DoneButton(
                            selectedCount = state.filter.folders.size,
                            onDone = onDismiss,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerHeader(title: String, hint: String, selectedCount: Int) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.weight(1f),
        )
        if (selectedCount > 0) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = scheme.primaryContainer,
            ) {
                Text(
                    stringResource(R.string.compress_conditions_selected, Format.count(selectedCount)),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = scheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
    Text(
        hint,
        style = MaterialTheme.typography.bodySmall,
        color = scheme.onSurfaceVariant,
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
private fun YearHeader(
    year: CompressMonthYear,
    allSelected: Boolean,
    onToggleYear: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 14.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                year.year.toString(),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = scheme.onSurface,
            )
            Text(
                stringResource(R.string.compress_way_count, Format.count(year.photoCount)),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
        }
        FilledTonalButton(
            onClick = onToggleYear,
            modifier = Modifier.height(36.dp),
            shape = RoundedCornerShape(18.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
        ) {
            Icon(
                if (allSelected) Icons.Default.CheckCircle else Icons.Default.Check,
                contentDescription = null,
                modifier = Modifier.size(15.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                stringResource(
                    if (allSelected) R.string.compress_picker_year_clear
                    else R.string.compress_picker_year_select,
                    year.year,
                ),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
            )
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
    val shape = RoundedCornerShape(16.dp)
    val background by animateColorAsState(
        targetValue = if (selected) scheme.primaryContainer else scheme.surfaceVariant.copy(alpha = 0.45f),
        label = "monthTileBg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) scheme.primary.copy(alpha = 0.45f) else scheme.outline.copy(alpha = 0.35f),
        label = "monthTileBorder",
    )
    Box(
        modifier
            .height(68.dp)
            .clip(shape)
            .background(background)
            .border(1.dp, borderColor, shape)
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(horizontal = 10.dp, vertical = 9.dp),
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
            Spacer(Modifier.height(2.dp))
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
private fun SortRow(sort: FolderSort, onSort: (FolderSort) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SortChip(
            label = stringResource(R.string.compress_picker_sort_count),
            selected = sort == FolderSort.COUNT,
            onClick = { onSort(FolderSort.COUNT) },
        )
        SortChip(
            label = stringResource(R.string.compress_picker_sort_name),
            selected = sort == FolderSort.NAME,
            onClick = { onSort(FolderSort.NAME) },
        )
    }
}

@Composable
private fun SortChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .height(36.dp)
            .clip(shape)
            .background(if (selected) scheme.primaryContainer else Color.Transparent)
            .border(
                BorderStroke(
                    1.dp,
                    if (selected) scheme.primary.copy(alpha = 0.35f) else scheme.outline.copy(alpha = 0.4f),
                ),
                shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
            maxLines = 1,
        )
    }
}

@Composable
private fun FolderRow(
    label: String,
    path: String,
    count: Int,
    selected: Boolean,
    onToggle: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(shape)
            .background(if (selected) scheme.primaryContainer.copy(alpha = 0.55f) else Color.Transparent)
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle() })
            .heightIn(min = 58.dp)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(36.dp)
                .background(
                    if (selected) scheme.primaryContainer else scheme.surfaceVariant,
                    RoundedCornerShape(12.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Default.Folder,
                contentDescription = null,
                tint = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                modifier = Modifier.size(19.dp),
            )
        }
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                path,
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = scheme.surfaceVariant.copy(alpha = 0.8f),
        ) {
            Text(
                stringResource(R.string.compress_way_count, Format.count(count)),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            if (selected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (selected) scheme.primary else scheme.outline,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun DoneButton(selectedCount: Int, onDone: () -> Unit) {
    Spacer(Modifier.height(14.dp))
    Button(
        onClick = onDone,
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp),
        shape = RoundedCornerShape(24.dp),
    ) {
        Text(
            if (selectedCount > 0) {
                stringResource(R.string.compress_picker_done_count, Format.count(selectedCount))
            } else {
                stringResource(R.string.compress_picker_done)
            },
        )
    }
}
