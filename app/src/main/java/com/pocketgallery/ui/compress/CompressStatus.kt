package com.pocketgallery.ui.compress

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketgallery.R
import kotlinx.coroutines.delay

/**
 * Small "refreshing" pill for dynamic cards. The delay keeps it from flashing
 * during fast recomputes; a slower refresh shows stale data with this badge.
 */
@Composable
internal fun RefreshingBadge(
    modifier: Modifier = Modifier,
    label: String = stringResource(R.string.compress_refreshing),
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = scheme.secondaryContainer.copy(alpha = 0.75f),
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(11.dp),
                strokeWidth = 1.6.dp,
                color = scheme.onSecondaryContainer,
            )
            Spacer(Modifier.width(5.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = scheme.onSecondaryContainer,
                maxLines = 1,
            )
        }
    }
}

/** Becomes true only after [active] has stayed on for [delayMs]. */
@Composable
internal fun rememberDelayedFlag(active: Boolean, delayMs: Long = 250L): Boolean {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(active) {
        if (active) {
            delay(delayMs)
            shown = true
        } else {
            shown = false
        }
    }
    return active && shown
}

/**
 * Section label for dynamic cards with a trailing refreshing pill that appears
 * only when a recalculation outlasts the short delay.
 */
@Composable
internal fun DynamicSectionLabel(text: String, refreshing: Boolean) {
    val showRefreshing = rememberDelayedFlag(refreshing)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.9.sp,
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (showRefreshing) {
            RefreshingBadge()
        }
    }
}

/**
 * First-load placeholder for the dynamic overview: static cards above it are
 * already usable while compressible photos are still being calculated.
 */
@Composable
internal fun OverviewLoadingCard() {
    val scheme = MaterialTheme.colorScheme
    CompressSurface {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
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
                    .padding(start = 12.dp, end = 8.dp),
            ) {
                Text(
                    stringResource(R.string.compress_hub_loading_title),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
                Text(
                    stringResource(R.string.compress_hub_loading_body),
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            RefreshingBadge()
        }
    }
}
