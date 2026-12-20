package com.pocketgallery.ui.gallery

import android.Manifest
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.FilterAltOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoAlbum
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import com.pocketgallery.R
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.media.MediaManageAccess
import com.pocketgallery.data.rules.RuleEngine
import com.pocketgallery.ui.albums.AlbumChooserDialog
import com.pocketgallery.ui.common.HintIconButton
import com.pocketgallery.ui.common.VMFactory
import com.pocketgallery.ui.theme.DockBottomClearance
import com.pocketgallery.ui.theme.withDockClearance
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One-shot gate for the double-tap "jump to latest" tick. A tick that was
 * already handled must not fire again when the gallery re-enters composition
 * (back from the viewer or from search).
 */
internal fun shouldJumpToLatest(tick: Long, handledTick: Long): Boolean =
    tick > handledTick

/**
 * Month-grouped gallery grid (phase 2): tap opens the viewer, long-press
 * selects; the action bar offers archive / album / OCR / compress / rules.
 * OCR, compress and apply-rules join the bar in phases 3–4.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    app: Application,
    onOpenViewer: (photoIds: List<Long>, startIndex: Int, archived: Boolean) -> Unit,
    onOpenSearch: () -> Unit,
    onBottomBarVisible: (Boolean) -> Unit = {},
    /** Selection mode hides the app's floating tab dock. */
    onSelectionModeChanged: (Boolean) -> Unit = {},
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
    val ocrProgress by vm.ocrProgress.collectAsState()
    val embedProgress by vm.embedProgress.collectAsState()
    var embedEtaStart by remember { mutableStateOf<Pair<Long, Int>?>(null) }
    LaunchedEffect(embedProgress?.pending) {
        val pending = embedProgress?.pending
        if (pending == null) {
            embedEtaStart = null
        } else {
            val start = embedEtaStart
            if (start == null || pending > start.second) {
                embedEtaStart = android.os.SystemClock.elapsedRealtime() to pending
            }
        }
    }
    val discardOriginal by vm.discardOriginalOnCompress.collectAsState()
    val needsWriteGrant by vm.needsWriteGrant.collectAsState()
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
    // The drag detector reports the pointer position when the long-press timer
    // expires, which can have drifted downward while the finger settled. Keep
    // the real down position so a press near a cell's bottom edge still
    // selects that photo instead of the one in the row below.
    val pressDown = remember { mutableStateOf<Offset?>(null) }
    // Anchor for the early move events: settling drift must not paint the row
    // below the photo the long press started on.
    val swipeAnchor = remember { mutableStateOf<Pair<Offset, SelectionSwipe.Cell>?>(null) }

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
        vm.sync()
    }

    // One-shot: remember which tick was already handled. Without this, every
    // re-entry into the gallery (back from the viewer or from search) restarted
    // the effect with a tick that was still > 0 and scrolled to the latest
    // photo, losing the position the user came back from.
    var handledJumpTick by rememberSaveable { mutableLongStateOf(0L) }
    LaunchedEffect(jumpToLatestTick) {
        if (shouldJumpToLatest(jumpToLatestTick, handledJumpTick)) {
            handledJumpTick = jumpToLatestTick
            requestJumpToLatest()
        }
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

    // Hide the floating tab dock while photos are selected (the selection bar
    // replaces it). Also restored when the gallery leaves composition.
    LaunchedEffect(state.selection.isNotEmpty()) {
        onSelectionModeChanged(state.selection.isNotEmpty())
    }
    DisposableEffect(Unit) {
        onDispose { onSelectionModeChanged(false) }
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
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbar = remember { SnackbarHostState() }
    var showAlbumDialog by remember { mutableStateOf(false) }
    var showEmbedDialog by remember { mutableStateOf(false) }
    // Media-management settings have no result callback, so re-probe on return.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) vm.refreshWriteGrantState()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val allVisible = if (state.showArchived) archived else photos
    // "Show selected only" is a temporary view over the current filter; it
    // falls back automatically when the selection is cleared.
    val visible = if (state.selectionOnly && state.selection.isNotEmpty()) {
        allVisible.filter { it.id in state.selection }
    } else {
        allVisible
    }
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

    val writeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result -> vm.onWriteRequestResult(result.resultCode == Activity.RESULT_OK) }

    var openManageSettingsAfterLocation by remember { mutableStateOf(false) }
    val locationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _ ->
        if (openManageSettingsAfterLocation) MediaManageAccess.openSettings(context)
        openManageSettingsAfterLocation = false
        vm.refreshWriteGrantState()
    }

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
                // Fixed-height row: progress updates must not resize the top bar
                // (which would shove the grid up and down while tasks run).
                Row(
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .height(48.dp)
                        .padding(start = 10.dp, end = 4.dp),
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
                        label = {
                            Text(
                                stringResource(R.string.filter_show_all),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                softWrap = false,
                            )
                        },
                    )
                    Spacer(Modifier.width(6.dp))
                    FilterChip(
                        selected = state.showArchived,
                        onClick = { vm.setShowArchived(true) },
                        label = {
                            Text(
                                stringResource(R.string.filter_show_archived),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                softWrap = false,
                            )
                        },
                    )
                    // Weighted task area keeps Search anchored on the right and
                    // gives the chips a single non-wrapping line.
                    Row(
                        Modifier
                            .weight(1f)
                            .padding(horizontal = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(
                            4.dp,
                            Alignment.End,
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // OCR and compression run automatically; the top bar
                        // shows compact cancellable progress chips (no extra
                        // scan button).
                        ocrProgress?.let { progress ->
                            TaskChip(
                                label = stringResource(R.string.task_ocr),
                                percent = taskProgressPercent(progress.done, progress.total),
                                onCancel = vm::cancelOcr,
                                description = "${progress.done}/${progress.total}",
                            )
                        }
                        embedProgress?.let { progress ->
                            TaskChip(
                                label = stringResource(R.string.task_embed_short),
                                indeterminate = true,
                                onClick = { showEmbedDialog = true },
                                description = stringResource(
                                    R.string.task_embed_pending,
                                    progress.pending,
                                ),
                            )
                        }
                        compressProgress?.let { progress ->
                            TaskChip(
                                label = stringResource(R.string.task_compress),
                                percent = taskProgressPercent(
                                    progress.done,
                                    progress.total,
                                ),
                                onCancel = vm::cancelCompression,
                                description = "${progress.done}/${progress.total}",
                            )
                        }
                    }
                    HintIconButton(
                        icon = Icons.Default.Search,
                        hint = stringResource(R.string.action_search),
                        onClick = onOpenSearch,
                    )
                    Spacer(Modifier.width(8.dp))
                }
            }
        },
        // The floating dock is drawn above this Scaffold, so lift messages clear
        // of it instead of letting the translucent pill cover the text.
        snackbarHost = {
            SnackbarHost(snackbar, modifier = Modifier.padding(bottom = DockBottomClearance))
        },
        bottomBar = {
            if (state.selection.isNotEmpty()) {
                SelectionBar(
                    count = state.selection.size,
                    showArchived = state.showArchived,
                    selectionOnly = state.selectionOnly,
                    onToggleSelectionOnly = { vm.setSelectionOnly(!state.selectionOnly) },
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
                    onClear = vm::clearSelection,
                )
            }
        },
    ) { padding ->
        // Grid item offsets are relative to the padded content area, while the
        // pointer positions are relative to the whole grid node.
        val density = LocalDensity.current
        val touchSlopPx = LocalViewConfiguration.current.touchSlop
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
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                pressDown.value = down.position
                                // Drain this gesture so a later press cannot reuse a stale down.
                                while (awaitPointerEvent().changes.any { it.pressed }) {
                                    // keep observing until every finger lifts
                                }
                            }
                        }
                        .pointerInput(Unit) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { offset ->
                                    val cells = photoCellsNow(contentTopPx, contentStartPx)
                                    val down = pressDown.value
                                    val hit = if (down == null) {
                                        SelectionSwipe.cellAt(cells, offset.x, offset.y)
                                    } else {
                                        SelectionSwipe.startCell(
                                            cells, down.x, down.y, offset.x, offset.y,
                                        )
                                    } ?: return@detectDragGesturesAfterLongPress
                                    val anchorPoint = down ?: Offset(offset.x, offset.y)
                                    swipeAnchor.value = anchorPoint to hit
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
                                        val anchor = swipeAnchor.value
                                        val hit = if (anchor != null) {
                                            SelectionSwipe.cellAfterDrift(
                                                cells,
                                                start = anchor.second,
                                                downX = anchor.first.x,
                                                downY = anchor.first.y,
                                                x = change.position.x,
                                                y = change.position.y,
                                                slopPx = touchSlopPx,
                                            )
                                        } else {
                                            SelectionSwipe.cellAt(
                                                cells, change.position.x, change.position.y,
                                            )
                                        }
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
                                    swipeAnchor.value = null
                                    lastSwipeIndex = -1
                                    scope.launch {
                                        delay(250)
                                        swallowTap.value = false
                                    }
                                },
                                onDragCancel = {
                                    swipeSelectMode = null
                                    swipeAnchor.value = null
                                    lastSwipeIndex = -1
                                    swallowTap.value = false
                                },
                            )
                        },
                    contentPadding = padding.withDockClearance(),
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
                                        onOpenViewer(visible.map { it.id }, index, state.showArchived)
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

    if (showEmbedDialog) {
        val pending = embedProgress?.pending
        val eta = embedEtaStart
        val etaText = if (pending != null && eta != null) {
            val done = (eta.second - pending).coerceAtLeast(0)
            val elapsed = android.os.SystemClock.elapsedRealtime() - eta.first
            if (done >= 2 && elapsed >= 5_000L) {
                val remainingMs = (elapsed.toDouble() / done.toDouble() * pending.toDouble()).toLong()
                formatEta(remainingMs)
            } else null
        } else null
        AlertDialog(
            onDismissRequest = { showEmbedDialog = false },
            title = { Text(stringResource(R.string.task_embed)) },
            text = {
                Column {
                    Text(
                        if (pending != null) {
                            stringResource(R.string.task_embed_pending, pending)
                        } else {
                            stringResource(R.string.task_embed_done)
                        }
                    )
                    if (etaText != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(stringResource(R.string.task_embed_eta, etaText))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showEmbedDialog = false }) {
                    Text(stringResource(R.string.action_ok))
                }
            },
            dismissButton = {
                if (pending != null) {
                    TextButton(onClick = {
                        vm.cancelEmbedding()
                        showEmbedDialog = false
                    }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            },
        )
    }

    pendingPlans?.let { plans ->
        AlertDialog(
            onDismissRequest = vm::cancelSelectionRules,
            title = { Text(stringResource(R.string.rule_dry_run_title)) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.rule_dry_run_summary, plans.size),
                        style = MaterialTheme.typography.titleSmall,
                    )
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
                            R.string.compress_estimate_saving_immediate,
                            formatBytes(estimate.immediateSavingBytes(discardOriginal)),
                        ),
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        stringResource(
                            R.string.compress_estimate_saving_after_discard,
                            formatBytes(estimate.expectedSavingBytes),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Checkbox(
                            checked = discardOriginal,
                            onCheckedChange = vm::setDiscardOriginal,
                        )
                        Text(
                            stringResource(R.string.compress_remove_original),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Text(
                        stringResource(R.string.compress_remove_original_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (needsWriteGrant) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.compress_grant_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(
                            onClick = {
                                val needManage = !MediaManageAccess.isGranted(context)
                                if (!MediaManageAccess.hasLocationAccess(context)) {
                                    openManageSettingsAfterLocation = needManage
                                    locationLauncher.launch(Manifest.permission.ACCESS_MEDIA_LOCATION)
                                } else if (needManage) {
                                    MediaManageAccess.openSettings(context)
                                } else {
                                    vm.refreshWriteGrantState()
                                }
                            },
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
    selectionOnly: Boolean,
    onToggleSelectionOnly: () -> Unit,
    onOcr: () -> Unit,
    onCompress: () -> Unit,
    onRules: () -> Unit,
    onShare: () -> Unit,
    onExport: () -> Unit,
    onAlbum: () -> Unit,
    onArchive: () -> Unit,
    onClear: () -> Unit,
) {
    var more by remember { mutableStateOf(false) }
    Surface(tonalElevation = 3.dp) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Deselect-all is first now (it used to be the last, hidden action).
            HintIconButton(
                icon = Icons.Default.Close,
                hint = stringResource(R.string.action_deselect_all),
                onClick = onClear,
            )
            Text(
                stringResource(R.string.selection_count, count),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(end = 4.dp),
            )
            Spacer(Modifier.weight(1f))
            HintIconButton(
                icon = if (selectionOnly) Icons.Default.FilterAlt else Icons.Default.FilterAltOff,
                hint = stringResource(
                    if (selectionOnly) R.string.selection_show_all_photos else R.string.selection_show_only,
                ),
                onClick = onToggleSelectionOnly,
                tint = if (selectionOnly) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            HintIconButton(
                icon = Icons.Default.Compress,
                hint = stringResource(R.string.action_compress_selected),
                onClick = onCompress,
            )
            HintIconButton(
                icon = Icons.Default.DocumentScanner,
                hint = stringResource(R.string.action_ocr_selected),
                onClick = onOcr,
            )
            Box {
                HintIconButton(
                    icon = Icons.Default.MoreVert,
                    hint = stringResource(R.string.action_more),
                    onClick = { more = true },
                )
                DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                    // Running rules changes the selection in bulk, so it lives
                    // in the overflow with the other less-frequent actions
                    // instead of competing with compress/OCR in the bar.
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_apply_rules)) },
                        leadingIcon = { Icon(Icons.Default.PlayArrow, null) },
                        onClick = { more = false; onRules() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_share)) },
                        leadingIcon = { Icon(Icons.Default.Share, null) },
                        onClick = { more = false; onShare() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_export)) },
                        leadingIcon = { Icon(Icons.Default.SaveAlt, null) },
                        onClick = { more = false; onExport() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_add_to_album)) },
                        leadingIcon = { Icon(Icons.Default.PhotoAlbum, null) },
                        onClick = { more = false; onAlbum() },
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    if (showArchived) R.string.action_unarchive else R.string.action_archive,
                                ),
                            )
                        },
                        leadingIcon = {
                            Icon(
                                if (showArchived) Icons.Default.Unarchive else Icons.Default.Archive,
                                null,
                            )
                        },
                        onClick = { more = false; onArchive() },
                    )
                }
            }
        }
    }
}

