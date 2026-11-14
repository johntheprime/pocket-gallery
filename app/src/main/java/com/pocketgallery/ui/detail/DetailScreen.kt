package com.pocketgallery.ui.detail

import android.app.Application
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import com.pocketgallery.R
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.ui.common.VMFactory
import com.pocketgallery.ui.gallery.photoUri
import java.text.DateFormat
import java.util.Date

/**
 * Full-screen viewer (phase 2). Horizontal pager over the source list's
 * order; phase 3 adds the OCR text tab with tap-to-highlight overlay.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun DetailScreen(
    app: Application,
    photoIds: List<Long>,
    startIndex: Int,
    onBack: () -> Unit,
    vm: DetailViewModel = viewModel(
        key = "detail-${photoIds.hashCode()}-$startIndex",
        factory = VMFactory.of { DetailViewModel(app, photoIds, startIndex) },
    ),
) {
    val state by vm.state.collectAsState()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showInfo by remember { mutableStateOf(false) }

    val photos = state.photos
    val pagerState = rememberPagerState(
        initialPage = vm.initialIndex.coerceIn(0, (photos.size - 1).coerceAtLeast(0)),
        pageCount = { photos.size.coerceAtLeast(0) },
    )

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.collect { vm.setIndex(it) }
    }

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
                vm.onTrashLaunched()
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

    // Viewer exhausted → back to the grid.
    LaunchedEffect(photos.size) {
        if (photos.isEmpty()) onBack()
    }

    Scaffold(
        containerColor = Color.Black,
        topBar = {
            TopAppBar(
                title = {
                    if (photos.isNotEmpty()) {
                        Text(
                            stringResource(R.string.viewer_of, pagerState.currentPage + 1, photos.size),
                            color = Color.White,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.Default.ArrowBack,
                            stringResource(R.string.action_cancel),
                            tint = Color.White,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showInfo = !showInfo }) {
                        Icon(Icons.Default.Info, null, tint = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                ),
            )
        },
        bottomBar = {
            val current = photos.getOrNull(pagerState.currentPage)
            if (current != null) {
                Surface(color = Color.Black.copy(alpha = 0.6f)) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        IconButton(onClick = {
                            vm.setArchived(current.id, !current.archived)
                        }) {
                            if (current.archived) {
                                Icon(
                                    Icons.Default.Unarchive,
                                    stringResource(R.string.action_unarchive),
                                    tint = Color.White,
                                )
                            } else {
                                Icon(
                                    Icons.Default.Archive,
                                    stringResource(R.string.action_archive),
                                    tint = Color.White,
                                )
                            }
                        }
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(
                                Icons.Default.Delete,
                                stringResource(R.string.action_delete),
                                tint = Color.White,
                            )
                        }
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                key = { photos.getOrNull(it)?.id ?: it.toLong() },
            ) { page ->
                val photo = photos.getOrNull(page) ?: return@HorizontalPager
                ViewerPage(photo)
            }

            if (showInfo) {
                val current = photos.getOrNull(pagerState.currentPage)
                if (current != null) {
                    InfoPanel(current, modifier = Modifier.align(Alignment.BottomCenter))
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(stringResource(R.string.trash_confirm_title)) },
            text = {
                Text(stringResource(R.string.trash_confirm_body, 1))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        photos.getOrNull(pagerState.currentPage)?.let { vm.requestDelete(it.id) }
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
private fun ViewerPage(photo: PhotoEntity) {
    val builder = ImageRequest.Builder(LocalContext.current)
        .data(photoUri(photo))
        .crossfade(true)
    if (photo.isVideo) builder.decoderFactory(VideoFrameDecoder.Factory())
    AsyncImage(
        model = builder.build(),
        contentDescription = photo.displayName,
        contentScale = ContentScale.Fit,
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun InfoPanel(photo: PhotoEntity, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth().padding(12.dp),
        shape = MaterialTheme.shapes.medium,
        tonalElevation = 4.dp,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val date = DateFormat.getDateTimeInstance().format(Date(photo.dateTakenMs))
            InfoLine(stringResource(R.string.detail_date), date)
            InfoLine(
                stringResource(R.string.detail_size),
                formatKb(photo.sizeBytes),
            )
            InfoLine(
                stringResource(R.string.detail_dimensions),
                "${photo.width}×${photo.height}",
            )
            InfoLine(stringResource(R.string.detail_bucket), photo.bucketName)
            InfoLine(stringResource(R.string.detail_path), photo.relativePath + photo.displayName)
            if (photo.isVideo) {
                Text(
                    stringResource(R.string.detail_readonly_video),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 12.dp),
        )
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}

private fun formatKb(bytes: Long): String {
    val kb = bytes / 1024
    return if (kb >= 1024) {
        String.format("%.1f MB", kb / 1024.0)
    } else {
        "$kb KB"
    }
}
