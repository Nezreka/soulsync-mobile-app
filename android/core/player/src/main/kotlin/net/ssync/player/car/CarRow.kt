package net.ssync.player.car

/**
 * a line or a card in the car's menus. [plays]: a tap plays it, the rest open.
 * [art]: which picture (ArtworkProvider), [icon]: one of the app's own instead.
 * [group]: the heading it stands under. [cards]: what's inside it are covers
 */
internal data class CarRow(
    val id: String,
    val title: String,
    val about: String? = null,
    val art: String? = null,
    val icon: CarIcon? = null,
    val plays: Boolean = false,
    val group: String? = null,
    val card: Boolean = false,
    val cards: Boolean = false,
)

internal enum class CarIcon { LISTEN, LIBRARY, PLAYLISTS, KEPT, SHUFFLE, HEART, RADIO, ARTISTS, ALBUMS, NEW }

/** a song as the car's menus know it. [cover]: its own picture, for one kept on the phone */
internal data class CarSong(val id: Int, val title: String?, val artist: String?, val albumId: Int?, val cover: String? = null)

/** what a tap plays. [start]: the song it starts with */
internal data class CarQueue(
    val songs: List<CarSong>,
    val start: Int = 0,
    val playlist: Int? = null,
    val mix: String? = null,
    /** from this song on they were found, not picked: a radio */
    val foundFrom: Int? = null,
    /** where a shuffle over the whole library goes on */
    val spot: net.ssync.player.ShuffleSpot? = null,
)

/**
 * the ids in the car's menus. a car keeps them for days, so an old one has to
 * go on working:
 *  - "album:12", "playlist:3", "artist:7", "mix:<key>", "channel:<id>", "kept:<group>"
 *  - "play:", "shuffle:" and "radio:" before one of those
 *  - "track:5", and "track:5@album:12" for one that was picked from a list
 */
internal object CarIds {
    const val ROOT = "root"
    const val LISTEN = "listen"
    const val LIBRARY = "library"
    const val PLAYLISTS = "playlists"
    const val KEPT = "kept"
    const val RECENT = "recent"
    const val ARTISTS = "artists"
    const val ALBUMS = "albums"
    const val SHUFFLE = "shuffle"
    /** a line that only says something. a tap asks for the list it stands in once more */
    const val AGAIN = "again"

    enum class How { PLAY, SHUFFLE, RADIO }

    /** [kind] and [key]: what it's about, "album" and "12" */
    data class Thing(val kind: String, val key: String) {
        val number: Int? get() = key.toIntOrNull()
        override fun toString() = "$kind:$key"
    }

    fun thing(id: String): Thing? {
        val at = id.indexOf(':')
        return if (at <= 0 || at == id.length - 1) null else Thing(id.substring(0, at), id.substring(at + 1))
    }

    fun play(how: How, what: String): String = "${how.name.lowercase()}:$what"

    /** "radio:artist:7" as its two halves. a thing on its own plays, an artist shuffles */
    fun playing(id: String): Pair<How, Thing>? {
        val all = thing(id) ?: return null
        val how = How.entries.firstOrNull { it.name.lowercase() == all.kind }
            ?: return (if (all.kind == "artist" || all.kind == "channel") How.SHUFFLE else How.PLAY) to all
        return (if (all.key == KEPT) Thing(KEPT, "") else thing(all.key))?.let { how to it }
    }

    fun song(id: Int, from: String? = null): String = "track:$id" + (from?.let { "@$it" } ?: "")

    /** "track:5@album:12" as 5 and what it was picked from */
    fun picked(id: String): Pair<Int, Thing?>? {
        if (!id.startsWith("track:")) return null
        val (song, from) = id.removePrefix("track:").split("@", limit = 2).let { it[0] to it.getOrNull(1) }
        return song.toIntOrNull()?.let { it to from?.let(::thing) }
    }

    val LETTERS: List<String> = listOf("#") + ('A'..'Z').map { "$it" }

    /** a page of [all]. a car asks for "everything" with the biggest number there is */
    fun <T> page(all: List<T>, page: Int, size: Int): List<T> {
        if (size <= 0) return all
        val from = (page.coerceAtLeast(0).toLong() * size).coerceAtMost(all.size.toLong())
        val to = (from + size).coerceAtMost(all.size.toLong())
        return all.subList(from.toInt(), to.toInt())
    }
}
