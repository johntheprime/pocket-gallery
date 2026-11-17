package com.pocketgallery.ui.search

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketgallery.R
import com.pocketgallery.ui.common.VMFactory
import com.pocketgallery.ui.gallery.PhotoCell

/**
 * Full-text search (OCR text + filenames + album names). Results keep FTS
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
    val columns by vm.gridColumns.collectAsState()
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }

    // Leaving the search screen (back, tab switch, or opening a result) clears
    // the session so the next visit starts blank (reported: old query/results
    // were still there).
    DisposableEffect(Unit) {
        onDispose {
            keyboard?.hide()
            vm.reset()
        }
    }

    LaunchedEffect(Unit) {
        focus.requestFocus()
        keyboard?.show()
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Default.ArrowBack, stringResource(R.string.action_cancel))
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = vm::setQuery,
                    placeholder = { Text(stringResource(R.string.search_hint)) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { vm.setQuery("") }) {
                                Icon(Icons.Default.Close, stringResource(R.string.action_cancel))
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focus),
                )
            }
        },
    ) { padding ->
        when {
            query.isBlank() -> Hint(
                text = stringResource(R.string.search_hint),
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
            )
            results.isEmpty() -> Hint(
                text = stringResource(R.string.search_no_results, query),
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
            )
            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                modifier = Modifier.fillMaxSize(),
                contentPadding = padding,
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                item(
                    key = "count",
                    span = { GridItemSpan(maxLineSpan) },
                ) {
                    Text(
                        stringResource(R.string.search_results, results.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 4.dp),
                    )
                }
                itemsIndexed(results, key = { _, photo -> photo.id }) { index, photo ->
                    PhotoCell(
                        photo = photo,
                        selected = false,
                        onClick = {
                            // Carry the query: the viewer highlights the
                            // matched OCR lines (reverse lookup).
                            onOpenViewer(results.map { it.id }, index, query)
                        },
                    )
                }
            }
        }
    }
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
