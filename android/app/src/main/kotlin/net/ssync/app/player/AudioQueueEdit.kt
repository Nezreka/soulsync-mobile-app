package net.ssync.app.player

/** the pure bits of putting a playlist's songs into the music queue */
internal object AudioQueueEdit {
    /**
     * where [current] sits in [queue]: its own row (a song can be in it twice),
     * else the first of the same song; -1 when it isn't there
     */
    fun currentIndex(queue: List<ActivePlayable>, current: ActivePlayable): Int {
        val at = if (current.row.isEmpty()) -1 else queue.indexOfFirst { it.row == current.row }
        return if (at >= 0) at else queue.indexOfFirst { it.itemType == current.itemType && it.itemId == current.itemId }
    }

    /**
     * the queue as the player has it ([rows], in the order they play): the
     * playback service adds songs and lets old ones go. what the app knows of
     * a row is kept, [make] reads the rest. null: it already agrees.
     * [ordered] false: the order isn't certain yet, only which rows there are
     */
    fun mirror(
        queue: List<ActivePlayable>,
        rows: List<String>,
        ordered: Boolean = true,
        make: (Int) -> ActivePlayable,
    ): List<ActivePlayable>? {
        if (rows.isEmpty()) return null
        if (queue.size == rows.size) {
            if (rows.indices.all { queue[it].row == rows[it] }) return null
            if (!ordered && queue.mapTo(HashSet()) { it.row } == rows.toHashSet()) return null
        }
        val known = queue.filter { it.row.isNotEmpty() }.associateBy { it.row }
        return rows.mapIndexed { i, row -> known[row] ?: make(i) }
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
