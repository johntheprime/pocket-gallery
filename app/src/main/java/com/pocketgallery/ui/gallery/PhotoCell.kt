package com.pocketgallery.ui.gallery

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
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
    modifier: Modifier = Modifier,
) {
    val borderColor = MaterialTheme.colorScheme.primary
    Box(
        modifier
            .padding(1.dp)
            .aspectRatio(1f)
            .clip(RoundedCornerShape(6.dp))
            .then(
                if (onLongClick != null) {
                    Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
                } else {
                    Modifier.clickable(onClick = onClick)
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
        val builder = ImageRequest.Builder(LocalContext.current)
            .data(photoUri(photo))
            .setParameter("v", photo.sizeBytes.toString())
        if (photo.isVideo) builder.decoderFactory(VideoFrameDecoder.Factory())
        AsyncImage(
            model = builder.build(),
            contentDescription = photo.displayName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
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
                    .align(Alignment.BottomEnd)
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
