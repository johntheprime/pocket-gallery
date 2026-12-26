package com.pocketgallery.ui.compress

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketgallery.R
import com.pocketgallery.ui.common.Format
import com.pocketgallery.ui.gallery.CompressEstimate

/** Soft rounded icon tile shared by this screen's cards and rows. */
@Composable
internal fun IconTile(
    icon: ImageVector,
    modifier: Modifier = Modifier.size(36.dp),
    iconSize: Dp = 20.dp,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    background: Color = MaterialTheme.colorScheme.surfaceVariant,
) {
    Box(
        modifier.background(background, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(iconSize))
    }
}

/** Standalone card surface matching the rounded, low-shadow look of Settings. */
@Composable
internal fun CompressSurface(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 1.dp,
        tonalElevation = 0.dp,
        content = content,
    )
}

/**
 * Display figures for the compress action card. Built either from the live
 * calculation or, on first open, from the persisted last-calculated summary so
 * the same layout paints instantly and updates in place without a flash.
 */
internal data class CompressActionData(
    val way: CompressWay,
    val matchedCount: Int,
    val candidateCount: Int,
    val estimate: CompressEstimate,
    val recommended: Boolean,
    val note: String,
    /** True when the user picked text/months/folders beyond the recommended default. */
    val conditionsActive: Boolean = false,
    val stale: Boolean = false,
    val actionsEnabled: Boolean = true,
) {
    val primaryCount: Int get() = if (way == CompressWay.ALL) candidateCount else matchedCount
    /**
     * Never offer "Compress all" in the final action once the user has selected
     * conditions: a nearby all-photos button is too easy to mis-tap.
     */
    val alternativeCount: Int get() = when {
        conditionsActive -> 0
        way == CompressWay.ALL -> matchedCount
        else -> candidateCount
    }
}

/**
 * The compress action: one primary button for the chosen way, its optional
 * alternative, the before/after size estimate, and an honest safety note.
 */
