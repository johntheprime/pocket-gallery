package com.pocketgallery.ui.detail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pocketgallery.R
import com.pocketgallery.data.GalleryRepository.SimilarPhoto
import com.pocketgallery.data.embedding.SimilarityBands
import com.pocketgallery.ui.gallery.PhotoCell
import kotlin.math.roundToInt

/**
 * Grouped "Find similar" results: one grid, sections per 10% confidence band.
 * Bands entirely below the user's default threshold start folded so the first
 * screen only shows confident matches; tapping a band header expands it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SimilarResultsScreen(
    rows: List<SimilarPhoto>,
    thresholdPercent: Int,
    columns: Int,
    onOpen: (Long) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bands = remember(rows) {
        SimilarityBands.group(rows.map { SimilarityBands.Entry(it, it.score) })
    }
    // Explicit expand/collapse taps override the default fold state. Keyed by
    // band start so a threshold change only re-folds untouched bands.
    var overrides by remember { mutableStateOf<Map<Int, Boolean>>(emptyMap()) }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.Default.ArrowBack,
                            stringResource(R.string.action_cancel),
                        )
                    }
                },
                title = { Text(stringResource(R.string.detail_similar_title)) },
            )
        },
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            item(key = "count", span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 4.dp)) {
                    Text(
                        stringResource(R.string.similar_results_count, rows.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        stringResource(R.string.similar_results_grouped_hint, thresholdPercent),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            for (band in bands) {
                val expanded = overrides[band.startPercent]
                    ?: !SimilarityBands.isFolded(band, thresholdPercent)
                item(key = "band-${band.startPercent}", span = { GridItemSpan(maxLineSpan) }) {
                    BandHeader(
                        band = band,
                        expanded = expanded,
                        onToggle = {
                            overrides = overrides + (band.startPercent to !expanded)
                        },
                    )
                }
                if (expanded) {
                    items(band.entries, key = { it.item.photo.id }) { entry ->
                        Box {
                            PhotoCell(
                                photo = entry.item.photo,
                                selected = false,
                                onClick = { onOpen(entry.item.photo.id) },
                            )
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.72f),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(6.dp)
                                    .clickable { onOpen(entry.item.photo.id) },
                            ) {
                                Text(
                                    stringResource(
                                        R.string.similar_result_score,
                                        (entry.score * 100).roundToInt(),
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.inverseOnSurface,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BandHeader(
    band: SimilarityBands.Band<SimilarPhoto>,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.similar_band_label, band.startPercent, band.endPercent),
            style = MaterialTheme.typography.titleSmall,
        )
        Text(
            stringResource(R.string.similar_band_count, band.count),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp),
        )
        Spacer(Modifier.weight(1f))
        if (!expanded) {
            Text(
                stringResource(R.string.similar_band_show),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Icon(
            if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = stringResource(
                if (expanded) R.string.similar_band_hide else R.string.similar_band_show,
            ),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}
