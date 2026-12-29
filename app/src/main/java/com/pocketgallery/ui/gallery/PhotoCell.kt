package com.pocketgallery.ui.gallery

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import com.pocketgallery.R
import com.pocketgallery.data.db.entity.PhotoEntity

fun photoUri(photo: PhotoEntity): android.net.Uri =
    android.content.ContentUris.withAppendedId(
        android.provider.MediaStore.Files.getContentUri(
            android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY,
        ),
        photo.id,
    )

/** Shared square thumbnail; optional long-press enables selection mode. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PhotoCell(
    photo: PhotoEntity,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    /** False lets a parent pointer layer own all taps (gallery grid). */
    clickable: Boolean = true,
    modifier: Modifier = Modifier,
    /** Decode target for the thumbnail (cell width in px); 0 = unconstrained. */
    thumbSizePx: Int = 0,
    /** Semantic similarity (0..100) to show as a corner badge, or null. */
    scorePercent: Int? = null,
    /** Optional filename label painted on top of the thumbnail (search results). */
    label: String? = null,
    labelSizeSp: Float = 12f,
    labelColor: Color = Color.White,
) {
    val borderColor = MaterialTheme.colorScheme.primary
    Box(
        modifier
            .padding(1.dp)
            .aspectRatio(1f)
            .clip(RoundedCornerShape(6.dp))
            .then(
                when {
                    onLongClick != null ->
                        Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
                    clickable -> Modifier.clickable(onClick = onClick)
                    else -> Modifier
                },
            )
            .then(
                if (selected) {
                    Modifier.border(3.dp, borderColor, RoundedCornerShape(6.dp))
                } else {
                    Modifier
                },
            ),
    ) {
        val context = LocalContext.current
        // Building the request once per photo/size keeps scrolling cheap; a
        // small decode target is what keeps the 8-column grid smooth.
        val model = remember(photo.id, photo.sizeBytes, thumbSizePx) {
            ImageRequest.Builder(context)
                .data(photoUri(photo))
                .apply {
                    if (thumbSizePx > 0) size(thumbSizePx)
                    setParameter("v", photo.sizeBytes.toString())
                    if (photo.isVideo) decoderFactory(VideoFrameDecoder.Factory())
                }
                .build()
        }
        // Placeholder tint paints instantly while the decode is in flight, so
        // cells appear top-down instead of popping in at random.
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant))
        AsyncImage(
            model = model,
            contentDescription = photo.displayName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (!label.isNullOrEmpty()) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .padding(4.dp),
            ) {
                Text(
                    text = label,
                    color = labelColor,
                    fontSize = labelSizeSp.sp,
                    lineHeight = (labelSizeSp + 2f).sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .background(
                            MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f),
                            RoundedCornerShape(4.dp),
                        )
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
        }
        if (photo.isVideo) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .background(
                        MaterialTheme.colorScheme.scrim.copy(alpha = 0.6f),
                        CircleShape,
                    )
                    .padding(3.dp),
            ) {
                Icon(
                    Icons.Default.PlayArrow,
                    contentDescription = stringResource(R.string.video_badge),
                    tint = MaterialTheme.colorScheme.inverseOnSurface,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
        if (photo.compressedAtMs != null && !photo.isVideo) {
            Box(
                Modifier
                    // The similarity score owns the bottom-right corner when
                    // present, so the compression mark moves up.
                    .align(if (scorePercent != null) Alignment.TopEnd else Alignment.BottomEnd)
                    .padding(6.dp)
                    .background(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                        CircleShape,
                    )
                    .padding(3.dp),
            ) {
                Icon(
                    Icons.Default.Compress,
                    contentDescription = stringResource(R.string.compressed_badge),
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
        if (scorePercent != null) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .background(
                        MaterialTheme.colorScheme.scrim.copy(alpha = 0.72f),
                        RoundedCornerShape(10.dp),
                    )
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = stringResource(R.string.similar_result_score, scorePercent),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                )
            }
        }
        if (selected) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}
