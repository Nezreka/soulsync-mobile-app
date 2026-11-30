package net.ssync.player

/**
 * how well a title matches what was typed. the search screen sorts every
 * row by it and picks the top result from it: a row kept in catalogue order
 * put "The Animatrix" first for "the matrix", and the top result then lost to
 * a live channel of the same name.
 */
object SearchRank {
    // "The Floor (US)", "Dune (2021)": the bracket is not part of what you type
    private val TRAILING_BRACKET = Regex("""\s*\([^)]*\)\s*$""")

    fun score(title: String?, query: String): Int {
        val q = query.trim().lowercase()
        if (q.isEmpty() || title.isNullOrBlank()) return 0
        val low = title.lowercase().replace(TRAILING_BRACKET, "").trim()
        return when {
            low == q -> 100
            low.startsWith(q) -> 85
            low.split(" ").any { it.startsWith(q) } -> 70
            low.contains(q) -> 50
            else -> 0
        }
    }

    /** best match first; equal matches keep their order (shorter titles first, so "Dune" before "Dune: Part Two") */
    fun <T> rank(items: List<T>, query: String, title: (T) -> String?): List<T> =
        items.withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<T>> { score(title(it.value), query) }
                    .thenBy { title(it.value)?.length ?: Int.MAX_VALUE }
                    .thenBy { it.index },
            )
            .map { it.value }
}
