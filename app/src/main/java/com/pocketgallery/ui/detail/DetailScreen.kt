package com.pocketgallery.ui.detail

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import com.pocketgallery.R
import com.pocketgallery.data.db.entity.OcrLineEntity
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.embedding.RegionCrop
import com.pocketgallery.data.ocr.BoxNormalizer
import com.pocketgallery.ui.common.AppAlertDialog
import com.pocketgallery.ui.common.OcrEngineChooserDialog
import com.pocketgallery.ui.common.Format
import com.pocketgallery.ui.common.VMFactory
import com.pocketgallery.ui.gallery.photoUri
import kotlinx.coroutines.withTimeoutOrNull
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

internal val ViewerBackdrop = Color(0xFF141A17)
internal val ViewerChrome = Color(0xFF161E1B).copy(alpha = 0.90f)
private val ViewerScrim = Color(0xFF0D1210).copy(alpha = 0.50f)
internal val ViewerAccent = Color(0xFF9BE3C6)

/**
 * Full-screen viewer: blurred photo backdrop, photo fitted between the top and
 * bottom chrome (never under the controls), pull-down to close, and direct
 * character-precise OCR selection by long-pressing text on the photo (no text
 * mode). Bottom bar order: Find similar / Compress·Restore / Photo info last.
 * Photo info is a persistent panel: the photo can still be swiped while it is
 * open and its content follows the current photo.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DetailScreen(
    app: Application,
    photoIds: List<Long>,
    startIndex: Int,
    initialPhotos: List<PhotoEntity> = emptyList(),
    highlightQuery: String? = null,
    fromSearch: Boolean = false,
    onBack: () -> Unit,
    onExitToGallery: (clearSearch: Boolean) -> Unit,
    vm: DetailViewModel = viewModel(
        key = "detail-${photoIds.hashCode()}-$startIndex-${initialPhotos.size}",
        factory = VMFactory.of {
            DetailViewModel(app, photoIds, startIndex, highlightQuery, initialPhotos)
        },
    ),
) {
    val state by vm.state.collectAsState()
    val defaultOcrEngine by vm.defaultOcrEngine.collectAsState()
    val lines by vm.lines.collectAsState()
    val matchedLines by vm.matchedLines.collectAsState()
    val neighborsMode by vm.neighborsMode.collectAsState()
    val similarMode by vm.similarMode.collectAsState()
    val similarThreshold by vm.similarThreshold.collectAsState()
    val similarGrid by vm.similarGrid.collectAsState()
    val similarResults by vm.similarResults.collectAsState()
    val similarScores by vm.similarScores.collectAsState()
    val shapePriority by vm.shapePriority.collectAsState()
    val similarSource by vm.similarSource.collectAsState()
    val similarRegion by vm.similarRegion.collectAsState()
    val similarSourceSize by vm.similarSourceSize.collectAsState()
    val regionSelecting by vm.regionSelecting.collectAsState()
    val regionBusy by vm.regionBusy.collectAsState()
    val gridColumns by vm.gridColumns.collectAsState()
    val searchFileNameDisplay by vm.searchFileNameDisplay.collectAsState()
    val trailDepth by vm.trailDepth.collectAsState()
    val jumpRequest by vm.jumpRequest.collectAsState()
    val writeRequest by vm.writeRequest.collectAsState()
    val compressing by vm.compressing.collectAsState()
    val ocrRunning by vm.ocrRunning.collectAsState()
    val compareUi by vm.compareOcr.state.collectAsState()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var detailsOpen by remember { mutableStateOf(false) }
    var compareActive by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var ocrChooser by remember { mutableStateOf(false) }
    var restoreTarget by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var selectedRegion by remember { mutableStateOf<RegionCrop.NormRect?>(null) }
    var regionDisplayedSize by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    // Direct OCR selection: word picked at long-press + focus character under drag.
    // Once a positioner handle is touched, [ocrHandleSpan] becomes the source of truth.
    var ocrWord by remember { mutableStateOf<OcrTextSpan?>(null) }
    var ocrFocus by remember { mutableStateOf<OcrPos?>(null) }
    var ocrHandleSpan by remember { mutableStateOf<OcrTextSpan?>(null) }
    var ocrHandle by remember { mutableStateOf<OcrSelectionHandle?>(null) }

    fun clearOcrSelection() {
        ocrWord = null
        ocrFocus = null
        ocrHandleSpan = null
        ocrHandle = null
    }

    val viewIds = state.photoIds
    val photosById = state.loaded

    // Single-photo pager is immersive; grouped similar grid keeps the status bar.
    val immersive = !(similarMode && similarGrid)
    val view = LocalView.current
    val insetsController = remember(view) {
        view.context.findActivity()?.window?.let {
            androidx.core.view.WindowCompat.getInsetsController(it, view)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            insetsController?.show(androidx.core.view.WindowInsetsCompat.Type.statusBars())
        }
    }
    DisposableEffect(immersive) {
        insetsController?.systemBarsBehavior =
            androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        val statusBars = androidx.core.view.WindowInsetsCompat.Type.statusBars()
        if (immersive) insetsController?.hide(statusBars) else insetsController?.show(statusBars)
        onDispose { }
    }

    val pagerState = rememberPagerState(
        initialPage = 0,
        pageCount = { viewIds.size.coerceAtLeast(0) },
    )
    var appliedJump by remember { mutableIntStateOf(-1) }
    LaunchedEffect(jumpRequest, viewIds) {
        val jump = jumpRequest
        if (jump.seq == appliedJump || viewIds.isEmpty()) return@LaunchedEffect
        pagerState.scrollToPage(jump.page.coerceIn(0, viewIds.lastIndex))
        appliedJump = jump.seq
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.collect {
            vm.setIndex(it)
            clearOcrSelection()
        }
    }

    val leaveViewer: () -> Unit = {
        when {
            regionSelecting -> vm.cancelRegionSelect()
            compareActive -> compareActive = false
            similarMode && !similarGrid -> vm.showSimilarGrid()
            !vm.exitNeighbors() -> onBack()
        }
    }
    // Deep roaming (search -> link -> similar -> link ...) pushes one trail
    // frame per hop. Back still pops one frame; the exit chip leaves at once.
    val canExitAll = ViewerControls.showExitAll(trailDepth, similarMode, similarGrid, neighborsMode)
    val exitAction = ViewerControls.exitAction(fromSearch = !highlightQuery.isNullOrBlank())
    val exitLabel = stringResource(
        if (exitAction == ExitAction.EXIT_SEARCH) R.string.viewer_exit_search
        else R.string.viewer_back_to_gallery,
    )
    val exitToGallery: () -> Unit = {
        vm.exitAll()
        onExitToGallery(exitAction == ExitAction.EXIT_SEARCH)
    }
    BackHandler {
        when {
            regionSelecting -> vm.cancelRegionSelect()
            state.guideVisible -> vm.dismissViewerGuide()
            ocrWord != null -> clearOcrSelection()
            detailsOpen -> detailsOpen = false
            compareActive -> compareActive = false
            else -> leaveViewer()
        }
    }
    LaunchedEffect(similarMode, similarGrid) {
        if (!similarMode || similarGrid) compareActive = false
    }

    if (similarMode && similarGrid) {
        BackHandler { if (!vm.exitNeighbors()) onBack() }
        SimilarResultsScreen(
            rows = similarResults,
            thresholdPercent = (similarThreshold * 100).roundToInt(),
            columns = gridColumns,
            onOpen = vm::openSimilarResult,
            onBack = { if (!vm.exitNeighbors()) onBack() },
            onThresholdChange = { percent -> vm.updateSimilarThreshold(percent / 100f) },
            shapePriority = shapePriority,
            onShapePriorityChange = vm::updateShapePriority,
            // The grid always offers a one-tap exit with an explicit label.
            canExitAll = true,
            exitLabel = exitLabel,
            onExitAll = exitToGallery,
            sourcePhoto = similarSource,
            onOpenOriginal = vm::openOriginal,
            fileNameDisplay = searchFileNameDisplay,
            region = similarRegion,
            sourceDisplayedSize = similarSourceSize,
        )
        return
    }

    val writeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result -> vm.onWriteResult(result.resultCode == Activity.RESULT_OK) }

    LaunchedEffect(writeRequest) {
        writeRequest?.let { pending ->
            try {
                writeLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
            } catch (e: Exception) {
                vm.onWriteResult(false)
            }
        }
    }

    LaunchedEffect(state.token) {
        val msg = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(
            context.resources.getString(msg, *state.messageArgs.toTypedArray()),
            duration = SnackbarDuration.Short,
        )
        vm.consumeMessage()
    }

    val pageIndex = pagerState.currentPage
    val shown = viewIds.getOrNull(pageIndex)?.let { photosById[it] }
    val originalSource = similarSource
    val compareOriginalPhoto = originalSource.takeIf {
        compareActive &&
            ViewerControls.showCompareAction(similarMode, similarGrid, it != null)
    }
    val rotation = lines.firstOrNull()?.displayRotation ?: 0
    val displayed = remember(lines, shown?.width, shown?.height) {
        BoxNormalizer.displayedSize(shown?.width ?: 0, shown?.height ?: 0, rotation)
    }
    val ocrBoxes = remember(lines, shown?.width, shown?.height) {
        OcrSelection.boxes(lines, shown?.width ?: 0, shown?.height ?: 0)
    }
    val ocrSpan = remember(ocrWord, ocrFocus, ocrHandleSpan, ocrBoxes) {
        ocrHandleSpan ?: run {
            val word = ocrWord ?: return@remember null
            val focus = ocrFocus ?: return@remember word
            OcrSelection.dragSpan(ocrBoxes, word, focus)
        }
    }
    val selectedRects = remember(ocrSpan, ocrBoxes) {
        ocrSpan?.let { OcrSelection.rects(ocrBoxes, it) } ?: emptyList()
    }
    val ocrHandles = remember(ocrSpan, ocrBoxes) {
        ocrSpan?.let { OcrSelection.handlePositions(ocrBoxes, it) }
    }
    val clipboard = LocalClipboardManager.current
    val selectedText = remember(ocrSpan, ocrBoxes) {
        ocrSpan?.let { OcrSelection.text(ocrBoxes, it) } ?: ""
    }
    // Manual re-OCR is always available for photos; choosing an engine
    // replaces any existing OCR text for the current photo.
    val canRecognize = shown != null && !shown.isVideo && !ocrRunning

    LaunchedEffect(regionSelecting, shown?.id) {
        if (regionSelecting && shown != null) {
            selectedRegion = null
            regionDisplayedSize = RegionDisplay.displayedSize(context, shown)
        }
    }

    val copyText: (String) -> Unit = { text ->
        if (text.isNotEmpty()) {
            clipboard.setText(AnnotatedString(text))
            Toast.makeText(
                context,
                context.resources.getString(R.string.ocr_copied),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    Box(Modifier.fillMaxSize().background(ViewerBackdrop)) {
        // Blurred photo backdrop (API 31+); neutral dark fallback otherwise.
        if (shown != null && !shown.isVideo && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val backdropModel = remember(shown.id, shown.sizeBytes) {
                ImageRequest.Builder(context)
                    .data(photoUri(shown))
                    .size(96)
                    .setParameter("v", shown.sizeBytes.toString())
                    .build()
            }
            AsyncImage(
                model = backdropModel,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(32.dp, BlurredEdgeTreatment.Unbounded)
                    .graphicsLayer { alpha = 0.70f },
            )
        }
        Box(Modifier.fillMaxSize().background(ViewerScrim))

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                ViewerTopBar(
                    photosCount = viewIds.size,
                    pageIndex = pageIndex,
                    neighborsMode = neighborsMode,
                    menuOpen = menuOpen,
                    canRecognize = canRecognize,
                    ocrRunning = ocrRunning,
                    onMenuOpen = { menuOpen = true },
                    onMenuDismiss = { menuOpen = false },
                    onBack = leaveViewer,
                    canExitAll = canExitAll,
                    exitLabel = exitLabel,
                    onExitAll = exitToGallery,
                    onCompareOcr = {
                        menuOpen = false
                        shown?.let(vm.compareOcr::open)
                    },
                    onRecognize = {
                        menuOpen = false
                        ocrChooser = true
                    },
                )
            },
            bottomBar = {
                if (!regionSelecting && shown != null) {
                    when {
                        ocrSpan != null && !shown.isVideo -> OcrSelectionBar(
                            selectedCount = selectedText.length,
                            hasSelection = selectedText.isNotEmpty(),
                            onCopySelected = {
                                copyText(selectedText)
                                clearOcrSelection()
                            },
                            onCopyAll = {
                                copyText(
                                    if (ocrBoxes.isNotEmpty()) {
                                        OcrSelection.allText(ocrBoxes)
                                    } else {
                                        OcrClipboard.allLines(lines.map { it.text })
                                    },
                                )
                                clearOcrSelection()
                            },
                        )
                        detailsOpen -> InfoPanel(
                            photo = shown,
                            canSwipe = viewIds.size > 1,
                            lines = lines,
                            onClose = { detailsOpen = false },
                        )
                        else -> {
                            val linkAction = ViewerControls.linkAction(neighborsMode)
                            ViewerActionBar(
                            shown = shown,
                            similarMode = similarMode,
                            compressing = compressing,
                            compareAvailable = ViewerControls.showCompareAction(
                                similarMode = similarMode,
                                similarGrid = similarGrid,
                                hasSource = originalSource != null,
                            ),
                            compareActive = compareActive,
                            onCompareToggle = {
                                detailsOpen = false
                                clearOcrSelection()
                                compareActive = !compareActive
                            },
                            useLinkAction = ViewerControls.useLinkSecondaryAction(
                                fromSearch = fromSearch,
                                similarMode = similarMode,
                                neighborsMode = neighborsMode,
                            ),
                            linkAction = linkAction,
                            linkEnabled = ViewerControls.linkEnabled(compareActive),
                            onLink = {
                                detailsOpen = false
                                clearOcrSelection()
                                when (linkAction) {
                                    LinkAction.ENTER_NEIGHBORS -> vm.enterNeighbors()
                                    LinkAction.EXIT_NEIGHBORS -> if (!vm.exitNeighbors()) onBack()
                                }
                            },
                            onFindSimilar = { vm.findSimilar() },
                            showAreaSearch = ViewerControls.showAreaSearchAction(
                                similarMode = similarMode,
                                isVideo = shown.isVideo,
                                regionSelecting = regionSelecting,
                            ),
                            onAreaSearch = {
                                detailsOpen = false
                                clearOcrSelection()
                                compareActive = false
                                vm.enterRegionSelect()
                            },
                            onInfo = {
                                clearOcrSelection()
                                detailsOpen = true
                            },
                            onCompress = vm::compressCurrent,
                            onRestore = { backupId, targetId ->
                                restoreTarget = backupId to targetId
                            },
                            )
                        }
                    }
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                if (viewIds.isEmpty()) {
                    Column(
                        Modifier.fillMaxSize().padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        if (state.loading) {
                            CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp)
                            Spacer(Modifier.height(12.dp))
                            Text(
                                stringResource(R.string.viewer_loading),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.85f),
                            )
                        } else {
                            Text(
                                stringResource(R.string.detail_load_failed),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.85f),
                            )
                        }
                    }
                } else if (regionSelecting && shown != null) {
                    RegionSelectContent(
                        photo = shown,
                        displayedWidth = regionDisplayedSize?.first ?: shown.width,
                        displayedHeight = regionDisplayedSize?.second ?: shown.height,
                        region = selectedRegion,
                        busy = regionBusy,
                        onRegionChange = { selectedRegion = it },
                        onClear = { selectedRegion = null },
                        onSearch = { selectedRegion?.let(vm::searchRegion) },
                        onCancel = vm::cancelRegionSelect,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else if (compareOriginalPhoto != null) {
                    SimilarCompareContent(
                        original = compareOriginalPhoto,
                        pagerState = pagerState,
                        photoIds = viewIds,
                        photosById = photosById,
                        onEnsurePage = vm::ensurePage,
                        scores = similarScores,
                        sourceRegion = similarRegion,
                        sourceDisplayedSize = similarSourceSize,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 2.dp, vertical = 6.dp),
                        key = { viewIds.getOrNull(it) ?: it.toLong() },
                    ) { pageIdx ->
                        val photoId = viewIds.getOrNull(pageIdx) ?: return@HorizontalPager
                        LaunchedEffect(photoId, pageIdx) { vm.ensurePage(pageIdx) }
                        val photo = photosById[photoId] ?: return@HorizontalPager
                        val isCurrent = pageIdx == pagerState.currentPage
                        val showSearchHits = highlightQuery != null && matchedLines.isNotEmpty()
                        ViewerPage(
                            photo = photo,
                            boxes = if (isCurrent) ocrBoxes else emptyList(),
                            selectedRects = if (isCurrent) selectedRects else emptyList(),
                            displayedWidth = if (isCurrent) displayed.first else 0,
                            displayedHeight = if (isCurrent) displayed.second else 0,
                            onTap = {
                                if (ocrWord != null) {
                                    clearOcrSelection()
                                } else if (detailsOpen) {
                                    detailsOpen = false
                                }
                            },
                            onPullBack = leaveViewer,
                            onOcrSelectStart = { pos ->
                                val word = OcrSelection.wordAt(ocrBoxes, pos)
                                if (word != null) {
                                    ocrHandleSpan = null
                                    ocrHandle = null
                                    ocrWord = word
                                    ocrFocus = null
                                    detailsOpen = false
                                }
                            },
                            onOcrSelectExtend = { pos ->
                                if (ocrHandleSpan == null) ocrFocus = pos
                            },
                            onOcrClear = { clearOcrSelection() },
                            handles = if (isCurrent) ocrHandles else null,
                            onHandleStart = { handle ->
                                ocrSpan?.let {
                                    ocrHandleSpan = it
                                    ocrHandle = handle
                                    ocrWord = null
                                    ocrFocus = null
                                }
                            },
                            onHandleDrag = { handle, pos ->
                                ocrHandleSpan?.let { current ->
                                    ocrHandleSpan = when (handle) {
                                        OcrSelectionHandle.START ->
                                            OcrSelection.withStart(ocrBoxes, current, pos)
                                        OcrSelectionHandle.END ->
                                            OcrSelection.withEnd(ocrBoxes, current, pos)
                                    }
                                }
                            },
                            onHandleEnd = { ocrHandle = null },
                            showSearchHits = isCurrent && ocrWord == null && showSearchHits,
                            overlayLines = lines,
                            overlayMatches = matchedLines,
                        )
                    }
                }
                // Individual search result: optional filename badge above the
                // photo (Advanced setting, off by default; same size/color).
                if (!regionSelecting && ViewerControls.showFileNameBadge(
                        enabled = searchFileNameDisplay.enabled,
                        hasPhoto = shown != null,
                        compareActive = compareOriginalPhoto != null,
                        fromSearch = fromSearch,
                        similarMode = similarMode,
                        neighborsMode = neighborsMode,
                    )
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color.Black.copy(alpha = 0.55f),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 6.dp, start = 16.dp, end = 16.dp),
                    ) {
                        Text(
                            text = shown?.displayName.orEmpty(),
                            color = Color(searchFileNameDisplay.colorArgb),
                            fontSize = searchFileNameDisplay.sizeSp.sp,
                            lineHeight = (searchFileNameDisplay.sizeSp + 2).sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }

        // One-time first-run tips (pull-to-close, OCR selection, zoom).
        if (state.guideVisible) {
            ViewerGuide(onDismiss = vm::dismissViewerGuide)
        }
    }

    restoreTarget?.let { (backupId, targetId) ->
        AppAlertDialog(
            onDismissRequest = { restoreTarget = null },
            title = { Text(stringResource(R.string.detail_restore_original)) },
            text = { Text(stringResource(R.string.detail_restore_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    restoreTarget = null
                    vm.restoreOriginal(backupId, targetId)
                }) {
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

    if (ocrChooser) {
        OcrEngineChooserDialog(
            title = stringResource(R.string.detail_recognize_text),
            hint = stringResource(R.string.ocr_engine_chooser_detail_hint),
            selected = defaultOcrEngine,
            onSelect = { engine ->
                ocrChooser = false
                vm.ocrCurrent(engine)
            },
            onDismiss = { ocrChooser = false },
        )
    }

    val comparePhoto = compareUi.photoId?.let { id -> photosById[id] }
    if (compareUi.open && comparePhoto != null) {
        OcrCompareSheet(
            photo = comparePhoto,
            savedLines = if (comparePhoto.id == shown?.id) lines else emptyList(),
            controller = vm.compareOcr,
            onClose = { vm.compareOcr.close() },
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    else -> (this as? ContextWrapper)?.baseContext?.findActivity()
}

@Composable
private fun ViewerTopBar(
    photosCount: Int,
    pageIndex: Int,
    neighborsMode: Boolean,
    menuOpen: Boolean,
    canRecognize: Boolean,
    ocrRunning: Boolean,
    canExitAll: Boolean,
    exitLabel: String,
    onExitAll: () -> Unit,
    onMenuOpen: () -> Unit,
    onMenuDismiss: () -> Unit,
    onBack: () -> Unit,
    onRecognize: () -> Unit,
    onCompareOcr: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(Color.Black.copy(alpha = 0.58f), Color.Transparent),
                ),
            ),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(54.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ViewerOrb(onClick = onBack) {
                Icon(
                    Icons.Default.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                    tint = Color.White,
                    modifier = Modifier.size(21.dp),
                )
            }
            if (canExitAll) {
                Spacer(Modifier.width(6.dp))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = ViewerAccent.copy(alpha = 0.22f),
                    modifier = Modifier.clickable(onClick = onExitAll),
                ) {
                    Row(
                        Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = null,
                            tint = ViewerAccent,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            exitLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = ViewerAccent,
                            maxLines = 1,
                        )
                    }
                }
            }
            if (photosCount > 0) {
                Text(
                    stringResource(R.string.viewer_of, pageIndex + 1, photosCount),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                    color = Color.White,
                    maxLines = 1,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            if (neighborsMode) {
                Spacer(Modifier.width(6.dp))
                ViewerChip(stringResource(R.string.viewer_neighbors_chip))
            }
            Spacer(Modifier.weight(1f))
            Box {
                ViewerOrb(onClick = onMenuOpen) {
                    Icon(
                        Icons.Default.MoreVert,
                        contentDescription = stringResource(R.string.action_more),
                        tint = Color.White,
                        modifier = Modifier.size(21.dp),
                    )
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = onMenuDismiss) {
                    if (canRecognize) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.detail_recognize_text)) },
                            leadingIcon = { Icon(Icons.Default.TextSnippet, null) },
                            onClick = onRecognize,
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.ocr_compare_menu)) },
                            leadingIcon = { Icon(Icons.Default.CompareArrows, null) },
                            onClick = onCompareOcr,
                        )
                    } else if (ocrRunning) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.viewer_text_recognizing)) },
                            leadingIcon = { Icon(Icons.Default.TextSnippet, null) },
                            onClick = {},
                            enabled = false,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewerChip(text: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(50),
        color = ViewerAccent.copy(alpha = 0.22f),
        modifier = modifier,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = ViewerAccent,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            maxLines = 1,
        )
    }
}

@Composable
internal fun ViewerOrb(onClick: () -> Unit, content: @Composable () -> Unit) {
    Surface(
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.30f),
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}

/**
 * Bottom actions: Compare (similar detail) or Find similar, then Link in
 * search/similar result flows or Compress/Restore in plain gallery viewing,
 * then Photo info.
 */
