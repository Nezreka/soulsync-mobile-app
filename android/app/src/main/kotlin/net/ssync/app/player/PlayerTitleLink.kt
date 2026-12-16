package net.ssync.app.player

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput

/** the page a playing item belongs to: an episode's show (on that episode),
 *  a movie's own page. youtube goes by channel id instead, see [titleOpensItsPage] */
fun ActivePlayable.parentPage(): PlayerDestination? = when (itemType) {
    "movie" -> itemId.toIntOrNull()?.let { PlayerDestination.MovieDetail(it) }
    // highlightEpisode is a number in a season, not an id: an episode link
    // opens its season on it (a tv), or its own page (a phone)
    "episode" -> parentId?.toIntOrNull()?.let { show ->
        itemId.toIntOrNull()?.let { PlayerDestination.EpisodeDetail(show, it) } ?: PlayerDestination.ShowDetail(show)
    }
    else -> null
}

/** where a video that ended with nothing after it goes (VideoEndReturn) */
fun net.ssync.player.VideoEndReturn.Page.destination(channelTitle: String): PlayerDestination = when (this) {
    is net.ssync.player.VideoEndReturn.Page.Movie -> PlayerDestination.MovieDetail(movieId)
    is net.ssync.player.VideoEndReturn.Page.Show ->
        PlayerDestination.ShowDetail(showId, initialSeason = season, highlightEpisode = episodeNumber)
    is net.ssync.player.VideoEndReturn.Page.Channel ->
        PlayerDestination.YouTubeChannel(channelId, channelTitle.ifBlank { "Channel" }, focusVideoId = videoId)
}

/**
 * the back stack after an ended video goes back to [dest]: pushed over the
 * page it was played from, so Back goes there (the player is closed, nothing
 * to bounce into). played from that same page, the page is swapped for the
 * one on the episode, so Back doesn't show the show twice.
 */
fun endReturnStack(stack: List<PlayerDestination>, dest: PlayerDestination): List<PlayerDestination> {
    val top = stack.lastOrNull() ?: return listOf(dest)
    val same = when (dest) {
        is PlayerDestination.ShowDetail ->
            (top is PlayerDestination.ShowDetail && top.showId == dest.showId) ||
                (top is PlayerDestination.EpisodeDetail && top.showId == dest.showId)
        is PlayerDestination.MovieDetail -> top is PlayerDestination.MovieDetail && top.movieId == dest.movieId
        is PlayerDestination.YouTubeChannel -> top is PlayerDestination.YouTubeChannel && top.channelId == dest.channelId
        else -> false
    }
    return if (same) stack.dropLast(1) + dest else stack + dest
}

/** a tap on the player's title opens the show, movie or youtube channel. a
 *  touch tap only: it takes no focus, so the tv remote moves past it as before */
fun Modifier.titleOpensItsPage(
    item: ActivePlayable,
    onOpenPage: ((PlayerDestination) -> Unit)?,
    onOpenChannel: ((String) -> Unit)?,
): Modifier {
    val open: (() -> Unit)? = when {
        item.itemType == "youtube" && !item.parentId.isNullOrBlank() && onOpenChannel != null ->
            { -> onOpenChannel(item.parentId!!) }
        onOpenPage != null -> item.parentPage()?.let { dest -> { -> onOpenPage(dest) } }
        else -> null
    }
    return if (open == null) this else this.pointerInput(item.itemId) { detectTapGestures(onTap = { open() }) }
}
