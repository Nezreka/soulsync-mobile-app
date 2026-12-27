package net.ssync.player.pocket

/**
 * a line in the menus. [plays]: a press plays it, the rest open. [note]: it only
 * says something. [on]: a switch, and how it stands. [value]: what it's set to
 */
data class PocketRow(
    val id: String,
    val title: String,
    val about: String? = null,
    /** the address of its cover */
    val art: String? = null,
    val plays: Boolean = false,
    val note: Boolean = false,
    val value: String? = null,
)

/** a list and the line you're on. [rows] null: it's being fetched. [top]: the first line on the glass */
data class PocketPage(val id: String, val title: String, val rows: List<PocketRow>? = null, val at: Int = 0, val top: Int = 0) {
    val row: PocketRow? get() = rows?.getOrNull(at)

    /** the line moves over the glass, and only at its edge the list does */
    fun turned(by: Int, fits: Int): PocketPage {
        val last = rows.orEmpty().size - 1
        if (last < 0) return this
        val to = (at + by).coerceIn(0, last)
        return copy(at = to, top = seen(to, top, fits, last + 1))
    }

    fun filled(with: List<PocketRow>, fits: Int): PocketPage {
        val to = at.coerceIn(0, (with.size - 1).coerceAtLeast(0))
        return copy(rows = with, at = to, top = seen(to, top, fits, with.size))
    }

    private fun seen(at: Int, top: Int, fits: Int, size: Int): Int =
        (if (at < top) at else if (at > top + fits - 1) at - fits + 1 else top).coerceIn(0, (size - fits).coerceAtLeast(0))
}

/** the way into the menus, the first one always there */
data class PocketWay(val pages: List<PocketPage>) {
    init { require(pages.isNotEmpty()) }

    val here: PocketPage get() = pages.last()

    fun open(page: PocketPage) = PocketWay(pages + page)

    /** null: there's nothing before this */
    fun back(): PocketWay? = if (pages.size < 2) null else PocketWay(pages.dropLast(1))

    fun home() = PocketWay(pages.take(1))

    /** a list arrived, perhaps after somebody went on */
    fun change(id: String, by: (PocketPage) -> PocketPage) = PocketWay(pages.map { if (it.id == id) by(it) else it })
}
