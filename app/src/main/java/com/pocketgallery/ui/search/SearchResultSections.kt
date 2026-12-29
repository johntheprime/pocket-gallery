package com.pocketgallery.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pocketgallery.R
import com.pocketgallery.data.GalleryRepository.FusedSearchResults
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.settings.SearchFileNameDisplay
import com.pocketgallery.ui.common.ReportScrollDirection
import com.pocketgallery.ui.gallery.PhotoCell
import kotlin.math.roundToInt

/**
 * Result grid for the search screen: lexical text hits, semantic-only hits and
 * YOLO object matches shown as separate, explicitly labelled sections so the
 * different score meanings (FTS, cosine, detector confidence) are never mixed.
 */
@Composable
internal fun SearchResultsGrid(
    results: FusedSearchResults,
    columns: Int,
    indexingActive: Boolean,
    query: String,
    conditions: List<String> = emptyList(),
    fileNameDisplay: SearchFileNameDisplay = SearchFileNameDisplay(),
    onRefine: () -> Unit = {},
    onOpen: (Int) -> Unit,
    onScrollDirection: (Int) -> Unit = {},
) {
    val all = results.all
    val exactCount = results.exact.size
    val relatedCount = results.related.size
    val objectCount = results.objects.size
    val hasExact = exactCount > 0
    val hasRelated = relatedCount > 0
    val hasObjects = objectCount > 0
    var selectedSection by rememberSaveable(query) {
        mutableStateOf(
            when {
                hasExact -> SECTION_EXACT
                hasRelated -> SECTION_RELATED
                else -> SECTION_OBJECTS
            },
        )
    }
    val activeSection = when {
        selectedSection == SECTION_EXACT && hasExact -> SECTION_EXACT
        selectedSection == SECTION_RELATED && hasRelated -> SECTION_RELATED
        selectedSection == SECTION_OBJECTS && hasObjects -> SECTION_OBJECTS
        hasExact -> SECTION_EXACT
        hasRelated -> SECTION_RELATED
        else -> SECTION_OBJECTS
    }
    val sectionCount = listOf(hasExact, hasRelated, hasObjects).count { it }
    val open: (Int) -> Unit = onOpen
    val nameLabel: (PhotoEntity) -> String? = if (fileNameDisplay.enabled) {
        { it.displayName }
    } else {
        { null }
    }
    val nameSizeSp = fileNameDisplay.sizeSp.toFloat()
    val nameColor = Color(fileNameDisplay.colorArgb)
    val gridState = rememberLazyGridState()
    ReportScrollDirection(gridState, onScrollDirection)
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(columns),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 4.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        item(key = "summary", span = { GridItemSpan(maxLineSpan) }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 4.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.search_results, all.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onRefine,
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Text(
                            stringResource(R.string.search_refine),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
                if (conditions.size > 1) {
                    Text(
                        stringResource(
                            R.string.search_all_conditions,
                            conditions.joinToString(" · "),
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (indexingActive) {
            item(key = "indexing", span = { GridItemSpan(maxLineSpan) }) {
                IndexingNotice(Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
            }
        }
        if (sectionCount > 1) {
            item(key = "section-toggle", span = { GridItemSpan(maxLineSpan) }) {
                SectionToggle(
                    exactCount = exactCount,
                    relatedCount = relatedCount,
                    objectCount = objectCount,
                    selected = activeSection,
                    onSelect = { selectedSection = it },
                )
            }
        }
        when (activeSection) {
            SECTION_RELATED -> {
                item(key = "hdr-related", span = { GridItemSpan(maxLineSpan) }) {
                    SectionHeader(
                        title = stringResource(
                            R.string.search_section_related,
                            relatedCount,
                        ),
                        hint = stringResource(R.string.search_section_related_hint),
                    )
                }
                itemsIndexed(
                    results.related,
                    key = { _, entry -> "r-${entry.photo.id}" },
                ) { index, entry ->
                    PhotoCell(
                        photo = entry.photo,
                        selected = false,
                        scorePercent = (entry.score * 100).roundToInt(),
                        label = nameLabel(entry.photo),
                        labelSizeSp = nameSizeSp,
                        labelColor = nameColor,
                        onClick = { open(exactCount + index) },
                    )
                }
            }
            SECTION_OBJECTS -> {
                item(key = "hdr-objects", span = { GridItemSpan(maxLineSpan) }) {
                    SectionHeader(
                        title = stringResource(
                            R.string.search_section_objects,
                            objectCount,
                        ),
                        hint = stringResource(R.string.search_section_objects_hint),
                    )
                }
                itemsIndexed(
                    results.objects,
                    key = { _, entry -> "o-${entry.photo.id}" },
                ) { index, entry ->
                    PhotoCell(
                        photo = entry.photo,
                        selected = false,
                        scorePercent = (entry.score * 100).roundToInt(),
                        label = nameLabel(entry.photo),
                        labelSizeSp = nameSizeSp,
                        labelColor = nameColor,
                        onClick = { open(exactCount + relatedCount + index) },
                    )
                }
            }
            else -> {
                item(key = "hdr-exact", span = { GridItemSpan(maxLineSpan) }) {
                    SectionHeader(
                        title = stringResource(
                            R.string.search_section_exact,
                            exactCount,
                        ),
                    )
                }
                itemsIndexed(
                    results.exact,
                    key = { _, photo -> "e-${photo.id}" },
                ) { index, photo ->
                    PhotoCell(
                        photo = photo,
                        selected = false,
                        label = nameLabel(photo),
                        labelSizeSp = nameSizeSp,
                        labelColor = nameColor,
                        onClick = { open(index) },
                    )
                }
            }
        }
    }
}

private const val SECTION_EXACT = 0
private const val SECTION_RELATED = 1
private const val SECTION_OBJECTS = 2

/** Full-width tabs for the result groups that are present (text / semantic / objects). */
@Composable
private fun SectionToggle(
    exactCount: Int,
    relatedCount: Int,
    objectCount: Int,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (exactCount > 0) {
            SectionTab(
                label = stringResource(R.string.search_section_exact, exactCount),
                selected = selected == SECTION_EXACT,
                onClick = { onSelect(SECTION_EXACT) },
                modifier = Modifier.weight(1f),
            )
        }
        if (relatedCount > 0) {
            SectionTab(
                label = stringResource(R.string.search_section_related, relatedCount),
                selected = selected == SECTION_RELATED,
                onClick = { onSelect(SECTION_RELATED) },
                modifier = Modifier.weight(1f),
            )
        }
        if (objectCount > 0) {
            SectionTab(
                label = stringResource(R.string.search_section_objects, objectCount),
                selected = selected == SECTION_OBJECTS,
                onClick = { onSelect(SECTION_OBJECTS) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SectionTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        modifier = modifier
            .height(48.dp)
            .clickable(onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
            )
        }
    }
}

/** Section divider for the exact-match and semantic-only result groups. */
@Composable
private fun SectionHeader(title: String, hint: String? = null) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 6.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (hint != null) {
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