@Composable
private fun ViewerActionBar(
    shown: PhotoEntity,
    similarMode: Boolean,
    compressing: Boolean,
    onFindSimilar: () -> Unit,
    showAreaSearch: Boolean = false,
    onAreaSearch: () -> Unit = {},
    onInfo: () -> Unit,
    onCompress: () -> Unit,
    onRestore: (backupId: Long, targetId: Long) -> Unit,
    compareAvailable: Boolean = false,
    compareActive: Boolean = false,
    onCompareToggle: () -> Unit = {},
    useLinkAction: Boolean = false,
    linkAction: LinkAction = LinkAction.ENTER_NEIGHBORS,
    linkEnabled: Boolean = true,
    onLink: () -> Unit = {},
) {
    val backupId = shown.backupOfPhotoId ?: shown.originalBackupId
    val targetId = shown.backupOfPhotoId ?: shown.id
    Surface(color = ViewerChrome) {
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (compareAvailable) {
                ViewerActionButton(
                    icon = Icons.Default.CompareArrows,
                    label = stringResource(R.string.viewer_compare_label),
                    active = compareActive,
                    onClick = onCompareToggle,
                    modifier = Modifier.weight(1f),
                )
            } else {
                ViewerActionButton(
                    icon = Icons.Default.ImageSearch,
                    label = stringResource(R.string.detail_find_similar),
                    active = similarMode,
                    onClick = onFindSimilar,
                    modifier = Modifier.weight(1f),
                )
            }
            if (showAreaSearch) {
                ViewerActionButton(
                    icon = Icons.Default.CropSquare,
                    label = stringResource(R.string.detail_area_similar),
                    onClick = onAreaSearch,
                    modifier = Modifier.weight(1f),
                )
            }
            if (useLinkAction) {
                ViewerActionButton(
                    icon = Icons.Default.Link,
                    label = stringResource(R.string.viewer_link_label),
                    iconDescription = stringResource(
                        when (linkAction) {
                            LinkAction.ENTER_NEIGHBORS -> R.string.action_view_adjacent
                            LinkAction.EXIT_NEIGHBORS -> R.string.action_back_to_result
                        },
                    ),
                    active = linkAction == LinkAction.EXIT_NEIGHBORS,
                    enabled = linkEnabled,
                    onClick = onLink,
                    modifier = Modifier.weight(1f),
                )
            } else if (!shown.isVideo) {
                if (compressing) {
                    Column(
                        Modifier
                            .weight(1f)
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.dp,
                            color = Color.White,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.action_compress),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            maxLines = 1,
                        )
                    }
                } else if (backupId != null) {
                    ViewerActionButton(
                        icon = Icons.Default.Restore,
                        label = stringResource(R.string.detail_restore_original),
                        onClick = { onRestore(backupId, targetId) },
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    val alreadyCompressed = shown.compressedAtMs != null
                    ViewerActionButton(
                        icon = Icons.Default.Compress,
                        label = stringResource(
                            if (alreadyCompressed) R.string.detail_compression_on
                            else R.string.action_compress,
                        ),
                        enabled = !alreadyCompressed,
                        onClick = onCompress,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            ViewerActionButton(
                icon = Icons.Default.Info,
                label = stringResource(R.string.detail_info),
                onClick = onInfo,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ViewerActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    enabled: Boolean = true,
    iconDescription: String = label,
) {
    val tint = when {
        !enabled -> Color.White.copy(alpha = 0.4f)
        active -> ViewerAccent
        else -> Color.White
    }
    Column(
        modifier
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = iconDescription, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Bar shown while characters are selected: copy selection or smart whole text. */
@Composable
private fun OcrSelectionBar(
    selectedCount: Int,
    hasSelection: Boolean,
    onCopySelected: () -> Unit,
    onCopyAll: () -> Unit,
) {
    Surface(color = ViewerChrome) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Text(
                text = if (hasSelection) {
                    stringResource(R.string.viewer_ocr_selecting, Format.count(selectedCount))
                } else {
                    stringResource(R.string.viewer_text_guide)
                },
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.82f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
            )
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ViewerActionButton(
                    icon = Icons.Default.ContentCopy,
                    label = stringResource(R.string.viewer_copy_selected, selectedCount),
                    enabled = hasSelection,
                    onClick = onCopySelected,
                    modifier = Modifier.weight(1f),
                )
                ViewerActionButton(
                    icon = Icons.Default.SelectAll,
                    label = stringResource(R.string.ocr_copy_all),
                    onClick = onCopyAll,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/**
 * Persistent photo info panel in the bottom bar slot. The pager lives above
 * it, so the user can swipe to the next photo while the panel stays open and
 * its content follows the current photo.
 */
@Composable
private fun InfoPanel(
    photo: PhotoEntity,
    canSwipe: Boolean,
    lines: List<OcrLineEntity>,
    onClose: () -> Unit,
) {
    val screenH = LocalConfiguration.current.screenHeightDp
    val contentMax = (screenH * 0.34f).dp
    Surface(
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 6.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 6.dp),
        ) {
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 8.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .background(
                        MaterialTheme.colorScheme.outlineVariant,
                        RoundedCornerShape(2.dp),
                    ),
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 4.dp, top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.detail_info),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onClose) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = stringResource(R.string.action_close),
                    )
                }
            }
            key(photo.id) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = contentMax)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    InfoSheetContent(photo, lines)
                }
            }
            if (canSwipe) {
                Text(
                    stringResource(R.string.viewer_info_swipe_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun ViewerGuide(onDismiss: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.62f))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            shadowElevation = 12.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp)
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            Column(Modifier.padding(22.dp)) {
                Text(
                    stringResource(R.string.viewer_guide_title),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                )
                Spacer(Modifier.height(14.dp))
                GuideTip(
                    icon = Icons.Default.KeyboardArrowDown,
                    title = stringResource(R.string.viewer_guide_pull_title),
                    body = stringResource(R.string.viewer_guide_pull_body),
                )
                GuideTip(
                    icon = Icons.Default.TextSnippet,
                    title = stringResource(R.string.viewer_guide_ocr_title),
                    body = stringResource(R.string.viewer_guide_ocr_body),
                )
                GuideTip(
                    icon = Icons.Default.ZoomIn,
                    title = stringResource(R.string.viewer_guide_zoom_title),
                    body = stringResource(R.string.viewer_guide_zoom_body),
                )
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                ) {
                    Text(stringResource(R.string.viewer_guide_action))
                }
            }
        }
    }
}

