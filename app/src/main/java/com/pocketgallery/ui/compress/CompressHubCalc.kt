package com.pocketgallery.ui.compress

import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.ui.gallery.CompressEstimate
import com.pocketgallery.ui.gallery.CompressEstimator
import java.time.ZoneId

/** Derived compress-hub data computed from the current gallery and OCR stats. */
data class CompressHubResult(
    val candidates: List<PhotoEntity>,
    val months: List<CompressGroup>,
    val folders: List<CompressGroup>,
    val filter: CompressFilter,
    val matched: List<PhotoEntity>,
)

/**
 * Pure, off-main-thread hub calculation: eligibility, month/folder groups,
 * pruned effective filter and matched batch. Kept free of Android/Compose
 * types so both the ViewModel and unit tests share the exact same rules.
 */
object CompressHubCalc {

    fun compute(
        photos: List<PhotoEntity>,
        targetKb: Int,
        minChars: Int,
        stats: Map<Long, TextStats>,
        requested: CompressFilter?,
        zone: ZoneId = ZoneId.systemDefault(),
    ): CompressHubResult {
        val eligible = CompressCandidates.eligible(photos, targetKb)
        val months = CompressGroups.byMonth(eligible, zone)
        val folders = CompressGroups.byFolder(eligible)
        val monthKeys = months.mapTo(HashSet()) { it.key }
        val folderKeys = folders.mapTo(HashSet()) { it.key }
        val base = requested ?: CompressFilter(minChars = minChars)
        // Drop selections whose month/folder disappeared after compression so
        // a stale key can never pin the batch to an empty result.
        val filter = base.copy(
            months = base.months.filterTo(LinkedHashSet()) { it in monthKeys },
            folders = base.folders.filterTo(LinkedHashSet()) { it in folderKeys },
        )
        return CompressHubResult(
            candidates = eligible,
            months = months,
            folders = folders,
            filter = filter,
            matched = CompressBatch.match(eligible, stats, filter, zone),
        )
    }

    /**
     * Pure, off-main-thread estimate for a chosen batch. Uses a set lookup so
     * selecting many photos out of a large candidate list stays linear.
     */
    fun estimateBatch(
        candidates: List<PhotoEntity>,
        ids: Set<Long>,
        targetKb: Int,
    ): Pair<List<Long>, CompressEstimate> {
        val targetBytes = targetKb.coerceAtLeast(20) * 1024L
        val images = candidates.filter { it.id in ids }
            .filterNot { it.isVideo }
            .filter { it.compressedAtMs == null && it.sizeBytes > targetBytes }
        return images.map { it.id } to CompressEstimator.of(images, targetKb)
    }
}

/** Which region of the Compress hub should be on screen right now. */
enum class CompressPhase {
    /** A batch is running: only the progress card is shown. */
    Running,

    /** Static cards are visible; the first dynamic result is still pending. */
    Loading,

    /** First result loaded and candidates exist. */
    Ready,

    /** First result loaded with nothing left to compress. */
    AllDone,

    /** The last batch finished and the refresh confirmed no candidates remain. */
    Done,
}

/**
 * The "Compress all eligible" way row is only offered while no condition is
 * selected and there is something eligible to compress, so it can never be
 * mis-tapped next to a narrowed batch.
 */
fun showCompressAllWay(conditionsActive: Boolean, candidateCount: Int?): Boolean =
    !conditionsActive && (candidateCount == null || candidateCount > 0)

/**
 * Pure screen-phase policy: never show the "all done" empty state before the
 * first dynamic result has loaded, and keep stale candidates on screen while
 * a refresh is running instead of flashing a different card.
 */
fun compressPhase(
    running: Boolean,
    finished: Int?,
    loaded: Boolean,
    candidateCount: Int,
): CompressPhase = when {
    running -> CompressPhase.Running
    !loaded -> CompressPhase.Loading
    finished != null && candidateCount == 0 -> CompressPhase.Done
    candidateCount == 0 -> CompressPhase.AllDone
    else -> CompressPhase.Ready
}
