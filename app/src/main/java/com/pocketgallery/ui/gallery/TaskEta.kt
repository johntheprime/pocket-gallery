package com.pocketgallery.ui.gallery

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.pocketgallery.ui.gallery.GalleryViewModel.TaskProgress

/** Minimum number of recent photo completions in the rate window. */
internal const val RECENT_ETA_WINDOW = 10

/** Minimum wall-clock span (ms) of the rate window, so fast scans average over seconds. */
internal const val ETA_WINDOW_MS = 4_000L

/** Minimum elapsed span (ms) before an estimate is shown at all. */
internal const val ETA_MIN_SPAN_MS = 500L

/** Minimum interval (ms) between visible ETA text changes. */
internal const val ETA_REFRESH_MS = 5_000L

internal data class TaskEtaSample(val done: Int, val atMs: Long)

internal data class TaskEtaState(
    val total: Int,
    val samples: List<TaskEtaSample>,
)

/**
 * Records a progress observation, keeping a rate baseline that spans at least
 * [RECENT_ETA_WINDOW] completions and [ETA_WINDOW_MS] of wall time. At 50
 * photos/s that averages ~200 photos over 4 s instead of 10 photos over 0.2 s,
 * while a slow first photo still rolls out after 10 completions.
 */
internal fun recordTaskEta(
    previous: TaskEtaState?,
    done: Int,
    total: Int,
    nowMs: Long,
    window: Int = RECENT_ETA_WINDOW,
    windowMs: Long = ETA_WINDOW_MS,
): TaskEtaState {
    val samples = when {
        previous == null || previous.total != total || previous.samples.isEmpty() ->
            listOf(TaskEtaSample(done, nowMs))
        done < previous.samples.last().done ->
            listOf(TaskEtaSample(done, nowMs))
        done > previous.samples.last().done ->
            (previous.samples + TaskEtaSample(done, nowMs)).trimRecent(window, windowMs)
        else -> previous.samples
    }
    return TaskEtaState(total, samples)
}

private fun List<TaskEtaSample>.trimRecent(window: Int, windowMs: Long): List<TaskEtaSample> {
    val last = last()
    var start = 0
    while (start < size - 2 &&
        last.done - this[start].done >= window &&
        last.atMs - this[start].atMs > windowMs
    ) {
        start++
    }
    return if (start == 0) this else subList(start, size)
}

/**
 * Remaining time from the rolling completion rate. Returns null until the
 * window spans [ETA_MIN_SPAN_MS] and at least two completions.
 */
internal fun estimateRemainingMs(
    state: TaskEtaState,
    done: Int,
    remaining: Int,
): Long? {
    if (remaining <= 0 || state.samples.size < 2) return null
    val first = state.samples.first()
    val last = state.samples.last()
    if (last.done != done) return null
    val doneDelta = last.done - first.done
    val elapsedMs = last.atMs - first.atMs
    if (doneDelta < 2 || elapsedMs < ETA_MIN_SPAN_MS) return null
    return (elapsedMs.toDouble() / doneDelta.toDouble() * remaining.toDouble()).toLong()
}

/** Display state: holds the last shown estimate until [ETA_REFRESH_MS] passes. */
internal data class TaskEtaTracker(
    val state: TaskEtaState? = null,
    val shownMs: Long? = null,
    val shownAtMs: Long = 0L,
)

/**
 * Advances the sampling window and only lets the visible estimate change once
 * per [ETA_REFRESH_MS] (and only when its formatted text actually differs).
 */
internal fun updateTaskEtaTracker(
    previous: TaskEtaTracker,
    done: Int,
    total: Int,
    nowMs: Long,
): TaskEtaTracker {
    val state = recordTaskEta(previous.state, done, total, nowMs)
    val estimate = estimateRemainingMs(state, done, total - done)
    val shown = previous.shownMs
    val canRefresh = shown == null || nowMs - previous.shownAtMs >= ETA_REFRESH_MS
    val visibleChange = estimate != null && (shown == null || formatEta(estimate) != formatEta(shown))
    return when {
        estimate == null -> TaskEtaTracker(state, shown, previous.shownAtMs)
        visibleChange && canRefresh -> TaskEtaTracker(state, estimate, nowMs)
        else -> TaskEtaTracker(state, shown, previous.shownAtMs)
    }
}

/** Tracks one run's recent completion rate and reports a stable ETA. */
@Composable
internal fun rememberTaskEtaMs(progress: TaskProgress?): Long? {
    var tracker by remember { mutableStateOf(TaskEtaTracker()) }
    val current = progress
    LaunchedEffect(current?.total, current?.done, current == null) {
        tracker = if (current == null) {
            TaskEtaTracker()
        } else {
            updateTaskEtaTracker(
                previous = tracker,
                done = current.done,
                total = current.total,
                nowMs = SystemClock.elapsedRealtime(),
            )
        }
    }
    val snapshot = tracker.state ?: return null
    val latest = current ?: return null
    if (snapshot.total != latest.total) return null
    return tracker.shownMs
}

internal fun formatEta(ms: Long): String {
    val totalMinutes = (ms / 60_000L).coerceAtLeast(1)
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"
}