@Composable
private fun GuideTip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    body: String,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            Modifier
                .size(34.dp)
                .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(11.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(19.dp),
            )
        }
        Column(Modifier.padding(start = 12.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            )
            Text(
                body,
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun ViewerPage(
    photo: PhotoEntity,
    /** Non-empty only while a selection is being made / shown on this page. */
    boxes: List<OcrLineBox>,
    selectedRects: List<OcrRect>,
    displayedWidth: Int,
    displayedHeight: Int,
    onTap: () -> Unit,
    onPullBack: () -> Unit,
    onOcrSelectStart: (OcrPos) -> Unit,
    onOcrSelectExtend: (OcrPos) -> Unit,
    onOcrClear: () -> Unit,
    handles: OcrHandlePositions? = null,
    onHandleStart: (OcrSelectionHandle) -> Unit = {},
    onHandleDrag: (OcrSelectionHandle, OcrPos) -> Unit = { _, _ -> },
    onHandleEnd: () -> Unit = {},
    showSearchHits: Boolean = false,
    overlayLines: List<OcrLineEntity> = emptyList(),
    overlayMatches: Set<Int> = emptySet(),
) {
    var scale by remember(photo.id) { mutableFloatStateOf(ViewerZoom.MIN) }
    var offset by remember(photo.id) { mutableStateOf(Offset.Zero) }
    var pull by remember(photo.id) { mutableFloatStateOf(0f) }
    val thresholdPx = with(LocalDensity.current) { ViewerDismiss.THRESHOLD_DP.dp.toPx() }
    val haptics = LocalHapticFeedback.current

    val context = LocalContext.current
    val model = remember(photo.id, photo.sizeBytes, photo.isVideo) {
        val builder = ImageRequest.Builder(context)
            .data(photoUri(photo))
            .setParameter("v", photo.sizeBytes.toString())
            .crossfade(true)
        if (photo.isVideo) builder.decoderFactory(VideoFrameDecoder.Factory())
        builder.build()
    }

    // Direct long-press text selection: inner-most pointer handler so it sees
    // events before pull/pager; consumes only while a selection drag is active,
    // so ordinary swipes, pull-to-close and zoom keep working.
    val selectionModifier = if (boxes.isNotEmpty() && !photo.isVideo &&
        displayedWidth > 0 && displayedHeight > 0
    ) {
        Modifier.pointerInput(photo.id, boxes, displayedWidth, displayedHeight) {
            fun hitAt(position: Offset): OcrPos? {
                val fit = OcrSelection.fit(
                    size.width.toFloat(),
                    size.height.toFloat(),
                    displayedWidth,
                    displayedHeight,
                ) ?: return null
                if (position.x < fit.left || position.x > fit.left + fit.width ||
                    position.y < fit.top || position.y > fit.top + fit.height
                ) return null
                return OcrSelection.locate(
                    boxes,
                    (position.x - fit.left) / fit.width,
                    (position.y - fit.top) / fit.height,
                )
            }
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                // A positioner handle consumes the down; never treat it as a
                // fresh long-press word selection.
                if (down.isConsumed || scale > ViewerZoom.MIN) return@awaitEachGesture
                var selecting = false
                var deadline = SystemClock.uptimeMillis() + viewConfiguration.longPressTimeoutMillis
                while (true) {
                    val remaining = deadline - SystemClock.uptimeMillis()
                    val event = if (!selecting && remaining > 0) {
                        withTimeoutOrNull(remaining) { awaitPointerEvent() }
                    } else {
                        awaitPointerEvent()
                    }
                    if (event == null) {
                        // Long press: pick the word under the original down point.
                        val pos = hitAt(down.position)
                        if (pos == null) {
                            onOcrClear()
                            return@awaitEachGesture
                        }
                        selecting = true
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onOcrSelectStart(pos)
                        continue
                    }
                    val change = event.changes.firstOrNull { it.id == down.id } ?: continue
                    if (!change.pressed) break
                    if (selecting) {
                        change.consume()
                        hitAt(change.position)?.let { onOcrSelectExtend(it) }
                    } else {
                        val dx = change.position.x - down.position.x
                        val dy = change.position.y - down.position.y
                        if (change.isConsumed ||
                            dx * dx + dy * dy >
                            viewConfiguration.touchSlop * viewConfiguration.touchSlop
                        ) {
                            // A real drag: let pager/pull/zoom own it.
                            return@awaitEachGesture
                        }
                    }
                }
            }
        }
    } else {
        Modifier
    }

    val gestureModifier = Modifier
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
        .pointerInput(photo.id, scale > ViewerZoom.MIN) {
            if (scale > ViewerZoom.MIN) {
                detectDragGestures { change, drag ->
                    offset += drag
                    change.consume()
                }
            }
        }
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
                // The selection pointerInput above owns long-press OCR
                // selection. Giving detectTapGestures a no-op long-press
                // handler consumes the release instead of reporting it as a
                // tap, so selecting a word without dragging no longer clears
                // the brand-new selection.
                onLongPress = {},
                onDoubleTap = {
                    scale = ViewerZoom.nextDoubleTap(scale)
                    if (scale <= ViewerZoom.MIN) offset = Offset.Zero
                },
            )
        }
        .then(selectionModifier)

    Box(Modifier.fillMaxSize().then(gestureModifier)) {
        val viewerTransform: androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit = {
            scaleX = scale
            scaleY = scale
            translationX = offset.x
            translationY = offset.y + pull * ViewerDismiss.OFFSET_FACTOR
            alpha = 1f - ViewerDismiss.progress(pull, thresholdPx) * 0.35f
        }
        AsyncImage(
            model = model,
            contentDescription = photo.displayName,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(viewerTransform),
        )
        if (selectedRects.isNotEmpty() || boxes.isNotEmpty()) {
            OcrTextLayer(
                boxes = boxes,
                selectedRects = selectedRects,
                displayedWidth = displayedWidth,
                displayedHeight = displayedHeight,
                handles = handles,
                onHandleStart = onHandleStart,
                onHandleDrag = onHandleDrag,
                onHandleEnd = onHandleEnd,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (showSearchHits && selectedRects.isEmpty()) {
            LineOverlay(
                photo = photo,
                lines = overlayLines,
                matches = overlayMatches,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(viewerTransform),
            )
        }
    }
}

/**
 * Draws OCR hints, selected character rectangles and the two draggable
 * positioners at the start/end of the selection, using the same ContentScale.Fit
 * placement as the photo.
 */
@Composable
private fun OcrTextLayer(
    boxes: List<OcrLineBox>,
    selectedRects: List<OcrRect>,
    displayedWidth: Int,
    displayedHeight: Int,
    handles: OcrHandlePositions? = null,
    onHandleStart: (OcrSelectionHandle) -> Unit = {},
    onHandleDrag: (OcrSelectionHandle, OcrPos) -> Unit = { _, _ -> },
    onHandleEnd: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    BoxWithConstraints(modifier) {
        val fit = OcrSelection.fit(
            with(density) { maxWidth.toPx() },
            with(density) { maxHeight.toPx() },
            displayedWidth,
            displayedHeight,
        )
        Canvas(Modifier.fillMaxSize()) {
            if (boxes.isEmpty() && selectedRects.isEmpty()) return@Canvas
            val layout = fit ?: return@Canvas
            if (selectedRects.isNotEmpty()) {
                // Faint outlines on every recognized line show what else is selectable.
                for (box in boxes) {
                    val left = layout.left + box.left * layout.width
                    val top = layout.top + box.top * layout.height
                    val w = (box.right - box.left) * layout.width
                    val h = (box.bottom - box.top) * layout.height
                    if (w <= 0f || h <= 0f) continue
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.30f),
                        topLeft = Offset(left, top),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(5f, 5f),
                        style = Stroke(width = 1.5f),
                    )
                }
                for (rect in selectedRects) {
                    val left = layout.left + rect.left * layout.width
                    val top = layout.top + rect.top * layout.height
                    val w = (rect.right - rect.left) * layout.width
                    val h = (rect.bottom - rect.top) * layout.height
                    if (w <= 0f || h <= 0f) continue
                    drawRoundRect(
                        color = ViewerAccent.copy(alpha = 0.28f),
                        topLeft = Offset(left, top),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(5f, 5f),
                    )
                    drawRoundRect(
                        color = ViewerAccent,
                        topLeft = Offset(left, top),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(5f, 5f),
                        style = Stroke(width = 2f),
                    )
                }
            }
        }
        if (fit != null && handles != null) {
            fun anchorFor(layerPos: Offset): OcrPos? {
                val x = ((layerPos.x - fit.left) / fit.width).coerceIn(0f, 1f)
                val y = ((layerPos.y - fit.top) / fit.height).coerceIn(0f, 1f)
                return OcrSelection.boundaryAt(boxes, x, y)
            }
            OcrSelectionHandle.entries.forEach { handle ->
                val x = fit.left + (if (handle == OcrSelectionHandle.START) {
                    handles.startX
                } else {
                    handles.endX
                }) * fit.width
                val y = fit.top + (if (handle == OcrSelectionHandle.START) {
                    handles.startY
                } else {
                    handles.endY
                }) * fit.height
                OcrPositioner(
                    x = x,
                    y = y,
                    contentDescription = stringResource(
                        if (handle == OcrSelectionHandle.START) {
                            R.string.ocr_positioner_start
                        } else {
                            R.string.ocr_positioner_end
                        },
                    ),
                    onStart = { onHandleStart(handle) },
                    onMove = { layerPos ->
                        anchorFor(layerPos)?.let { onHandleDrag(handle, it) }
                    },
                    onEnd = onHandleEnd,
                )
            }
        }
    }
}

