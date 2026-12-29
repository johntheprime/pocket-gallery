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

    /** Ids present in every condition's hit set; empty when there are none. */
    fun commonIds(idSets: List<Set<Long>>): Set<Long> {
        if (idSets.isEmpty()) return emptySet()
        val out = HashSet(idSets.first())
        for (i in 1 until idSets.size) {
            out.retainAll(idSets[i])
            if (out.isEmpty()) break
        }
        return out
    }

    /**
     * Mean confidence across conditions for ids scored by every condition,
     * ordered by score desc then id asc. Ids missing from any condition are
     * dropped so multi-condition object search still requires all conditions.
     */
    fun combineConfidence(perCondition: List<Map<Long, Float>>): List<Pair<Long, Float>> {
        if (perCondition.isEmpty()) return emptyList()
        val common = commonIds(perCondition.map { it.keys })
        if (common.isEmpty()) return emptyList()
        val scored = common.mapNotNull { id ->
            var sum = 0f
            for (scores in perCondition) {
                val score = scores[id] ?: return@mapNotNull null
                sum += score
            }
            id to sum / perCondition.size
        }
        return scored.sortedWith(
            compareByDescending<Pair<Long, Float>> { it.second }.thenBy { it.first },
        )
    }
}
