package com.pocketgallery.ui.gallery

import android.app.Application
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.PhotoAlbum
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import com.pocketgallery.R
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.ui.albums.AlbumChooserDialog
import com.pocketgallery.ui.common.VMFactory

fun photoUri(photo: PhotoEntity): android.net.Uri =
    android.content.ContentUris.withAppendedId(
        android.provider.MediaStore.Files.getContentUri(
            android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY,
        ),
        photo.id,
    )

/**
 * Month-grouped gallery grid (phase 2): tap opens the viewer, long-press
 * selects; the action bar offers delete (OS trash) / archive / album.
 * OCR, compress and apply-rules join the bar in phases 3–4.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    app: Application,
    onOpenViewer: (photoIds: List<Long>, startIndex: Int) -> Unit,
    onOpenScan: () -> Unit,
    onBottomBarVisible: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    vm: GalleryViewModel = viewModel(factory = VMFactory.of { GalleryViewModel(app) }),
) {
    val state by vm.state.collectAsState()
    val photos by vm.photos.collectAsState()
    val archived by vm.archived.collectAsState()
    val customAlbums by vm.customAlbums.collectAsState()
    val columns by vm.gridColumns.collectAsState()
    val gridState = rememberLazyGridState()

    // Auto-hide the bottom bar while scrolling down, restore on scroll up.
    LaunchedEffect(gridState) {
        var previousIndex = gridState.firstVisibleItemIndex
        var previousOffset = gridState.firstVisibleItemScrollOffset
        snapshotFlow {
            gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
        }.collect { (index, offset) ->
            if (index == 0 && offset == 0) {
                // Always restore at the very top.
                onBottomBarVisible(true)
            } else when (ScrollDirection.of(previousIndex, previousOffset, index, offset)) {
                ScrollDirection.DOWN -> onBottomBarVisible(false)
                ScrollDirection.UP -> onBottomBarVisible(true)
            }
            previousIndex = index
            previousOffset = offset
        }
    }
    // Restore the bar when leaving the gallery (tab switch, viewer, scan).
    DisposableEffect(Unit) {
        onDispose { onBottomBarVisible(true) }
    }
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var showAlbumDialog by remember { mutableStateOf(false) }

    val visible = if (state.showArchived) archived else photos
    val sections = remember(visible) { MonthSections.group(visible) }

    val trashLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { vm.onTrashLaunched() }

    LaunchedEffect(state.pendingTrash) {
        state.pendingTrash?.let { pending ->
            try {
                trashLauncher.launch(
                    IntentSenderRequest.Builder(pending.intentSender).build(),
                )
            } catch (e: Exception) {
                vm.onTrashLaunched() // dialog could not start; treat as done
            }
        }
    }

    LaunchedEffect(state.token) {
        val msg = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(
            context.getString(msg, *state.messageArgs.toTypedArray()),
            duration = SnackbarDuration.Short,
        )
        vm.consumeMessage()
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            // Opaque surface: the chip row lives in the top bar, and scrolled
            // grid content must not show through it (top-bar overlap bug).
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column {
                    TopAppBar(
                        title = { Text(stringResource(R.string.app_name)) },
                        actions = {
                            IconButton(onClick = vm::cycleGridColumns) {
                                Icon(
                                    Icons.Default.GridView,
                                    stringResource(R.string.action_grid_density),
                                )
                            }
                            IconButton(onClick = onOpenScan) {
                                Icon(Icons.Default.DocumentScanner, stringResource(R.string.scan_title))
                            }
                            if (state.syncing) {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                            } else {
                                IconButton(onClick = vm::sync) {
                                    Icon(Icons.Default.Refresh, stringResource(R.string.action_sync))
                                }
                            }
                        },
                    )
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = !state.showArchived,
                            onClick = { vm.setShowArchived(false) },
                            label = { Text(stringResource(R.string.filter_show_all)) },
                        )
                        FilterChip(
                            selected = state.showArchived,
                            onClick = { vm.setShowArchived(true) },
                            label = { Text(stringResource(R.string.filter_show_archived)) },
                        )
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (state.selection.isNotEmpty()) {
                SelectionBar(
                    count = state.selection.size,
                    showArchived = state.showArchived,
                    onAlbum = { showAlbumDialog = true },
                    onArchive = {
                        if (state.showArchived) vm.requestUnarchiveSelected() else vm.requestArchiveSelected()
                    },
                    onDelete = vm::requestDelete,
                    onClear = vm::clearSelection,
                )
            }
        },
    ) { padding ->
        if (visible.isEmpty()) {
            Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(
                        if (state.showArchived) R.string.grid_empty_archived else R.string.grid_empty,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = gridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = padding,
            ) {
                sections.forEach { section ->
                    if (section.firstOfYear) {
                        item(
                            key = "year-${section.year}",
                            span = { GridItemSpan(maxLineSpan) },
                        ) {
                            Text(
                                section.year.toString(),
                                style = MaterialTheme.typography.headlineSmall,
                                modifier = Modifier.padding(start = 12.dp, top = 20.dp),
                            )
                        }
                    }
                    item(
                        key = "month-${section.year}-${section.month}",
                        span = { GridItemSpan(maxLineSpan) },
                    ) {
                        Text(
                            section.label(stringResource(R.string.month_pattern)),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(start = 12.dp, top = 16.dp, bottom = 4.dp),
                        )
                    }
                    items(section.photos, key = { it.id }) { photo ->
                        PhotoCell(
                            photo = photo,
                            selected = photo.id in state.selection,
                            onClick = {
                                if (state.selection.isEmpty()) {
                                    val index = visible.indexOfFirst { it.id == photo.id }
                                    onOpenViewer(visible.map { it.id }, index)
                                } else {
                                    vm.toggleSelected(photo.id)
                                }
                            },
                            onLongClick = { vm.toggleSelected(photo.id) },
                        )
                    }
                }
            }
        }
    }

    if (showAlbumDialog) {
        AlbumChooserDialog(
            albums = customAlbums,
            onDismiss = { showAlbumDialog = false },
            onConfirm = { albumIds, newName ->
                vm.addSelectionToAlbums(albumIds, newName)
                showAlbumDialog = false
            },
        )
    }
}

@Composable
private fun SelectionBar(
    count: Int,
    showArchived: Boolean,
    onAlbum: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
    onClear: () -> Unit,
) {
    Surface(tonalElevation = 3.dp) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.selection_count, count),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f).padding(start = 16.dp),
            )
            IconButton(onClick = onAlbum) {
                Icon(Icons.Default.PhotoAlbum, stringResource(R.string.action_add_to_album))
            }
            IconButton(onClick = onArchive) {
                if (showArchived) {
                    Icon(Icons.Default.Unarchive, stringResource(R.string.action_unarchive))
                } else {
                    Icon(Icons.Default.Archive, stringResource(R.string.action_archive))
                }
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, stringResource(R.string.action_delete))
            }
            IconButton(onClick = onClear) {
                Icon(Icons.Default.Close, stringResource(R.string.action_cancel))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoCell(
    photo: PhotoEntity,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val borderColor = MaterialTheme.colorScheme.primary
    Box(
        Modifier
            .padding(1.dp)
            .aspectRatio(1f)
            .clip(RoundedCornerShape(6.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .then(
                if (selected) {
                    Modifier.border(3.dp, borderColor, RoundedCornerShape(6.dp))
                } else {
                    Modifier
                },
            ),
    ) {
        val builder = ImageRequest.Builder(LocalContext.current)
            .data(photoUri(photo))
            .setParameter("v", photo.sizeBytes.toString())
        if (photo.isVideo) builder.decoderFactory(VideoFrameDecoder.Factory())
        coil.compose.AsyncImage(
            model = builder.build(),
            contentDescription = photo.displayName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (photo.isVideo) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .background(
                        MaterialTheme.colorScheme.scrim.copy(alpha = 0.6f),
                        CircleShape,
                    )
                    .padding(3.dp),
            ) {
                Icon(
                    Icons.Default.PlayArrow,
                    contentDescription = stringResource(R.string.video_badge),
                    tint = MaterialTheme.colorScheme.inverseOnSurface,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
        if (selected) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}
