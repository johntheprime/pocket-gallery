package com.pocketgallery.ui.detail

import android.app.Application
import android.app.Activity
import android.os.Build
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import com.pocketgallery.R
import com.pocketgallery.data.db.entity.OcrLineEntity
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.ui.common.VMFactory
import com.pocketgallery.ui.gallery.photoUri
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

private val ViewerBackdrop = Color(0xFF141A17)
private val ViewerChrome = Color(0xFF1A211E).copy(alpha = 0.86f)
private val ViewerScrim = Color(0xFF0D1210).copy(alpha = 0.55f)
private val ViewerAccent = Color(0xFF9BE3C6)

private enum class ViewerSheet { Text, Details }

/**
 * Full-screen viewer (F48): blurred photo backdrop instead of a black scaffold,
 * three labeled bottom actions, Details and Text in one shared bottom sheet.
 * Text is a single native-selectable document with Copy all — no per-line tap
 * handlers, no confidence noise.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DetailScreen(
    app: Application,
    photoIds: List<Long>,
    startIndex: Int,
    highlightQuery: String? = null,
    onBack: () -> Unit,
    vm: DetailViewModel = viewModel(
        key = "detail-${photoIds.hashCode()}-$startIndex",
        factory = VMFactory.of {
            DetailViewModel(app, photoIds, startIndex, highlightQuery)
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
    var sheet by remember { mutableStateOf<ViewerSheet?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var restoreTarget by remember { mutableStateOf<Pair<Long, Long>?>(null) }

    val photos = state.photos

    // Single-photo pager is immersive; grouped similar grid keeps the status bar.
    val immersive = !(similarMode && similarGrid)
    val view = LocalView.current
    val insetsController = remember(view) {
        (context as? Activity)?.window?.let {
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
            sheet = null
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
            sheet != null -> sheet = null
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
            context.getString(msg, *state.messageArgs.toTypedArray()),
            duration = SnackbarDuration.Short,
        )
        vm.consumeMessage()
    }

    var hadPhotos by remember { mutableStateOf(false) }
    LaunchedEffect(photos.isNotEmpty()) {
        if (photos.isNotEmpty()) hadPhotos = true else if (hadPhotos) onBack()
    }

    // Recompute the current page after pagerState exists; first composition
    // uses index 0 while the VM loads the list.
    val page = pagerState.currentPage
    val shown = photos.getOrNull(page)

    Scaffold(
        containerColor = ViewerBackdrop,
        topBar = {
            Surface(color = Color.Transparent) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .height(56.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = leaveViewer) {
                        Icon(
                            Icons.Default.ArrowBack,
                            contentDescription = stringResource(R.string.action_cancel),
                            tint = Color.White,
                        )
                    }
                    if (photos.isNotEmpty()) {
                        Text(
                            stringResource(R.string.viewer_of, page + 1, photos.size),
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                    if (similarMode && shown != null) {
                        similarScores[shown.id]?.let { score ->
                            Spacer(Modifier.width(10.dp))
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = ViewerAccent.copy(alpha = 0.22f),
                            ) {
                                Text(
                                    stringResource(
                                        R.string.similar_chip,
                                        (score * 100).roundToInt(),
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ViewerAccent,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(
                                Icons.Default.MoreVert,
                                contentDescription = stringResource(R.string.action_more),
                                tint = Color.White,
                            )
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.detail_info)) },
                                leadingIcon = { Icon(Icons.Default.Info, null) },
                                onClick = {
                                    menuOpen = false
                                    sheet = ViewerSheet.Details
                                },
                            )
                            if (highlightQuery != null) {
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
                                    onClick = {
                                        menuOpen = false
                                        if (neighborsMode) vm.exitNeighbors() else vm.enterNeighbors()
                                    },
                                )
                            }
                        }
                    }
                }
            }
        },
        bottomBar = {
            if (shown != null && sheet == null) {
                val backupId = shown.backupOfPhotoId ?: shown.originalBackupId
                val targetId = shown.backupOfPhotoId ?: shown.id
                Column {
                    if (similarMode) {
                        val score = similarScores[shown.id]
                        var sliderValue by remember(similarMode) {
                            mutableFloatStateOf(similarThreshold)
                        }
                        LaunchedEffect(similarThreshold) { sliderValue = similarThreshold }
                        Surface(color = ViewerChrome) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    stringResource(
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
                                    stringResource(R.string.similar_threshold_hint),
                                    color = Color.White.copy(alpha = 0.82f),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    } else {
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
                                    onClick = {
                                        if (similarMode) vm.showSimilarGrid() else vm.findSimilar()
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                if (shown.isVideo) {
                                    ViewerActionButton(
                                        icon = Icons.Default.Info,
                                        label = stringResource(R.string.detail_info),
                                        onClick = { sheet = ViewerSheet.Details },
                                        modifier = Modifier.weight(1f),
                                    )
                                } else {
                                    ViewerActionButton(
                                        icon = Icons.Default.TextSnippet,
                                        label = stringResource(R.string.text_tab),
                                        active = sheet == ViewerSheet.Text,
                                        onClick = {
                                            sheet = if (sheet == ViewerSheet.Text) null
                                            else ViewerSheet.Text
                                        },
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
                                            onClick = { restoreTarget = backupId to targetId },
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
                                            onClick = vm::compressCurrent,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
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
                        .graphicsLayer { alpha = 0.72f },
                )
            }
            Box(Modifier.fillMaxSize().background(ViewerScrim))

            val showSearchHits = highlightQuery != null && matchedLines.isNotEmpty()
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                key = { photos.getOrNull(it)?.id ?: it.toLong() },
            ) { pageIndex ->
                val photo = photos.getOrNull(pageIndex) ?: return@HorizontalPager
                val isCurrent = pageIndex == pagerState.currentPage
                ViewerPage(
                    photo = photo,
                    onTap = { if (sheet != null) sheet = null },
                    onPullBack = leaveViewer,
                    showOverlay = isCurrent && !photo.isVideo &&
                        (sheet == ViewerSheet.Text || showSearchHits),
                    overlayLines = lines,
                    overlayMatches = matchedLines,
                    overlayShowAll = sheet == ViewerSheet.Text,
                )
            }

            if (sheet != null && shown != null) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(sheet) {
                            detectTapGestures { sheet = null }
                        },
                )
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth(),
                ) {
                    ViewerBottomSheet(
                        kind = sheet!!,
                        photo = shown,
                        lines = lines,
                        ocrRunning = ocrRunning,
                        onDismiss = { sheet = null },
                        onOcr = vm::ocrCurrent,
                    )
                }
            }
        }
    }

    restoreTarget?.let { (backupId, targetId) ->
        AlertDialog(
            onDismissRequest = { restoreTarget = null },
            title = { Text(stringResource(R.string.detail_restore_original)) },
            text = { Text(stringResource(R.string.detail_restore_confirm)) },
            confirmButton = {
                TextButton(onClick = { restoreTarget = null; vm.restoreOriginal(backupId, targetId) }) {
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
private fun ViewerBottomSheet(
    kind: ViewerSheet,
    photo: PhotoEntity,
    lines: List<OcrLineEntity>,
    ocrRunning: Boolean,
    onDismiss: () -> Unit,
    onOcr: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.7f).dp
    val contentMax = (LocalConfiguration.current.screenHeightDp * 0.5f).dp
    val sheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    Surface(
        shape = sheetShape,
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
                    stringResource(
                        if (kind == ViewerSheet.Text) R.string.viewer_text_title
                        else R.string.detail_info,
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                if (kind == ViewerSheet.Text && lines.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            val text = OcrClipboard.allLines(lines.map { it.text })
                            clipboard.setText(AnnotatedString(text))
                            Toast.makeText(
                                context,
                                context.getString(R.string.ocr_copied),
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
                    ) {
                        Text(stringResource(R.string.ocr_copy_all))
                    }
                }
            }
            when (kind) {
                ViewerSheet.Text -> {
                    if (lines.isEmpty()) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            if (ocrRunning) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(24.dp),
                                    strokeWidth = 2.5.dp,
                                )
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    stringResource(R.string.viewer_text_recognizing),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                Text(
                                    stringResource(R.string.viewer_text_empty_body),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(14.dp))
                                FilledTonalButton(onClick = onOcr, enabled = !photo.isVideo) {
                                    Icon(
                                        Icons.Default.TextSnippet,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.ocr_this_photo))
                                }
                            }
                        }
                    } else {
                        SelectionContainer {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = contentMax)
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = lines.joinToString("\n") { it.text },
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(vertical = 6.dp),
                                )
                            }
                        }
                        Text(
                            stringResource(R.string.viewer_text_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
                ViewerSheet.Details -> {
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
    }
}

@Composable
private fun ViewerPage(
    photo: PhotoEntity,
    onTap: () -> Unit,
    onPullBack: () -> Unit = {},
    showOverlay: Boolean = false,
    overlayLines: List<OcrLineEntity> = emptyList(),
    overlayMatches: Set<Int> = emptySet(),
    overlayShowAll: Boolean = false,
) {
    var scale by remember(photo.id) { mutableFloatStateOf(ViewerZoom.MIN) }
    var offset by remember(photo.id) { mutableStateOf(Offset.Zero) }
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
        if (showOverlay) {
            LineOverlay(
                photo = photo,
                lines = overlayLines,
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
        InfoLine(stringResource(R.string.detail_original_size), formatKb(original))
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
    InfoLine(stringResource(R.string.detail_size), formatKb(photo.sizeBytes))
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

private fun formatKb(bytes: Long): String {
    val kb = bytes / 1024
    return if (kb >= 1024) String.format("%.1f MB", kb / 1024.0) else "$kb KB"
}

/**
 * Draws every kept line's box on top of the image (ContentScale.Fit math);
 * search matches get the amber highlight, other lines stay faint when the
 * text sheet is open. Boxes share the image's zoom/pan transform.
 */
@Composable
private fun LineOverlay(
    photo: PhotoEntity,
    lines: List<OcrLineEntity>,
    matches: Set<Int> = emptySet(),
    showAll: Boolean = true,
    modifier: Modifier = Modifier,
) {
    if (lines.isEmpty() || photo.width <= 0 || photo.height <= 0) return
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
            val accent = Color(0xFF64B5F6)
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
                val isMatch = line.lineIndex in matches
                if (!showAll && !isMatch) continue
                val color = if (isMatch) Color(0xFFFFB300) else accent
                val alpha = if (isMatch) 0.9f else 0.4f
                drawRoundRect(
                    color = color.copy(alpha = alpha),
                    topLeft = Offset(left, top),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(8f, 8f),
                    style = Stroke(width = if (isMatch) 6f else 3f),
                )
            }
        }
    }
}
