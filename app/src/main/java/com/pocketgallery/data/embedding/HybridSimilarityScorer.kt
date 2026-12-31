package com.pocketgallery.data.embedding

import kotlin.math.min

/**
 * Foreground-aware gated hybrid similarity scorer combining global MobileCLIP
 * semantic similarity with the offline canonical shape descriptor
 * ([ShapeDescriptor]) and the ROI color/texture descriptor
 * ([TextureDescriptor]).
 *
 * Calibrated on validation data (held-out verified in
 * `docs/reference/SIMILARITY-ACCURACY-BENCHMARK.md`):
 * - Only engages shape reranking when BOTH photos have a localized foreground
 *   object (`min(sourceFg, candidateFg) > FOREGROUND_FLOOR`) AND CLIP already
 *   places them in the same semantic neighborhood (`clipScore > CLIP_GATE`).
 * - Full-bleed landscapes and UI screenshots have low `foregroundConfidence` and
 *   fall back to pure CLIP similarity with zero regression.
 * - Missing shape sidecar rows (e.g. mid-upgrade backfill) gracefully fall back
 *   to pure CLIP similarity.
 * - Output remains bounded in `[0, 1]` and matches the existing UI band and
 *   threshold semantics (`SIMILAR_MIN_SCORE = 0.78`, `SIMILAR_EXPLORE_FLOOR = 0.50`).
 *
 * New channels cascade instead of re-normalizing: the shape blend runs exactly
 * as before, then the texture channel takes [MAX_TEXTURE_WEIGHT] of whatever
 * blend mass remains, and the ROI CLIP pass takes [MAX_ROI_WEIGHT] of what is
 * left after that — so adding a channel never silently rewrites the weights of
 * the shipped ones. When every ramp is fully open: 100% CLIP → 35% shape →
 * ~16% texture of the remaining mass → ~26% of what is left after that.
 */
object HybridSimilarityScorer {

    const val MAX_SHAPE_WEIGHT = 0.65f
    /** Shape weight in ignore-color ("black & white") mode; see [scoreShapePriority]. */
    const val SHAPE_PRIORITY_WEIGHT = 0.85f
    /**
     * Texture channel weight as a FRACTION of the blend mass remaining after
     * the shape step (see class doc). Color-agnostic scoring
     * ([scoreShapePriority]) never touches this channel.
     */
    const val MAX_TEXTURE_WEIGHT = 0.45f
    /**
     * ROI CLIP channel weight as a FRACTION of the blend mass remaining after
     * shape + texture (see class doc). Engages only when BOTH photos have an
     * indexed foreground-crop embedding.
     */
    const val MAX_ROI_WEIGHT = 0.60f
    const val CLIP_GATE = 0.55f
    const val CLIP_RAMP = 0.12f
    const val FOREGROUND_FLOOR = 0.50f
    const val FOREGROUND_RAMP = 0.25f
    const val MIN_RERANK_POOL = 64
    const val MAX_RERANK_POOL = 2048

    data class ScoreBreakdown(
        val clipScore: Float,
        val shapeScore: Float?,
        val textureScore: Float? = null,
        val roiClipScore: Float? = null,
        val pairForeground: Float,
        val effectiveShapeWeight: Float,
        val effectiveTextureWeight: Float = 0f,
        val effectiveRoiWeight: Float = 0f,
        val finalScore: Float,
    )

