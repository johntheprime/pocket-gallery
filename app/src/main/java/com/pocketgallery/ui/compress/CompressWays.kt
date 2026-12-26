package com.pocketgallery.ui.compress

import androidx.compose.foundation.background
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
 * First thing on the Compress page: the ways to compress. Two radio options
 * shape the batch processed by the action card below; hand-pick is the third
 * way and exits to Photos selection mode.
 */
@Composable
internal fun CompressWaysCard(
    way: CompressWay,
    matchedCount: Int?,
    candidateCount: Int?,
    onPickWay: (CompressWay) -> Unit,
    onChoosePhotos: () -> Unit,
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
            WayOptionRow(
                selected = way == CompressWay.MATCHED,
                title = stringResource(R.string.compress_way_matched),
                subtitle = stringResource(R.string.compress_way_matched_sub),
                count = matchedCount,
                onClick = { onPickWay(CompressWay.MATCHED) },
            )
            WaysDivider()
            WayOptionRow(
                selected = way == CompressWay.ALL,
                title = stringResource(R.string.compress_way_all),
                subtitle = stringResource(R.string.compress_way_all_sub),
                count = candidateCount,
                onClick = { onPickWay(CompressWay.ALL) },
            )
            WaysDivider()
            SettingsRow(
                icon = Icons.Default.PhotoLibrary,
                title = stringResource(R.string.compress_handpick_title),
                subtitle = stringResource(R.string.compress_handpick_subtitle),
                trailing = { TrailingChevron() },
                onClick = onChoosePhotos,
            )
        }
    }
}

@Composable
private fun WayOptionRow(
    selected: Boolean,
    title: String,
    subtitle: String,
    count: Int?,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(start = 10.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            modifier = Modifier.size(40.dp),
        )
        Spacer(Modifier.width(4.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 15.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = if (selected) scheme.primary else scheme.onSurface,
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
        if (count != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.compress_way_count, Format.count(count)),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (selected) scheme.primary else scheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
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
