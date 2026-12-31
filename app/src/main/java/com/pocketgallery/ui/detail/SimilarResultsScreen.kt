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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pocketgallery.R
import com.pocketgallery.data.GalleryRepository.SimilarPhoto
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.settings.SearchFileNameDisplay
import com.pocketgallery.data.embedding.RegionCrop
import com.pocketgallery.data.embedding.SimilarityBands
import com.pocketgallery.ui.gallery.PhotoCell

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
    onThresholdChange: (Int) -> Unit = {},
    shapePriority: Boolean = false,
    onShapePriorityChange: (Boolean) -> Unit = {},
    canExitAll: Boolean = false,
    exitLabel: String = "",
    onExitAll: () -> Unit = {},
    sourcePhoto: PhotoEntity? = null,
    onOpenOriginal: () -> Unit = {},
    fileNameDisplay: SearchFileNameDisplay = SearchFileNameDisplay(),
    region: RegionCrop.NormRect? = null,
    sourceDisplayedSize: Pair<Int, Int>? = null,
    modifier: Modifier = Modifier,
) {
    val bands = remember(rows) {
        SimilarityBands.group(rows.map { SimilarityBands.Entry(it, it.score) })
    }
    // Explicit expand/collapse taps override the default fold state. Keyed by
    // band start so a threshold change only re-folds untouched bands.
    var overrides by remember { mutableStateOf<Map<Int, Boolean>>(emptyMap()) }
    var similarityOpen by remember { mutableStateOf(false) }
    var sliderValue by remember(thresholdPercent) {
        mutableFloatStateOf(thresholdPercent.toFloat())
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.Default.ArrowBack,
                            stringResource(R.string.action_back),
                        )
                    }
                },
                title = {
                    Text(
                        stringResource(
                            if (region != null) R.string.region_similar_title
                            else R.string.detail_similar_title,
                        ),
                    )
                },
                actions = {
                    if (canExitAll) {
                        TextButton(onClick = onExitAll) {
                            Text(exitLabel, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                },
            )
        },
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            if (sourcePhoto != null) {
                item(key = "original", span = { GridItemSpan(maxLineSpan) }) {
                    SimilarOriginalCard(
                        photo = sourcePhoto,
                        onClick = onOpenOriginal,
                        fileNameDisplay = fileNameDisplay,
                        region = region,
                        sourceDisplayedSize = sourceDisplayedSize,
                    )
                }
            }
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
            item(key = "sensitivity", span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { similarityOpen = !similarityOpen },
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(R.string.similar_similarity_title),
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                "$thresholdPercent%",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Icon(
                                if (similarityOpen) Icons.Default.KeyboardArrowUp
                                else Icons.Default.KeyboardArrowDown,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    if (similarityOpen) {
                        Slider(
                            value = sliderValue,
                            onValueChange = { sliderValue = it },
                            onValueChangeFinished = {
                                onThresholdChange(sliderValue.toInt())
                            },
                            valueRange = 50f..99f,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            stringResource(
                                R.string.similar_similarity_hint,
                                sliderValue.toInt(),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item(key = "shape_priority", span = { GridItemSpan(maxLineSpan) }) {
                ShapePriorityCard(
                    enabled = shapePriority,
                    onToggle = onShapePriorityChange,
                )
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
                        PhotoCell(
                            photo = entry.item.photo,
                            selected = false,
                            scorePercent = SimilarityBands.displayPercent(entry.score),
                            label = if (fileNameDisplay.enabled) entry.item.photo.displayName else null,
                            labelSizeSp = fileNameDisplay.sizeSp.toFloat(),
                            labelColor = Color(fileNameDisplay.colorArgb),
                            onClick = { onOpen(entry.item.photo.id) },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Ignore-color similarity toggle: matches are ranked by the stored shape /
 * outline descriptors instead of tone, so photos that differ strongly in
 * color can still surface when their structure matches.
 */
@Composable
private fun ShapePriorityCard(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.similar_shape_priority_title),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    stringResource(R.string.similar_shape_priority_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggle,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

/** Pinned source photo above the similar bands so the reference stays visible. */
@Composable
private fun SimilarOriginalCard(    photo: PhotoEntity,
    onClick: () -> Unit,
    fileNameDisplay: SearchFileNameDisplay = SearchFileNameDisplay(),
    region: RegionCrop.NormRect? = null,
    sourceDisplayedSize: Pair<Int, Int>? = null,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(64.dp)) {
                PhotoCell(photo = photo, selected = false, onClick = {}, clickable = false)
                if (region != null) {
                    val (w, h) = sourceDisplayedSize ?: (photo.width to photo.height)
                    RegionOutline(
                        region = region,
                        imageWidth = w,
                        imageHeight = h,
                        scale = RegionOutlineScale.COVER,
                        modifier = Modifier.matchParentSize(),
                    )
                }
            }
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 12.dp, end = 8.dp),
            ) {
                Text(
                    stringResource(
                        if (region != null) R.string.region_original_title
                        else R.string.similar_original_title,
                    ),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    stringResource(
                        if (region != null) R.string.region_original_hint
                        else R.string.similar_original_hint,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (fileNameDisplay.enabled) {
                    Text(
                        photo.displayName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            Icon(
                Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
