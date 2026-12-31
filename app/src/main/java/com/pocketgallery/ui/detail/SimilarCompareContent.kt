package com.pocketgallery.ui.detail

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import com.pocketgallery.R
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.embedding.RegionCrop
import com.pocketgallery.ui.gallery.photoUri
import kotlinx.coroutines.launch

/**
 * Inline comparison for an opened similar result: the source photo stays
 * pinned while the result pane pages through the remaining matches (swipe or
 * chevrons). Stacked in portrait, side by side in landscape. Pinch or
 * double-tap to zoom/reset either pane; Back or the Compare toggle exits
 * comparison without losing the current result.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SimilarCompareContent(
    original: PhotoEntity,
    pagerState: PagerState,
    photoIds: List<Long>,
    photosById: Map<Long, PhotoEntity>,
    onEnsurePage: (Int) -> Unit,
    modifier: Modifier = Modifier,
    sourceRegion: RegionCrop.NormRect? = null,
    sourceDisplayedSize: Pair<Int, Int>? = null,
) {
    val originalLabel = stringResource(R.string.compare_original_label)
    val resultLabel = stringResource(R.string.compare_result_label)
    val scope = rememberCoroutineScope()

    BoxWithConstraints(modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
        val sideBySide = ViewerControls.compareSideBySide(constraints.maxWidth, constraints.maxHeight)
        if (sideBySide) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CompareImagePane(
                    photo = original,
                    label = originalLabel,
                    labelColor = ViewerAccent,
                    region = sourceRegion,
                    displayedSize = sourceDisplayedSize,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                ResultPagerBox(
                    pagerState = pagerState,
                    photoIds = photoIds,
                    photosById = photosById,
                    resultLabel = resultLabel,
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
                    labelColor = ViewerAccent,
                    region = sourceRegion,
                    displayedSize = sourceDisplayedSize,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                ResultPagerBox(
                    pagerState = pagerState,
                    photoIds = photoIds,
                    photosById = photosById,
                    resultLabel = resultLabel,
                    onEnsurePage = onEnsurePage,
                    onStep = { delta ->
                        val target = (pagerState.currentPage + delta).coerceIn(0, (photoIds.size - 1).coerceAtLeast(0))
                        scope.launch { pagerState.animateScrollToPage(target) }
                    },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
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
    resultLabel: String,
    onEnsurePage: (Int) -> Unit,
    onStep: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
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
                CompareImagePane(
                    photo = photo,
                    label = resultLabel,
                    labelColor = Color.White,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color.White, modifier = Modifier.size(28.dp), strokeWidth = 2.dp)
                }
            }
        }
        if (pagerState.currentPage > 0) {
            CompareNavOrb(
                onClick = { onStep(-1) },
                contentDescription = stringResource(R.string.viewer_previous_result),
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 8.dp),
            ) {
                Icon(Icons.Default.ChevronLeft, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
            }
        }
        if (pagerState.currentPage < photoIds.lastIndex) {
            CompareNavOrb(
                onClick = { onStep(1) },
                contentDescription = stringResource(R.string.viewer_next_result),
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 8.dp),
            ) {
                Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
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

@Composable
private fun CompareImagePane(
    photo: PhotoEntity,
    label: String,
    labelColor: Color,
    modifier: Modifier = Modifier,
    region: RegionCrop.NormRect? = null,
    displayedSize: Pair<Int, Int>? = null,
) {
    val context = LocalContext.current
    val model = remember(photo.id, photo.sizeBytes, photo.isVideo) {
        val builder = ImageRequest.Builder(context)
            .data(photoUri(photo))
            .setParameter("v", photo.sizeBytes.toString())
            .crossfade(true)
        if (photo.isVideo) builder.decoderFactory(VideoFrameDecoder.Factory())
        builder.build()
    }
    var transform by remember(photo.id) { mutableStateOf(PaneTransform()) }
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier
            .clip(shape)
            .background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), shape),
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
        Surface(
            shape = RoundedCornerShape(50),
            color = Color.Black.copy(alpha = 0.62f),
            modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = labelColor,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}
