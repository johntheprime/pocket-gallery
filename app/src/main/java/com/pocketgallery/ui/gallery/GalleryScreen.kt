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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import android.os.SystemClock
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import com.pocketgallery.R
import com.pocketgallery.ui.common.DockMetrics
import com.pocketgallery.ui.common.ReportScrollDirection
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.media.AllFilesAccess
import com.pocketgallery.data.media.MediaManageAccess
import com.pocketgallery.notifications.AppNotifications
import com.pocketgallery.ui.common.Format
import com.pocketgallery.ui.common.AppAlertDialog
import com.pocketgallery.ui.common.OcrEngineChooserDialog
import com.pocketgallery.ui.common.VMFactory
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
 * Month-grouped gallery grid: tap opens the viewer, long-press selects; the
 * selection bar offers Compress, OCR and More (Detect objects / Share / Export).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    app: Application,
    onOpenViewer: (photos: List<PhotoEntity>, startIndex: Int) -> Unit,
    onOpenSettings: () -> Unit,
    /** Selection mode hides the app's bottom navigation bar. */
    onSelectionModeChanged: (Boolean) -> Unit = {},
    /** Incremented by the Photos tab's double-tap to return to newest photos. */
    jumpToLatestTick: Long = 0L,
    /** Incremented by Compress → Choose photos to enter selection mode. */
    enterSelectionTick: Long = 0L,
    /** Called on cancel (X or Back); lets Compress hand-pick return to Compress. */
    onSelectionCancelled: () -> Unit = {},
    /** Forwarded scroll direction for the floating dock auto-hide policy. */
    onScrollDirection: (Int) -> Unit = {},
    modifier: Modifier = Modifier,
    vm: GalleryViewModel = viewModel(factory = VMFactory.of { GalleryViewModel(app) }),
) {
    val state by vm.state.collectAsState()
    val photos by vm.photos.collectAsState()
    val defaultOcrEngine by vm.defaultOcrEngine.collectAsState()
    val columns by vm.gridColumns.collectAsState()
    val longPressSelect by vm.longPressSelect.collectAsState()
    val selectionDragHintEnabled by vm.selectionDragHintEnabled.collectAsState()
    val writeRequest by vm.writeRequest.collectAsState()
    val compressEstimate by vm.compressEstimate.collectAsState()
    val allFilesConfirm by vm.allFilesConfirm.collectAsState()
    val allFilesFallbackBatches by vm.allFilesFallbackBatches.collectAsState()
    val allFilesSettingsRequest by vm.allFilesSettingsRequest.collectAsState()
    val compressProgress by vm.compressProgress.collectAsState()
    val ocrProgress by vm.ocrProgress.collectAsState()
    val embedProgress by vm.embedProgress.collectAsState()
    val objectProgress by vm.objectProgress.collectAsState()
    val ocrEtaMs = rememberTaskEtaMs(ocrProgress)
    val embedEtaMs = rememberTaskEtaMs(embedProgress)
    val objectEtaMs = rememberTaskEtaMs(objectProgress)
    val needsWriteGrant by vm.needsWriteGrant.collectAsState()
    val pinch = remember { GridPinch() }
    val gridState = rememberLazyGridState()
    ReportScrollDirection(gridState, onScrollDirection)
    val scope = rememberCoroutineScope()
    val pullState = rememberPullToSyncState()
    var fastScrollDragging by remember { mutableStateOf(false) }
    // Item under the thumb while dragging; -1 = follow the first visible item.
    var fastScrollHintItem by remember { mutableIntStateOf(-1) }
    // No linger: the thumb shows only while scrolling or dragging it.
    val fastScrollVisible = gridState.isScrollInProgress || fastScrollDragging

    // One pointer layer owns taps, long-press selection and painting.
    val haptics = LocalHapticFeedback.current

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

    /** Group header (month/year) under a pointer position, using the same offset math as cells. */
    fun headerKeyAt(x: Float, y: Float, topPad: Int, startPad: Int): String? {
        for (info in gridState.layoutInfo.visibleItemsInfo) {
            val key = info.key as? String ?: continue
            if (!key.startsWith("month-") && !key.startsWith("year-")) continue
            val top = info.offset.y + topPad
            val left = info.offset.x + startPad
            if (x >= left && x < left + info.size.width && y >= top && y < top + info.size.height) {
                return key
            }
        }
        return null
    }

    // Leave the All-photos view at the newest photo, whatever the current
    // month/scroll position. Also used by double-tapping "All photos" below.
    fun requestJumpToLatest() {
        vm.clearSelection()
        fastScrollHintItem = -1
        scope.launch { gridState.animateScrollToItem(0) }
        vm.sync()
    }

    // Compress → "Choose photos" asks the gallery to enter selection mode.
    var handledEnterTick by rememberSaveable { mutableLongStateOf(0L) }
    LaunchedEffect(enterSelectionTick) {
        if (enterSelectionTick > handledEnterTick) {
            handledEnterTick = enterSelectionTick
            vm.enterSelection()
        }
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

    // Cancel (X or Back) leaves selection mode; a hand-pick entered from
    // Compress returns to Compress instead of stranding the user in Photos.
    fun cancelSelection() {
        onSelectionCancelled()
        vm.clearSelection()
    }

    BackHandler(enabled = state.selectMode) {
        cancelSelection()
    }

    // Hide the app's bottom navigation while selection mode owns the bottom
    // area (the selection action bar replaces it).
    LaunchedEffect(state.selectMode) {
        onSelectionModeChanged(state.selectMode)
    }
    DisposableEffect(Unit) {
        onDispose { onSelectionModeChanged(false) }
    }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbar = remember { SnackbarHostState() }
    var showTasksDialog by remember { mutableStateOf(false) }
    var ocrChooser by remember { mutableStateOf(false) }
    var notificationsEnabled by remember {
        mutableStateOf(AppNotifications.areEnabled(context))
    }
    // Media-management settings have no result callback, so re-probe on return.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                vm.onWriteAccessResume()
                vm.refreshWriteGrantState()
                vm.refreshObjectModel()
                notificationsEnabled = AppNotifications.areEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Archive is gone: the grid always shows every library photo.
    val visible = photos.orEmpty()
    val sections = remember(visible) { MonthSections.forGallery(visible) }
    // Select-all targets for month and year header rows (in selection mode).
    val groupIds: Map<String, List<Long>> = remember(sections) {
        buildMap {
            for (section in sections) {
                put("month-${section.year}-${section.month}", section.photos.map { it.id })
            }
            for ((year, list) in sections.groupBy { it.year }) {
                put("year-$year", list.flatMap { s -> s.photos.map { it.id } })
            }
        }
    }
    // Decode thumbnails at the actual cell width: at 8 columns this is a
    // fraction of full-size decodes, which keeps scrolling smooth in the
    // dense grid.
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
        val text = context.resources.getString(msg, *state.messageArgs.toTypedArray())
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
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column {
                    if (state.selectMode) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .height(56.dp)
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = ::cancelSelection) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = stringResource(R.string.action_cancel),
                                )
                            }
                            Column(
                                Modifier
                                    .weight(1f)
                                    .padding(start = 4.dp, end = 4.dp),
                            ) {
                                Text(
                                    text = if (state.selection.isNotEmpty()) {
                                        stringResource(
                                            R.string.selection_count,
                                            Format.count(state.selection.size),
                                        )
                                    } else {
                                        stringResource(R.string.selection_title)
                                    },
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val hint = when (
                                    selectionHint(
                                        selectionEmpty = state.selection.isEmpty(),
                                        dragHintEnabled = selectionDragHintEnabled,
                                    )
                                ) {
                                    SelectionHint.EMPTY -> R.string.selection_hint
                                    SelectionHint.DRAG_DIRECTION -> R.string.selection_drag_hint
                                    SelectionHint.NONE -> null
                                }
                                if (hint != null) {
                                    Text(
                                        text = stringResource(hint),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            TextButton(onClick = { vm.selectAll(visible.map { it.id }) }) {
                                Text(stringResource(R.string.action_select_all))
                            }
                        }
                    } else {
                        // No title: a balanced utility row (Select pill + Settings orb).
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .height(52.dp)
                                .padding(start = 12.dp, end = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable { vm.enterSelection() },
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        stringResource(R.string.action_select),
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = FontWeight.Medium,
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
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
                    StatusStrip(
                        syncing = state.syncing,
                        ocr = ocrProgress,
                        embed = embedProgress,
                        objectTask = objectProgress,
                        compress = compressProgress,
                        onClick = { showTasksDialog = true },
                    )
                }
            }
        },
        snackbarHost = {
            // The dock floats above this Scaffold, so lift messages clear of
            // the capsule whenever it is visible (hidden in selection mode).
            SnackbarHost(
                snackbar,
                modifier = Modifier.padding(
                    bottom = DockMetrics.snackbarLift(dockVisible = !state.selectMode),
                ),
            )
        },
        bottomBar = {
            if (state.selectMode) {
                SelectionBar(
                    count = state.selection.size,
                    onCompress = vm::compressSelection,
                    onOcr = { ocrChooser = true },
                    onDetectObjects = vm::detectObjectsSelection,
                    onShare = {
                        val chosen = visible.filter { it.id in state.selection }
                        if (chosen.isNotEmpty()) {
                            context.startActivity(
                                Intent.createChooser(
                                    BatchShare.intent(chosen),
                                    context.resources.getString(R.string.share_chooser_title),
                                ),
                            )
                        }
                    },
                    onExport = { exportLauncher.launch(null) },
                )
            }
        },
    ) { padding ->
        // Grid item offsets are relative to the padded content area, while the
        // pointer positions are relative to the whole grid node. The top pad
        // can change while this pointerInput coroutine lives (status strip,
        // selection bar), so read it through rememberUpdatedState instead of
        // capturing the first composition's value (a stale pad shifted hit
        // testing up and made a bottom tap open the row below).
        val density = LocalDensity.current
        val touchSlopPx = LocalViewConfiguration.current.touchSlop
        val contentTopPx = with(density) { padding.calculateTopPadding().roundToPx() }
        val contentStartPx = with(density) {
            padding.calculateStartPadding(LocalLayoutDirection.current).roundToPx()
        }
        val topPadState = rememberUpdatedState(contentTopPx)
        val startPadState = rememberUpdatedState(contentStartPx)
        val openViewerState = rememberUpdatedState(onOpenViewer)
    val longPressSelectState = rememberUpdatedState(longPressSelect)
    // A press right after a scroll (e.g. stopping a fling, then pausing) must
    // not turn into long-press selection; wait for a clean stationary press.
    var lastScrollEndMs by remember { mutableLongStateOf(0L) }
        // The dock overlays the grid (no opaque bottom bar), so the last rows
        // reserve clearance for the capsule. In selection mode the dock is
        // hidden and the selection bar handles its own insets via padding.
        val layoutDirection = LocalLayoutDirection.current
        val gridContentPadding = PaddingValues(
            start = padding.calculateStartPadding(layoutDirection),
            top = padding.calculateTopPadding(),
            end = padding.calculateEndPadding(layoutDirection),
            bottom = padding.calculateBottomPadding() +
                if (state.selectMode) 0.dp else DockMetrics.ContentClearance,
        )
        if (photos == null) {
            // First Room emission is still loading: leave the grid area blank
            // instead of flashing the "no photos" hint.
            Box(Modifier.fillMaxSize().padding(padding))
        } else if (showGalleryEmptyHint(photos)) {
            Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(R.string.grid_empty),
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
                                val topPad = topPadState.value
                                val startPad = startPadState.value
                                val headerKey = headerKeyAt(
                                    down.position.x,
                                    down.position.y,
                                    topPad,
                                    startPad,
                                )
                                val gesture = SelectionGesture(touchSlopPx)
                                val currentState = vm.state.value
                                gesture.onDown(
                                    down.position.x,
                                    down.position.y,
                                    photoCellsNow(topPad, startPad),
                                    selectMode = currentState.selectMode,
                                    selection = currentState.selection,
                                    longPressEnabled = longPressSelectState.value,
                                    suppressLongPress = SelectionGesture.suppressLongPressAfterScroll(
                                        SystemClock.uptimeMillis(),
                                        lastScrollEndMs,
                                    ),
                                )
                                var deadline = SystemClock.uptimeMillis() +
                                    viewConfiguration.longPressTimeoutMillis
                                while (true) {
                                    val remaining = deadline - SystemClock.uptimeMillis()
                                    val event = if (
                                        gesture.canLongPress() &&
                                        remaining > 0
                                    ) {
                                        withTimeoutOrNull(remaining) { awaitPointerEvent() }
                                    } else {
                                        awaitPointerEvent()
                                    }
                                    if (event == null) {
                                        // Long-press timeout: start painting the down cell.
                                        val paint = gesture.onLongPress(vm.state.value.selection)
                                        if (paint != null) {
                                            haptics.performHapticFeedback(
                                                HapticFeedbackType.LongPress,
                                            )
                                            paint.ids.forEach { vm.setSelected(it, paint.add) }
                                        }
                                        continue
                                    }
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                        ?: continue
                                    if (!change.pressed) {
                                        if (gesture.state == SelectionGesture.State.SCROLLING) {
                                            lastScrollEndMs = SystemClock.uptimeMillis()
                                        }
                                        val painted =
                                            gesture.state == SelectionGesture.State.PAINTING
                                        val tap = gesture.onUp(change.position.x, change.position.y)
                                        if (painted) {
                                            change.consume()
                                        } else {
                                            val photoId = tap?.photoId
                                            if (photoId != null) {
                                                if (vm.state.value.selectMode) {
                                                    vm.toggleSelected(photoId)
                                                } else {
                                                    val list = vm.photos.value.orEmpty()
                                                    val idx = list.indexOfFirst { it.id == photoId }
                                                    if (idx >= 0) {
                                                        openViewerState.value(list, idx)
                                                    }
                                                }
                                            } else if (tap != null && headerKey != null &&
                                                vm.state.value.selectMode
                                            ) {
                                                groupIds[headerKey]?.let(vm::toggleGroupSelection)
                                            }
                                        }
                                        break
                                    }
                                    when (gesture.state) {
                                        SelectionGesture.State.PRESSED -> {
                                            // Outside selection mode any past-slop move is a
                                            // scroll. In selection mode a left/right-dominant
                                            // drag starts painting from the touched cell while an
                                            // up/down-dominant drag is handed to the grid to
                                            // scroll — never select or swallow a scroll.
                                            when (
                                                val move = gesture.onMove(
                                                    change.position.x,
                                                    change.position.y,
                                                    photoCellsNow(
                                                        topPadState.value,
                                                        startPadState.value,
                                                    ),
                                                    vm.state.value.selection,
                                                )
                                            ) {
                                                SelectionGesture.MoveResult.None -> Unit
                                                SelectionGesture.MoveResult.Scroll -> break
                                                is SelectionGesture.MoveResult.StartPaint -> {
                                                    change.consume()
                                                    move.ids.forEach {
                                                        vm.setSelected(it, move.add)
                                                    }
                                                }
                                            }
                                        }
                                        SelectionGesture.State.PAINTING -> {
                                            change.consume()
                                            val paint = gesture.onDrag(
                                                photoCellsNow(topPadState.value, startPadState.value),
                                                change.position.x,
                                                change.position.y,
                                            )
                                            paint?.ids?.forEach { vm.setSelected(it, paint.add) }
                                        }
                                        else -> break
                                    }
                                }
                                if (gesture.state == SelectionGesture.State.SCROLLING) {
                                    lastScrollEndMs = SystemClock.uptimeMillis()
                                }
                            }
                        },
                    contentPadding = gridContentPadding,
                ) {
                    sections.forEach { section ->
                        if (section.firstOfYear) {
                            item(
                                key = "year-${section.year}",
                                span = { GridItemSpan(maxLineSpan) },
                            ) {
                                val ids = groupIds["year-${section.year}"].orEmpty()
                                val allSelected = state.selectMode && ids.isNotEmpty() &&
                                    ids.all { it in state.selection }
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 16.dp, top = 18.dp, bottom = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        section.year.toString(),
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (state.selectMode) SelectionMark(allSelected)
                                }
                            }
                        }
                        item(
                            key = "month-${section.year}-${section.month}",
                            span = { GridItemSpan(maxLineSpan) },
                        ) {
                            val ids = section.photos.map { it.id }
                            val allSelected = state.selectMode && ids.isNotEmpty() &&
                                ids.all { it in state.selection }
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = 12.dp,
                                        end = 16.dp,
                                        top = if (section.firstOfYear) 4.dp else 16.dp,
                                        bottom = 6.dp,
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    section.label(stringResource(R.string.month_pattern)),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                if (state.selectMode) SelectionMark(allSelected)
                            }
                        }
                        items(section.photos, key = { it.id }) { photo ->
                            PhotoCell(
                                photo = photo,
                                selected = photo.id in state.selection,
                                onClick = {},
                                onLongClick = null,
                                clickable = false,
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

                // Relative photo date while scrolling / fast-scrolling: a
                // floating pill at the top instead of beside the thumb.
                if (fastScrollVisible && hintSection != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        shape = RoundedCornerShape(50),
                        shadowElevation = 2.dp,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = padding.calculateTopPadding() + 10.dp),
                    ) {
                        Text(
                            hintSection.label(stringResource(R.string.month_pattern)),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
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
                    onInteraction = {},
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

    if (ocrChooser) {
        OcrEngineChooserDialog(
            title = stringResource(R.string.ocr_engine_chooser_title),
            hint = stringResource(R.string.ocr_engine_chooser_selection_hint),
            selected = defaultOcrEngine,
            onSelect = { engine ->
                ocrChooser = false
                vm.ocrSelection(engine)
            },
            onDismiss = { ocrChooser = false },
        )
    }

    if (showTasksDialog) {
        BackgroundTasksDialog(
            syncing = state.syncing,
            ocr = ocrProgress,
            ocrEtaMs = ocrEtaMs,
            embed = embedProgress,
            embedEtaMs = embedEtaMs,
            objectTask = objectProgress,
            objectEtaMs = objectEtaMs,
            compress = compressProgress,
            notificationsBlocked = (objectProgress != null || ocrProgress != null || embedProgress != null) &&
                !notificationsEnabled,
            onOpenNotificationSettings = {
                AppNotifications.openSettings(context)
            },
            onDismiss = { showTasksDialog = false },
            onCancelOcr = vm::cancelOcr,
            onCancelEmbed = vm::cancelEmbedding,
            onCancelObject = vm::cancelObjectIndexing,
            onCancelCompress = vm::cancelCompression,
        )
    }

    LaunchedEffect(allFilesSettingsRequest) {
        if (!allFilesSettingsRequest) return@LaunchedEffect
        vm.consumeAllFilesSettingsRequest()
        AllFilesAccess.openSettings(context)
    }

    if (allFilesConfirm) {
        AppAlertDialog(
            onDismissRequest = { vm.onAllFilesDialogResult(false) },
            title = { Text(stringResource(R.string.write_access_title)) },
            text = {
                if (allFilesFallbackBatches > 0) {
                    Text(stringResource(R.string.write_access_fallback_message, allFilesFallbackBatches))
                } else {
                    Text(stringResource(R.string.write_access_all_files_message))
                }
            },
            confirmButton = {
                if (allFilesFallbackBatches > 0) {
                    TextButton(onClick = vm::onAllFilesUseChunks) {
                        Text(stringResource(R.string.write_access_use_chunks))
                    }
                } else {
                    TextButton(onClick = { vm.onAllFilesDialogResult(true) }) {
                        Text(stringResource(R.string.write_access_grant_all_files))
                    }
                }
            },
            dismissButton = {
                Column(horizontalAlignment = Alignment.End) {
                    if (allFilesFallbackBatches > 0) {
                        TextButton(onClick = { vm.onAllFilesDialogResult(true) }) {
                            Text(stringResource(R.string.write_access_grant_all_files))
                        }
                    }
                    TextButton(onClick = { vm.onAllFilesDialogResult(false) }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            },
        )
    }

    compressEstimate?.let { estimate ->
        AppAlertDialog(
            onDismissRequest = vm::cancelCompressSelection,
            title = { Text(stringResource(R.string.compress_estimate_title)) },
            text = {
                Column {
                    Text(
                        stringResource(
                            R.string.compress_estimate_lines,
                            Format.count(estimate.count),
                        ),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(
                            R.string.compress_estimate_current,
                            Format.bytes(estimate.currentBytes),
                        ),
                    )
                    Text(
                        stringResource(
                            R.string.compress_estimate_ceiling,
                            estimate.targetKb,
                            Format.bytes(estimate.targetCeilingBytes),
                        ),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.compress_hub_safety),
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

@Composable
private fun SelectionMark(allSelected: Boolean) {
    Icon(
        if (allSelected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
        contentDescription = null,
        tint = if (allSelected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
        },
        modifier = Modifier.size(20.dp),
    )
}

@Composable
private fun SelectionBar(
    count: Int,
    onCompress: () -> Unit,
    onOcr: () -> Unit,
    onDetectObjects: () -> Unit,
    onShare: () -> Unit,
    onExport: () -> Unit,
) {
    var more by remember { mutableStateOf(false) }
    Surface(tonalElevation = 3.dp, color = MaterialTheme.colorScheme.surface) {
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = onCompress,
                enabled = count > 0,
                shape = RoundedCornerShape(50),
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Default.Compress, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.action_compress))
            }
            FilledTonalButton(
                onClick = onOcr,
                enabled = count > 0,
                shape = RoundedCornerShape(50),
            ) {
                Icon(
                    Icons.Default.DocumentScanner,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.task_ocr))
            }
            Box {
                IconButton(
                    onClick = { more = true },
                    enabled = count > 0,
                ) {
                    Icon(
                        Icons.Default.MoreVert,
                        contentDescription = stringResource(R.string.action_more),
                    )
                }
                DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_detect_objects)) },
                        leadingIcon = { Icon(Icons.Default.Search, null) },
                        onClick = { more = false; onDetectObjects() },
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
                }
            }
        }
    }
}

/** One slim tappable strip summarizing background work; hidden when idle. */
@Composable
private fun StatusStrip(
    syncing: Boolean,
    ocr: GalleryViewModel.TaskProgress?,
    embed: GalleryViewModel.TaskProgress?,
    objectTask: GalleryViewModel.TaskProgress?,
    compress: GalleryViewModel.CompressProgress?,
    onClick: () -> Unit,
) {
    val parts = buildList {
        if (syncing) add(stringResource(R.string.syncing))
        if (ocr != null) {
            add(
                stringResource(
                    R.string.task_ocr_progress,
                    Format.count(ocr.done),
                    Format.count(ocr.total),
                ),
            )
        }
        if (embed != null) {
            add(
                stringResource(
                    R.string.task_embed_progress,
                    Format.count(embed.done),
                    Format.count(embed.total),
                ),
            )
        }
        if (objectTask != null) {
            add(
                stringResource(
                    R.string.task_object_progress,
                    Format.count(objectTask.done),
                    Format.count(objectTask.total),
                ),
            )
        }
        if (compress != null) {
            add(
                stringResource(
                    R.string.task_compress_progress,
                    Format.count(compress.done),
                    Format.count(compress.total),
                ),
            )
        }
    }
    if (parts.isEmpty()) return
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clickable(onClick = onClick)
                .padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(12.dp),
                strokeWidth = 2.dp,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                parts.joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

private data class BackgroundTaskItem(
    val title: String,
    val detail: String? = null,
    val fraction: Float? = null,
    val eta: String? = null,
    val onCancel: (() -> Unit)? = null,
)

/** One dialog listing every active background job with progress, ETA and cancel. */
@Composable
private fun BackgroundTasksDialog(
    syncing: Boolean,
    ocr: GalleryViewModel.TaskProgress?,
    ocrEtaMs: Long?,
    embed: GalleryViewModel.TaskProgress?,
    embedEtaMs: Long?,
    objectTask: GalleryViewModel.TaskProgress?,
    objectEtaMs: Long?,
    compress: GalleryViewModel.CompressProgress?,
    notificationsBlocked: Boolean,
    onOpenNotificationSettings: () -> Unit,
    onDismiss: () -> Unit,
    onCancelOcr: () -> Unit,
    onCancelEmbed: () -> Unit,
    onCancelObject: () -> Unit,
    onCancelCompress: () -> Unit,
) {
    val items = buildList {
        if (syncing) {
            add(BackgroundTaskItem(title = stringResource(R.string.syncing)))
        }
        if (ocr != null) {
            add(
                BackgroundTaskItem(
                    title = stringResource(R.string.task_ocr),
                    detail = stringResource(
                        R.string.task_photo_count,
                        Format.count(ocr.done),
                        Format.count(ocr.total),
                    ),
                    fraction = taskFraction(ocr.done, ocr.total),
                    eta = ocrEtaMs?.let {
                        stringResource(R.string.task_eta, formatEta(it))
                    },
                    onCancel = onCancelOcr,
                ),
            )
        }
        if (embed != null) {
            add(
                BackgroundTaskItem(
                    title = stringResource(R.string.task_embed),
                    detail = stringResource(
                        R.string.task_photo_count,
                        Format.count(embed.done),
                        Format.count(embed.total),
                    ),
                    fraction = taskFraction(embed.done, embed.total),
                    eta = embedEtaMs?.let {
                        stringResource(R.string.task_eta, formatEta(it))
                    },
                    onCancel = onCancelEmbed,
                ),
            )
        }
        if (objectTask != null) {
            add(
                BackgroundTaskItem(
                    title = stringResource(R.string.task_object),
                    detail = stringResource(
                        R.string.task_photo_count,
                        Format.count(objectTask.done),
                        Format.count(objectTask.total),
                    ),
                    fraction = taskFraction(objectTask.done, objectTask.total),
                    eta = objectEtaMs?.let {
                        stringResource(R.string.task_eta, formatEta(it))
                    },
                    onCancel = onCancelObject,
                ),
            )
        }
        if (compress != null) {
            add(
                BackgroundTaskItem(
                    title = stringResource(R.string.task_compress),
                    detail = stringResource(
                        R.string.task_photo_count,
                        Format.count(compress.done),
                        Format.count(compress.total),
                    ),
                    fraction = taskFraction(compress.done, compress.total),
                    onCancel = onCancelCompress,
                ),
            )
        }
    }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.background_tasks)) },
        text = {
            if (items.isEmpty()) {
                Text(
                    stringResource(R.string.background_tasks_done),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    items.forEach { item -> BackgroundTaskRow(item) }
                    if (notificationsBlocked) {
                        Column {
                            Text(
                                stringResource(R.string.task_notifications_off),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(
                                onClick = onOpenNotificationSettings,
                                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
                                modifier = Modifier.height(32.dp),
                            ) {
                                Text(stringResource(R.string.task_notifications_enable))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        },
    )
}

@Composable
private fun BackgroundTaskRow(item: BackgroundTaskItem) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                item.title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (item.onCancel != null) {
                TextButton(
                    onClick = item.onCancel,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(32.dp),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        if (item.fraction != null) {
            LinearProgressIndicator(
                progress = item.fraction,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
        if (item.detail != null || item.eta != null) {
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.detail != null) {
                    Text(
                        item.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (item.detail != null && item.eta != null) {
                    Spacer(Modifier.weight(1f))
                }
                if (item.eta != null) {
                    Text(
                        item.eta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Tracks one run's elapsed time and reports a stable remaining-time estimate. */
@Composable
private fun rememberTaskEtaMs(progress: GalleryViewModel.TaskProgress?): Long? {
    var sample by remember { mutableStateOf<TaskSample?>(null) }
    LaunchedEffect(progress?.total, progress?.done == 0) {
        val current = progress
        if (current == null) {
            sample = null
        } else {
            val existing = sample
            if (existing == null || existing.total != current.total || current.done < existing.startDone) {
                sample = TaskSample(
                    startMs = SystemClock.elapsedRealtime(),
                    startDone = current.done,
                    total = current.total,
                )
            }
        }
    }
    val current = progress ?: return null
    val existing = sample ?: return null
    if (existing.total != current.total || current.done < existing.startDone) return null
    return estimateRemainingMs(
        done = current.done - existing.startDone,
        remaining = current.total - current.done,
        elapsedMs = SystemClock.elapsedRealtime() - existing.startMs,
    )
}

private data class TaskSample(val startMs: Long, val startDone: Int, val total: Int)

internal fun formatEta(ms: Long): String {
    val totalMinutes = (ms / 60_000L).coerceAtLeast(1)
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"
}

/**
 * Remaining-time estimate once we have seen at least two photos and five
 * seconds of work; null keeps the UI from flashing a wild early guess.
 */
internal fun estimateRemainingMs(done: Int, remaining: Int, elapsedMs: Long): Long? {
    if (done < 2 || remaining <= 0 || elapsedMs < 5_000L) return null
    return (elapsedMs.toDouble() / done.toDouble() * remaining.toDouble()).toLong()
}

/** 0..100 progress for a compact task chip; safe for an unknown total. */
internal fun taskProgressPercent(done: Int, total: Int): Int =
    if (total <= 0) {
        0
    } else {
        ((done.toLong() * 100L) / total.toLong()).coerceIn(0L, 100L).toInt()
    }

private fun taskFraction(done: Int, total: Int): Float? =
    if (total <= 0) null else (done.toFloat() / total.toFloat()).coerceIn(0f, 1f)