/** Draggable vertical bar + round knob at either end of an OCR text selection. */
@Composable
private fun OcrPositioner(
    x: Float,
    y: Float,
    contentDescription: String,
    onStart: () -> Unit,
    onMove: (Offset) -> Unit,
    onEnd: () -> Unit,
) {
    val density = LocalDensity.current
    val left = x - with(density) { 12.dp.toPx() }
    val top = y - with(density) { 2.dp.toPx() }
    val leftState = androidx.compose.runtime.rememberUpdatedState(left)
    val topState = androidx.compose.runtime.rememberUpdatedState(top)
    val moveState = androidx.compose.runtime.rememberUpdatedState(onMove)
    Box(
        Modifier
            .offset { IntOffset(left.roundToInt(), top.roundToInt()) }
            .size(24.dp, 38.dp)
            .semantics { this.contentDescription = contentDescription }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    down.consume()
                    onStart()
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: continue
                        change.consume()
                        if (!change.pressed) break
                        moveState.value(
                            Offset(
                                leftState.value + change.position.x,
                                topState.value + change.position.y,
                            ),
                        )
                    }
                    onEnd()
                }
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            Modifier
                .size(3.dp, 24.dp)
                .background(ViewerAccent, RoundedCornerShape(2.dp)),
        )
        Box(
            Modifier
                .offset(y = 20.dp)
                .size(14.dp)
                .background(ViewerAccent, CircleShape),
        )
    }
}

