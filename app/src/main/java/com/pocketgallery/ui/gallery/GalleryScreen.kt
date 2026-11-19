package com.pocketgallery.ui.gallery

import android.app.Activity
import android.app.Application
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.PhotoAlbum
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import com.pocketgallery.R
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.media.MediaManageAccess
import com.pocketgallery.data.rules.RuleEngine
import com.pocketgallery.ui.albums.AlbumChooserDialog
import com.pocketgallery.ui.common.ManageMediaPolicy
import com.pocketgallery.ui.common.VMFactory
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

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
    onOpenSearch: () -> Unit,
    onBottomBarVisible: (Boolean) -> Unit = {},
    /** Incremented by the Gallery tab's double-tap to return to newest photos. */
    jumpToLatestTick: Long = 0L,
    modifier: Modifier = Modifier,
    vm: GalleryViewModel = viewModel(factory = VMFactory.of { GalleryViewModel(app) }),
) {
    val state by vm.state.collectAsState()
    val photos by vm.photos.collectAsState()
    val archived by vm.archived.collectAsState()
    val customAlbums by vm.customAlbums.collectAsState()
    val columns by vm.gridColumns.collectAsState()
    val pendingPlans by vm.pendingPlans.collectAsState()
    val writeRequest by vm.writeRequest.collectAsState()
    val compressEstimate by vm.compressEstimate.collectAsState()
    val compressProgress by vm.compressProgress.collectAsState()
    val keepOriginal by vm.keepOriginalOnCompress.collectAsState()
    val pinch = remember { GridPinch() }
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val pullState = rememberPullToSyncState()
    var fastScrollVisible by remember { mutableStateOf(false) }
    var fastScrollDragging by remember { mutableStateOf(false) }
    var fastScrollToken by remember { mutableIntStateOf(0) }
    // Item under the thumb while dragging; -1 = follow the first visible item.
    var fastScrollHintItem by remember { mutableIntStateOf(-1) }
    var lastAllPhotosTapMs by remember { mutableLongStateOf(0L) }

    // Swipe-to-select: a long press starts painting photos, and dragging over
    // further cells adds (or removes) them without lifting the finger.
    val haptics = LocalHapticFeedback.current
    val liveSelection = rememberUpdatedState(state.selection)
    var swipeSelectMode by remember { mutableStateOf<Boolean?>(null) }
    var lastSwipeIndex by remember { mutableIntStateOf(-1) }
    // The long press starts selection in the parent gesture detector; the
    // cell's clickable would still treat the release as a tap and toggle the
    // same photo off. Swallow that tap for the rest of this gesture.
    val swallowTap = remember { mutableStateOf(false) }

    /** Visible grid items that are photos (headers and year gaps are skipped). */
    fun photoCellsNow(topPad: Int, startPad: Int): List<SelectionSwipe.Cell> =
        gridState.layoutInfo.visibleItemsInfo.mapNotNull { info ->
            val photoId = info.key as? Long ?: return@mapNotNull null
            SelectionSwipe.Cell(
                index = info.index,
                photoId = photoId,
                // Item offsets are relative to the content viewport; the
                // pointer is relative to the full grid node, so re-add the
                // content padding.
                top = info.offset.y + topPad,
                left = info.offset.x + startPad,
                bottom = info.offset.y + topPad + info.size.height,
                right = info.offset.x + startPad + info.size.width,
            )
        }

    // Leave the All-photos view at the newest photo, whatever the current
    // month/scroll position. Also used by double-tapping "All photos" below.
    fun requestJumpToLatest() {
        vm.clearSelection()
        vm.setShowArchived(false)
        fastScrollHintItem = -1
        scope.launch { gridState.animateScrollToItem(0) }
    }

    LaunchedEffect(jumpToLatestTick) {
        if (jumpToLatestTick > 0L) requestJumpToLatest()
    }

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

    // Selection mode owns the back gesture: the first back clears the
    // selection instead of closing the app (reported).
    BackHandler(enabled = state.selection.isNotEmpty()) {
        vm.clearSelection()
    }

    // Fast-scroll thumb: appears while scrolling and lingers so it can be
    // grabbed; dragging it keeps it visible.
    LaunchedEffect(gridState) {
        snapshotFlow {
            gridState.isScrollInProgress to gridState.firstVisibleItemIndex
        }.collect { (scrolling, _) ->
            if (scrolling) {
                fastScrollVisible = true
                fastScrollToken++
            }
        }
    }
    LaunchedEffect(fastScrollToken, fastScrollDragging) {
        if (fastScrollVisible && !fastScrollDragging) {
            delay(FastScroll.VISIBLE_MS)
            fastScrollVisible = false
            fastScrollHintItem = -1
        }
    }

    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var showAlbumDialog by remember { mutableStateOf(false) }
    var showGrantDialog by remember { mutableStateOf(false) }

    val visible = if (state.showArchived) archived else photos
    val sections = remember(visible) { MonthSections.group(visible) }
    // Decode thumbnails at the actual cell width: at 16 columns this is a few
    // hundred px instead of full-size decodes, which is what kept scrolling
    // laggy in the dense grid.
    val density = LocalDensity.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val thumbSizePx = remember(columns, screenWidthDp, density) {
        with(density) { (screenWidthDp.toFloat() / columns).dp.roundToPx() }
    }
    // Month under the thumb: the dragged item while dragging, otherwise the
    // first visible one (regular scrolling also reveals the thumb).
    val hintSection = MonthSections.sectionAtItem(
        sections,
        if (fastScrollHintItem >= 0) fastScrollHintItem else gridState.firstVisibleItemIndex,
    )

    val trashLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result -> vm.onTrashResult(result.resultCode == Activity.RESULT_OK) }

    val writeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result -> vm.onWriteRequestResult(result.resultCode == Activity.RESULT_OK) }

    // Export writes copies into a user-chosen folder through SAF (no storage
    // permission and no network involved).
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri -> uri?.let(vm::exportSelection) }

    LaunchedEffect(writeRequest) {
        writeRequest?.let { pending ->
            try {
                writeLauncher.launch(
                    IntentSenderRequest.Builder(pending.intentSender).build(),
                )
            } catch (e: Exception) {
                vm.onWriteRequestResult(false)
            }
        }
    }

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
        val text = context.getString(msg, *state.messageArgs.toTypedArray())
        if (msg == R.string.sync_done || msg == R.string.sync_up_to_date) {
            // Sync results are informational and repeated often: show them
            // briefly (~1 s) instead of the 4 s default Short snackbar.
            withTimeoutOrNull(1_000L) {
                snackbar.showSnackbar(text, duration = SnackbarDuration.Short)
            }
        } else {
            snackbar.showSnackbar(text, duration = SnackbarDuration.Short)
        }
        vm.consumeMessage()
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            // Minimal one-row bar: filters on the left, actions on the right.
            // Opaque so scrolled grid content cannot show through.
            Surface(color = MaterialTheme.colorScheme.surface) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = !state.showArchived,
                        onClick = {
                            val now = System.currentTimeMillis()
                            if (now - lastAllPhotosTapMs <= 400L) {
                                lastAllPhotosTapMs = 0L
                                requestJumpToLatest()
                            } else {
                                lastAllPhotosTapMs = now
                                vm.setShowArchived(false)
                            }
                        },
                        label = { Text(stringResource(R.string.filter_show_all)) },
                    )
                    Spacer(Modifier.width(6.dp))
                    FilterChip(
                        selected = state.showArchived,
                        onClick = { vm.setShowArchived(true) },
                        label = { Text(stringResource(R.string.filter_show_archived)) },
                    )
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = onOpenSearch) {
                        Icon(Icons.Default.Search, stringResource(R.string.action_search))
                    }
                    IconButton(onClick = onOpenScan) {
                        Icon(Icons.Default.DocumentScanner, stringResource(R.string.scan_title))
                    }
                    // While a batch runs, the compress action turns into a
                    // determinate spinner + count so progress is visible
                    // without blocking the grid.
                    if (compressProgress != null) {
                        val done = compressProgress!!.done
                        val total = compressProgress!!.total.coerceAtLeast(1)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 6.dp),
                        ) {
                            CircularProgressIndicator(
                                progress = done.toFloat() / total,
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "$done/$total",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    } else {
                        IconButton(onClick = vm::compressSelectedOrHint) {
                            Icon(
                                Icons.Default.Compress,
                                stringResource(R.string.action_compress_selected),
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (state.selection.isNotEmpty()) {
                SelectionBar(
                    count = state.selection.size,
                    showArchived = state.showArchived,
                    onOcr = vm::ocrSelection,
                    onCompress = vm::compressSelection,
                    onRules = vm::prepareSelectionRules,
                    onShare = {
                        val chosen = visible.filter { it.id in state.selection }
                        if (chosen.isNotEmpty()) {
                            context.startActivity(
                                Intent.createChooser(
                                    BatchShare.intent(chosen),
                                    context.getString(R.string.share_chooser_title),
                                ),
                            )
                        }
                    },
                    onExport = { exportLauncher.launch(null) },
                    onAlbum = { showAlbumDialog = true },
                    onArchive = {
                        if (state.showArchived) vm.requestUnarchiveSelected() else vm.requestArchiveSelected()
                    },
                    onDelete = {
                        if (ManageMediaPolicy.shouldPromptBeforeDelete(
                                MediaManageAccess.isGranted(context),
                            )
                        ) {
                            showGrantDialog = true
                        } else {
                            vm.requestDelete()
                        }
                    },
                    onClear = vm::clearSelection,
                )
            }
        },
    ) { padding ->
        // Grid item offsets are relative to the padded content area, while the
        // pointer positions are relative to the whole grid node.
        val density = LocalDensity.current
        val contentTopPx = with(density) { padding.calculateTopPadding().roundToPx() }
        val contentStartPx = with(density) {
            padding.calculateStartPadding(LocalLayoutDirection.current).roundToPx()
        }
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
            Box(Modifier.fillMaxSize()) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    state = gridState,
                    modifier = Modifier
                        .fillMaxSize()
                        .pinchDensity(
                            pinch = pinch,
                            onMoreColumns = vm::cycleGridColumns,
                            onFewerColumns = vm::stepGridColumnsBack,
                        )
                        .pullToSync(pullState, vm::sync)
                        .pointerInput(Unit) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { offset ->
                                    val hit = SelectionSwipe.cellAt(
                                        photoCellsNow(contentTopPx, contentStartPx), offset.x, offset.y,
                                    ) ?: return@detectDragGesturesAfterLongPress
                                    val add = SelectionSwipe.selectMode(
                                        liveSelection.value, hit.photoId,
                                    )
                                    swipeSelectMode = add
                                    lastSwipeIndex = hit.index
                                    swallowTap.value = true
                                    vm.setSelected(hit.photoId, add)
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                },
                                onDrag = { change, _ ->
                                    val mode = swipeSelectMode
                                    if (mode != null) {
                                        change.consume()
                                        val cells = photoCellsNow(contentTopPx, contentStartPx)
                                        val hit = SelectionSwipe.cellAt(
                                            cells, change.position.x, change.position.y,
                                        )
                                        if (hit != null) {
                                            val ids = if (lastSwipeIndex >= 0) {
                                                SelectionSwipe.idsInSpan(
                                                    cells, lastSwipeIndex, hit.index,
                                                )
                                            } else {
                                                listOf(hit.photoId)
                                            }
                                            ids.forEach { vm.setSelected(it, mode) }
                                            lastSwipeIndex = hit.index
                                        }
                                    }
                                },
                                onDragEnd = {
                                    swipeSelectMode = null
                                    lastSwipeIndex = -1
                                    scope.launch {
                                        delay(250)
                                        swallowTap.value = false
                                    }
                                },
                                onDragCancel = {
                                    swipeSelectMode = null
                                    lastSwipeIndex = -1
                                    swallowTap.value = false
                                },
                            )
                        },
                    contentPadding = padding,
                ) {
                    sections.forEach { section ->
                        // Yearly gap: spacing only — no year text. The month header
                        // right after already includes the year (redundant line
                        // removed on request).
                        if (section.firstOfYear) {
                            item(
                                key = "year-${section.year}",
                                span = { GridItemSpan(maxLineSpan) },
                            ) {
                                Spacer(Modifier.height(8.dp))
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
                                    if (swallowTap.value) return@PhotoCell
                                    if (state.selection.isEmpty()) {
                                        val index = visible.indexOfFirst { it.id == photo.id }
                                        onOpenViewer(visible.map { it.id }, index)
                                    } else {
                                        vm.toggleSelected(photo.id)
                                    }
                                },
                                onLongClick = null,
                                thumbSizePx = thumbSizePx,
                            )
                        }
                    }
                }

                // Pull-to-sync indicator under the top bar.
                PullToSyncIndicator(
                    pull = pullState.pull,
                    syncing = state.syncing,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = padding.calculateTopPadding() + 8.dp)
                        .graphicsLayer { translationY = pullState.pull * 0.5f },
                )

                // Month hint next to the thumb: which month the user is
                // jumping through (much easier than guessing from the dates).
                if (fastScrollVisible && hintSection != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.95f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(padding)
                            .padding(end = 44.dp),
                    ) {
                        Text(
                            hintSection.label(stringResource(R.string.month_pattern)),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }

                // Fast-scroll lane: drag anywhere on the right edge to jump.
                FastScrollBar(
                    itemCount = gridState.layoutInfo.totalItemsCount,
                    currentIndex = gridState.firstVisibleItemIndex,
                    visible = fastScrollVisible,
                    onScrollTo = { index ->
                        fastScrollHintItem = index
                        scope.launch { gridState.scrollToItem(index) }
                    },
                    onInteraction = {
                        fastScrollVisible = true
                        fastScrollToken++
                    },
                    onDragStateChange = { fastScrollDragging = it },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(padding)
                        .fillMaxHeight()
                        .width(36.dp),
                )
            }
        }
    }

    if (showGrantDialog) {
        AlertDialog(
            onDismissRequest = { showGrantDialog = false },
            title = { Text(stringResource(R.string.manage_media_prompt_title)) },
            text = { Text(stringResource(R.string.trash_needs_manage_media)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showGrantDialog = false
                        MediaManageAccess.openSettings(context)
                    },
                ) { Text(stringResource(R.string.manage_media_grant)) }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showGrantDialog = false
                        vm.requestDelete()
                    },
                ) { Text(stringResource(R.string.manage_media_continue)) }
            },
        )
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

    pendingPlans?.let { plans ->
        val deleteCount = plans.count { RuleEngine.project(it.actions).delete }
        AlertDialog(
            onDismissRequest = vm::cancelSelectionRules,
            title = { Text(stringResource(R.string.rule_dry_run_title)) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.rule_dry_run_summary, plans.size),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    if (deleteCount > 0) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.rule_delete_warning, deleteCount),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = vm::confirmSelectionRules) {
                    Text(stringResource(R.string.rule_dry_run_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = vm::cancelSelectionRules) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    compressEstimate?.let { estimate ->
        AlertDialog(
            onDismissRequest = vm::cancelCompressSelection,
            title = { Text(stringResource(R.string.compress_estimate_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.compress_estimate_lines, estimate.count))
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(
                            R.string.compress_estimate_current,
                            formatBytes(estimate.currentBytes),
                        ),
                    )
                    Text(
                        stringResource(
                            R.string.compress_estimate_ceiling,
                            estimate.targetKb,
                            formatBytes(estimate.targetCeilingBytes),
                        ),
                    )
                    Text(
                        stringResource(
                            R.string.compress_estimate_saving,
                            formatBytes(estimate.expectedSavingBytes),
                        ),
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Checkbox(
                            checked = keepOriginal,
                            onCheckedChange = vm::setKeepOriginal,
                        )
                        Text(
                            stringResource(R.string.compress_keep_original),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    if (!MediaManageAccess.isGranted(context)) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.compress_grant_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(
                            onClick = { MediaManageAccess.openSettings(context) },
                            modifier = Modifier.padding(0.dp),
                        ) {
                            Text(stringResource(R.string.manage_media_grant))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = vm::confirmCompressSelection) {
                    Text(stringResource(R.string.action_compress_selected))
                }
            },
            dismissButton = {
                TextButton(onClick = vm::cancelCompressSelection) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

private fun formatBytes(bytes: Long): String {
    val kb = bytes / 1024
    return if (kb >= 1024) String.format("%.1f MB", kb / 1024.0) else "$kb KB"
}

@Composable
private fun SelectionBar(
    count: Int,
    showArchived: Boolean,
    onOcr: () -> Unit,
    onCompress: () -> Unit,
    onRules: () -> Unit,
    onShare: () -> Unit,
    onExport: () -> Unit,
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
                modifier = Modifier.padding(start = 16.dp, end = 4.dp),
            )
            // Seven actions can exceed the width; scroll horizontally.
            Row(
                Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onOcr) {
                    Icon(Icons.Default.DocumentScanner, stringResource(R.string.action_ocr_selected))
                }
                IconButton(onClick = onCompress) {
                    Icon(Icons.Default.Compress, stringResource(R.string.action_compress_selected))
                }
                IconButton(onClick = onRules) {
                    Icon(Icons.Default.PlayArrow, stringResource(R.string.action_apply_rules))
                }
                IconButton(onClick = onShare) {
                    Icon(Icons.Default.Share, stringResource(R.string.action_share))
                }
                IconButton(onClick = onExport) {
                    Icon(Icons.Default.SaveAlt, stringResource(R.string.action_export))
                }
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
}

