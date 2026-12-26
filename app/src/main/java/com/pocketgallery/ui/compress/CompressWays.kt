package com.pocketgallery.ui.compress

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketgallery.R
import com.pocketgallery.ui.common.Format
import com.pocketgallery.ui.common.SettingsCard
import com.pocketgallery.ui.common.SettingsRow
import com.pocketgallery.ui.common.TrailingChevron

/**
 * Three distinct, independent ways to compress — never one radio group:
 *
 *  1. **Manual** — a plain navigation row to Photos selection mode.
 *  2. **All eligible** — a direct action row that estimates and compresses
 *     every eligible photo. Hidden as soon as any condition is selected so an
 *     all-photos shortcut can never be mis-tapped next to a narrowed batch.
 *  3. **By conditions** — folded by default with a short summary of the
 *     active conditions; tapping expands the condition controls in place.
 */
@Composable
internal fun CompressWaysCard(
    conditionsActive: Boolean,
    conditionsExpanded: Boolean,
    matchedCount: Int?,
    candidateCount: Int?,
    conditionSummary: String,
    onPickManual: () -> Unit,
    onCompressAll: () -> Unit,
    onToggleConditions: () -> Unit,
    conditions: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    SettingsCard {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(32.dp)
                        .background(
                            scheme.primaryContainer.copy(alpha = 0.75f),
                            RoundedCornerShape(10.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.Compress,
                        contentDescription = null,
                        tint = scheme.onPrimaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text(
                        stringResource(R.string.compress_ways_title),
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                    Text(
                        stringResource(R.string.compress_ways_note),
                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp),
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
            }
            WaysDivider()
            // 1. Manual pick — navigation to Photos selection mode.
            SettingsRow(
                icon = Icons.Default.PhotoLibrary,
                title = stringResource(R.string.compress_handpick_title),
                subtitle = stringResource(R.string.compress_handpick_subtitle),
                trailing = { TrailingChevron() },
                onClick = onPickManual,
            )
            // 2. All eligible — direct action, only while no condition narrows the batch.
            if (showCompressAllWay(conditionsActive, candidateCount)) {
                WaysDivider()
                ActionWayRow(
                    icon = Icons.Default.Compress,
                    title = stringResource(R.string.compress_way_all),
                    subtitle = stringResource(R.string.compress_way_all_sub),
                    count = candidateCount,
                    actionLabel = stringResource(R.string.compress_way_all_action),
                    onClick = onCompressAll,
                )
            }
            WaysDivider()
            // 3. By conditions — folded by default with a short description.
            ExpandableWayRow(
                icon = Icons.Default.Tune,
                highlighted = conditionsExpanded || conditionsActive,
                title = stringResource(R.string.compress_way_matched),
                subtitle = conditionSummary,
                count = matchedCount,
                expanded = conditionsExpanded,
                onClick = onToggleConditions,
            )
            if (conditionsExpanded) {
                WaysDivider()
                conditions()
            }
        }
    }
}

/** A row that performs an immediate action (compress all eligible photos). */
@Composable
private fun ActionWayRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    count: Int?,
    actionLabel: String,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WayIcon(icon = icon, highlighted = true)
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp),
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            if (count != null) {
                Text(
                    stringResource(R.string.compress_way_count, Format.count(count)),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                )
                Spacer(Modifier.height(3.dp))
            }
            Box(
                Modifier
                    .background(scheme.primaryContainer, RoundedCornerShape(10.dp))
                    .padding(horizontal = 9.dp, vertical = 3.dp),
            ) {
                Text(
                    actionLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = scheme.onPrimaryContainer,
                    maxLines = 1,
                )
            }
        }
    }
}

/** A row that expands/collapses the condition configuration in place. */
@Composable
private fun ExpandableWayRow(
    icon: ImageVector,
    highlighted: Boolean,
    title: String,
    subtitle: String,
    count: Int?,
    expanded: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        label = "conditionChevron",
    )
    val titleColor by animateColorAsState(
        targetValue = if (highlighted) scheme.primary else scheme.onSurface,
        label = "conditionWayTitle",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(start = 16.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WayIcon(icon = icon, highlighted = highlighted)
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (count != null) {
            Text(
                stringResource(R.string.compress_way_count, Format.count(count)),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (highlighted) scheme.primary else scheme.onSurfaceVariant,
                maxLines = 1,
            )
            Spacer(Modifier.width(6.dp))
        }
        Icon(
            Icons.Default.KeyboardArrowDown,
            contentDescription = null,
            tint = scheme.onSurfaceVariant,
            modifier = Modifier
                .size(20.dp)
                .rotate(chevronRotation),
        )
    }
}

@Composable
private fun WayIcon(icon: ImageVector, highlighted: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(36.dp)
            .background(
                if (highlighted) scheme.primaryContainer.copy(alpha = 0.85f) else scheme.surfaceVariant,
                RoundedCornerShape(12.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (highlighted) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
            modifier = Modifier.size(19.dp),
        )
    }
}

/** Muted divider inside the compress ways card. */
@Composable
private fun WaysDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp)
            .height(1.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant),
    )
}
