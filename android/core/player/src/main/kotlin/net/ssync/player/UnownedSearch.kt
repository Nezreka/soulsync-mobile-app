package net.ssync.player

/** search's "Request" results: what tmdb has that the library doesn't */
object UnownedSearch {
    /** fewer letters than this, tmdb's answer is noise */
    const val MIN_QUERY = 2

    /** movies and shows not in the library, each once, in tmdb's order */
    fun missing(results: List<ExtraTitle>): List<ExtraTitle> =
        results
            .filter { it.kind == "movie" || it.kind == "show" }
            .filter { it.libraryId == null && it.tmdbId > 0 && it.title.isNotBlank() }
            .distinctBy { "${it.kind}:${it.tmdbId}" }

    /**
     * a title the device's own search already found (same tmdb id, same kind)
     * isn't missing, whatever the server stamped
     */
    fun notAlreadyFound(missing: List<ExtraTitle>, ownedMovieTmdb: Set<Int>, ownedShowTmdb: Set<Int>): List<ExtraTitle> =
        missing.filterNot {
            (it.kind == "movie" && it.tmdbId in ownedMovieTmdb) || (it.kind == "show" && it.tmdbId in ownedShowTmdb)
        }
}
