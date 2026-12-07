package com.pocketgallery.data.settings

/**
 * A slot in the photo viewer's bottom action bar. The bar renders one button
 * per slot (some slots are hidden when they do not apply to the current
 * photo); the user controls the slot order from Settings.
 */
enum class ViewerAction(val id: String) {
    NEIGHBORS("neighbors"),
    SIMILAR("similar"),
    TEXT("text"),
    /** Compress, or restore/discard when an original copy exists. */
    PROCESS("process"),
    ARCHIVE("archive"),
    INFO("info");

    companion object {
        /** Photo info is last: it is read-only and used less than the actions. */
        val DEFAULT_ORDER = listOf(NEIGHBORS, SIMILAR, TEXT, PROCESS, ARCHIVE, INFO)

        /**
         * Accept known ids in the saved order once each, append any missing
         * actions in [DEFAULT_ORDER], and ignore unknown ids. This keeps old
         * preferences valid when actions are added, removed or renamed.
         */
        fun sanitize(ids: List<String>): List<ViewerAction> {
            val result = mutableListOf<ViewerAction>()
            for (id in ids) {
                val action = entries.firstOrNull { it.id == id } ?: continue
                if (action !in result) result += action
            }
            for (action in DEFAULT_ORDER) {
                if (action !in result) result += action
            }
            return result
        }

        /** Move [action] one slot toward the end (or the start); edges stay put. */
        fun move(
            order: List<ViewerAction>,
            action: ViewerAction,
            towardEnd: Boolean,
        ): List<ViewerAction> {
            val clean = sanitize(order.map { it.id })
            val from = clean.indexOf(action)
            val to = if (towardEnd) from + 1 else from - 1
            if (from < 0 || to !in clean.indices) return clean
            return clean.toMutableList().apply { add(to, removeAt(from)) }
        }
    }
}
