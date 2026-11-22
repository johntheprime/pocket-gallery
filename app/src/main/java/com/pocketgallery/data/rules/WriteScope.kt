package com.pocketgallery.data.rules

/**
 * Which dry-run plans need MediaStore write consent before executing.
 * Compression overwrites the original file; archiving moves the MediaStore row
 * into (or out of) the system album. Both need write access.
 */
object WriteScope {

    /** Plans that write into MediaStore at all. */
    fun writePhotoIds(plans: List<PlannedChange>): List<Long> =
        plans.asSequence()
            .filterNot { it.photo.isVideo } // videos stay read-only
            .filter { plan ->
                val projection = runCatching { RuleEngine.project(plan.actions) }.getOrNull()
                projection?.compress == true || projection?.archive == true
            }
            .map { it.photo.id }
            .distinct()
            .toList()

    /** Kept for callers that only care about in-place compression. */
    fun compressPhotoIds(plans: List<PlannedChange>): List<Long> =
        plans.asSequence()
            .filterNot { it.photo.isVideo }
            .filter { plan ->
                runCatching { RuleEngine.project(plan.actions) }.getOrNull()?.compress == true
            }
            .map { it.photo.id }
            .distinct()
            .toList()
}
