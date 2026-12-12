package com.pocketgallery.data.search

/**
 * Splits fused search hits into the two result sections: photos the text
 * search matched, and photos only the semantic half ranked. Pure so the
 * ordering/dedupe rule is unit-testable without the repository or Room.
 */
object SearchSections {

    /**
     * Ids for the semantic-only section: [semanticIds] in the order the
     * semantic search produced them (score-descending), minus anything the
     * lexical search already matched and minus duplicates. Photos are never
     * shown twice, and an exact match stays in the exact section.
     */
    fun relatedIds(exactIds: Set<Long>, semanticIds: List<Long>): List<Long> {
        if (semanticIds.isEmpty()) return emptyList()
        val related = ArrayList<Long>(semanticIds.size)
        val seen = HashSet<Long>(semanticIds.size)
        for (id in semanticIds) {
            if (id in exactIds || !seen.add(id)) continue
            related.add(id)
        }
        return related
    }
}
