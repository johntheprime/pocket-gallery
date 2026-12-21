package com.pocketgallery.ui.search

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketgallery.R
import com.pocketgallery.ui.common.VMFactory
import com.pocketgallery.ui.gallery.PhotoCell
import com.pocketgallery.ui.theme.withDockClearance
import kotlin.math.roundToInt

/**
 * Full-text search (OCR text + filenames + system album names). Results keep FTS
 * coverage and open the shared viewer on the tapped row.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun SearchScreen(
    app: Application,
    onOpenViewer: (photoIds: List<Long>, startIndex: Int, query: String?) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    vm: SearchViewModel = viewModel(factory = VMFactory.of { SearchViewModel(app) }),
) {
    val query by vm.queryText.collectAsState()
    val results by vm.results.collectAsState()
    val indexing by vm.indexing.collectAsState()
    val history by vm.history.collectAsState()
    val columns by vm.gridColumns.collectAsState()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    // Opening a result must not clear the session: coming back from the viewer
    // restores the same query and results. Any other leave (back, tab switch)
    // starts the next visit blank.
    var openingViewer by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            keyboard?.hide()
            if (!openingViewer) vm.reset()
        }
    }

    LaunchedEffect(Unit) {
        // Returning from the viewer keeps the query; do not pop the keyboard
        // over the restored results.
        if (query.isEmpty()) {
            focus.requestFocus()
            keyboard?.show()
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            // Compact one-line search bar: back chevron + slim rounded field,
            // pinned below the status bar. Opaque, so scrolled results cannot
            // show through behind the field.
            Surface(color = MaterialTheme.colorScheme.surface) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(start = 2.dp, end = 10.dp, top = 2.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                        Icon(
                            Icons.Default.ArrowBack,
                            stringResource(R.string.action_cancel),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.weight(1f).height(40.dp),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Default.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                            Box(Modifier.weight(1f).padding(start = 6.dp)) {
                                // foundation BasicTextField has no placeholder
                                // slot — draw one behind the field.
                                if (query.isEmpty()) {
                                    Text(
                                        stringResource(R.string.search_hint),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                    )
                                }
                                BasicTextField(
                                    value = query,
                                    onValueChange = vm::setQuery,
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                        color = MaterialTheme.colorScheme.onSurface,
                                    ),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(
                                        onSearch = {
                                            keyboard?.hide()
                                            vm.recordQuery()
                                        },
                                    ),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(focus),
                                )
                            }
                            if (query.isNotEmpty()) {
                                IconButton(
                                    onClick = { vm.setQuery("") },
                                    modifier = Modifier.size(24.dp),
                                ) {
                                    Icon(
                                        Icons.Default.Close,
                                        stringResource(R.string.action_cancel),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        when {
            query.isBlank() -> if (history.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (indexing.active) {
                        IndexingNotice()
                    }
                    Hint(
                        text = stringResource(R.string.search_hint),
                        modifier = Modifier.fillMaxWidth().weight(1f).padding(24.dp),
                    )
                }
            } else {
                SearchHistoryList(
                    entries = history,
                    onPick = vm::setQuery,
                    onRemove = vm::removeHistoryQuery,
                    onClearAll = vm::clearHistory,
                    indexing = indexing.active,
                    modifier = Modifier.fillMaxSize().padding(padding),
                )
            }
            results.isEmpty -> if (indexing.active) {
                Hint(
                    text = stringResource(R.string.search_indexing_hint),
                    modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                )
            } else {
                Hint(
                    text = stringResource(R.string.search_no_results, query),
                    modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                )
            }
            else -> {
                // One pager over the whole result set: exact matches first,
                // semantic-only hits after them. The two groups are folded into
                // a single list with a one-tap switch, so a long semantic tail
                // cannot bury the text matches (or the other way round).
                val all = results.all
                val hasExact = results.exact.isNotEmpty()
                val hasRelated = results.related.isNotEmpty()
                var showRelated by rememberSaveable(query) { mutableStateOf(!hasExact) }
                val activeRelated = hasRelated && (showRelated || !hasExact)
                val open: (Int) -> Unit = { index ->
                    // Carry the query: the viewer highlights the matched OCR
                    // lines (reverse lookup). Mark this as a viewer push so the
                    // session survives the trip.
                    openingViewer = true
                    vm.recordQuery()
                    onOpenViewer(all.map { it.id }, index, query)
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = padding.withDockClearance(),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    item(
                        key = "count",
                        span = { GridItemSpan(maxLineSpan) },
                    ) {
                        Text(
                            stringResource(R.string.search_results, all.size),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 4.dp),
                        )
                    }
                    if (indexing.active) {
                        item(key = "indexing", span = { GridItemSpan(maxLineSpan) }) {
                            IndexingNotice()
                        }
                    }
                    if (hasExact && hasRelated) {
                        item(key = "section-toggle", span = { GridItemSpan(maxLineSpan) }) {
                            SectionToggle(
                                exactCount = results.exact.size,
                                relatedCount = results.related.size,
                                showRelated = activeRelated,
                                onChange = { showRelated = it },
                            )
                        }
                    }
                    if (activeRelated) {
                        item(key = "hdr-related", span = { GridItemSpan(maxLineSpan) }) {
                            SectionHeader(
                                title = stringResource(
                                    R.string.search_section_related,
                                    results.related.size,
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
                                // Offset by the exact section so the pager
                                // opens on the tapped photo.
                                onClick = { open(results.exact.size + index) },
                            )
                        }
                    } else {
                        item(key = "hdr-exact", span = { GridItemSpan(maxLineSpan) }) {
                            SectionHeader(
                                title = stringResource(
                                    R.string.search_section_exact,
                                    results.exact.size,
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
                                onClick = { open(index) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Recent queries shown while the field is empty: tap to run, × to forget. */
@Composable
private fun SearchHistoryList(
    entries: List<String>,
    onPick: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClearAll: () -> Unit,
    indexing: Boolean,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier) {
        if (indexing) {
            item(key = "indexing") { IndexingNotice() }
        }
        item(key = "history-header") {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.search_history),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onClearAll) {
                    Text(stringResource(R.string.search_history_clear_all))
                }
            }
        }
        items(entries, key = { it }) { entry ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onPick(entry) }
                    .padding(start = 20.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Default.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = entry,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 14.dp, end = 8.dp),
                )
                IconButton(
                    onClick = { onRemove(entry) },
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        Icons.Default.Close,
                        stringResource(R.string.search_history_remove, entry),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

/** Two tabs in one row: text matches on the left, semantic hits on the right. */
@Composable
private fun SectionToggle(
    exactCount: Int,
    relatedCount: Int,
    showRelated: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SectionTab(
            label = stringResource(R.string.search_section_exact, exactCount),
            selected = !showRelated,
            onClick = { onChange(false) },
            modifier = Modifier.weight(1f),
        )
        SectionTab(
            label = stringResource(R.string.search_section_related, relatedCount),
            selected = showRelated,
            onClick = { onChange(true) },
            modifier = Modifier.weight(1f),
        )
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
        shape = RoundedCornerShape(18.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        modifier = modifier
            .height(36.dp)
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
            .padding(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 6.dp),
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

/** Compact notice shown while indexing keeps adding to the search index. */
@Composable
private fun IndexingNotice(modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.search_indexing_banner),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
    )
}

@Composable
private fun Hint(text: String, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
