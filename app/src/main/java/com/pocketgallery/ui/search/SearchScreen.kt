package com.pocketgallery.ui.search

import android.app.Application
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketgallery.R
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.search.SearchQuery
import com.pocketgallery.ui.common.DockMetrics
import com.pocketgallery.ui.common.ReportScrollDirection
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
    /** Bumped by "Exit search" outside SearchScreen to clear the kept session. */
    searchResetTick: Long = 0L,
    dockVisible: Boolean = true,
    /** Forwarded scroll direction for the floating dock auto-hide policy. */
    onScrollDirection: (Int) -> Unit = {},
    modifier: Modifier = Modifier,
    vm: SearchViewModel = viewModel(factory = VMFactory.of { SearchViewModel(app) }),
) {
    val query by vm.queryText.collectAsState()
    val search by vm.search.collectAsState()
    val phase = searchPhase(query, search) { it.isEmpty }
    val indexing by vm.indexing.collectAsState()
    val history by vm.history.collectAsState()
    val columns by vm.gridColumns.collectAsState()
    val fileNameDisplay by vm.fileNameDisplay.collectAsState()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    // The field owns a TextFieldValue so programmatic fills (history pick,
    // reset) can choose where the caret lands instead of resetting to 0.
    var fieldValue by remember {
        mutableStateOf(TextFieldValue(query, selection = TextRange(query.length)))
    }
    LaunchedEffect(query) {
        if (fieldValue.text != query) {
            fieldValue = TextFieldValue(query, selection = TextRange(query.length))
        }
    }
    // Opening a result must not clear the session: coming back from the viewer
    // restores the same query and results. Any other leave (tab switch) starts
    // the next visit blank.
    var openingViewer by remember { mutableStateOf(false) }

    LaunchedEffect(searchResetTick) {
        if (searchResetTick > 0L) vm.reset()
    }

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
                        value = fieldValue,
                        onValueChange = { value ->
                            fieldValue = value
                            vm.setQuery(value.text)
                        },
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
                .padding(padding)
                .statusBarsPadding(),
        ) {
            Box(Modifier.fillMaxSize().weight(1f)) {
            when (phase) {
                SearchPhase.Idle -> if (history.isEmpty()) {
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
                        onPick = { entry ->
                            fieldValue = TextFieldValue(
                                entry,
                                selection = TextRange(entry.length),
                            )
                            vm.setQuery(entry)
                        },
                        onRemove = vm::removeHistoryQuery,
                        onClearAll = vm::clearHistory,
                        indexing = indexing.active,
                        onScrollDirection = onScrollDirection,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                SearchPhase.Loading -> SearchLoading(
                    columns = columns,
                    modifier = Modifier.fillMaxSize(),
                )
                SearchPhase.Empty -> {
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
                SearchPhase.Results -> {
                    val results = search.results
                    SearchResultsGrid(
                        results = results,
                        columns = columns,
                        indexingActive = indexing.active,
                        query = query,
                        conditions = SearchQuery.conditions(query),
                        fileNameDisplay = fileNameDisplay,
                        onRefine = {
                            val base = fieldValue.text.trimEnd()
                            val next = when {
                                base.isEmpty() -> ""
                                base.last() in ",，;；" -> "$base "
                                else -> "$base, "
                            }
                            fieldValue = TextFieldValue(next, selection = TextRange(next.length))
                            vm.setQuery(next)
                            focus.requestFocus()
                            keyboard?.show()
                        },
                        onScrollDirection = onScrollDirection,
                        onOpen = { index ->
                            openingViewer = true
                            vm.recordQuery()
                            onOpenViewer(results.all, index, query)
                        },
                    )
                }
            }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SearchField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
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
                if (value.text.isEmpty()) {
                    Text(
                        stringResource(R.string.search_hint),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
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
            if (value.text.isNotEmpty()) {
                IconButton(
                    onClick = { onValueChange(TextFieldValue("")) },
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
    onScrollDirection: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    ReportScrollDirection(listState, onScrollDirection)
    LazyColumn(state = listState, modifier = modifier) {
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

/** Slim opaque indexing strip shared by idle/history/results states. */
@Composable
internal fun IndexingNotice(modifier: Modifier = Modifier) {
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

/**
 * Pending search placeholder: motion starts immediately while the debounced
 * query runs, so the settled "no results" state is never flashed first.
 */
@Composable
private fun SearchLoading(columns: Int, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "search-loading")
    val pulse by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 700, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "search-loading-pulse",
    )
    Column(
        modifier = modifier.padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 4.dp, bottom = 12.dp),
        ) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.search_searching),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        repeat(3) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                repeat(columns.coerceAtLeast(1)) {
                    Box(
                        Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = pulse),
                            ),
                    )
                }
            }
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
