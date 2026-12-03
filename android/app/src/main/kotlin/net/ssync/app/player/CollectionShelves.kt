package net.ssync.app.player

import net.ssync.player.StudioCollection

/** a collection with the members this profile can see */
internal data class VisibleCollection(val collection: StudioCollection, val members: List<Int>)

/** one section of the all collections page */
internal data class CollectionSection(val id: String, val title: String, val items: List<VisibleCollection>)

/**
 * collection studio shelves for home, the all collections page and the guide.
 * the server already orders them (pinned, then franchises, charts, studios and
 * the rest dealt out in turn, singles last), so nothing here sorts.
 */
internal object CollectionShelves {
    /** how many the home row shows before see all, same as the web */
    const val HOME_ROW = 30

    /** the server's groups, in the order the web collections page lists them */
    val GROUPS: List<Pair<String, String>> = listOf(
        "franchise" to "Franchises",
        "chart" to "Charts",
        "studio" to "Studios",
        "network" to "Networks",
        "theme" to "Seasons and themes",
        "list" to "Lists",
        "people" to "Directors and people",
        "other" to "More collections",
    )

    /** the ones with something this profile can see, in the server's order */
    fun visible(cols: List<StudioCollection>, movieIds: Set<Int>, showIds: Set<Int>): List<VisibleCollection> =
        cols.mapNotNull { c ->
            val ids = if (c.mediaType == "movie") movieIds else showIds
            val members = c.members.filter { it in ids }
            if (members.isEmpty()) null else VisibleCollection(c, members)
        }

    /** home's collections row: the first few, see all has the rest */
    fun homeRow(cols: List<StudioCollection>, movieIds: Set<Int>, showIds: Set<Int>): List<VisibleCollection> =
        visible(cols, movieIds, showIds).take(HOME_ROW)

    /**
     * pinned, then one section per group. an older server sends no group at
     * all, so then it's one Collections section in the server's order.
     */
    fun sections(items: List<VisibleCollection>): List<CollectionSection> {
        if (items.isEmpty()) return emptyList()
        if (items.none { it.collection.group != null }) {
            return listOf(CollectionSection("all", "Collections", items))
        }
        val known = GROUPS.map { it.first }.toSet()
        val out = mutableListOf<CollectionSection>()
        val pinned = items.filter { it.collection.pinned }
        if (pinned.isNotEmpty()) out += CollectionSection("pinned", "Pinned", pinned)
        for ((id, title) in GROUPS) {
            val these = items.filter { v ->
                val g = v.collection.group
                !v.collection.pinned && (g == id || (id == "other" && g !in known))
            }
            if (these.isNotEmpty()) out += CollectionSection(id, title, these)
        }
        return out
    }

    /**
     * the guide's collection channels. every collection with two playable
     * titles was hundreds of channels once the server sent the full list, so
     * only pinned ones get a channel for now, in the server's order.
     */
    fun forGuide(cols: List<StudioCollection>): List<StudioCollection> = cols.filter { it.pinned }
}
