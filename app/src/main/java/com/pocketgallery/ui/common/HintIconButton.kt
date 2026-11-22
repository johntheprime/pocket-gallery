package com.pocketgallery.ui.common

import android.view.Gravity
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Icon button with a long-press hint (round 10). The action bar has many
 * icons; a long press explains the button instead of requiring the user to
 * remember every symbol.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HintIconButton(
    icon: ImageVector,
    hint: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    enabled: Boolean = true,
    buttonSize: Dp = 44.dp,
    iconSize: Dp = 24.dp,
) {
    val context = LocalContext.current
    Box(
        modifier
            .size(buttonSize)
            .clip(CircleShape)
            .combinedClickable(
                enabled = enabled,
                onClick = onClick,
                onLongClick = {
                    Toast.makeText(context, hint, Toast.LENGTH_SHORT).apply {
                        setGravity(
                            Gravity.TOP or Gravity.CENTER_HORIZONTAL,
                            0,
                            HintToastPlacement.topOffsetPx(context.resources.displayMetrics.density),
                        )
                    }.show()
                },
            )
            .semantics {
                contentDescription = hint
                role = Role.Button
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = hint, tint = tint, modifier = Modifier.size(iconSize))
    }
}
