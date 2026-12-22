package com.pocketgallery.ui.search

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketgallery.R
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.ui.common.DockMetrics
import com.pocketgallery.ui.common.VMFactory
import com.pocketgallery.ui.gallery.PhotoCell
import kotlin.math.roundToInt

/**
 * Search root destination (F51): the field is anchored at the bottom above
 * the navigation bar, rises with the keyboard, and does not pop the keyboard
 * on tab entry. Results keep FTS + semantic groups, live updates while
 * indexing, recent history and the shared viewer handoff.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun SearchScreen(
    app: Application,
    onOpenViewer: (photos: List<PhotoEntity>, startIndex: Int, query: String?) -> Unit,
    onBack: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
    dockVisible: Boolean = true,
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
    // restores the same query and results. Any other leave (tab switch) starts
    // the next visit blank.
    var openingViewer by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            keyboard?.hide()
            if (!openingViewer) vm.reset()
        }
    }

    Scaffold(
        modifier = modifier.imePadding(),
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.background) {
                Column(
                    Modifier.then(
                        if (dockVisible) {
                            // Keep the field above the floating dock capsule;
                            // with the keyboard up the dock is hidden and
                            // imePadding lifts this bar above the IME.
                            Modifier
                                .navigationBarsPadding()
                                .padding(bottom = DockMetrics.ContentClearance)
                        } else {
                            Modifier
                        },
                    ),
                ) {
                    SearchField(
                        query = query,
                        onQueryChange = vm::setQuery,
                        onSearch = {
                            keyboard?.hide()
                            vm.recordQuery()
                        },
                        focusRequester = focus,
                    )
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .height(52.dp)
                    .padding(end = 10.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onOpenSettings != null) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = onOpenSettings),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Default.Settings,
                                contentDescription = stringResource(R.string.tab_settings),
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
            Box(Modifier.fillMaxSize().weight(1f)) {
            when {
                query.isBlank() -> if (history.isEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (indexing.active) {
                            IndexingNotice(Modifier.padding(top = 10.dp))
                        }
                        IdleHint(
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
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                results.isEmpty -> {
                    if (indexing.active) {
                        Column(Modifier.fillMaxSize()) {
                            IndexingNotice(Modifier.padding(top = 10.dp))
                            Hint(
                                text = stringResource(R.string.search_indexing_hint),
                                modifier = Modifier.fillMaxWidth().weight(1f).padding(24.dp),
                            )
                        }
                    } else {
                        Hint(
                            text = stringResource(R.string.search_no_results, query),
                            modifier = Modifier.fillMaxSize().padding(24.dp),
                        )
                    }
                }
                else -> {
                    val all = results.all
                    val hasExact = results.exact.isNotEmpty()
                    val hasRelated = results.related.isNotEmpty()
                    var showRelated by rememberSaveable(query) { mutableStateOf(!hasExact) }
                    val activeRelated = hasRelated && (showRelated || !hasExact)
                    val open: (Int) -> Unit = { index ->
                        openingViewer = true
                        vm.recordQuery()
                        onOpenViewer(all, index, query)
                    }
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(0.dp),
                    ) {
                        item(key = "summary", span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                stringResource(R.string.search_results, all.size),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 4.dp),
                            )
                        }
                        if (indexing.active) {
                            item(key = "indexing", span = { GridItemSpan(maxLineSpan) }) {
                                IndexingNotice(Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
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
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    focusRequester: FocusRequester,
) {
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .height(48.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Default.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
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
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )
            }
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = stringResource(R.string.action_cancel),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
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
            item(key = "indexing") {
                IndexingNotice(Modifier.padding(top = 10.dp))
            }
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

/** Two tabs in one full-width row: text matches left, semantic hits right. */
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
            .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 6.dp),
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

/** Slim opaque indexing strip shared by idle/history/results states. */
@Composable
private fun IndexingNotice(modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.search_indexing_banner),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun IdleHint(modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Default.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(40.dp),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(R.string.search_idle_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.search_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Hint(text: String, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
