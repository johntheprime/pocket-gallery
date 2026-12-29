package com.pocketgallery.data.embedding

/**
 * Worker sizing for the semantic-index batch.
 *
 * The scan shares one ONNX session and runs each worker call single-threaded,
 * so throughput scales with the number of concurrent calls rather than with
 * per-call threads. One extra worker per core keeps all cores busy while the
 * others are decoding JPEGs or writing rows. Memory stays bounded by a single
 * copy of the model weights; only per-call activations scale with the pool,
 * so low-RAM devices get a smaller cap.
 */
object EmbeddingConcurrency {

    /** Ceiling for the shared-session worker pool. */
    const val MAX_WORKERS = 8

    /** Intra-op threads per scan worker; concurrency comes from the pool. */
    const val SCAN_INTRA_OP_THREADS = 1

    fun scanWorkers(cores: Int, lowRam: Boolean, totalRamMb: Long): Int {
        if (cores <= 1) return 1
        val cap = when {
            lowRam -> 2
            totalRamMb in 1 until 3_072 -> 2
            totalRamMb in 1 until 4_096 -> 4
            totalRamMb in 1 until 6_144 -> 6
            else -> MAX_WORKERS
        }
        return (cores + 1).coerceIn(1, cap)
    }
}
