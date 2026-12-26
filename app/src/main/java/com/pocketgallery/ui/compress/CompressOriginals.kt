package com.pocketgallery.ui.compress

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketgallery.R
import com.pocketgallery.data.compress.OriginalsSummary
import com.pocketgallery.ui.common.Format
import com.pocketgallery.ui.common.SettingsCard
import com.pocketgallery.ui.common.SettingsRow
import com.pocketgallery.ui.common.TrailingChevron

@Composable
internal fun OriginalsCard(
    originals: OriginalsSummary?,
    onRelease: () -> Unit,
    onOpenOriginals: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val hasOriginals = originals != null && originals.count > 0
    SettingsCard {
        Column(Modifier.fillMaxWidth()) {
            SettingsRow(
                icon = Icons.Default.Restore,
                title = stringResource(R.string.compress_originals_title),
                subtitle = when {
                    originals == null -> null
                    originals.count > 0 -> stringResource(
                        R.string.compress_originals_meta,
                        Format.count(originals.count),
                        Format.bytes(originals.bytes),
                    )
                    else -> stringResource(R.string.compress_originals_empty)
                },
                trailing = if (hasOriginals) {
                    { TrailingChevron() }
                } else {
                    null
                },
                onClick = if (hasOriginals) onOpenOriginals else null,
            )
            if (hasOriginals && originals != null) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 65.dp)
                        .height(1.dp)
                        .background(scheme.surfaceVariant),
                )
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Text(
                        stringResource(R.string.compress_originals_note),
                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                        color = scheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = onRelease,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp),
                        shape = RoundedCornerShape(22.dp),
                        border = BorderStroke(1.dp, scheme.error.copy(alpha = 0.5f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = scheme.error),
                        contentPadding = PaddingValues(horizontal = 14.dp),
                    ) {
                        Text(
                            stringResource(
                                R.string.compress_hub_release,
                                Format.bytes(originals.bytes),
                            ),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.compress_release_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/**
 * Deliberate, clearly labelled exit to Photos: one settings-style row in its
 * own section below the compression options, far from the primary buttons.
 */
@Composable
internal fun HandPickCard(onChoosePhotos: () -> Unit) {
    SettingsCard {
        SettingsRow(
            icon = Icons.Default.PhotoLibrary,
            title = stringResource(R.string.compress_handpick_title),
            subtitle = stringResource(R.string.compress_handpick_subtitle),
            trailing = { TrailingChevron() },
            onClick = onChoosePhotos,
        )
    }
}
