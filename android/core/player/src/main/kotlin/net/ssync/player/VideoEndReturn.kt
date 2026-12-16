package net.ssync.player

/**
 * a video that ends with nothing after it goes back to its page instead of
 * sitting on the last frame (the web's lib/end-return.ts, the roku's
 * pbEndReturn): an episode to its show on that season and episode, a movie
 * to its page, a youtube video to its channel on that video. the guide,
 * trailers, home videos and anything else just close, which leaves you on
 * the page you played it from. it waits a few seconds first, and a key or a
 * touch in that time holds it there (the stars and the card stay reachable).
 * something queued keeps up next as it was.
 */
object VideoEndReturn {
    /** how long the ended frame waits (web: RETURN_AFTER_S) */
    const val AFTER_MS = 10_000L

    sealed interface Page {
        data class Movie(val movieId: Int) : Page
        /** [season] and [episodeNumber] when the server said (episode context) */
        data class Show(val showId: Int, val season: Int?, val episodeNumber: Int?) : Page
        data class Channel(val channelId: String, val videoId: String) : Page
    }

    /**
     * does an ended video go back at all: nothing next, not the guide, not a
     * trailer, full screen (not the mini player, not picture in picture)
     */
    fun returns(hasNext: Boolean, live: Boolean, itemType: String, minimized: Boolean, inPip: Boolean): Boolean =
        !hasNext && !live && !minimized && !inPip && itemType != "trailer" && itemType != "commercial"

    /**
     * the wait ran out, nobody touched anything since it ended, and nothing
     * turned up next meanwhile (the server's up next can land late)
     */
    fun due(endedAtMs: Long, lastActivityMs: Long, nowMs: Long, hasNext: Boolean): Boolean =
        !hasNext && lastActivityMs < endedAtMs && nowMs - endedAtMs >= AFTER_MS

    /**
     * the name the countdown says: a movie's title, an episode's show (the
     * part of its subtitle before " • "), a youtube video's channel
     */
    fun pageName(itemType: String, title: String, subtitle: String): String? = when (itemType) {
        "movie" -> title.ifBlank { null }
        "episode" -> subtitle.takeIf { it.contains(" • ") }?.substringBefore(" • ")?.ifBlank { null }
        "youtube" -> subtitle.ifBlank { null }
        else -> null
    }

    /**
     * what the wait says ("Back to Lost in 7", "Closing in 7"), or null once
     * someone pressed or touched something since it ended (it stays) or
     * something turned up next (up next takes over)
     */
    fun countdownText(nowMs: Long, endedAtMs: Long, lastActivityMs: Long, name: String?, hasPage: Boolean, hasNext: Boolean): String? {
        if (hasNext || lastActivityMs >= endedAtMs) return null
        val left = ((AFTER_MS - (nowMs - endedAtMs) + 999L) / 1000L).coerceAtLeast(0L)
        return if (hasPage) "Back to ${name ?: "its page"} in $left" else "Closing in $left"
    }

    /** its page, or null to just close. [showId], [season], [episodeNumber]: the episode's context */
    fun page(
        itemType: String,
        itemId: String,
        parentId: String?,
        live: Boolean,
        showId: Int? = null,
        season: Int? = null,
        episodeNumber: Int? = null,
    ): Page? {
        if (live) return null
        return when (itemType) {
            "movie" -> itemId.toIntOrNull()?.let { Page.Movie(it) }
            "episode" -> (showId ?: parentId?.toIntOrNull())?.let {
                Page.Show(it, season, if (season != null) episodeNumber else null)
            }
            "youtube" -> parentId?.takeIf { it.isNotBlank() }?.let { Page.Channel(it, itemId) }
            else -> null
        }
    }
}
