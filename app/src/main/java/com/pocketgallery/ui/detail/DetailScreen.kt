package com.pocketgallery.ui.detail

import android.app.Application
import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.material3.Slider
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import kotlin.math.roundToInt
import coil.request.ImageRequest
import com.pocketgallery.R
import com.pocketgallery.data.db.entity.OcrLineEntity
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.settings.ViewerAction
import com.pocketgallery.ui.common.HintIconButton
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
    highlightQuery: String? = null,
    filterArchived: Boolean = false,
    /** Album / search viewers must not archive-unarchive photos out of view. */
    archiveToggleDisabled: Boolean = false,
    onBack: () -> Unit,
    vm: DetailViewModel = viewModel(
        key = "detail-${photoIds.hashCode()}-$startIndex-$filterArchived-$archiveToggleDisabled",
        factory = VMFactory.of {
            DetailViewModel(app, photoIds, startIndex, highlightQuery, filterArchived)
        },
    ),
) {
    val state by vm.state.collectAsState()
    val lines by vm.lines.collectAsState()
    val selectedLine by vm.selectedLineIndex.collectAsState()
    val matchedLines by vm.matchedLines.collectAsState()
    val neighborsMode by vm.neighborsMode.collectAsState()
    val similarMode by vm.similarMode.collectAsState()
    val similarScores by vm.similarScores.collectAsState()
    val similarThreshold by vm.similarThreshold.collectAsState()
    val similarGrid by vm.similarGrid.collectAsState()
    val similarResults by vm.similarResults.collectAsState()
    val gridColumns by vm.gridColumns.collectAsState()
    val jumpRequest by vm.jumpRequest.collectAsState()
    val writeRequest by vm.writeRequest.collectAsState()
    val compressing by vm.compressing.collectAsState()
    val actionOrder by vm.viewerActionOrder.collectAsState()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var showInfo by remember { mutableStateOf(false) }
    var showTextTab by remember { mutableStateOf(false) }
    // Original-copy actions are confirmed here; the ViewModel performs the
    // MediaStore write/discard only after the user explicitly agrees.
    var restoreTarget by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var discardBackupId by remember { mutableStateOf<Long?>(null) }

    val photos = state.photos
    // The single-photo pager is immersive; the grouped similar grid is a list
    // and keeps the system status bar (its own top bar uses the inset).
    val immersive = !(similarMode && similarGrid)
    val view = LocalView.current
    val insetsController = remember(view) {
        (context as? android.app.Activity)?.window?.let {
            androidx.core.view.WindowCompat.getInsetsController(it, view)
        }
    }
    // Restore the bar only when the whole viewer goes away; the keyed effect
    // below just tracks the current mode (grid = bars on, pager = immersive).
    DisposableEffect(Unit) {
        onDispose {
            insetsController?.show(androidx.core.view.WindowInsetsCompat.Type.statusBars())
        }
    }
    DisposableEffect(immersive) {
        insetsController?.systemBarsBehavior =
            androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        val statusBars = androidx.core.view.WindowInsetsCompat.Type.statusBars()
        if (immersive) {
            insetsController?.hide(statusBars)
        } else {
            insetsController?.show(statusBars)
        }
        onDispose { }
    }
    // The id list is loaded asynchronously, so `initialPage` at first
    // composition is meaningless. Jump when the rows exist; the same one-shot
    // request also moves the pager when switching to/from neighbour browsing.
    val pagerState = rememberPagerState(
        initialPage = 0,
        pageCount = { photos.size.coerceAtLeast(0) },
    )
    var appliedJump by remember { mutableIntStateOf(-1) }
    LaunchedEffect(jumpRequest, photos) {
        val jump = jumpRequest
        if (jump.seq == appliedJump || photos.isEmpty()) return@LaunchedEffect
        pagerState.scrollToPage(jump.page.coerceIn(0, photos.lastIndex))
        appliedJump = jump.seq
    }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.collect { vm.setIndex(it) }
    }

    // Back from the similar pager returns to the grouped grid; back from the
    // grid (or neighbour browsing) restores the previous list; then leave.
    val leaveViewer: () -> Unit = {
        when {
            similarMode && !similarGrid -> vm.showSimilarGrid()
            similarMode || neighborsMode -> vm.exitNeighbors()
            else -> onBack()
        }
    }
    BackHandler {
        leaveViewer()
    }

    if (similarMode && similarGrid) {
        SimilarResultsScreen(
            rows = similarResults,
            thresholdPercent = (similarThreshold * 100).roundToInt(),
            columns = gridColumns,
            onOpen = vm::openSimilarResult,
            onBack = { vm.exitNeighbors() },
        )
        return
    }

    val writeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result -> vm.onWriteResult(result.resultCode == Activity.RESULT_OK) }

    LaunchedEffect(writeRequest) {
        writeRequest?.let { pending ->
            try {
                writeLauncher.launch(
                    IntentSenderRequest.Builder(pending.intentSender).build(),
                )
            } catch (e: Exception) {
                vm.onWriteResult(false)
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

    // Viewer exhausted → back to the grid. Ignore the initial empty state
    // while the id list is still loading.
    var hadPhotos by remember { mutableStateOf(false) }
    LaunchedEffect(photos.isNotEmpty()) {
        if (photos.isNotEmpty()) {
            hadPhotos = true
        } else if (hadPhotos) {
            onBack()
        }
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
                    IconButton(onClick = leaveViewer) {
                        Icon(
                            Icons.Default.ArrowBack,
                            stringResource(R.string.action_cancel),
                            tint = Color.White,
                        )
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
                // Backup rows (and already-compressed photos with a kept
                // original) are never re-encoded: that would destroy the
                // original. They get restore/discard instead of compress.
                val backupId = when {
                    current.backupOfPhotoId != null -> current.id
                    else -> current.originalBackupId
                }
                val targetId = when {
                    current.backupOfPhotoId != null -> current.backupOfPhotoId
                    else -> current.id
                }
                if (similarMode) {
                    val score = similarScores[current.id]
                    var sliderValue by remember(similarMode) { mutableFloatStateOf(similarThreshold) }
                    LaunchedEffect(similarThreshold) { sliderValue = similarThreshold }
                    Surface(color = Color.Black.copy(alpha = 0.75f)) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                            Text(
                                text = stringResource(
                                    R.string.similar_score_label,
                                    ((score ?: 0f) * 100).toInt(),
                                    (sliderValue * 100).toInt(),
                                ),
                                color = Color.White,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Slider(
                                value = sliderValue,
                                onValueChange = { sliderValue = it },
                                onValueChangeFinished = { vm.updateSimilarThreshold(sliderValue) },
                                valueRange = 0.50f..0.99f,
                            )
                            Text(
                                text = stringResource(R.string.similar_threshold_hint),
                                color = Color.White.copy(alpha = 0.85f),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
                Surface(color = Color.Black.copy(alpha = 0.6f)) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // Slots are rendered in the order configured in
                        // Settings; a slot with no applicable action is skipped.
                        for (action in actionOrder) {
                            when (action) {
                                ViewerAction.NEIGHBORS -> {
                                    // Search results only: temporarily wander
                                    // into the surrounding gallery; back
                                    // returns to the search hit.
                                    if (highlightQuery != null) {
                                        HintIconButton(
                                            icon = if (neighborsMode) {
                                                Icons.Default.LinkOff
                                            } else {
                                                Icons.Default.Link
                                            },
                                            hint = stringResource(
                                                if (neighborsMode) {
                                                    R.string.action_back_to_result
                                                } else {
                                                    R.string.action_view_adjacent
                                                },
                                            ),
                                            onClick = {
                                                if (neighborsMode) {
                                                    vm.exitNeighbors()
                                                } else {
                                                    vm.enterNeighbors()
                                                }
                                            },
                                            tint = if (neighborsMode) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                Color.White
                                            },
                                        )
                                    }
                                }

                                ViewerAction.SIMILAR -> {
                                    val currentPhoto = photos.getOrNull(pagerState.currentPage)
                                    if (currentPhoto != null && !currentPhoto.isVideo) {
                                        HintIconButton(
                                            icon = Icons.Default.ImageSearch,
                                            hint = stringResource(
                                                if (similarMode) {
                                                    R.string.action_back_to_result
                                                } else {
                                                    R.string.detail_find_similar
                                                },
                                            ),
                                            onClick = {
                                                if (similarMode) vm.showSimilarGrid() else vm.findSimilar()
                                            },
                                            tint = if (similarMode) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                Color.White
                                            },
                                        )
                                    }
                                }

                                ViewerAction.TEXT -> HintIconButton(
                                    icon = Icons.Default.TextSnippet,
                                    hint = stringResource(R.string.text_tab),
                                    onClick = { showTextTab = !showTextTab },
                                    tint = Color.White,
                                )

                                ViewerAction.PROCESS -> {
                                    if (!current.isVideo && backupId == null) {
                                        if (compressing) {
                                            Box(
                                                Modifier.size(44.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(20.dp),
                                                    strokeWidth = 2.dp,
                                                    color = Color.White,
                                                )
                                            }
                                        } else {
                                            HintIconButton(
                                                icon = Icons.Default.Compress,
                                                hint = stringResource(R.string.action_compress),
                                                onClick = vm::compressCurrent,
                                                tint = Color.White,
                                            )
                                        }
                                    }
                                    if (backupId != null) {
                                        HintIconButton(
                                            icon = Icons.Default.Restore,
                                            hint = stringResource(R.string.detail_restore_original),
                                            onClick = { restoreTarget = backupId to targetId },
                                            tint = Color.White,
                                        )
                                        HintIconButton(
                                            icon = Icons.Default.DeleteForever,
                                            hint = stringResource(R.string.detail_discard_original),
                                            onClick = { discardBackupId = backupId },
                                            tint = Color.White,
                                        )
                                    }
                                }

                                ViewerAction.ARCHIVE -> {
                                    if (!archiveToggleDisabled) {
                                        HintIconButton(
                                            icon = if (current.archived) {
                                                Icons.Default.Unarchive
                                            } else {
                                                Icons.Default.Archive
                                            },
                                            hint = stringResource(
                                                if (current.archived) {
                                                    R.string.action_unarchive
                                                } else {
                                                    R.string.action_archive
                                                },
                                            ),
                                            onClick = { vm.setArchived(current.id, !current.archived) },
                                            tint = Color.White,
                                        )
                                    }
                                }

                                ViewerAction.INFO -> HintIconButton(
                                    icon = Icons.Default.Info,
                                    hint = stringResource(R.string.detail_info),
                                    onClick = { showInfo = !showInfo },
                                    tint = Color.White,
                                )
                            }
                        }
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            // Text-tab overlay + search-hit rectangles. Search hits are drawn
            // even when the text panel is closed, so opening a result shows
            // where the matched text sits on the photo. The overlay lives
            // inside ViewerPage so it receives the same zoom/pan transform as
            // the image (a static overlay drifted away from the photo when the
            // user zoomed in).
            val showSearchHits = highlightQuery != null && matchedLines.isNotEmpty()
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                key = { photos.getOrNull(it)?.id ?: it.toLong() },
            ) { page ->
                val photo = photos.getOrNull(page) ?: return@HorizontalPager
                val isCurrent = page == pagerState.currentPage
                ViewerPage(
                    photo = photo,
                    // A plain tap on the photo dismisses the OCR text and info
                    // panels (taps inside those panels are consumed by them).
                    onTap = {
                        if (showTextTab || showInfo) {
                            showTextTab = false
                            showInfo = false
                        }
                    },
                    // Pull down from the photo (at 1×) to go back to the list.
                    onPullBack = leaveViewer,
                    showOverlay = isCurrent &&
                        (showTextTab || showSearchHits) &&
                        !photo.isVideo,
                    overlayLines = lines,
                    overlaySelected = selectedLine,
                    overlayMatches = matchedLines,
                    overlayShowAll = showTextTab,
                )
            }

            // Info stays at the bottom; the OCR text panel stacks above it so
            // the two never overlap.
            val current = photos.getOrNull(pagerState.currentPage)
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(),
            ) {
                if (showTextTab && current != null && !current.isVideo) {
                    TextTab(
                        photo = current,
                        lines = lines,
                        selected = selectedLine,
                        onToggleLine = vm::toggleSelectedLine,
                        onOcrCurrent = vm::ocrCurrent,
                    )
                }
                if (showInfo && current != null) {
                    InfoPanel(current)
                }
            }
        }

        restoreTarget?.let { (backupId, targetId) ->
            AlertDialog(
                onDismissRequest = { restoreTarget = null },
                title = { Text(stringResource(R.string.detail_restore_original)) },
                text = { Text(stringResource(R.string.detail_restore_confirm)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            restoreTarget = null
                            vm.restoreOriginal(backupId, targetId)
                        },
                    ) {
                        Text(stringResource(R.string.action_ok))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { restoreTarget = null }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                },
            )
        }
        discardBackupId?.let { backupId ->
            AlertDialog(
                onDismissRequest = { discardBackupId = null },
                title = { Text(stringResource(R.string.detail_discard_original)) },
                text = { Text(stringResource(R.string.detail_discard_confirm)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            discardBackupId = null
                            vm.discardOriginal(backupId)
                        },
                    ) {
                        Text(stringResource(R.string.action_ok))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { discardBackupId = null }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                },
            )
        }
    }
}

@Composable
private fun ViewerPage(
    photo: PhotoEntity,
    onTap: () -> Unit,
    onPullBack: () -> Unit = {},
    showOverlay: Boolean = false,
    overlayLines: List<OcrLineEntity> = emptyList(),
    overlaySelected: Int? = null,
    overlayMatches: Set<Int> = emptySet(),
    overlayShowAll: Boolean = false,
) {
    var scale by remember(photo.id) { mutableFloatStateOf(ViewerZoom.MIN) }
    var offset by remember(photo.id) { mutableStateOf(Offset.Zero) }
    // Downward drag distance in px; committed on release past the threshold.
    var pull by remember(photo.id) { mutableFloatStateOf(0f) }
    val thresholdPx = with(LocalDensity.current) { ViewerDismiss.THRESHOLD_DP.dp.toPx() }

    val builder = ImageRequest.Builder(LocalContext.current)
        .data(photoUri(photo))
        .setParameter("v", photo.sizeBytes.toString())
        .crossfade(true)
    if (photo.isVideo) builder.decoderFactory(VideoFrameDecoder.Factory())

    Box(
        Modifier
            .fillMaxSize()
            // Two-finger pinch (and pan while zoomed). Single-pointer events
            // are not consumed at 1× so the pager keeps swiping normally.
            .pointerInput(photo.id) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.count { it.pressed } >= 2) {
                            val zoom = event.calculateZoom()
                            if (zoom != 1f) {
                                scale = ViewerZoom.clamp(scale * zoom)
                                if (scale <= ViewerZoom.MIN) offset = Offset.Zero
                                event.changes.forEach { it.consume() }
                            }
                            if (scale > ViewerZoom.MIN) {
                                offset += event.calculatePan()
                                event.changes.forEach { it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            // Pan only while zoomed; at 1× let the pager handle drags.
            .pointerInput(photo.id, scale > ViewerZoom.MIN) {
                if (scale > ViewerZoom.MIN) {
                    detectDragGestures { change, drag ->
                        offset += drag
                        change.consume()
                    }
                }
            }
            // At 1× a downward pull closes the viewer (like the system
            // gallery). Horizontal drags are left to the pager.
            .pointerInput(photo.id, scale > ViewerZoom.MIN) {
                if (scale <= ViewerZoom.MIN) {
                    detectVerticalDragGestures(
                        onVerticalDrag = { change, drag ->
                            pull = (pull + drag).coerceAtLeast(0f)
                            if (pull > 0f) change.consume()
                        },
                        onDragEnd = {
                            val dismiss = ViewerDismiss.shouldDismiss(pull, thresholdPx)
                            pull = 0f
                            if (dismiss) onPullBack()
                        },
                        onDragCancel = { pull = 0f },
                    )
                }
            }
            .pointerInput(photo.id) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = {
                        scale = ViewerZoom.nextDoubleTap(scale)
                        if (scale <= ViewerZoom.MIN) offset = Offset.Zero
                    },
                )
            },
    ) {
        val viewerTransform: androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit = {
            scaleX = scale
            scaleY = scale
            translationX = offset.x
            translationY = offset.y + pull * ViewerDismiss.OFFSET_FACTOR
            alpha = 1f - ViewerDismiss.progress(pull, thresholdPx) * 0.35f
        }
        AsyncImage(
            model = builder.build(),
            contentDescription = photo.displayName,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(viewerTransform),
        )
        // OCR boxes / search hits share the image's transform, so they stay on
        // the matched text while pinch-zoom or panning.
        if (showOverlay) {
            LineOverlay(
                photo = photo,
                lines = overlayLines,
                selected = overlaySelected,
                matches = overlayMatches,
                showAll = overlayShowAll,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(viewerTransform),
            )
        }
    }
}

@Composable
private fun InfoPanel(photo: PhotoEntity, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(12.dp)
            // Taps on the panel itself must not fall through to the photo
            // (which would dismiss this panel).
            .pointerInput(Unit) { detectTapGestures { } },
        shape = MaterialTheme.shapes.medium,
        tonalElevation = 4.dp,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val date = DateFormat.getDateTimeInstance().format(Date(photo.dateTakenMs))
            InfoLine(stringResource(R.string.detail_date), date)
            val original = photo.originalSizeBytes
            val compressed = photo.compressedAtMs != null && original != null
            InfoLine(
                stringResource(R.string.detail_compression),
                stringResource(
                    if (compressed) R.string.detail_compression_on else R.string.detail_compression_off,
                ),
            )
            if (compressed && original != null) {
                val saved = (original - photo.sizeBytes).coerceAtLeast(0)
                val pct = if (original > 0) saved * 100.0 / original else 0.0
                InfoLine(
                    stringResource(R.string.detail_original_size),
                    formatKb(original),
                )
                InfoLine(
                    stringResource(R.string.detail_saved),
                    "${formatKb(saved)} (${String.format("%.0f", pct)}%)",
                )
                photo.compressedAtMs?.let { at ->
                    InfoLine(
                        stringResource(R.string.detail_compressed_at),
                        DateFormat.getDateTimeInstance().format(Date(at)),
                    )
                }
            }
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

/**
 * Draws every kept line's box on top of the image (ContentScale.Fit math);
 * the selected line gets a bright border, the rest a faint one. Boxes are
 * normalized in ORIGINAL orientation space (docs/phase 3) and mapped to
 * displayed space with the stored EXIF rotation.
 */
@Composable
private fun LineOverlay(
    photo: PhotoEntity,
    lines: List<OcrLineEntity>,
    selected: Int?,
    matches: Set<Int> = emptySet(),
    /** true (text tab) = faint boxes for every line; false = matches only. */
    showAll: Boolean = true,
    modifier: Modifier = Modifier,
) {
    if (lines.isEmpty() || photo.width <= 0 || photo.height <= 0) return
    // Boxes are stored in original-orientation space; MediaStore's W/H are
    // raw pixels, so swap them for 90°/270° before fitting to the displayed
    // image (Coil applies EXIF rotation).
    val (displayedWidth, displayedHeight) = com.pocketgallery.data.ocr.BoxNormalizer
        .displayedSize(photo.width, photo.height, lines.first().displayRotation)
    androidx.compose.foundation.layout.BoxWithConstraints(modifier = modifier) {
        val cw = constraints.maxWidth.toFloat()
        val ch = constraints.maxHeight.toFloat()
        val scale = minOf(cw / displayedWidth, ch / displayedHeight)
        val imgW = displayedWidth * scale
        val imgH = displayedHeight * scale
        val offsetX = (cw - imgW) / 2f
        val offsetY = (ch - imgH) / 2f

        Canvas(modifier = Modifier.fillMaxSize()) {
            val accent = androidx.compose.ui.graphics.Color(0xFF64B5F6)
            for (line in lines) {
                val disp = com.pocketgallery.data.ocr.BoxNormalizer.toDisplayedSpace(
                    com.pocketgallery.data.ocr.BoxNormalizer.NormalizedBox(
                        line.boxLeft, line.boxTop, line.boxRight, line.boxBottom,
                    ),
                    line.displayRotation,
                )
                val left = offsetX + disp.left / 10000f * imgW
                val top = offsetY + disp.top / 10000f * imgH
                val w = (disp.right - disp.left) / 10000f * imgW
                val h = (disp.bottom - disp.top) / 10000f * imgH
                if (w <= 0f || h <= 0f) continue
                val isSel = line.lineIndex == selected
                val isMatch = line.lineIndex in matches
                if (!showAll && !isSel && !isMatch) continue
                val color = when {
                    isSel -> accent
                    // Search matches stand out from the faint all-lines boxes
                    // (search-result reverse lookup).
                    isMatch -> androidx.compose.ui.graphics.Color(0xFFFFB300)
                    else -> accent
                }
                val alpha = if (isSel || isMatch) 0.9f else 0.4f
                drawRoundRect(
                    color = color.copy(alpha = alpha),
                    topLeft = Offset(left, top),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(8f, 8f),
                    style = Stroke(width = if (isSel || isMatch) 6f else 3f),
                )
            }
        }
    }
}

/** Bottom panel listing kept lines; tap copies + highlights, long-press selects words. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TextTab(
    photo: PhotoEntity,
    lines: List<OcrLineEntity>,
    selected: Int?,
    onToggleLine: (Int) -> Unit,
    onOcrCurrent: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    fun copy(text: String) {
        clipboard.setText(AnnotatedString(text))
        Toast.makeText(context, R.string.ocr_copied, Toast.LENGTH_SHORT).show()
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .sizeIn(maxHeight = 260.dp)
            // Keep taps inside the text panel (line taps still copy); they
            // must not reach the photo and dismiss the panel.
            .pointerInput(Unit) { detectTapGestures { } },
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        tonalElevation = 6.dp,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    stringResource(R.string.text_tab),
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.weight(1f))
                if (lines.isNotEmpty()) {
                    TextButton(onClick = { copy(OcrClipboard.allLines(lines.map { it.text })) }) {
                        Text(stringResource(R.string.ocr_copy_all))
                    }
                } else if (photo.ocrStatus != "RUNNING") {
                    TextButton(onClick = onOcrCurrent) {
                        Text(stringResource(R.string.ocr_this_photo))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            if (lines.isEmpty()) {
                Text(
                    stringResource(R.string.text_tab_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                // Tap a line to copy it; long-press starts the platform text
                // selection, whose expandable handles can sweep across lines
                // (round 10 replaced the old single-line word dialog).
                SelectionContainer {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        lines.forEach { line ->
                            val isSel = line.lineIndex == selected
                            Text(
                                text = line.text +
                                    (line.confidence?.let { "  (%d%%)".format((it * 100).toInt()) } ?: ""),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isSel) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .combinedClickable(
                                        onClick = {
                                            onToggleLine(line.lineIndex)
                                            copy(OcrClipboard.oneLine(line.text))
                                        },
                                    )
                                    .padding(6.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
