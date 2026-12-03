package net.ssync.app.player

/**
 * left at the page's left edge. a held left (the remote's auto-repeat) runs to
 * the start of a row and stops there; only a fresh press opens the sidebar.
 * back opens it as always.
 */
internal object TvLeftEdge {
    /** the repeat count of the left key now down; -1 when none is */
    @Volatile
    var heldRepeat: Int = -1

    /** a left press that reached the edge opens the sidebar only when it's a fresh one */
    fun opensSidebar(repeatCount: Int): Boolean = repeatCount <= 0

    /** the sidebar's focus entry: refused while a held left is running */
    fun blocksEntry(): Boolean = !opensSidebar(heldRepeat)

    /** the shell sees every left key on the page */
    fun onLeftKey(down: Boolean, repeatCount: Int) {
        heldRepeat = if (down) repeatCount else -1
    }
}
