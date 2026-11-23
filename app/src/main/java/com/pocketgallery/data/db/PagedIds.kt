package com.pocketgallery.data.db

/**
 * Loads ids from a Room `LIMIT/OFFSET` query without ever materialising a huge
 * `SELECT *` cursor. A CursorWindow overflowed at roughly 1,600 full
 * PhotoEntity rows on the test device; id-only pages of 900 stay far below the
 * limit, and the caller reloads the matching rows with chunked `IN (...)`.
 */
object PagedIds {

    const val PAGE_SIZE = 900

    suspend fun load(
        pageSize: Int = PAGE_SIZE,
        fetchPage: suspend (limit: Int, offset: Int) -> List<Long>,
    ): List<Long> {
        require(pageSize > 0) { "pageSize must be positive" }
        val ids = ArrayList<Long>()
        var offset = 0
        while (true) {
            val page = fetchPage(pageSize, offset)
            ids.addAll(page)
            if (page.size < pageSize) break
            offset += page.size
        }
        return ids
    }
}
