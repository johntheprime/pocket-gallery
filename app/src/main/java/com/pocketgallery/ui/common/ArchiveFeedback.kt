package com.pocketgallery.ui.common

import android.content.Context
import com.pocketgallery.R
import com.pocketgallery.data.GalleryRepository.ArchiveResult

/** Shared user-facing result for archive/unarchive from the grid and viewer. */
object ArchiveFeedback {

    fun message(
        context: Context,
        archived: Boolean,
        result: ArchiveResult,
    ): Pair<Int, List<Any>> {
        val verb = context.getString(if (archived) R.string.action_archive else R.string.action_unarchive)
        return when {
            result.updated == 0 -> R.string.archive_failed to listOf(verb)
            result.failed > 0 -> R.string.archive_partial to listOf(verb, result.failed)
            else -> R.string.archive_done to listOf(verb, result.updated, result.synced)
        }
    }

    fun failure(context: Context, archived: Boolean): Pair<Int, List<Any>> {
        val verb = context.getString(if (archived) R.string.action_archive else R.string.action_unarchive)
        return R.string.archive_failed to listOf(verb)
    }
}
