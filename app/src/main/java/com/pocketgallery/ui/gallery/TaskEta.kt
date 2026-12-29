package com.pocketgallery.ui.gallery

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.pocketgallery.ui.gallery.GalleryViewModel.TaskProgress

/** Number of recent photo completions used for the remaining-time rate. */
internal const val RECENT_ETA_WINDOW = 10

internal data class TaskEtaSample(val done: Int, val atMs: Long)

internal data class TaskEtaState(
    val total: Int,
    val samples: List<TaskEtaSample>,
)

/**
 * Records a progress observation, keeping at most [window] recent completions.
 * The earliest retained sample stays as the rate baseline, so a slow outlier
 * eventually drops out instead of skewing the estimate for the whole task.
 */
internal fun recordTaskEta(
    previous: TaskEtaState?,
    done: Int,
    total: Int,
    nowMs: Long,
    window: Int = RECENT_ETA_WINDOW,
): TaskEtaState {
    val samples = when {
        previous == null || previous.total != total || previous.samples.isEmpty() ->
            listOf(TaskEtaSample(done, nowMs))
        done < previous.samples.last().done ->
            listOf(TaskEtaSample(done, nowMs))
        done > previous.samples.last().done ->
            (previous.samples + TaskEtaSample(done, nowMs)).trimRecent(window)
        else -> previous.samples
    }
    return TaskEtaState(total, samples)
}

private fun List<TaskEtaSample>.trimRecent(window: Int): List<TaskEtaSample> {
    var start = 0
    while (start < size - 2 && last().done - this[start].done > window) {
        start++
    }
    return if (start == 0) this else subList(start, size)
}

/**
 * Remaining time from the recent photo completion rate. Returns null until at
 * least two recent completions provide a non-zero interval.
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
    if (doneDelta < 2 || elapsedMs <= 0L) return null
    return (elapsedMs.toDouble() / doneDelta.toDouble() * remaining.toDouble()).toLong()
}

/** Tracks one run's recent completion rate and reports a stable ETA. */
@Composable
internal fun rememberTaskEtaMs(progress: TaskProgress?): Long? {
    var state by remember { mutableStateOf<TaskEtaState?>(null) }
    val current = progress
    LaunchedEffect(current?.total, current?.done, current == null) {
        state = if (current == null) {
            null
        } else {
            recordTaskEta(state, current.done, current.total, SystemClock.elapsedRealtime())
        }
    }
    val snapshot = state ?: return null
    val latest = current ?: return null
    if (snapshot.total != latest.total) return null
    return estimateRemainingMs(
        state = snapshot,
        done = latest.done,
        remaining = latest.total - latest.done,
    )
}

internal fun formatEta(ms: Long): String {
    val totalMinutes = (ms / 60_000L).coerceAtLeast(1)
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"
}
