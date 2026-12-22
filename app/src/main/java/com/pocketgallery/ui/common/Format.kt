package com.pocketgallery.ui.common

import java.util.Locale

/**
 * Human-friendly size formatting shared by every surface: thousands
 * separators, KB → MB → GB rollover once the value passes 1024.
 */
object Format {

    fun bytes(bytes: Long): String {
        if (bytes <= 0L) return "0 KB"
        if (bytes < 1024L) return "${grouped(bytes)} B"
        val kb = bytes / 1024L
        if (bytes < 1024L * 1024L) return "${grouped(kb)} KB"
        val mb = bytes / (1024.0 * 1024.0)
        if (mb < 1023.95 && bytes < 1024L * 1024L * 1024L) {
            return String.format(Locale.US, "%,.1f MB", mb)
        }
        val gb = bytes / (1024.0 * 1024.0 * 1024.0)
        return if (gb >= 10.0) {
            String.format(Locale.US, "%,.1f GB", gb)
        } else {
            String.format(Locale.US, "%,.2f GB", gb)
        }
    }

    /** Count with thousands separators, e.g. 21,210. */
    fun count(value: Int): String = String.format(Locale.US, "%,d", value)

    fun count(value: Long): String = String.format(Locale.US, "%,d", value)

    /** Format a kilobyte value (passes through the same MB/GB rollover). */
    fun kb(kb: Long): String = bytes(kb.coerceAtLeast(0L) * 1024L)

    private fun grouped(value: Long): String = String.format(Locale.US, "%,d", value)
}
