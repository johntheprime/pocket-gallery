package com.pocketgallery.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import com.pocketgallery.R
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.ui.gallery.photoUri

/**
 * Side-by-side (landscape) or stacked (portrait) comparison of the similar
 * search's source photo and the currently opened result, so the user can
 * judge the match without leaving the result. Back returns to the result.
 */
@Composable
fun OriginalCompareScreen(
    original: PhotoEntity,
    result: PhotoEntity,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize().background(ViewerBackdrop)) {
        Column(Modifier.fillMaxSize()) {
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
                    Text(
                        stringResource(R.string.compare_original_title),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Medium,
                        ),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
            BoxWithConstraints(
                Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 16.dp),
            ) {
                val sideBySide = ViewerControls.compareSideBySide(
                    constraints.maxWidth,
                    constraints.maxHeight,
                )
                if (sideBySide) {
                    Row(
                        Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ComparePane(
                            photo = original,
                            label = stringResource(R.string.compare_original_label),
                            labelColor = ViewerAccent,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                        ComparePane(
                            photo = result,
                            label = stringResource(R.string.compare_result_label),
                            labelColor = Color.White,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                } else {
                    Column(
                        Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ComparePane(
                            photo = original,
                            label = stringResource(R.string.compare_original_label),
                            labelColor = ViewerAccent,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                        ComparePane(
                            photo = result,
                            label = stringResource(R.string.compare_result_label),
                            labelColor = Color.White,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ComparePane(
    photo: PhotoEntity,
    label: String,
    labelColor: Color,
    modifier: Modifier = Modifier,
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
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier
            .clip(shape)
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), shape),
    ) {
        AsyncImage(
            model = model,
            contentDescription = label,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().padding(8.dp),
        )
        Surface(
            shape = RoundedCornerShape(50),
            color = Color.Black.copy(alpha = 0.58f),
            modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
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
