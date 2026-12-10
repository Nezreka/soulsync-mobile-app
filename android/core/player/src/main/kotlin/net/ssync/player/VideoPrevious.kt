package net.ssync.player

/**
 * the player's previous button, the way every remote does it: a few seconds
 * in, it goes back to the start of this one; at the start, it goes to the one
 * before. "the one before" is what played before it in this session, or for
 * an episode played on its own, the owned episode before it in the show.
 */
object VideoPrevious {
    /** past this, previous starts this one over instead (ms) */
    const val RESTART_AFTER_MS = 5_000L

    /** how many played videos are kept to step back through */
    const val HISTORY_MAX = 30

    fun restartsInstead(positionMs: Long): Boolean = positionMs > RESTART_AFTER_MS

    /** a played video joins the history, newest last, oldest dropped past the cap */
    fun <T> pushed(history: List<T>, played: T, max: Int = HISTORY_MAX): List<T> =
        (history + played).takeLast(max.coerceAtLeast(1))

    /** an episode's place in its show: season and number */
    data class EpisodeRef(val id: Int, val season: Int, val episode: Int)

    /**
     * the owned episode just before (season, episode). specials (season 0)
     * only count when one is playing, like the server's up next.
     */
    fun episodeBefore(owned: List<EpisodeRef>, season: Int, episode: Int): EpisodeRef? {
        val pool = if (season == 0) owned else owned.filter { it.season > 0 }
        return pool
            .filter { it.season < season || (it.season == season && it.episode < episode) }
            .maxWithOrNull(compareBy<EpisodeRef>({ it.season }, { it.episode }))
    }

    /** the owned episodes of a show page, flattened */
    fun ownedEpisodes(detail: ShowDetail): List<EpisodeRef> =
        detail.seasons.flatMap { s ->
            s.episodes.filter { it.owned }.map { EpisodeRef(it.id, s.seasonNumber, it.episodeNumber) }
        }
}
