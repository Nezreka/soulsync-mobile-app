package net.ssync.app.player

/**
 * the orders the library pages can ask the server for. keys are the server's
 * own (api/library_v2 + core/library2): an unknown key falls back to its default
 * there, so these must match. one pill cycles through them, easy on a remote.
 */
internal object MusicSorts {
    data class Option(val key: String, val label: String)

    val ALBUMS = listOf(
        Option("added", "Recently added"),
        Option("title", "A to Z"),
        Option("year_desc", "Newest first"),
        Option("year_asc", "Oldest first"),
    )
    val ARTISTS = listOf(
        Option("name", "A to Z"),
        Option("added", "Recently added"),
        Option("albums", "Most albums"),
        Option("tracks", "Most tracks"),
    )
    val SONGS = listOf(
        Option("title", "A to Z"),
        Option("recent", "Recently added"),
        Option("artist", "By artist"),
        Option("album", "By album"),
        Option("year", "Newest first"),
    )

    fun label(options: List<Option>, key: String): String =
        (options.firstOrNull { it.key == key } ?: options.first()).label

    /** the next order after [key], wrapping round; an unknown key starts over */
    fun next(options: List<Option>, key: String): String {
        val i = options.indexOfFirst { it.key == key }
        return options[(i + 1).mod(options.size)].key
    }
}
