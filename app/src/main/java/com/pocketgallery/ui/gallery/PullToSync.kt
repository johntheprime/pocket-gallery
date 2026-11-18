package com.pocketgallery.ui.gallery

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp

/**
 * Pull-to-sync for the gallery grid: dragging down while already at the top
 * accumulates a resisted distance; releasing past the threshold starts an
 * incremental sync (even when nothing changed — the result says "up to date").
 */
object PullToSync {
    /** Released beyond this distance → sync. */
    const val THRESHOLD = 72f

    /** Maximum tracked distance so the indicator cannot run away. */
    const val MAX_PULL = 160f

    /** Resisted pull distance after another finger delta. */
    fun next(current: Float, delta: Float): Float =
        (current + delta * 0.5f).coerceIn(0f, MAX_PULL)

    fun reached(pull: Float): Boolean = pull >= THRESHOLD
}

class PullToSyncState {
    var pull by mutableFloatStateOf(0f)
        internal set

    internal fun add(delta: Float) {
        pull = PullToSync.next(pull, delta)
    }

    internal fun reset() {
        pull = 0f
    }
}

@Composable
fun rememberPullToSyncState(): PullToSyncState = remember { PullToSyncState() }

fun Modifier.pullToSync(
    state: PullToSyncState,
    onRefresh: () -> Unit,
): Modifier = nestedScroll(object : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.Drag) return Offset.Zero
        // Any upward drag first unwinds the pull before scrolling the grid.
        if (available.y < 0f && state.pull > 0f) {
            val consumed = maxOf(available.y, -state.pull)
            state.pull += consumed
            return Offset(0f, consumed)
        }
        return Offset.Zero
    }

    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset {
        if (source != NestedScrollSource.Drag || available.y <= 0f) return Offset.Zero
        state.add(available.y)
        return Offset(0f, available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (PullToSync.reached(state.pull)) onRefresh()
        state.reset()
        return Velocity.Zero
    }
})

/** Small determinate indicator while pulling; spinner while a sync runs. */
@Composable
fun PullToSyncIndicator(
    pull: Float,
    syncing: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!syncing && pull <= 0f) return
    Box(modifier.size(40.dp), contentAlignment = Alignment.Center) {
        if (syncing) {
            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
        } else {
            CircularProgressIndicator(
                progress = (pull / PullToSync.THRESHOLD).coerceIn(0f, 1f),
                modifier = Modifier.size(22.dp),
                strokeWidth = 2.dp,
                color = if (PullToSync.reached(pull)) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}
