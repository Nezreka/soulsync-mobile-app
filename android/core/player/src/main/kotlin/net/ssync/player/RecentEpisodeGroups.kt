package net.ssync.player

/**
 * the recently added episodes row: one card a show, its newest episode, how
 * many landed, and the earliest of them to open on (to watch in order). the
 * server reaches back far enough for 50 shows (core/player/catalog.py)
 */
object RecentEpisodeGroups {
    const val MAX_CARDS = 50

    class Group(val episodes: List<CatalogRecentEpisode>) {
        val newest: CatalogRecentEpisode get() = episodes.first()

        /** the server's count when it carried fewer rows than landed */
        val count: Int get() = maxOf(episodes.size, newest.newInShow ?: 0)

        val earliest: CatalogRecentEpisode
            get() = episodes.minWith(compareBy({ it.seasonNumber }, { it.episodeNumber }))
    }

    /** newest show first, in the server's order */
    fun of(episodes: List<CatalogRecentEpisode>, max: Int = MAX_CARDS): List<Group> =
        episodes.groupBy { it.showId }.values.take(max).map { Group(it) }
}