    fun scoreWithBreakdown(
        clipScore: Float,
        shapeScore: Float?,
        sourceForeground: Float,
        candidateForeground: Float,
        textureScore: Float? = null,
        roiClipScore: Float? = null,
        maxShapeWeight: Float = MAX_SHAPE_WEIGHT,
        maxTextureWeight: Float = MAX_TEXTURE_WEIGHT,
        maxRoiWeight: Float = MAX_ROI_WEIGHT,
        clipGate: Float = CLIP_GATE,
        clipRamp: Float = CLIP_RAMP,
        foregroundFloor: Float = FOREGROUND_FLOOR,
        foregroundRamp: Float = FOREGROUND_RAMP,
    ): ScoreBreakdown {
        val c = if (clipScore.isFinite()) clipScore.coerceIn(0f, 1f) else 0f
        val pairFg = min(
            if (sourceForeground.isFinite()) sourceForeground.coerceIn(0f, 1f) else 0f,
            if (candidateForeground.isFinite()) candidateForeground.coerceIn(0f, 1f) else 0f,
        )
        val rampClip = ((c - clipGate) / clipRamp).coerceIn(0f, 1f)
        val denomFg = foregroundRamp.coerceAtLeast(1e-4f)
        val rampFg = ((pairFg - foregroundFloor) / denomFg).coerceIn(0f, 1f)
        val ramps = rampClip * rampFg
        val t = textureScore?.takeIf { it.isFinite() }?.coerceIn(0f, 1f)
        val r = roiClipScore?.takeIf { it.isFinite() }?.coerceIn(0f, 1f)

        var blended = c
        var effShape = 0f
        var effTex = 0f
        var effRoi = 0f
        if (shapeScore != null && shapeScore.isFinite()) {
            val s = shapeScore.coerceIn(0f, 1f)
            effShape = (maxShapeWeight * ramps).coerceIn(0f, 1f)
            blended = ((1f - effShape) * blended + effShape * s).coerceIn(0f, 1f)
        }
        if (t != null) {
            // Texture votes with a fraction of whatever mass the earlier
            // steps left, scaled by the same clip/foreground gates.
            effTex = (maxTextureWeight * (1f - effShape) * ramps).coerceIn(0f, 1f)
            blended = ((1f - effTex) * blended + effTex * t).coerceIn(0f, 1f)
        }
        if (r != null) {
            // Object-centric CLIP reranks last so global semantics keep the
            // largest say over what the fine-grained channels may correct.
            effRoi = (maxRoiWeight * (1f - effShape - effTex) * ramps).coerceIn(0f, 1f)
            blended = ((1f - effRoi) * blended + effRoi * r).coerceIn(0f, 1f)
        }
        return ScoreBreakdown(
            clipScore = c,
            shapeScore = shapeScore?.takeIf { it.isFinite() }?.coerceIn(0f, 1f),
            textureScore = t,
            roiClipScore = r,
            pairForeground = pairFg,
            effectiveShapeWeight = effShape,
            effectiveTextureWeight = effTex,
            effectiveRoiWeight = effRoi,
            finalScore = blended,
        )
    }

    fun score(
        clipScore: Float,
        shapeScore: Float?,
        sourceForeground: Float,
        candidateForeground: Float,
        textureScore: Float? = null,
        roiClipScore: Float? = null,
    ): Float = scoreWithBreakdown(
        clipScore = clipScore,
        shapeScore = shapeScore,
        sourceForeground = sourceForeground,
        candidateForeground = candidateForeground,
        textureScore = textureScore,
        roiClipScore = roiClipScore,
    ).finalScore

    /**
     * Ignore-color ("black & white") scoring: when the user asks for matches
     * that do not hinge on tone, the stored canonical shape descriptor —
     * grayscale gradient-orientation histograms, inherently color-agnostic —
     * dominates the blend and the foreground gate is bypassed by the caller.
     * Falls back to the CLIP score when the candidate has no shape sidecar.
     */
    fun scoreShapePriority(clipScore: Float, shapeScore: Float?): Float {
        val c = if (clipScore.isFinite()) clipScore.coerceIn(0f, 1f) else 0f
        if (shapeScore == null || !shapeScore.isFinite()) return c
        val s = shapeScore.coerceIn(0f, 1f)
        val w = SHAPE_PRIORITY_WEIGHT
        return ((1f - w) * c + w * s).coerceIn(0f, 1f)
    }

    /**
     * Size of the stage-1 CLIP candidate pool fetched for stage-2 shape
     * reranking. Finite limits use a bounded 4x pool (`64..2048`) to keep
     * heap and SQLite reads O(K), while `Int.MAX_VALUE` (`ResultLimit.ALL`)
     * preserves the full "All" contract by streaming all candidates above
     * stage-1 floor and fetching shape sidecars in fixed-size SQL chunks.
     */
    fun rerankPoolSize(limit: Int): Int {
        if (limit <= 0) return 0
        if (limit == Int.MAX_VALUE) return Int.MAX_VALUE
        if (limit >= MAX_RERANK_POOL) return MAX_RERANK_POOL
        return (limit.toLong() * 4L)
            .coerceIn(MIN_RERANK_POOL.toLong(), MAX_RERANK_POOL.toLong())
            .toInt()
    }
}
