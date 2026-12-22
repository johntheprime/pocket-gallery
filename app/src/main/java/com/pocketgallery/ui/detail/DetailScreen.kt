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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import com.pocketgallery.data.model.OcrStatus
import com.pocketgallery.data.ocr.BoxNormalizer
import com.pocketgallery.ui.common.Format
import com.pocketgallery.ui.common.AppAlertDialog
import com.pocketgallery.ui.common.VMFactory
import com.pocketgallery.ui.gallery.photoUri
import kotlinx.coroutines.withTimeoutOrNull
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

private val ViewerBackdrop = Color(0xFF141A17)
private val ViewerChrome = Color(0xFF161E1B).copy(alpha = 0.90f)
private val ViewerScrim = Color(0xFF0D1210).copy(alpha = 0.50f)
private val ViewerAccent = Color(0xFF9BE3C6)

/**
 * Full-screen viewer: blurred photo backdrop, photo fitted between the top and
 * bottom chrome (never under the controls), pull-down to close, and direct
 * OCR text selection by long-press + drag on the photo when Text mode is on.
 * First opening shows a one-time tips overlay.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DetailScreen(
    app: Application,
    photoIds: List<Long>,
    startIndex: Int,
    initialPhotos: List<PhotoEntity> = emptyList(),
    highlightQuery: String? = null,
    onBack: () -> Unit,
    vm: DetailViewModel = viewModel(
        key = "detail-${photoIds.hashCode()}-$startIndex-${initialPhotos.size}",
        factory = VMFactory.of {
            DetailViewModel(app, photoIds, startIndex, highlightQuery, initialPhotos)
        },
    ),
) {
    val state by vm.state.collectAsState()
    val lines by vm.lines.collectAsState()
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
    val ocrRunning by vm.ocrRunning.collectAsState()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var detailsOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var restoreTarget by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var textMode by remember { mutableStateOf(false) }
    var ocrSelection by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var ocrAnchorId by remember { mutableStateOf<Long?>(null) }

    val photos = state.photos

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
        snapshotFlow { pagerState.currentPage }.collect {
            vm.setIndex(it)
            detailsOpen = false
            textMode = false
            ocrSelection = emptySet()
            ocrAnchorId = null
        }
    }

    val leaveViewer: () -> Unit = {
        when {
            similarMode && !similarGrid -> vm.showSimilarGrid()
            similarMode || neighborsMode -> vm.exitNeighbors()
            else -> onBack()
        }
    }
    BackHandler {
        when {
            state.guideVisible -> vm.dismissViewerGuide()
            textMode -> {
                textMode = false
                ocrSelection = emptySet()
                ocrAnchorId = null
            }
            ocrSelection.isNotEmpty() -> {
                ocrSelection = emptySet()
                ocrAnchorId = null
            }
            detailsOpen -> detailsOpen = false
            else -> leaveViewer()
        }
    }

    if (similarMode && similarGrid) {
        SimilarResultsScreen(
            rows = similarResults,
            thresholdPercent = (similarThreshold * 100).roundToInt(),
            columns = gridColumns,
            onOpen = vm::openSimilarResult,
            onBack = { vm.exitNeighbors() },
            onThresholdChange = { percent -> vm.updateSimilarThreshold(percent / 100f) },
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
    val shown = photos.getOrNull(pageIndex)
    val ocrBoxes = remember(lines, shown?.width, shown?.height) {
        OcrSelection.boxes(lines, shown?.width ?: 0, shown?.height ?: 0)
    }
    val clipboard = LocalClipboardManager.current
    val selectedText = remember(ocrSelection, ocrBoxes) {
        OcrSelection.text(ocrBoxes, ocrSelection)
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
                    photosCount = photos.size,
                    pageIndex = pageIndex,
                    similarMode = similarMode,
                    score = shown?.let { similarScores[it.id] },
                    hasSearchQuery = highlightQuery != null,
                    neighborsMode = neighborsMode,
                    menuOpen = menuOpen,
                    onMenuOpen = { menuOpen = true },
                    onMenuDismiss = { menuOpen = false },
                    onBack = leaveViewer,
                    onDetails = {
                        menuOpen = false
                        detailsOpen = true
                    },
                    onAdjacent = {
                        menuOpen = false
                        if (neighborsMode) vm.exitNeighbors() else vm.enterNeighbors()
                    },
                )
            },
            bottomBar = {
                if (shown != null && !detailsOpen) {
                    if (textMode && !shown.isVideo) {
                        OcrTextBar(
                            lines = lines,
                            selectedCount = ocrBoxes.count { it.id in ocrSelection },
                            ocrRunning = ocrRunning,
                            onCopySelected = {
                                if (selectedText.isNotEmpty()) {
                                    clipboard.setText(AnnotatedString(selectedText))
                                    Toast.makeText(
                                        context,
                                        context.resources.getString(R.string.ocr_copied),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            onCopyAll = {
                                val text = OcrClipboard.allLines(lines.map { it.text })
                                if (text.isNotEmpty()) {
                                    clipboard.setText(AnnotatedString(text))
                                    Toast.makeText(
                                        context,
                                        context.resources.getString(R.string.ocr_copied),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            onRecognize = vm::ocrCurrent,
                            onDone = {
                                textMode = false
                                ocrSelection = emptySet()
                                ocrAnchorId = null
                            },
                        )
                    } else {
                        ViewerActionBar(
                            shown = shown,
                            similarMode = similarMode,
                            textMode = textMode,
                            compressing = compressing,
                            onFindSimilar = {
                                if (similarMode) vm.showSimilarGrid() else vm.findSimilar()
                            },
                            onDetails = { detailsOpen = true },
                            onText = {
                                if (textMode) {
                                    textMode = false
                                    ocrSelection = emptySet()
                                    ocrAnchorId = null
                                } else {
                                    detailsOpen = false
                                    textMode = true
                                    ocrSelection = emptySet()
                                    ocrAnchorId = null
                                    val status = OcrStatus.from(shown.ocrStatus)
                                    if (lines.isEmpty() && !ocrRunning && !shown.isVideo &&
                                        status != OcrStatus.DONE && status != OcrStatus.WATERMARK_ONLY &&
                                        status != OcrStatus.RUNNING
                                    ) {
                                        vm.ocrCurrent()
                                    }
                                }
                            },
                            onCompress = vm::compressCurrent,
                            onRestore = { backupId, targetId -> restoreTarget = backupId to targetId },
                        )
                    }
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                if (photos.isEmpty()) {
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
                } else {
                    HorizontalPager(
                        state = pagerState,
                        userScrollEnabled = !textMode,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 2.dp, vertical = 6.dp),
                        key = { photos.getOrNull(it)?.id ?: it.toLong() },
                    ) { pageIdx ->
                        val photo = photos.getOrNull(pageIdx) ?: return@HorizontalPager
                        val isCurrent = pageIdx == pagerState.currentPage
                        val showSearchHits = highlightQuery != null && matchedLines.isNotEmpty()
                        ViewerPage(
                            photo = photo,
                            textMode = isCurrent && textMode && !photo.isVideo,
                            lines = if (isCurrent) lines else emptyList(),
                            selectedLineIds = if (isCurrent) ocrSelection else emptySet(),
                            onTap = { if (detailsOpen) detailsOpen = false },
                            onPullBack = leaveViewer,
                            onOcrSelectStart = { id ->
                                ocrAnchorId = id
                                ocrSelection = setOf(id)
                            },
                            onOcrSelectExtend = { id ->
                                val anchor = ocrAnchorId
                                if (anchor != null) {
                                    ocrSelection = OcrSelection.rangeIds(ocrBoxes, anchor, id)
                                }
                            },
                            onOcrClear = {
                                ocrAnchorId = null
                                ocrSelection = emptySet()
                            },
                            showSearchHits = isCurrent && !textMode && showSearchHits,
                            overlayLines = lines,
                            overlayMatches = matchedLines,
                        )
                    }
                }
            }
        }

        // Shared Photo info sheet.
        if (detailsOpen && shown != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(detailsOpen) {
                        detectTapGestures { detailsOpen = false }
                    },
            )
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(),
            ) {
                DetailsSheet(photo = shown)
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
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    else -> (this as? ContextWrapper)?.baseContext?.findActivity()
}

@Composable
private fun ViewerTopBar(
    photosCount: Int,
    pageIndex: Int,
    similarMode: Boolean,
    score: Float?,
    hasSearchQuery: Boolean,
    neighborsMode: Boolean,
    menuOpen: Boolean,
    onMenuOpen: () -> Unit,
    onMenuDismiss: () -> Unit,
    onBack: () -> Unit,
    onDetails: () -> Unit,
    onAdjacent: () -> Unit,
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
                    contentDescription = stringResource(R.string.action_cancel),
                    tint = Color.White,
                    modifier = Modifier.size(21.dp),
                )
            }
            if (photosCount > 0) {
                Text(
                    stringResource(R.string.viewer_of, pageIndex + 1, photosCount),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                    color = Color.White,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            if (similarMode && score != null) {
                Spacer(Modifier.width(10.dp))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = ViewerAccent.copy(alpha = 0.22f),
                ) {
                    Text(
                        stringResource(R.string.similar_chip, (score * 100).roundToInt()),
                        style = MaterialTheme.typography.labelMedium,
                        color = ViewerAccent,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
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
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.detail_info)) },
                        leadingIcon = { Icon(Icons.Default.Info, null) },
                        onClick = onDetails,
                    )
                    if (hasSearchQuery) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(
                                        if (neighborsMode) R.string.action_back_to_result
                                        else R.string.action_view_adjacent,
                                    ),
                                )
                            },
                            leadingIcon = { Icon(Icons.Default.ImageSearch, null) },
                            onClick = onAdjacent,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewerOrb(onClick: () -> Unit, content: @Composable () -> Unit) {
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

@Composable
private fun ViewerActionBar(
    shown: PhotoEntity,
    similarMode: Boolean,
    textMode: Boolean,
    compressing: Boolean,
    onFindSimilar: () -> Unit,
    onDetails: () -> Unit,
    onText: () -> Unit,
    onCompress: () -> Unit,
    onRestore: (backupId: Long, targetId: Long) -> Unit,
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
            ViewerActionButton(
                icon = Icons.Default.ImageSearch,
                label = stringResource(R.string.detail_find_similar),
                active = similarMode,
                onClick = onFindSimilar,
                modifier = Modifier.weight(1f),
            )
            if (shown.isVideo) {
                ViewerActionButton(
                    icon = Icons.Default.Info,
                    label = stringResource(R.string.detail_info),
                    onClick = onDetails,
                    modifier = Modifier.weight(1f),
                )
            } else {
                ViewerActionButton(
                    icon = Icons.Default.TextSnippet,
                    label = stringResource(R.string.text_tab),
                    active = textMode,
                    onClick = onText,
                    modifier = Modifier.weight(1f),
                )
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
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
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

@Composable
private fun OcrTextBar(
    lines: List<OcrLineEntity>,
    selectedCount: Int,
    ocrRunning: Boolean,
    onCopySelected: () -> Unit,
    onCopyAll: () -> Unit,
    onRecognize: () -> Unit,
    onDone: () -> Unit,
) {
    Surface(color = ViewerChrome) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            if (lines.isNotEmpty()) {
                Text(
                    stringResource(R.string.viewer_text_guide),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.82f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp),
                    textAlign = TextAlign.Center,
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when {
                    ocrRunning -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = ViewerAccent,
                        )
                        Text(
                            stringResource(R.string.viewer_text_recognizing),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onDone) {
                            Text(stringResource(R.string.viewer_done), color = ViewerAccent)
                        }
                    }
                    lines.isEmpty() -> {
                        Text(
                            stringResource(R.string.viewer_text_empty_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.82f),
                            modifier = Modifier.weight(1f),
                        )
                        FilledTonalButton(onClick = onRecognize) {
                            Icon(
                                Icons.Default.TextSnippet,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(stringResource(R.string.ocr_this_photo))
                        }
                        TextButton(onClick = onDone) {
                            Text(stringResource(R.string.viewer_done), color = ViewerAccent)
                        }
                    }
                    else -> {
                        ViewerActionButton(
                            icon = Icons.Default.TextSnippet,
                            label = stringResource(R.string.viewer_copy_selected, selectedCount),
                            enabled = selectedCount > 0,
                            onClick = onCopySelected,
                            modifier = Modifier.weight(1f),
                        )
                        ViewerActionButton(
                            icon = Icons.Default.Check,
                            label = stringResource(R.string.ocr_copy_all),
                            onClick = onCopyAll,
                            modifier = Modifier.weight(1f),
                        )
                        ViewerActionButton(
                            icon = Icons.Default.Close,
                            label = stringResource(R.string.viewer_done),
                            active = true,
                            onClick = onDone,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailsSheet(photo: PhotoEntity) {
    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.72f).dp
    val contentMax = (LocalConfiguration.current.screenHeightDp * 0.52f).dp
    Surface(
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 6.dp,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 8.dp),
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
                    .padding(start = 16.dp, end = 8.dp, top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.detail_info),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = contentMax)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                InfoSheetContent(photo)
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
    textMode: Boolean,
    lines: List<OcrLineEntity>,
    selectedLineIds: Set<Long>,
    onTap: () -> Unit,
    onPullBack: () -> Unit,
    onOcrSelectStart: (Long) -> Unit,
    onOcrSelectExtend: (Long) -> Unit,
    onOcrClear: () -> Unit,
    showSearchHits: Boolean = false,
    overlayLines: List<OcrLineEntity> = emptyList(),
    overlayMatches: Set<Int> = emptySet(),
) {
    var scale by remember(photo.id) { mutableFloatStateOf(ViewerZoom.MIN) }
    var offset by remember(photo.id) { mutableStateOf(Offset.Zero) }
    var pull by remember(photo.id) { mutableFloatStateOf(0f) }
    val thresholdPx = with(LocalDensity.current) { ViewerDismiss.THRESHOLD_DP.dp.toPx() }
    // Direct text selection is computed at 1x; reset any zoom/pan when entering.
    LaunchedEffect(textMode) {
        if (textMode) {
            scale = ViewerZoom.MIN
            offset = Offset.Zero
            pull = 0f
        }
    }

    val builder = ImageRequest.Builder(LocalContext.current)
        .data(photoUri(photo))
        .setParameter("v", photo.sizeBytes.toString())
        .crossfade(true)
    if (photo.isVideo) builder.decoderFactory(VideoFrameDecoder.Factory())

    val boxes = remember(lines, photo.width, photo.height) {
        OcrSelection.boxes(lines, photo.width, photo.height)
    }
    val rotation = lines.firstOrNull()?.displayRotation ?: 0
    val (displayedW, displayedH) = remember(lines, photo.width, photo.height) {
        BoxNormalizer.displayedSize(photo.width, photo.height, rotation)
    }
    val haptics = LocalHapticFeedback.current

    val gestureModifier = if (textMode) {
        Modifier.pointerInput(photo.id, boxes, displayedW, displayedH) {
            fun hitAt(position: Offset): Long? {
                val fit = OcrSelection.fit(
                    size.width.toFloat(),
                    size.height.toFloat(),
                    displayedW,
                    displayedH,
                ) ?: return null
                if (position.x < fit.left || position.x > fit.left + fit.width ||
                    position.y < fit.top || position.y > fit.top + fit.height
                ) return null
                return OcrSelection.hit(
                    boxes,
                    (position.x - fit.left) / fit.width,
                    (position.y - fit.top) / fit.height,
                )
            }
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                down.consume()
                val startHit = hitAt(down.position)
                if (startHit == null) {
                    var pressed = true
                    while (pressed) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        pressed = change.pressed
                        change.consume()
                    }
                    onOcrClear()
                    return@awaitEachGesture
                }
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
                        selecting = true
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onOcrSelectStart(startHit)
                        continue
                    }
                    val change = event.changes.firstOrNull { it.id == down.id } ?: continue
                    if (!change.pressed) {
                        if (!selecting) onOcrClear()
                        break
                    }
                    if (selecting) {
                        change.consume()
                        hitAt(change.position)?.let { onOcrSelectExtend(it) }
                    } else {
                        val dx = change.position.x - down.position.x
                        val dy = change.position.y - down.position.y
                        if (dx * dx + dy * dy >
                            viewConfiguration.touchSlop * viewConfiguration.touchSlop
                        ) {
                            change.consume()
                            while (true) {
                                val e = awaitPointerEvent()
                                val c = e.changes.firstOrNull { it.id == down.id } ?: break
                                c.consume()
                                if (!c.pressed) break
                            }
                            onOcrClear()
                            break
                        }
                    }
                }
            }
        }
    } else {
        Modifier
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
                    onDoubleTap = {
                        scale = ViewerZoom.nextDoubleTap(scale)
                        if (scale <= ViewerZoom.MIN) offset = Offset.Zero
                    },
                )
            }
    }

    Box(Modifier.fillMaxSize().then(gestureModifier)) {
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
        if (textMode) {
            OcrTextLayer(
                boxes = boxes,
                selectedIds = selectedLineIds,
                displayedWidth = displayedW,
                displayedHeight = displayedH,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (showSearchHits) {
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

/** Draws OCR line boxes for direct selection on the photo. */
@Composable
private fun OcrTextLayer(
    boxes: List<OcrLineBox>,
    selectedIds: Set<Long>,
    displayedWidth: Int,
    displayedHeight: Int,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        if (boxes.isEmpty()) return@Canvas
        val fit = OcrSelection.fit(
            size.width,
            size.height,
            displayedWidth,
            displayedHeight,
        ) ?: return@Canvas
        for (box in boxes) {
            val left = fit.left + box.left * fit.width
            val top = fit.top + box.top * fit.height
            val w = (box.right - box.left) * fit.width
            val h = (box.bottom - box.top) * fit.height
            if (w <= 0f || h <= 0f) continue
            val selected = box.id in selectedIds
            if (selected) {
                drawRoundRect(
                    color = ViewerAccent.copy(alpha = 0.26f),
                    topLeft = Offset(left, top),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(6f, 6f),
                )
                drawRoundRect(
                    color = ViewerAccent,
                    topLeft = Offset(left, top),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(6f, 6f),
                    style = Stroke(width = 2.5f),
                )
            } else {
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.42f),
                    topLeft = Offset(left, top),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(6f, 6f),
                    style = Stroke(width = 1.5f),
                )
            }
        }
    }
}

@Composable
private fun InfoSheetContent(photo: PhotoEntity) {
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
