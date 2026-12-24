package com.pocketgallery.ui.search

/**
 * Background indexing work that can still add to the search index while the
 * Search screen is open. Results refresh automatically as each job commits, so
 * the UI only needs to show that the index is still growing.
 */
data class SearchIndexing(
    val syncing: Boolean = false,
    val ocr: Boolean = false,
    val embedding: Boolean = false,
    val objects: Boolean = false,
) {
    val active: Boolean get() = syncing || ocr || embedding || objects
}