private fun formatEta(ms: Long): String {
    val totalMinutes = (ms / 60_000L).coerceAtLeast(1)
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"
}

/** 0..100 progress for a compact task chip; safe for an unknown total. */
internal fun taskProgressPercent(done: Int, total: Int): Int =
    if (total <= 0) {
        0
    } else {
        ((done.toLong() * 100L) / total.toLong()).coerceIn(0L, 100L).toInt()
    }

/**
 * Small single-line progress pill. The percentage sits in a fixed-width slot
 * so changing digits never resize the top bar, and the label never wraps.
 */
@Composable
private fun TaskChip(
    label: String,
    onCancel: (() -> Unit)? = null,
    percent: Int? = null,
    indeterminate: Boolean = false,
    onClick: (() -> Unit)? = null,
    description: String? = null,
) {
    val baseModifier = Modifier
        .height(28.dp)
        .then(
            if (description != null) {
                Modifier.semantics { contentDescription = description }
            } else {
                Modifier
            },
        )
        .then(
            if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
        )
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = baseModifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 4.dp, end = if (onClick != null) 6.dp else 0.dp),
        ) {
            if (indeterminate) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                )
            } else {
                CircularProgressIndicator(
                    progress = (percent ?: 0) / 100f,
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                )
            }
            Spacer(Modifier.width(3.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
            )
            if (percent != null) {
                Spacer(Modifier.width(2.dp))
                Text(
                    "$percent%",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFeatureSettings = "tnum",
                    ),
                    modifier = Modifier.width(28.dp),
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                )
            }
            if (onClick == null && onCancel != null) {
                HintIconButton(
                    icon = Icons.Default.Close,
                    hint = stringResource(R.string.action_cancel),
                    onClick = onCancel,
                    buttonSize = 26.dp,
                    iconSize = 15.dp,
                )
            }
        }
    }
}

