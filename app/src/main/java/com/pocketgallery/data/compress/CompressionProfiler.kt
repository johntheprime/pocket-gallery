package com.pocketgallery.data.compress

import android.util.Log
import com.pocketgallery.BuildConfig

/**
 * Per-phase timing for the compression hot path. Debug builds only: emits one
 * logcat line per photo under the `CompressPerf` tag, e.g.
 *
 *   adb logcat -s CompressPerf
 *
 * Release builds compile the timing away (the inline helpers just run the
 * block), so shipped APKs pay no runtime cost.
 */
internal class CompressionProfiler(private val name: String) {
    internal class Stat {
        internal var nanos: Long = 0
        internal var count: Int = 0
    }

    internal val stats = LinkedHashMap<String, Stat>()
    private val startedAt = System.nanoTime()

    internal inline fun <T> time(label: String, block: () -> T): T {
        if (!ENABLED) return block()
        val t0 = System.nanoTime()
        try {
            return block()
        } finally {
            add(label, System.nanoTime() - t0)
        }
    }

    /** Record a pre-measured duration (for suspend calls that cannot use [time]). */
    internal fun record(label: String, nanos: Long) {
        if (ENABLED) add(label, nanos)
    }

    internal fun add(label: String, nanos: Long) {
        val s = stats.getOrPut(label) { Stat() }
        s.nanos += nanos
        s.count++
    }

    internal fun logTotal() {
        if (!ENABLED) return
        val total = System.nanoTime() - startedAt
        val sb = StringBuilder(name).append(" total=").append(ms(total)).append("ms")
        for ((label, s) in stats) {
            sb.append(" | ").append(label).append('=').append(ms(s.nanos)).append("ms")
            if (s.count > 1) sb.append('x').append(s.count)
        }
        Log.d(TAG, sb.toString())
    }

    internal companion object {
        internal const val TAG = "CompressPerf"
        internal val ENABLED: Boolean = BuildConfig.DEBUG || BuildConfig.ENABLE_COMPRESS_PROFILING
        internal fun ms(nanos: Long): Long = nanos / 1_000_000L
    }
}
