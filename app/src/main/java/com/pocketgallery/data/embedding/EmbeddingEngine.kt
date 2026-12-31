package com.pocketgallery.data.embedding

import android.content.Context
import android.net.Uri

/** Result of an image embedding. [vector] is L2-normalized. */
data class EmbeddingResult(
    val vector: FloatArray,
    val dim: Int,
    val modelVersion: String,
    val modelGeneration: Long = 0L,
)

/** Combined single-decode indexing output: global CLIP vector plus optional shape sidecar. */
data class ImageIndexOutput(
    val embedding: EmbeddingResult,
    val shape: ShapeDescriptor.ShapeFeature? = null,
    /**
     * Second CLIP pass restricted to the foreground ROI of [shape] (same model
     * and preprocessing as the global vector), or null when the photo has no
     * localized foreground. Purely a similarity reranking signal — semantic
     * text search keeps using [embedding].
     */
    val roiEmbedding: EmbeddingResult? = null,
    /** EXIF-upright decoded dimensions, for mapping viewer overlays to the same frame. */
    val uprightWidth: Int = 0,
    val uprightHeight: Int = 0,
)

/**
 * Offline image/text embedding engine (MobileCLIP).
 *
 * Implementations must be safe to close; [newSession] returns an independent
 * engine instance for parallel workers. Engines whose underlying runtime
 * supports concurrent runs (ONNX Runtime sessions do) override
 * [supportsConcurrentRuns] so a batch can share one session (and one copy of
 * the model weights) across its workers.
 */
interface EmbeddingEngine {
    /** e.g. "mobileclip-s0-136-v8" — stored per row for lazy re-encode on upgrade. */
    val modelVersion: String
    val dim: Int

    /** Sidecar shape descriptor version emitted by [embedImageWithShape], or null if unsupported. */
    val shapeFeatureVersion: String? get() = null

    /** Monotonic generation counter incremented atomically whenever model files are swapped or reset. */
    val currentGeneration: Long get() = 0L

    /** True when [embedImage] / [embedImagePreprocessed] may run concurrently on one instance. */
    val supportsConcurrentRuns: Boolean get() = false

    /**
     * Derived identity of the model files + preprocessing/codec recipe. Empty
     * when the implementation has nothing to fingerprint (assets missing).
     */
    val fingerprint: String get() = ""

    /** True when the bundled model assets are present and usable. */
    fun isAvailable(): Boolean

    /** Embed a preprocessed NCHW RGB float buffer (1x3xHxW) of size 3*size*size. */
    suspend fun embedImagePreprocessed(rgbNchw: FloatArray, size: Int): EmbeddingResult

    /** Embed an image from a content Uri (decode + preprocess + encode). */
    suspend fun embedImage(context: Context, uri: Uri): EmbeddingResult

    /**
     * Single-decode extraction producing both the CLIP embedding and the
     * canonical shape sidecar without opening or decoding the image twice.
     */
    suspend fun embedImageWithShape(context: Context, uri: Uri): ImageIndexOutput =
        ImageIndexOutput(embedding = embedImage(context, uri), shape = null)

    /**
     * Embed a rectangular region of the EXIF-upright image for region-based
     * similarity search. [region] is normalized to the displayed image. Returns
     * null when the implementation cannot crop (e.g. unsupported media).
     */
    suspend fun embedImageRegion(
        context: Context,
        uri: Uri,
        region: RegionCrop.NormRect,
    ): ImageIndexOutput? = null

    /** Embed a natural-language query. */
    suspend fun embedText(text: String): EmbeddingResult

    /** Independent session for a parallel worker. Default: shared (single-thread use only). */
    fun newSession(): EmbeddingEngine = this

    fun close() = Unit
}
