package com.pocketgallery.ui.detail

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.exifinterface.media.ExifInterface
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.pocketgallery.R
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.embedding.RegionCrop
import com.pocketgallery.data.ocr.BoxNormalizer
import com.pocketgallery.ui.gallery.photoUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** EXIF orientation of the file as Coil/ImageDecoder displays it. */
object RegionDisplay {
    suspend fun displayedSize(context: Context, photo: PhotoEntity): Pair<Int, Int> =
        withContext(Dispatchers.IO) {
            val orientation = runCatching {
                context.contentResolver.openInputStream(photoUri(photo))?.use { input ->
                    ExifInterface(input).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL,
                    )
                } ?: ExifInterface.ORIENTATION_NORMAL
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
            BoxNormalizer.displayedSize(photo.width, photo.height, orientation)
        }
}

/** How [RegionOutline] maps normalized image coordinates onto its canvas. */
enum class RegionOutlineScale { FIT, COVER }

/**
 * Draws the selected region on top of an image rendered with [ContentScale.Fit]
 * or [ContentScale.Cover], using the same geometry as the crop embedder.
 */
@Composable
fun RegionOutline(
    region: RegionCrop.NormRect?,
    imageWidth: Int,
    imageHeight: Int,
    scale: RegionOutlineScale,
    modifier: Modifier = Modifier,
) {
    if (region == null || imageWidth <= 0 || imageHeight <= 0) return
    val density = LocalDensity.current
    BoxWithConstraints(modifier) {
        val w = with(density) { maxWidth.toPx() }
        val h = with(density) { maxHeight.toPx() }
        val layout = if (scale == RegionOutlineScale.FIT) {
            RegionCrop.fit(w, h, imageWidth, imageHeight)
        } else {
            RegionCrop.Fit(0f, 0f, w, h)
        } ?: return@BoxWithConstraints
        val mapped = if (scale == RegionOutlineScale.COVER) {
            RegionCrop.coverRect(region, imageWidth, imageHeight)
        } else {
            region
        }
        val stroke = with(density) { 2.dp.toPx() }
        Canvas(Modifier.fillMaxSize()) {
            drawRegionRect(layout, mapped, stroke)
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawRegionRect(
    layout: RegionCrop.Fit,
    rect: RegionCrop.NormRect,
    strokeWidth: Float,
) {
    val left = layout.left + rect.left * layout.width
    val top = layout.top + rect.top * layout.height
    val w = rect.width * layout.width
    val h = rect.height * layout.height
    if (w <= 0f || h <= 0f) return
    val topLeft = Offset(left, top)
    val size = Size(w, h)
    val corner = CornerRadius(4f, 4f)
    drawRoundRect(ViewerAccent.copy(alpha = 0.16f), topLeft, size, corner)
    drawRoundRect(ViewerAccent, topLeft, size, corner, style = Stroke(width = strokeWidth))
}

/**
 * Full-viewport region selection: drag anywhere on the photo to draw a new
 * rectangle, then confirm to search the gallery for visually similar areas.
 */
@Composable
fun RegionSelectContent(
    photo: PhotoEntity,
    displayedWidth: Int,
    displayedHeight: Int,
    region: RegionCrop.NormRect?,
    busy: Boolean,
    onRegionChange: (RegionCrop.NormRect?) -> Unit,
    onClear: () -> Unit,
    onSearch: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val model = remember(photo.id, photo.sizeBytes) {
        ImageRequest.Builder(context)
            .data(photoUri(photo))
            .setParameter("v", photo.sizeBytes.toString())
            .crossfade(true)
            .build()
    }
    val density = LocalDensity.current
    val stroke = with(density) { 2.dp.toPx() }
    val handleHitPx = with(density) { 22.dp.toPx() }
    val handleSizePx = with(density) { 11.dp.toPx() }
    // Read the latest selection without restarting pointerInput on every drag frame.
    val latestRegion = rememberUpdatedState(region)

    Column(
        modifier.fillMaxSize().background(ViewerBackdrop),
    ) {
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(photo.id, displayedWidth, displayedHeight, busy) {
                    if (busy) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        val layout = RegionCrop.fit(
                            size.width.toFloat(),
                            size.height.toFloat(),
                            displayedWidth,
                            displayedHeight,
                        ) ?: return@awaitEachGesture
                        val existing = latestRegion.value?.takeIf { it.valid }
                        val handle = if (existing != null) {
                            RegionCrop.handleAt(
                                x = down.position.x,
                                y = down.position.y,
                                rect = existing,
                                fit = layout,
                                hitPx = handleHitPx,
                            )
                        } else {
                            RegionCrop.Handle.NONE
                        }
                        if (handle == RegionCrop.Handle.NONE) {
                            // Outside the box (or no box yet): draw a fresh one.
                            onRegionChange(null)
                            var drawn: RegionCrop.NormRect? = null
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: continue
                                change.consume()
                                if (!change.pressed) break
                                drawn = RegionCrop.fromDrag(
                                    startX = down.position.x,
                                    startY = down.position.y,
                                    endX = change.position.x,
                                    endY = change.position.y,
                                    fit = layout,
                                )
                                onRegionChange(drawn)
                            }
                            onRegionChange(drawn)
                        } else {
                            // Inside the box or on a handle: move / resize from
                            // the selection as it was when the gesture began.
                            val anchor = existing!!
                            var adjusted = anchor
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: continue
                                change.consume()
                                if (!change.pressed) break
                                val (dx, dy) = RegionCrop.normalizedDelta(
                                    startX = down.position.x,
                                    startY = down.position.y,
                                    endX = change.position.x,
                                    endY = change.position.y,
                                    fit = layout,
                                )
                                adjusted = RegionCrop.adjust(anchor, handle, dx, dy)
                                onRegionChange(adjusted)
                            }
                            onRegionChange(adjusted)
                        }
                    }
                },
        ) {
            AsyncImage(
                model = model,
                contentDescription = photo.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
            Canvas(Modifier.fillMaxSize()) {
                val layout = RegionCrop.fit(
                    size.width,
                    size.height,
                    displayedWidth,
                    displayedHeight,
                ) ?: return@Canvas
                val rect = region ?: return@Canvas
                val left = layout.left + rect.left * layout.width
                val top = layout.top + rect.top * layout.height
                val right = left + rect.width * layout.width
                val bottom = top + rect.height * layout.height
                val dim = Color.Black.copy(alpha = 0.58f)
                drawRect(dim, Offset(0f, 0f), Size(size.width, top))
                drawRect(dim, Offset(0f, bottom), Size(size.width, size.height - bottom))
                drawRect(dim, Offset(0f, top), Size(left, bottom - top))
                drawRect(dim, Offset(right, top), Size(size.width - right, bottom - top))
                drawRegionRect(
                    layout = layout,
                    rect = rect,
                    strokeWidth = stroke,
                )
                if (!busy) {
                    val half = handleSizePx * 0.5f
                    val midX = (left + right) * 0.5f
                    val midY = (top + bottom) * 0.5f
                    val handles = listOf(
                        left to top, midX to top, right to top,
                        right to midY, right to bottom, midX to bottom,
                        left to bottom, left to midY,
                    )
                    val handleShape = CornerRadius(3f, 3f)
                    for ((hx, hy) in handles) {
                        val corner = Offset(hx - half, hy - half)
                        val size = Size(handleSizePx, handleSizePx)
                        drawRoundRect(Color.White, corner, size, handleShape)
                        drawRoundRect(
                            ViewerAccent,
                            corner,
                            size,
                            handleShape,
                            style = Stroke(width = stroke),
                        )
                    }
                }
            }
        }
        RegionSelectBar(
            busy = busy,
            canSearch = region?.valid == true && !busy,
            onClear = onClear,
            onSearch = onSearch,
            onCancel = onCancel,
        )
    }
}

@Composable
private fun RegionSelectBar(
    busy: Boolean,
    canSearch: Boolean,
    onClear: () -> Unit,
    onSearch: () -> Unit,
    onCancel: () -> Unit,
) {
    Surface(color = ViewerChrome) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Text(
                stringResource(R.string.region_select_hint),
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.86f),
                modifier = Modifier.padding(bottom = 6.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onCancel, enabled = !busy) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.action_cancel))
                }
                TextButton(onClick = onClear, enabled = !busy && canSearch) {
                    Text(stringResource(R.string.region_select_clear))
                }
                Spacer(Modifier.weight(1f))
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp).padding(end = 12.dp),
                        strokeWidth = 2.dp,
                        color = ViewerAccent,
                    )
                } else {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (canSearch) ViewerAccent else ViewerAccent.copy(alpha = 0.4f),
                        modifier = Modifier
                            .height(40.dp)
                            .clickable(enabled = canSearch, onClick = onSearch),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Default.ImageSearch,
                                contentDescription = null,
                                tint = ViewerBackdrop,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                stringResource(R.string.region_select_search),
                                style = MaterialTheme.typography.labelLarge,
                                color = ViewerBackdrop,
                            )
                        }
                    }
                }
            }
        }
    }
}