@Composable
internal fun CompressActionCard(
    data: CompressActionData,
    onRefresh: () -> Unit,
    onCompressPrimary: () -> Unit,
    onCompressAlternative: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val primaryCount = data.primaryCount
    val title = when {
        primaryCount == 0 && data.way == CompressWay.ALL ->
            stringResource(R.string.compress_hub_all_done)
        primaryCount == 0 -> stringResource(R.string.compress_hub_no_match_title)
        data.way == CompressWay.MATCHED && data.recommended -> stringResource(
            R.string.compress_hub_recommended_title,
            Format.count(primaryCount),
        )
        data.way == CompressWay.ALL ->
            stringResource(R.string.compress_hub_compress_all, Format.count(primaryCount))
        else -> stringResource(R.string.compress_hub_match_title, Format.count(primaryCount))
    }

    CompressSurface {
        Column(Modifier.padding(16.dp)) {
            if (data.stale) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(scheme.secondaryContainer.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                        .padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Default.Refresh,
                        contentDescription = null,
                        tint = scheme.onSecondaryContainer,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(R.string.compress_hub_stale_hint),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = scheme.onSecondaryContainer,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(onClick = onRefresh) {
                        Text(stringResource(R.string.compress_hub_refresh))
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(
                    icon = Icons.Default.Compress,
                    modifier = Modifier.size(42.dp),
                    iconSize = 22.dp,
                    tint = scheme.onPrimaryContainer,
                    background = scheme.primaryContainer.copy(alpha = 0.9f),
                )
                Column(
                    Modifier
                        .weight(1f)
                        .padding(start = 12.dp),
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                    Text(
                        data.note,
                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }

            if (primaryCount > 0) {
                Spacer(Modifier.height(14.dp))
                StatsBox(data.estimate)
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = onCompressPrimary,
                    enabled = data.actionsEnabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(25.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                ) {
                    Icon(
                        Icons.Default.Compress,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (data.way == CompressWay.ALL) {
                            stringResource(R.string.compress_hub_compress_all, Format.count(primaryCount))
                        } else {
                            stringResource(R.string.compress_estimate_lines, Format.count(primaryCount))
                        },
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (data.alternativeCount > 0 && data.alternativeCount != primaryCount) {
                Spacer(Modifier.height(if (primaryCount > 0) 8.dp else 14.dp))
                OutlinedButton(
                    onClick = onCompressAlternative,
                    enabled = data.actionsEnabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                    shape = RoundedCornerShape(23.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                ) {
                    Text(
                        if (data.way == CompressWay.ALL) {
                            stringResource(
                                R.string.compress_way_compress_matched,
                                Format.count(data.alternativeCount),
                            )
                        } else {
                            stringResource(
                                R.string.compress_hub_compress_all,
                                Format.count(data.alternativeCount),
                            )
                        },
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Medium,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.compress_hub_safety),
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun StatsBox(estimate: CompressEstimate) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = scheme.surfaceVariant.copy(alpha = 0.55f),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Row(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.compress_hub_now),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.8.sp,
                        ),
                        color = scheme.onSurfaceVariant,
                    )
                    Text(
                        Format.bytes(estimate.currentBytes),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        stringResource(R.string.compress_hub_after),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.8.sp,
                        ),
                        color = scheme.onSurfaceVariant,
                    )
                    Text(
                        "≤ " + Format.bytes(estimate.targetCeilingBytes),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = scheme.primary,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.compress_hub_target, estimate.targetKb),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (estimate.expectedSavingBytes > 0) {
                    Text(
                        stringResource(R.string.compress_hub_saves, Format.bytes(estimate.expectedSavingBytes)),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = scheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
internal fun ProgressCard(
    progress: CompressViewModel.Progress,
    onCancel: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val fraction = if (progress.total > 0) {
        progress.done.toFloat() / progress.total
    } else {
        0f
    }
    CompressSurface {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(
                    icon = Icons.Default.Compress,
                    modifier = Modifier.size(42.dp),
                    iconSize = 22.dp,
                    tint = scheme.onPrimaryContainer,
                    background = scheme.primaryContainer.copy(alpha = 0.9f),
                )
                Column(
                    Modifier
                        .weight(1f)
                        .padding(start = 12.dp),
                ) {
                    Text(
                        if (progress.cancelling) {
                            stringResource(R.string.compress_stopping)
                        } else {
                            stringResource(
                                R.string.compress_hub_compressing,
                                Format.count(progress.done),
                                Format.count(progress.total),
                            )
                        },
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                    if (!progress.cancelling) {
                        Text("${(fraction * 100).toInt()}%", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
                    }
                }
                if (!progress.cancelling) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.2.dp,
                        color = scheme.primary,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            LinearProgressIndicator(
                progress = fraction,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = scheme.primary,
                trackColor = scheme.surfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            OutlinedButton(
                onClick = onCancel,
                enabled = !progress.cancelling,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
                shape = RoundedCornerShape(23.dp),
            ) {
                Text(
                    stringResource(
                        if (progress.cancelling) R.string.compress_stopping
                        else R.string.action_cancel,
                    ),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(R.string.compress_hub_background_note),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
internal fun DoneCard(
    compressed: Int,
    originalsCount: Int,
    onOpenOriginals: () -> Unit,
    onOpenPhotos: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    CompressSurface {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(
                    icon = Icons.Default.CheckCircle,
                    modifier = Modifier.size(42.dp),
                    iconSize = 24.dp,
                    tint = scheme.onPrimaryContainer,
                    background = scheme.primaryContainer.copy(alpha = 0.9f),
                )
                Text(
                    stringResource(R.string.compress_hub_done, Format.count(compressed)),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(R.string.compress_hub_safety),
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            if (originalsCount > 0) {
                FilledTonalButton(
                    onClick = onOpenOriginals,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(24.dp),
                ) {
                    Text(
                        stringResource(R.string.compress_originals_view),
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }
                Spacer(Modifier.height(4.dp))
            }
            TextButton(
                onClick = onOpenPhotos,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text(
                    stringResource(R.string.compress_hub_open_photos),
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.primary,
                )
            }
        }
    }
}

@Composable
internal fun AllDoneCard() {
    val scheme = MaterialTheme.colorScheme
    CompressSurface {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTile(
                icon = Icons.Default.CheckCircle,
                modifier = Modifier.size(42.dp),
                iconSize = 24.dp,
                tint = scheme.onPrimaryContainer,
                background = scheme.primaryContainer.copy(alpha = 0.9f),
            )
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 12.dp),
            ) {
                Text(
                    stringResource(R.string.compress_hub_all_done),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
                Text(
                    stringResource(R.string.compress_hub_all_done_body),
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}
