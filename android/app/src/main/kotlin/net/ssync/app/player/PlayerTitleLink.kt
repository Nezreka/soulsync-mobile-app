package net.ssync.app.player

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput

/** the page a playing item belongs to: an episode's show (on that episode),
 *  a movie's own page. youtube goes by channel id instead, see [titleOpensItsPage] */
fun ActivePlayable.parentPage(): PlayerDestination? = when (itemType) {
    "movie" -> itemId.toIntOrNull()?.let { PlayerDestination.MovieDetail(it) }
    "episode" -> parentId?.toIntOrNull()?.let { PlayerDestination.ShowDetail(it, highlightEpisode = itemId.toIntOrNull()) }
    else -> null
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
