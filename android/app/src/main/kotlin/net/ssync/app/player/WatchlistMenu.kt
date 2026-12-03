package net.ssync.app.player

import net.ssync.player.WatchlistItem

/** the card menu's watchlist row: add or remove, never both */
internal enum class WatchlistMenuAction { ADD, REMOVE }

internal object WatchlistMenu {
    val KINDS = setOf("movie", "show")

    /** null until the watchlist is known, or for a kind that has no watchlist */
    fun action(watchlist: List<WatchlistItem>?, itemType: String, itemId: String): WatchlistMenuAction? {
        if (itemType !in KINDS || watchlist == null) return null
        val onList = watchlist.any { it.itemType == itemType && it.itemId == itemId }
        return if (onList) WatchlistMenuAction.REMOVE else WatchlistMenuAction.ADD
    }
}
