package com.pocketgallery.ui.compress

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketgallery.R
import com.pocketgallery.ui.common.Format
import com.pocketgallery.ui.common.TrailingChevron
import com.pocketgallery.ui.common.SettingsCard as SharedSettingsCard

internal fun monthLabel(pattern: String, group: CompressGroup): String =
    String.format(pattern, group.year, group.month)

/** Folder labels disambiguate same-named buckets with their relative path. */
internal fun folderLabels(groups: List<CompressGroup>): Map<String, String> {
    val counts = groups.groupingBy { it.folder }.eachCount()
    return groups.associate { group ->
        group.key to if ((counts[group.folder] ?: 0) > 1) {
            "${group.folder} · ${group.path}"
        } else {
            group.folder
        }
    }
}

/** Concise human-readable summary of the active combined conditions. */
@Composable
internal fun conditionSummary(state: CompressHubState, monthPattern: String): String {
    val filter = state.filter
    val parts = ArrayList<String>()
    filter.minChars?.let {
        parts.add(stringResource(R.string.compress_chars_value, Format.count(it)))
    }
    when {
        filter.months.size == 1 -> {
            val key = filter.months.first()
            val group = state.months.firstOrNull { it.key == key }
            if (group != null) parts.add(monthLabel(monthPattern, group))
        }
        filter.months.size > 1 -> parts.add(
            stringResource(R.string.compress_conditions_month_count, Format.count(filter.months.size)),
        )
    }
    val labels = folderLabels(state.folders)
    when {
        filter.folders.size == 1 -> {
            val key = filter.folders.first()
            val group = state.folders.firstOrNull { it.key == key }
            if (group != null) parts.add(labels[key] ?: group.folder)
        }
        filter.folders.size > 1 -> parts.add(
            stringResource(R.string.compress_conditions_folder_count, Format.count(filter.folders.size)),
        )
    }
    return parts.joinToString(" · ").ifEmpty { stringResource(R.string.compress_condition_all) }
}

/**
 * One card that combines the three batch dimensions. Text amount uses compact
 * chips; months and folders open dedicated multi-select picker sheets so many
 * options stay easy to scan and tap. A photo must satisfy every active
 * condition, and multiple months/folders inside a block are alternatives.
 */
