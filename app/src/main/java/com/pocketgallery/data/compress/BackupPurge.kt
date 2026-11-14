package com.pocketgallery.data.compress

import java.io.File

/**
 * Backup originals live in the app-private `filesDir/originals/` and are
 * purged after the configured number of days (locked decision).
 */
object BackupPurge {

    fun cutoffMs(nowMs: Long, retentionDays: Int): Long =
        nowMs - retentionDays.toLong() * 24L * 60L * 60L * 1000L

    fun shouldPurge(file: File, cutoffMs: Long): Boolean = file.lastModified() < cutoffMs

    /** @return number of backup files removed. */
    fun purge(dir: File, cutoffMs: Long): Int {
        val files = dir.listFiles() ?: return 0
        var removed = 0
        for (file in files) {
            if (file.isFile && shouldPurge(file, cutoffMs)) {
                if (file.delete()) removed++
            }
        }
        return removed
    }
}
