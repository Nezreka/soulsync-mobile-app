package net.ssync.app.player

/** the pure bits of putting a playlist's songs into the music queue */
internal object AudioQueueEdit {
    /**
     * where the song playing sits in [queue]: the player's own index when it
     * agrees (a song can be in the queue twice), else its first match; -1 when
     * it isn't there
     */
    fun currentIndex(queue: List<ActivePlayable>, itemType: String, itemId: String, playerIndex: Int?): Int {
        if (playerIndex != null && playerIndex in queue.indices) {
            val q = queue[playerIndex]
            if (q.itemType == itemType && q.itemId == itemId) return playerIndex
        }
        return queue.indexOfFirst { it.itemType == itemType && it.itemId == itemId }
    }

    /** [items] in their order right after [at]; at -1 they go on the end */
    fun <T> insertAfter(queue: List<T>, at: Int, items: List<T>): List<T> {
        if (at !in queue.indices) return queue + items
        return queue.subList(0, at + 1) + items + queue.subList(at + 1, queue.size)
    }

    /** [items] replace everything after [at] (a radio from the song playing); at -1 the queue is just them */
    fun <T> replaceAfter(queue: List<T>, at: Int, items: List<T>): List<T> {
        if (at !in queue.indices) return items
        return queue.subList(0, at + 1) + items
    }

    /** the playlist's play next and add to queue show while music plays and it has songs in the library */
    fun showsPlaylistQueueActions(songsInLibrary: Int, playing: ActivePlayable?): Boolean =
        songsInLibrary > 0 && playing != null && !playing.isVideo

    /** "1 song" / "12 songs" */
    fun songCount(n: Int): String = if (n == 1) "1 song" else "$n songs"
}