@Composable
private fun InfoSheetContent(photo: PhotoEntity, ocrLines: List<OcrLineEntity>) {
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
        InfoLine(stringResource(R.string.detail_original_size), Format.bytes(original))
        InfoLine(
            stringResource(R.string.detail_saved),
            "${Format.bytes(saved)} (${String.format("%.0f", pct)}%)",
        )
        photo.compressedAtMs?.let { at ->
            InfoLine(
                stringResource(R.string.detail_compressed_at),
                DateFormat.getDateTimeInstance().format(Date(at)),
            )
        }
    }
    InfoLine(stringResource(R.string.detail_size), Format.bytes(photo.sizeBytes))
    InfoLine(stringResource(R.string.detail_dimensions), "${photo.width}×${photo.height}")
    InfoLine(stringResource(R.string.detail_bucket), photo.bucketName)
    InfoLine(stringResource(R.string.detail_path), photo.relativePath + photo.displayName)
    if (!photo.isVideo) {
        OcrInfoEngineRow(ocrLines)
    }
    if (photo.isVideo) {
        Text(
            stringResource(R.string.detail_readonly_video),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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

/**
 * Draws every kept line's box on top of the image (ContentScale.Fit math);
 * search matches get the amber highlight. Boxes share the image's zoom/pan
 * transform.
 */
@Composable
private fun LineOverlay(
    photo: PhotoEntity,
    lines: List<OcrLineEntity>,
    matches: Set<Int> = emptySet(),
    modifier: Modifier = Modifier,
) {
    if (lines.isEmpty() || photo.width <= 0 || photo.height <= 0) return
    val (displayedWidth, displayedHeight) = BoxNormalizer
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
            for (line in lines) {
                val disp = BoxNormalizer.toDisplayedSpace(
                    BoxNormalizer.NormalizedBox(
                        line.boxLeft, line.boxTop, line.boxRight, line.boxBottom,
                    ),
                    line.displayRotation,
                )
                val left = offsetX + disp.left / 10000f * imgW
                val top = offsetY + disp.top / 10000f * imgH
                val w = (disp.right - disp.left) / 10000f * imgW
                val h = (disp.bottom - disp.top) / 10000f * imgH
                if (w <= 0f || h <= 0f) continue
                val isMatch = line.lineIndex in matches
                if (!isMatch) continue
                drawRoundRect(
                    color = Color(0xFFFFB300).copy(alpha = 0.9f),
                    topLeft = Offset(left, top),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(8f, 8f),
                    style = Stroke(width = 6f),
                )
            }
        }
    }
}
