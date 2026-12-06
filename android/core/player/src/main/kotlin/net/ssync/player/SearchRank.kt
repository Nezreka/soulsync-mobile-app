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

    /**
     * the score that picks the one top result across every kind. a short word
     * is an exact title for some small thing far more often than it's what you
     * meant: "toy" is an album and also the start of toy story. up to four
     * letters an exact title only counts as a start, so the film's lead (+3 for
     * video) settles it; from five letters an exact title is a real signal.
     */
    fun topScore(title: String?, query: String): Int {
        val s = score(title, query)
        return if (s == 100 && query.trim().length <= SHORT_QUERY) 85 else s
    }

    const val SHORT_QUERY = 4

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
