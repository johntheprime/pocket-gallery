package com.pocketgallery.ui.detail

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Opacity
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isUnspecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.imageLoader
import coil.request.ImageRequest
import com.pocketgallery.R
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.embedding.RegionCrop
import com.pocketgallery.data.embedding.SimilarityBands
import com.pocketgallery.ui.gallery.photoUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/**
 * Long-press lift/drag bridge for the compare overlay gesture: the result
 * photo can be dragged onto the original pane to enter pixel-level overlay
 * comparison (F109). Positions are reported in root coordinates.
 */
data class LiftDrag(
    val onStart: (Offset) -> Unit,
    val onMove: (Offset) -> Unit,
    val onEnd: (Offset) -> Unit,
)

/**
 * Inline comparison for an opened similar result: the source photo stays
 * pinned while the result pane pages through the remaining matches (swipe or
 * transient chevrons). Stacked in portrait, side by side in landscape. Pinch
 * or double-tap to zoom/reset either pane; Back or the Compare toggle exits
 * comparison without losing the current result.
 *
 * Chrome is kept minimal: the source pane carries a small pin mark, the
 * result pane carries only the similarity degree, and the pager chevrons
 * appear while scrolling and fade out when idle.
 *
 * Long-press + drag on the result pane lifts a translucent ghost; dropping it
 * over the original pane enters overlay mode where the result is layered on
 * the original with an adjustable transparency for pixel-by-pixel comparison.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SimilarCompareContent(
    original: PhotoEntity,
    pagerState: PagerState,
    photoIds: List<Long>,
    photosById: Map<Long, PhotoEntity>,
    onEnsurePage: (Int) -> Unit,
    scores: Map<Long, Float> = emptyMap(),
    modifier: Modifier = Modifier,
    sourceRegion: RegionCrop.NormRect? = null,
    sourceDisplayedSize: Pair<Int, Int>? = null,
) {
    val originalLabel = stringResource(R.string.compare_original_label)
    val resultLabel = stringResource(R.string.compare_result_label)
    val overlayHint = stringResource(R.string.compare_overlay_hint)
    val scope = rememberCoroutineScope()

    // Overlay compare state (F109).
    var overlayActive by remember { mutableStateOf(false) }
    var ghostCenter by remember { mutableStateOf<Offset?>(null) }
    var ghostOverOriginal by remember { mutableStateOf(false) }
    var originalBounds by remember { mutableStateOf<Rect?>(null) }
    val ghostDensity = LocalDensity.current
    val ghostSizePx = with(ghostDensity) { 170.dp.toPx() }

    val liftDrag = LiftDrag(
        onStart = { pos ->
            ghostCenter = pos
            ghostOverOriginal = originalBounds?.contains(pos) == true
        },
        onMove = { pos ->
            ghostCenter = pos
            ghostOverOriginal = originalBounds?.contains(pos) == true
        },
        onEnd = { pos ->
            if (originalBounds?.contains(pos) == true) overlayActive = true
            ghostCenter = null
            ghostOverOriginal = false
        },
    )

    val currentResultPhoto = photoIds.getOrNull(pagerState.currentPage)?.let { photosById[it] }

    BoxWithConstraints(modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
        val sideBySide = ViewerControls.compareSideBySide(constraints.maxWidth, constraints.maxHeight)
        if (overlayActive && currentResultPhoto != null) {
            CompareOverlayPane(
                original = original,
                result = currentResultPhoto,
                onExit = { overlayActive = false },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            if (sideBySide) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompareImagePane(
                        photo = original,
                        label = originalLabel,
                        originPin = true,
                        dropHighlight = ghostOverOriginal,
                        region = sourceRegion,
                        displayedSize = sourceDisplayedSize,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .onGloballyPositioned { originalBounds = it.boundsInRoot() },
                    )
                    ResultPagerBox(
                        pagerState = pagerState,
                        photoIds = photoIds,
                        photosById = photosById,
                        scores = scores,
                        resultLabel = resultLabel,
                        liftDrag = liftDrag,
                        onEnsurePage = onEnsurePage,
                        onStep = { delta ->
                            val target = (pagerState.currentPage + delta).coerceIn(0, (photoIds.size - 1).coerceAtLeast(0))
                            scope.launch { pagerState.animateScrollToPage(target) }
                        },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            } else {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompareImagePane(
                        photo = original,
                        label = originalLabel,
                        originPin = true,
                        dropHighlight = ghostOverOriginal,
                        region = sourceRegion,
                        displayedSize = sourceDisplayedSize,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .onGloballyPositioned { originalBounds = it.boundsInRoot() },
                    )
                    ResultPagerBox(
                        pagerState = pagerState,
                        photoIds = photoIds,
                        photosById = photosById,
                        scores = scores,
                        resultLabel = resultLabel,
                        liftDrag = liftDrag,
                        onEnsurePage = onEnsurePage,
                        onStep = { delta ->
                            val target = (pagerState.currentPage + delta).coerceIn(0, (photoIds.size - 1).coerceAtLeast(0))
                            scope.launch { pagerState.animateScrollToPage(target) }
                        },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                }
            }
            // Translucent ghost of the result photo following the finger.
            ghostCenter?.let { center ->
                val ghostPhoto = currentResultPhoto
                if (ghostPhoto != null) {
                    AsyncImage(
                        model = rememberCompareImageModel(ghostPhoto),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .offset {
                                IntOffset(
                                    (center.x - ghostSizePx / 2f).roundToInt(),
                                    (center.y - ghostSizePx / 2f).roundToInt(),
                                )
                            }
                            .size(170.dp)
                            .graphicsLayer { alpha = 0.82f }
                            .clip(RoundedCornerShape(14.dp))
                            .border(
                                if (ghostOverOriginal) 2.dp else 1.dp,
                                if (ghostOverOriginal) ViewerAccent else Color.White.copy(alpha = 0.35f),
                                RoundedCornerShape(14.dp),
                            )
                            .background(Color.Black.copy(alpha = 0.35f)),
                    )
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color.Black.copy(alpha = 0.72f),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 4.dp),
                    ) {
                        Text(
                            text = overlayHint,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ResultPagerBox(
    pagerState: PagerState,
    photoIds: List<Long>,
    photosById: Map<Long, PhotoEntity>,
    scores: Map<Long, Float>,
    resultLabel: String,
    liftDrag: LiftDrag?,
    onEnsurePage: (Int) -> Unit,
    onStep: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Chevrons are transient: visible while the pager scrolls, fading out
    // after a short idle delay so the photos stay unobstructed.
    var orbsVisible by remember { mutableStateOf(false) }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.isScrollInProgress }.collectLatest { scrolling ->
            if (scrolling) {
                orbsVisible = true
            } else {
                delay(ViewerControls.COMPARE_ORBS_HIDE_DELAY_MS)
                orbsVisible = false
            }
        }
    }
    Box(modifier) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            key = { index -> photoIds.getOrNull(index) ?: index.toLong() },
        ) { page ->
            val photoId = photoIds.getOrNull(page)
            val photo = photoId?.let { photosById[it] }
            LaunchedEffect(photoId, page) {
                if (photoId != null && photo == null) onEnsurePage(page)
            }
            if (photo != null) {
                val score = photoId?.let { scores[it] }
                val percent = score?.let { SimilarityBands.displayPercent(it) }
                CompareImagePane(
                    photo = photo,
                    label = resultLabel,
                    scorePercent = percent,
                    scoreA11y = percent?.let { stringResource(R.string.compare_score_a11y, it) } ?: "",
                    liftDrag = liftDrag,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color.White, modifier = Modifier.size(28.dp), strokeWidth = 2.dp)
                }
            }
        }
        if (pagerState.currentPage > 0) {
            AnimatedVisibility(
                visible = orbsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.CenterStart),
            ) {
                CompareNavOrb(
                    onClick = { onStep(-1) },
                    contentDescription = stringResource(R.string.viewer_previous_result),
                    modifier = Modifier.padding(start = 8.dp),
                ) {
                    Icon(Icons.Default.ChevronLeft, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
                }
            }
        }
        if (pagerState.currentPage < photoIds.lastIndex) {
            AnimatedVisibility(
                visible = orbsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.CenterEnd),
            ) {
                CompareNavOrb(
                    onClick = { onStep(1) },
                    contentDescription = stringResource(R.string.viewer_next_result),
                    modifier = Modifier.padding(end = 8.dp),
                ) {
                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
                }
            }
        }
    }
}

@Composable
private fun CompareNavOrb(
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.52f),
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .semantics { this.contentDescription = contentDescription }
            .clickable(onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}

/** Shared Coil request for one compare pane (single model per photo version). */
@Composable
private fun rememberCompareImageModel(photo: PhotoEntity): ImageRequest {
    val context = LocalContext.current
    return remember(photo.id, photo.sizeBytes, photo.isVideo) {
        val builder = ImageRequest.Builder(context)
            .data(photoUri(photo))
            .setParameter("v", photo.sizeBytes.toString())
            .crossfade(true)
        if (photo.isVideo) builder.decoderFactory(VideoFrameDecoder.Factory())
        builder.build()
    }
}

