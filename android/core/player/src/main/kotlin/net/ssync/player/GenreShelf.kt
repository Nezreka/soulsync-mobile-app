package net.ssync.player

import kotlin.random.Random

/** what a genre's, a mood's or a label's page is made of */
object GenreShelf {
    private val BETWEEN = Regex("[^a-z0-9]+")

    /** one genre however it's spelled ("Rap/Hip Hop", "Hip-Hop/Rap"), the way the server puts them together */
    fun key(name: String): String = name.lowercase().split(BETWEEN).filter { it.isNotEmpty() }.sorted().joinToString(" ")

    /** its music channel, which has songs of it from all over the library. null: too few songs for one */
    fun channel(channels: List<MusicChannel>, name: String): MusicChannel? =
        key(name).let { key -> channels.firstOrNull { it.kind == "genre" && it.trackItems.isNotEmpty() && key(it.name) == key } }

    fun genres(channels: List<MusicChannel>): List<MusicChannel> = channels.filter { it.kind == "genre" && it.trackItems.isNotEmpty() }

    fun moods(channels: List<MusicChannel>): List<MusicChannel> = channels.filter { it.kind == "vibe" && it.trackItems.isNotEmpty() }

    data class ShelfArtist(val id: Int, val name: String, val albums: Int)

    /** who made these albums, the ones with the most of them first */
    fun artists(albums: List<LibAlbum>, most: Int = 30): List<ShelfArtist> = albums
        .filter { it.artistId != null && !it.artistName.isNullOrBlank() && !it.artistName.equals("Various Artists", ignoreCase = true) }
        .groupBy { it.artistId!! }
        .map { (id, of) -> ShelfArtist(id, of.first().artistName!!, of.size) }
        .sortedByDescending { it.albums }
        .take(most)

    /** some albums to shuffle it from when it has no channel. only what can be played */
    fun some(albums: List<LibAlbum>, most: Int, random: Random = Random.Default): List<LibAlbum> =
        albums.filter { it.tracksPresent > 0 }.shuffled(random).take(most)

    /** "412 albums · 96 artists". [all]: every album is loaded, so the artists can be counted */
    fun line(total: Int?, loaded: Int, artists: Int, all: Boolean): String {
        val albums = total ?: loaded
        return listOfNotNull(
            if (albums == 1) "1 album" else "$albums${if (total == null && !all) "+" else ""} albums",
            artists.takeIf { all && it > 1 }?.let { "$it artists" },
        ).joinToString(" · ")
    }
}
