package net.ssync.player

/**
 * which of a page's late rows it shows, held from the moment you start
 * moving through it. a row whose data lands after that (recently played,
 * right after your first song) would be put in above the cursor and shift
 * the page under it; it waits for the next visit instead. before you've
 * pressed anything, rows come in as their data does.
 */
class SettledRows {
    private var held: Set<String>? = null

    val isSettled: Boolean get() = held != null

    /** the first press on the page: what's there now is what stays */
    fun settle(present: Set<String>) {
        if (held == null) held = present
    }

    /** a row shows when it has something and, once settled, was there at the time */
    fun shows(id: String, present: Boolean): Boolean = present && (held?.contains(id) ?: true)
}
