package com.pocketgallery.ui.albums

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import com.pocketgallery.Container
import com.pocketgallery.R
import com.pocketgallery.data.db.entity.AlbumEntity
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.settings.GridDensity
import com.pocketgallery.ui.common.VMFactory
import com.pocketgallery.ui.gallery.GridPinch
import com.pocketgallery.ui.gallery.ScrollDirection
import com.pocketgallery.ui.gallery.photoUri
import com.pocketgallery.ui.gallery.pinchDensity
import com.pocketgallery.ui.theme.withDockClearance
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One-shot album contents; refresh() re-reads after edits elsewhere. */
class AlbumDetailViewModel(
    app: Application,
    private val albumId: Long,
) : ViewModel() {

    data class UiState(
        val album: AlbumEntity? = null,
        val photos: List<PhotoEntity> = emptyList(),
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state

    /** Global density shared with the main gallery. */
    val gridColumns: StateFlow<Int> = Container.settings.gridColumns
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GridDensity.LEVELS.first())

    fun cycleGridColumns() {
        viewModelScope.launch {
            Container.settings.setGridColumns(GridDensity.next(gridColumns.value))
        }
    }

    fun stepGridColumnsBack() {
        viewModelScope.launch {
            Container.settings.setGridColumns(GridDensity.previous(gridColumns.value))
        }
    }

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val repo = Container.repository
            val album = repo.album(albumId)
            _state.value = UiState(album, album?.let { repo.albumPhotos(it.id) } ?: emptyList())
        }
    }

    /** Delete a custom album (photos are untouched); system albums are safe. */
    fun deleteAlbum() {
        viewModelScope.launch {
            Container.repository.deleteCustomAlbum(albumId)
        }
    }
}

/** Album contents grid; taps open the shared detail viewer. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumDetailScreen(
    app: Application,
    albumId: Long,
    onBack: () -> Unit,
    onOpenViewer: (photoIds: List<Long>, startIndex: Int) -> Unit,
    onBottomBarVisible: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    vm: AlbumDetailViewModel = viewModel(
        key = "album-$albumId",
        factory = VMFactory.of { AlbumDetailViewModel(app, albumId) },
    ),
) {
    val state by vm.state.collectAsState()
    val columns by vm.gridColumns.collectAsState()
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val gridState = rememberLazyGridState()
    val pinch = remember { GridPinch() }
    // Same cell-sized thumbnail decode as the main gallery (smooth at 16 cols).
    val density = LocalDensity.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val thumbSizePx = remember(columns, screenWidthDp, density) {
        with(density) { (screenWidthDp.toFloat() / columns).dp.roundToPx() }
    }

    LaunchedEffect(gridState) {
        var previousIndex = gridState.firstVisibleItemIndex
        var previousOffset = gridState.firstVisibleItemScrollOffset
        snapshotFlow {
            gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
        }.collect { (index, offset) ->
            if (index == 0 && offset == 0) {
                onBottomBarVisible(true)
            } else when (ScrollDirection.of(previousIndex, previousOffset, index, offset)) {
                ScrollDirection.DOWN -> onBottomBarVisible(false)
                ScrollDirection.UP -> onBottomBarVisible(true)
            }
            previousIndex = index
            previousOffset = offset
        }
    }
    DisposableEffect(Unit) {
        onDispose { onBottomBarVisible(true) }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(state.album?.name ?: "") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, stringResource(R.string.action_cancel))
                    }
                },
                actions = {
                    val custom = state.album?.isSystem == false
                    if (custom) {
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(Icons.Default.Delete, stringResource(R.string.album_delete))
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (state.photos.isEmpty()) {
            Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(R.string.album_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = gridState,
                modifier = Modifier
                    .fillMaxSize()
                    .pinchDensity(
                        pinch = pinch,
                        onMoreColumns = vm::cycleGridColumns,
                        onFewerColumns = vm::stepGridColumnsBack,
                    ),
                contentPadding = padding.withDockClearance(),
            ) {
                items(state.photos, key = { it.id }) { photo ->
                    AlbumPhotoCell(
                        photo = photo,
                        thumbSizePx = thumbSizePx,
                        onClick = {
                            onOpenViewer(
                                state.photos.map { it.id },
                                state.photos.indexOfFirst { it.id == photo.id },
                            )
                        },
                    )
                }
            }
        }
    }

    if (showDeleteConfirm && state.album != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(stringResource(R.string.album_delete)) },
            text = {
                Text(stringResource(R.string.album_delete_confirm, state.album!!.name))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        vm.deleteAlbum()
                        onBack()
                    },
                ) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun AlbumPhotoCell(photo: PhotoEntity, thumbSizePx: Int = 0, onClick: () -> Unit) {
    Box(
        Modifier
            .padding(1.dp)
            .aspectRatio(1f)
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick),
    ) {
        val context = LocalContext.current
        val model = remember(photo.id, photo.sizeBytes, thumbSizePx) {
            ImageRequest.Builder(context)
                .data(photoUri(photo))
                .apply {
                    if (thumbSizePx > 0) size(thumbSizePx)
                    setParameter("v", photo.sizeBytes.toString())
                    if (photo.isVideo) decoderFactory(VideoFrameDecoder.Factory())
                }
                .build()
        }
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant))
        AsyncImage(
            model = model,
            contentDescription = photo.displayName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