@Composable
internal fun ConditionsCard(
    state: CompressHubState,
    onPickChars: (Int?) -> Unit,
    onClearMonths: () -> Unit,
    onSelectAllMonths: (Set<String>) -> Unit,
    onToggleMonth: (String) -> Unit,
    onClearFolders: () -> Unit,
    onSelectFolders: (Set<String>) -> Unit,
    onToggleFolder: (String) -> Unit,
    onReset: () -> Unit,
) {
    var picker by remember { mutableStateOf<CompressPicker?>(null) }
    val scheme = MaterialTheme.colorScheme
    val pattern = stringResource(R.string.month_pattern)
    val filter = state.filter
    val isDefault = filter == CompressFilter(minChars = state.minChars)
    val labels = folderLabels(state.folders)
    val monthValue = when {
        filter.months.isEmpty() -> stringResource(R.string.compress_conditions_any_month)
        filter.months.size == 1 -> {
            val key = filter.months.first()
            state.months.firstOrNull { it.key == key }?.let { monthLabel(pattern, it) } ?: key
        }
        else -> stringResource(R.string.compress_conditions_selected, Format.count(filter.months.size))
    }
    val folderValue = when {
        filter.folders.isEmpty() -> stringResource(R.string.compress_conditions_any_folder)
        filter.folders.size == 1 -> {
            val key = filter.folders.first()
            state.folders.firstOrNull { it.key == key }?.let { labels[key] ?: it.folder } ?: key
        }
        else -> stringResource(R.string.compress_conditions_selected, Format.count(filter.folders.size))
    }
    val textValue = filter.minChars?.let {
        stringResource(R.string.compress_chars_value, Format.count(it))
    } ?: stringResource(R.string.compress_conditions_any_text)

    SharedSettingsCard {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(32.dp)
                        .background(scheme.primaryContainer.copy(alpha = 0.75f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.Tune,
                        contentDescription = null,
                        tint = scheme.onPrimaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Column(
                    Modifier
                        .weight(1f)
                        .padding(start = 10.dp, end = 6.dp),
                ) {
                    Text(
                        stringResource(R.string.compress_conditions_title),
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                    Text(
                        stringResource(R.string.compress_conditions_note),
                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp),
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
                if (!isDefault) {
                    TextButton(
                        onClick = onReset,
                        modifier = Modifier.heightIn(min = 36.dp),
                    ) {
                        Text(
                            stringResource(R.string.compress_conditions_reset),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        )
                    }
                }
            }
            InsetDivider()

            ConditionBlock(
                icon = Icons.Default.TextFields,
                title = stringResource(R.string.compress_conditions_text_label),
                value = textValue,
                valueActive = filter.minChars != null,
            ) {
                ChipsRow {
                    FilterChipButton(
                        label = stringResource(R.string.compress_filter_any),
                        selected = filter.minChars == null,
                        onClick = { onPickChars(null) },
                    )
                    CompressCandidates.CHAR_CHOICES.forEach { choice ->
                        FilterChipButton(
                            label = stringResource(R.string.compress_chars_choice, Format.count(choice)),
                            selected = filter.minChars == choice,
                            onClick = { onPickChars(choice) },
                        )
                    }
                }
                Text(
                    stringResource(R.string.compress_conditions_chars_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            InsetDivider()

            ConditionPickerRow(
                icon = Icons.Default.CalendarMonth,
                title = stringResource(R.string.compress_conditions_month_label),
                value = monthValue,
                active = filter.months.isNotEmpty(),
                onClick = { picker = CompressPicker.Months },
            )
            InsetDivider()

            ConditionPickerRow(
                icon = Icons.Default.Folder,
                title = stringResource(R.string.compress_conditions_folder_label),
                value = folderValue,
                active = filter.folders.isNotEmpty(),
                onClick = { picker = CompressPicker.Folders },
            )

            val matched = state.matched.size
            val total = state.candidates.size
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(scheme.surfaceVariant.copy(alpha = 0.45f))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!state.loaded) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = scheme.primary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.compress_conditions_calculating),
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = FontWeight.Medium,
                        ),
                        color = scheme.onSurfaceVariant,
                    )
                } else {
                    Icon(
                        if (matched > 0) Icons.Default.CheckCircle else Icons.Default.Tune,
                        contentDescription = null,
                        tint = if (matched > 0) scheme.primary else scheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (matched > 0) {
                            stringResource(
                                R.string.compress_conditions_match,
                                Format.count(matched),
                                Format.count(total),
                            )
                        } else {
                            stringResource(R.string.compress_conditions_no_match)
                        },
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = FontWeight.Medium,
                        ),
                        color = if (matched > 0) scheme.onSurface else scheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    picker?.let { active ->
        CompressPickerSheet(
            picker = active,
            state = state,
            onDismiss = { picker = null },
            onClearMonths = onClearMonths,
            onSelectAllMonths = onSelectAllMonths,
            onToggleMonth = onToggleMonth,
            onClearFolders = onClearFolders,
            onSelectFolders = onSelectFolders,
            onToggleFolder = onToggleFolder,
        )
    }
}

/** Full-width tappable row that opens a multi-select picker sheet. */
@Composable
private fun ConditionPickerRow(
    icon: ImageVector,
    title: String,
    value: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (active) scheme.primary else scheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                ),
            )
            Text(
                value,
                style = MaterialTheme.typography.labelSmall,
                color = if (active) scheme.primary else scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 1.dp),
            )
        }
        Spacer(Modifier.width(8.dp))
        TrailingChevron()
    }
}

@Composable
private fun ConditionBlock(
    icon: ImageVector,
    title: String,
    value: String,
    valueActive: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (valueActive) scheme.primary else scheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                ),
                modifier = Modifier.weight(1f),
            )
            Text(
                value,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (valueActive) scheme.primary else scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        Spacer(Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun ChipsRow(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
private fun FilterChipButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    val background by animateColorAsState(
        targetValue = if (selected) scheme.primaryContainer else scheme.surface,
        animationSpec = tween(160),
        label = "filterChipBg",
    )
    val border by animateColorAsState(
        targetValue = if (selected) {
            scheme.primary.copy(alpha = 0.35f)
        } else {
            scheme.outline.copy(alpha = 0.45f)
        },
        animationSpec = tween(160),
        label = "filterChipBorder",
    )
    val foreground by animateColorAsState(
        targetValue = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
        animationSpec = tween(160),
        label = "filterChipFg",
    )
    Row(
        modifier = Modifier
            .height(44.dp)
            .clip(shape)
            .background(background)
            .border(1.dp, border, shape)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected) {
            Icon(
                Icons.Default.Check,
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(5.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = foreground,
            maxLines = 1,
        )
    }
}

@Composable
private fun InsetDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp)
            .height(1.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant),
    )
}
