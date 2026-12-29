package com.pocketgallery.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketgallery.R
import com.pocketgallery.data.settings.SearchFileNameDisplay
import com.pocketgallery.ui.common.SettingsRow
import kotlin.math.roundToInt

/**
 * Filename overlay controls grouped into one coherent block: the master
 * toggle row plus, when enabled, a single inset card with a live badge preview,
 * the size slider and a 2×4 swatch grid (instead of three loose flat rows).
 */
@Composable
fun SearchFileNameSettingsSection(
    display: SearchFileNameDisplay,
    onToggle: (Boolean) -> Unit,
    onSizeChange: (Int) -> Unit,
    onColorSelect: (Long) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        SettingsRow(
            icon = Icons.Default.TextFields,
            title = stringResource(R.string.settings_search_filename_title),
            subtitle = stringResource(R.string.settings_search_filename_caption),
            trailing = {
                Switch(checked = display.enabled, onCheckedChange = null)
            },
            onClick = { onToggle(!display.enabled) },
            dividerAbove = true,
        )
        if (display.enabled) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = scheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            ) {
                Column(Modifier.padding(14.dp)) {
                    // Live preview of the badge over a photo-like backdrop.
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .width(116.dp)
                                .height(74.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0xFF6C8B98), Color(0xFF2F444E)),
                                    ),
                                )
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color.Black.copy(alpha = 0.55f),
                            ) {
                                Text(
                                    text = "IMG_0481.jpg",
                                    color = Color(display.colorArgb),
                                    fontSize = display.sizeSp.sp,
                                    lineHeight = (display.sizeSp + 2).sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                        Column(Modifier.padding(start = 14.dp)) {
                            Text(
                                stringResource(R.string.settings_filename_preview),
                                style = MaterialTheme.typography.titleSmall,
                                color = scheme.onSurface,
                            )
                            Text(
                                stringResource(R.string.settings_filename_preview_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    FilenameSizeControl(
                        sizeSp = display.sizeSp,
                        onSizeChange = onSizeChange,
                    )

                    Spacer(Modifier.height(10.dp))
                    Text(
                        stringResource(R.string.settings_search_filename_color_title),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = scheme.onSurface,
                    )
                    Spacer(Modifier.height(10.dp))
                    val presets = SearchFileNameDisplay.COLOR_PRESETS
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        presets.chunked(4).forEach { rowColors ->
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                rowColors.forEach { argb ->
                                    ColorSwatch(
                                        argb = argb,
                                        selected = SearchFileNameDisplay.sanitizeColor(display.colorArgb) == argb,
                                        onSelect = { onColorSelect(argb) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilenameSizeControl(sizeSp: Int, onSizeChange: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    var draft by remember(sizeSp) { mutableFloatStateOf(sizeSp.toFloat()) }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.settings_search_filename_size_title),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                stringResource(R.string.settings_search_filename_size_value, draft.roundToInt()),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = scheme.primary,
            )
        }
        Slider(
            value = draft,
            onValueChange = { draft = it },
            onValueChangeFinished = {
                val snapped = draft.roundToInt().coerceIn(
                    SearchFileNameDisplay.MIN_SIZE_SP,
                    SearchFileNameDisplay.MAX_SIZE_SP,
                )
                draft = snapped.toFloat()
                onSizeChange(snapped)
            },
            valueRange = SearchFileNameDisplay.MIN_SIZE_SP.toFloat()..SearchFileNameDisplay.MAX_SIZE_SP.toFloat(),
            steps = SearchFileNameDisplay.MAX_SIZE_SP - SearchFileNameDisplay.MIN_SIZE_SP - 1,
        )
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                stringResource(R.string.settings_search_filename_size_value, SearchFileNameDisplay.MIN_SIZE_SP),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
            Text(
                stringResource(R.string.settings_search_filename_size_value, SearchFileNameDisplay.MAX_SIZE_SP),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ColorSwatch(argb: Long, selected: Boolean, onSelect: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val color = Color(argb)
    val swatchLabel = stringResource(R.string.settings_search_filename_color_title) + " #" + argb.toString(16).takeLast(6)
    Box(
        modifier = modifier
            .height(44.dp)
            .semantics {
                this.selected = selected
                this.role = Role.RadioButton
                this.contentDescription = swatchLabel
            }
            .clickable(onClick = onSelect),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(color)
                .border(
                    width = if (selected) 2.5.dp else 1.dp,
                    color = if (selected) scheme.primary else scheme.outlineVariant,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                val luminance = (0.299 * ((argb shr 16) and 0xFF) +
                    0.587 * ((argb shr 8) and 0xFF) +
                    0.114 * (argb and 0xFF)) / 255.0
                Icon(
                    Icons.Default.Check,
                    contentDescription = null,
                    tint = if (luminance > 0.65) Color.Black else Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
