package net.ssync.player.demo

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

internal data class DemoFilm(
    val id: Int,
    val title: String,
    val year: Int,
    val minutes: Int,
    /** how long the file really plays: one of them is cut short */
    val seconds: Int,
    val about: String,
    val art: String,
    val wide: String,
    val stream: String,
    val credit: String,
    val genres: List<String>,
    val by: String,
    val cast: List<String>,
    /** how big its file is. 0: nobody measured it */
    val bytes: Long,
)

internal data class DemoSong(val id: Int, val n: Int, val title: String, val seconds: Int, val stream: String)

internal data class DemoAlbum(
    val id: Int,
    val title: String,
    val year: Int,
    val art: String,
    val artist: String,
    val artistId: Int,
    val genre: String,
    val songs: List<DemoSong>,
)

internal data class DemoArtist(val id: Int, val name: String, val art: String, val albums: List<DemoAlbum>)

internal data class DemoPlaylist(val id: Int, val name: String, val about: String, val songs: List<Pair<DemoAlbum, DemoSong>>)

internal data class DemoShelf(val id: Int, val name: String, val about: String, val members: List<Int>)

/**
 * what "Try the demo" plays: films and music anybody may play. the list is
 * Nezreka/soulsync-demo-library's catalog.json; resources/demo holds a copy for
 * when that can't be had. the Roku app reads the same one.
 */
internal class DemoLibrary(val films: List<DemoFilm>, val albums: List<DemoAlbum>, val artists: List<DemoArtist>) {
    val shelves: List<DemoShelf> = listOfNotNull(
        shelf(1, "Blender Open Movies", "Films made in the open, by artists for everyone.") { it.credit == "CC BY 3.0" },
        shelf(2, "Midnight Movies", "Monsters, mad science and flying saucers.") { "Horror" in it.genres },
    )

    /** nobody has made one in here, and an empty page shows nothing */
    val playlists: List<DemoPlaylist> = listOf(
        DemoPlaylist(1, "Piano after dark", "Slow Chopin for a late evening.", albums.filter { it.genre == "Classical" }.flatMap { al -> al.songs.take(3).map { al to it } }),
        DemoPlaylist(2, "A bit of everything", "One from every album.", albums.mapNotNull { al -> al.songs.lastOrNull()?.let { al to it } }),
    ).filter { it.songs.size > 1 }

    private fun shelf(id: Int, name: String, about: String, fits: (DemoFilm) -> Boolean): DemoShelf? =
        films.filter(fits).map { it.id }.takeIf { it.size > 1 }?.let { DemoShelf(id, name, about, it) }

    fun film(id: Int?): DemoFilm? = films.firstOrNull { it.id == id }
    fun song(id: Int?): DemoSong? = albums.firstNotNullOfOrNull { a -> a.songs.firstOrNull { it.id == id } }

    companion object {
        const val ADDRESS = "https://cdn.jsdelivr.net/gh/Nezreka/soulsync-demo-library@main/"

        /** null when it isn't a catalog, or has no film that plays */
        fun read(text: String): DemoLibrary? {
            val root = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
            val films = (root["movies"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
                .filter { it.text("title").isNotBlank() && it.text("stream").isNotBlank() }
                .mapIndexed { i, o ->
                    val more = MORE[o.text("id")]
                    DemoFilm(
                        id = i + 1,
                        title = o.text("title"),
                        year = o.num("year"),
                        minutes = o.num("runtime_min"),
                        seconds = more?.seconds ?: (o.num("runtime_min") * 60),
                        about = o.text("synopsis"),
                        art = o.art("poster"),
                        wide = o.art("backdrop"),
                        stream = o.text("stream"),
                        credit = o.text("license"),
                        genres = more?.genres.orEmpty(),
                        by = more?.by.orEmpty(),
                        cast = more?.cast.orEmpty(),
                        bytes = more?.bytes ?: 0,
                    )
                }
            if (films.isEmpty()) return null
            val names = mutableListOf<String>()
            val albums = (root["music"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapIndexed { i, o ->
                val artist = o.text("artist")
                if (artist !in names) names += artist
                val id = 101 + i
                DemoAlbum(
                    id = id,
                    title = o.text("album"),
                    year = o.num("year"),
                    art = o.art("cover"),
                    artist = artist,
                    artistId = 201 + names.indexOf(artist),
                    genre = if ("jazz" in o.text("album").lowercase()) "Jazz" else "Classical",
                    songs = (o["tracks"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
                        .filter { it.text("stream").isNotBlank() }
                        .map { DemoSong(id * 100 + it.num("n"), it.num("n"), it.text("title"), it.num("duration_sec"), it.text("stream")) },
                )
            }
            val artists = names.mapIndexed { i, name ->
                val theirs = albums.filter { it.artist == name }
                DemoArtist(201 + i, name, theirs.first().art, theirs)
            }
            return DemoLibrary(films, albums, artists)
        }

        fun packed(): DemoLibrary? =
            DemoLibrary::class.java.getResourceAsStream("/demo/catalog.json")?.use { read(it.readBytes().decodeToString()) }

        private fun JsonObject.text(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
        private fun JsonObject.num(key: String): Int = (this[key] as? JsonPrimitive)?.doubleOrNull?.toInt() ?: 0
        private fun JsonObject.art(key: String): String =
            text(key).let { if (it.isEmpty() || it.startsWith("http")) it else ADDRESS + it }

        private class More(val seconds: Int, val bytes: Long, val by: String, val genres: List<String>, val cast: List<String> = emptyList())

        /** what the catalog doesn't say about its films, by its own ids */
        private val MORE = mapOf(
            "sintel" to More(889, 92438766, "Colin Levy", listOf("Animation", "Fantasy"), listOf("Halina Reijn", "Thom Hoffman")),
            "big-buck-bunny" to More(597, 40397043, "Sacha Goedegebure", listOf("Animation", "Comedy")),
            "tears-of-steel" to More(734, 76435802, "Ian Hubert", listOf("Science Fiction"), listOf("Derek de Lint", "Sergio Hasselbaink", "Vanja Rukavina")),
            "night-of-the-living-dead" to More(5732, 596399542, "George A. Romero", listOf("Horror"), listOf("Duane Jones", "Judith O'Dea", "Karl Hardman")),
            "charade" to More(6785, 424901742, "Stanley Donen", listOf("Mystery", "Romance", "Comedy"), listOf("Cary Grant", "Audrey Hepburn", "Walter Matthau")),
            "his-girl-friday" to More(5505, 575274912, "Howard Hawks", listOf("Comedy", "Romance"), listOf("Cary Grant", "Rosalind Russell", "Ralph Bellamy")),
            "plan-9-from-outer-space" to More(6688, 657647016, "Edward D. Wood Jr.", listOf("Science Fiction", "Horror"), listOf("Gregory Walcott", "Mona McKinnon", "Tor Johnson")),
            "the-general" to More(4039, 293030923, "Buster Keaton", listOf("Comedy", "Action"), listOf("Buster Keaton", "Marion Mack", "Glen Cavender")),
            "doa" to More(5005, 999638629, "Rudolph Maté", listOf("Mystery", "Thriller"), listOf("Edmond O'Brien", "Pamela Britton", "Luther Adler")),
            "little-shop-of-horrors" to More(2092, 217586138, "Roger Corman", listOf("Comedy", "Horror"), listOf("Jonathan Haze", "Jackie Joseph", "Mel Welles")),
        )
    }
}