@Composable
private fun CompareImagePane(
    photo: PhotoEntity,
    label: String,
    modifier: Modifier = Modifier,
    originPin: Boolean = false,
    dropHighlight: Boolean = false,
    scorePercent: Int? = null,
    scoreA11y: String = "",
    liftDrag: LiftDrag? = null,
    region: RegionCrop.NormRect? = null,
    displayedSize: Pair<Int, Int>? = null,
) {
    val model = rememberCompareImageModel(photo)
    var transform by remember(photo.id) { mutableStateOf(PaneTransform()) }
    // Root bounds of this pane, used to translate local pointer positions
    // into the root coordinates the overlay lift/drop logic works in.
    var paneBounds by remember { mutableStateOf(Rect.Zero) }
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier
            .onGloballyPositioned { paneBounds = it.boundsInRoot() }
            .clip(shape)
            .background(Color.White.copy(alpha = 0.05f))
            .border(
                if (dropHighlight) 2.dp else 1.dp,
                if (dropHighlight) ViewerAccent else Color.White.copy(alpha = 0.10f),
                shape,
            ),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = transform.scale
                    scaleY = transform.scale
                    translationX = transform.offsetX
                    translationY = transform.offsetY
                }
                .pointerInput(photo.id) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var event = awaitPointerEvent()
                        while (event.changes.any { it.pressed }) {
                            val pan = event.calculatePan()
                            val zoom = event.calculateZoom()
                            val (next, consume) = ViewerControls.paneTransform(
                                current = transform,
                                panX = pan.x,
                                panY = pan.y,
                                zoom = zoom,
                                pointerCount = event.changes.count { it.pressed },
                            )
                            if (consume) {
                                transform = next
                                event.changes.forEach { change ->
                                    if (change.positionChanged()) change.consume()
                                }
                            }
                            event = awaitPointerEvent()
                        }
                    }
                }
                .pointerInput(photo.id) {
                    detectTapGestures(
                        onDoubleTap = {
                            transform = PaneTransform()
                        },
                    )
                }
                .pointerInput(photo.id, liftDrag, transform.scale > 1.01f) {
                    val lift = liftDrag ?: return@pointerInput
                    if (transform.scale > 1.01f) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var liftStarted = false
                        val deadline = SystemClock.uptimeMillis() + viewConfiguration.longPressTimeoutMillis
                        while (true) {
                            val remaining = deadline - SystemClock.uptimeMillis()
                            val event = if (!liftStarted && remaining > 0) {
                                withTimeoutOrNull(remaining) { awaitPointerEvent() }
                            } else {
                                awaitPointerEvent()
                            }
                            if (event == null) {
                                // Long press reached without drag: lift the photo.
                                liftStarted = true
                                lift.onStart(down.position + paneBounds.topLeft)
                                continue
                            }
                            val change = event.changes.firstOrNull { it.id == down.id } ?: continue
                            if (!change.pressed) {
                                if (liftStarted) lift.onEnd(change.position + paneBounds.topLeft)
                                break
                            }
                            if (liftStarted) {
                                change.consume()
                                lift.onMove(change.position + paneBounds.topLeft)
                            } else {
                                // Moved before the long press fired: not a lift,
                                // let the pager/zoom gestures own the drag.
                                val dx = change.position.x - down.position.x
                                val dy = change.position.y - down.position.y
                                if (dx * dx + dy * dy >
                                    viewConfiguration.touchSlop * viewConfiguration.touchSlop
                                ) {
                                    return@awaitEachGesture
                                }
                            }
                        }
                    }
                },
        ) {
            AsyncImage(
                model = model,
                contentDescription = "$label: ${photo.displayName}",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
            if (region != null) {
                val (w, h) = displayedSize ?: (photo.width to photo.height)
                RegionOutline(
                    region = region,
                    imageWidth = w,
                    imageHeight = h,
                    scale = RegionOutlineScale.FIT,
                    modifier = Modifier.matchParentSize(),
                )
            }
        }
        if (originPin) {
            // Small pinned-source mark instead of a text label.
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.52f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .size(26.dp)
                    .semantics { contentDescription = label },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Default.PushPin,
                        contentDescription = null,
                        tint = ViewerAccent,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
        if (scorePercent != null) {
            // The similarity degree doubles as the "this is the match" mark.
            Surface(
                shape = RoundedCornerShape(50),
                color = Color.Black.copy(alpha = 0.62f),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .semantics { contentDescription = scoreA11y },
            ) {
                Text(
                    text = "$scorePercent%",
                    style = MaterialTheme.typography.labelMedium,
                    color = ViewerAccent,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

/**
 * Blend mode of the overlay compare top layer (F113).
 */
private enum class OverlayMode {
    /** Plain semi-transparent blend over the original. */
    TRANSLUCENT,

    /** Background cutout: near-background pixels become transparent so only
     *  the objects/frame overlay the original. */
    CUTOUT,
}

/**
 * Fixed cutout aggressiveness. Deliberately not user-adjustable: an exposed
 * tolerance slider was mistaken for the transparency knob and high values
 * keyed whole photos into invisibility (B103). The border-color detection
 * already adapts per photo.
 */
private const val CUTOUT_TOLERANCE = 0.12f

/**
 * Overlay compare (F109/F113/F114): the result photo layered over the
 * original, sized to the original's ContentScale.Fit rect so both photos map
 * pixel onto pixel. Two blend modes share ONE slider that always means the
 * top layer's transparency: translucent blends the whole photo,
 * remove-background keys out the auto-detected rim color first (fixed
 * tolerance, no user knob — a tolerance slider over-keyed photos into
 * invisibility, B103) and then fades the remaining subject. Two-finger
 * pinch/drag resizes and pans BOTH photos together (pixel alignment
 * preserved); single-finger drag aligns the top layer; double-tap resets.
 * An orb exits back to the side-by-side compare.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompareOverlayPane(
    original: PhotoEntity,
    result: PhotoEntity,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val exitLabel = stringResource(R.string.compare_overlay_exit)
    val alphaLabel = stringResource(R.string.compare_overlay_alpha)
    val modeAlphaLabel = stringResource(R.string.compare_overlay_mode_alpha)
    val modeCutoutLabel = stringResource(R.string.compare_overlay_mode_cutout)
    // Held as an explicit state object: inside `graphicsLayer { }` the scope's
    // own `alpha` property would shadow a delegated `var alpha`, so the
    // assigned value would silently read back the scope default (1.0) — the
    // overlay then fully covered the original (B102).
    val alphaState = remember(result.id) { mutableFloatStateOf(0.55f) }
    var mode by remember(result.id) { mutableStateOf(OverlayMode.TRANSLUCENT) }
    // Shared stack transform: resizes/pans BOTH photos together (F114).
    var stackTransform by remember(result.id) { mutableStateOf(PaneTransform()) }
    // Top-layer-only transform: single-finger alignment of the result photo.
    var transform by remember(result.id) { mutableStateOf(PaneTransform()) }
    var keyedBitmap by remember(result.id) { mutableStateOf<Bitmap?>(null) }
    var keying by remember(result.id) { mutableStateOf(false) }

    // Decode + key the result photo for the cutout mode. The previous keyed
    // bitmap stays on screen while a recomputation runs, so the layer never
    // goes blank mid-key.
    LaunchedEffect(result.id, mode) {
        if (mode != OverlayMode.CUTOUT) {
            keyedBitmap = null
            return@LaunchedEffect
        }
        keying = true
        try {
            keyedBitmap = withContext(Dispatchers.IO) {
                decodeCutoutBitmap(context, result, cap = 1024)?.let { src ->
                    try {
                        val w = src.width
                        val h = src.height
                        val pixels = IntArray(w * h)
                        src.getPixels(pixels, 0, w, 0, 0, w, h)
                        CompareCutout.apply(pixels, w, h, CUTOUT_TOLERANCE)
                        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                            setPixels(pixels, 0, w, 0, 0, w, h)
                        }
                    } finally {
                        src.recycle()
                    }
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            // Keep any previous keyed bitmap; never blank the layer.
        } finally {
            keying = false
        }
    }

    val originalModel = rememberCompareImageModel(original)
    val resultModel = rememberCompareImageModel(result)
    BoxWithConstraints(modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
        val density = LocalDensity.current
        val fit = ViewerControls.overlayFitRect(
            boxWidth = constraints.maxWidth.toFloat(),
            boxHeight = constraints.maxHeight.toFloat(),
            imageWidth = original.width,
            imageHeight = original.height,
        )
        // Shared stack container: pinch / two-finger drag resizes and pans
        // BOTH photos together (pixel alignment preserved); double-tap
        // resets the whole comparison view.
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = stackTransform.scale
                    scaleY = stackTransform.scale
                    translationX = stackTransform.offsetX
                    translationY = stackTransform.offsetY
                }
                .pointerInput(original.id, result.id) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var event = awaitPointerEvent()
                        while (event.changes.any { it.pressed }) {
                            // Single-finger alignment is consumed by the top
                            // layer; the stack only reacts to its own events.
                            if (!event.changes.any { it.isConsumed }) {
                                val pan = event.calculatePan()
                                val zoom = event.calculateZoom()
                                val centroid = event.calculateCentroid()
                                if (!centroid.isUnspecified) {
                                    val (next, consume) = ViewerControls.overlayStackTransform(
                                        current = stackTransform,
                                        panX = pan.x,
                                        panY = pan.y,
                                        zoom = zoom,
                                        pointerCount = event.changes.count { it.pressed },
                                        focusX = centroid.x,
                                        focusY = centroid.y,
                                        centerX = size.width / 2f,
                                        centerY = size.height / 2f,
                                    )
                                    if (consume) {
                                        stackTransform = next
                                        event.changes.forEach { change ->
                                            if (change.positionChanged()) change.consume()
                                        }
                                    }
                                }
                            }
                            event = awaitPointerEvent()
                        }
                    }
                }
                .pointerInput(original.id, result.id) {
                    detectTapGestures(
                        onDoubleTap = {
                            stackTransform = PaneTransform()
                            transform = PaneTransform()
                        },
                    )
                },
        ) {
            AsyncImage(
                model = originalModel,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
            fit?.let { f ->
                Box(
                    Modifier
                        .offset { IntOffset(f.left.roundToInt(), f.top.roundToInt()) }
                        .size(with(density) { f.width.toDp() }, with(density) { f.height.toDp() })
                        .graphicsLayer {
                            scaleX = transform.scale
                            scaleY = transform.scale
                            translationX = transform.offsetX
                            translationY = transform.offsetY
                            alpha = alphaState.floatValue
                        }
                        .pointerInput(result.id) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                var event = awaitPointerEvent()
                                while (event.changes.any { it.pressed }) {
                                    // Only single-finger drags align the top
                                    // layer; two-finger gestures pass through
                                    // unconsumed so the stack can zoom/pan.
                                    if (event.changes.count { it.pressed } == 1) {
                                        val pan = event.calculatePan()
                                        val (next, _) = ViewerControls.overlayTransform(
                                            current = transform,
                                            // Deltas arrive in stack-local
                                            // coordinates; scale them so the
                                            // layer follows the finger 1:1 at
                                            // any stack zoom.
                                            panX = pan.x * stackTransform.scale,
                                            panY = pan.y * stackTransform.scale,
                                            zoom = 1f,
                                        )
                                        transform = next
                                        event.changes.forEach { change ->
                                            if (change.positionChanged()) change.consume()
                                        }
                                    }
                                    event = awaitPointerEvent()
                                }
                            }
                        },
                ) {
                if (mode == OverlayMode.CUTOUT) {
                    val keyed = keyedBitmap
                    if (keyed != null) {
                        Image(
                            bitmap = keyed.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        // No keyed bitmap yet (first key or failed decode):
                        // fall back to the unkeyed photo so the layer is
                        // never empty.
                        AsyncImage(
                            model = resultModel,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (keying) {
                            CircularProgressIndicator(
                                color = Color.White,
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 6.dp)
                                    .size(20.dp),
                                strokeWidth = 2.dp,
                            )
                        }
                    }
                } else {
                    AsyncImage(
                        model = resultModel,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            }
        }
        CompareNavOrb(
            onClick = onExit,
            contentDescription = exitLabel,
            modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
        ) {
            Icon(Icons.Default.Close, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        }
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = Color.Black.copy(alpha = 0.62f),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp)
                .width(250.dp),
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OverlayModeChip(
                        selected = mode == OverlayMode.TRANSLUCENT,
                        label = modeAlphaLabel,
                        icon = Icons.Default.Opacity,
                        onClick = { mode = OverlayMode.TRANSLUCENT },
                    )
                    OverlayModeChip(
                        selected = mode == OverlayMode.CUTOUT,
                        label = modeCutoutLabel,
                        icon = Icons.Default.ContentCut,
                        onClick = { mode = OverlayMode.CUTOUT },
                    )
                }
                Slider(
                    value = alphaState.floatValue,
                    onValueChange = { alphaState.floatValue = it },
                    valueRange = 0.10f..1f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = alphaLabel },
                )
            }
        }
    }
}

/** Small selectable chip for the overlay blend mode. */
@Composable
private fun OverlayModeChip(
    selected: Boolean,
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (selected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
        } else {
            Color.White.copy(alpha = 0.14f)
        },
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick),
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

/**
 * Decodes the result photo for the cutout pass: a hardware-disabled,
 * memory-cache-capped bitmap in ARGB_8888, no larger than [cap] on the long
 * side (Coil handles EXIF orientation and video frames).
 */
private suspend fun decodeCutoutBitmap(context: android.content.Context, photo: PhotoEntity, cap: Int): Bitmap? =
    withContext(Dispatchers.IO) {
        try {
            val builder = ImageRequest.Builder(context)
                .data(photoUri(photo))
                .allowHardware(false)
                .size(cap)
            if (photo.isVideo) builder.decoderFactory(VideoFrameDecoder.Factory())
            val drawable = context.imageLoader.execute(builder.build()).drawable
                ?: return@withContext null
            val src = drawable.toBitmap()
            if (src.config == Bitmap.Config.ARGB_8888) {
                src
            } else {
                val copy = src.copy(Bitmap.Config.ARGB_8888, false)
                src.recycle()
                copy
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Never swallow cancellation: runCatching here would turn an
            // abandoned decode into a silent null and blank the layer.
            throw e
        } catch (_: Throwable) {
            null
        }
    }
