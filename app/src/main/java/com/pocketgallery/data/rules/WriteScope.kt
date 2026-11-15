package com.pocketgallery.data.rules

/**
 * Which dry-run plans need MediaStore write consent before executing.
 * Only compression writes into the original file; videos are read-only.
 */
object WriteScope {

    fun compressPhotoIds(plans: List<PlannedChange>): List<Long> =
        plans.asSequence()
            .filter { !it.photo.isVideo }
            .filter { RuleEngine.project(it.actions).compress }
            .map { it.photo.id }
            .distinct()
            .toList()
}
